package com.reelcap.app.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.opengl.GLES20
import android.opengl.GLES30
import android.os.SystemClock
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import com.reelcap.app.data.BRollImages
import com.reelcap.app.data.Backdrop
import com.reelcap.app.data.BackdropKind
import org.tensorflow.lite.Interpreter
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/** How many frames were looked at, and in how many of them there was somebody. */
class PersonCount {
    @Volatile var frames = 0
    @Volatile var withPerson = 0
}

/** Cuts the person out of every frame and puts [backdrop] behind them. [model] is the file from [PersonModel]. */
class PersonEffect(private val model: File, private val backdrop: Backdrop, private val picture: File?, private val count: PersonCount = PersonCount()) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram = try {
        PersonShader(model, backdrop, picture, count)
    } catch (e: Exception) {
        throw VideoFrameProcessingException(e)
    }
}

/**
 * Each frame is drawn small, read back, and looked at by the person finder; [PersonMask] turns the answer into four
 * numbers per block of the picture, and with those the full-size frame is cut out on the graphics chip.
 */
private class PersonShader(model: File, private val backdrop: Backdrop, picture: File?, private val count: PersonCount) : BaseGlShaderProgram(false, 1) {
    private val finder = Interpreter(model, Interpreter.Options().setNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(1, 4)).setUseXNNPACK(true))
    private val mask = PersonMask()

    private val shrink: GlProgram
    private val compose: GlProgram
    private val smallTex: Int
    private val smallFbo: Int
    private val fitTex: Int
    private var backTex = 0
    private var backAspect = 1f

    private val pixels = ByteBuffer.allocateDirect(PersonMask.SIZE * 4).order(ByteOrder.nativeOrder())
    private val bytes = ByteArray(PersonMask.SIZE * 4)
    private val rgb = FloatArray(PersonMask.SIZE * 3)
    private val last = FloatArray(PersonMask.SIZE * 3)
    private val input = ByteBuffer.allocateDirect(PersonMask.SIZE * 3 * 4).order(ByteOrder.nativeOrder())
    private val output = ByteBuffer.allocateDirect(PersonMask.SIZE * PersonMask.CLASSES * 4).order(ByteOrder.nativeOrder())
    private val scores = FloatArray(PersonMask.SIZE * PersonMask.CLASSES)
    private val fit = ByteBuffer.allocateDirect(PersonMask.SIZE * 4 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val room = ByteArray(PersonMask.BACK * PersonMask.BACK * 4)
    private val roomBuffer = ByteBuffer.allocateDirect(room.size).order(ByteOrder.nativeOrder())
    private val state = IntArray(5)

    private var aspect = 1f
    private var frame = 0L
    private var lookedMs = 0f

    init {
        if (GlUtil.getContextMajorVersion() < 3) throw UnsupportedOperationException("needs OpenGL ES 3")
        shrink = GlProgram(VERTEX, SHRINK)
        compose = GlProgram(VERTEX, COMPOSE)
        for (p in listOf(shrink, compose)) p.setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
        smallTex = GlUtil.createTexture(PersonMask.N, PersonMask.N, false)
        smallFbo = GlUtil.createFboForTexture(smallTex)
        fitTex = GlUtil.generateTexture()
        GlUtil.bindTexture(GLES20.GL_TEXTURE_2D, fitTex, GLES20.GL_LINEAR)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES30.GL_RGBA16F, PersonMask.N, PersonMask.N, 0, GLES20.GL_RGBA, GLES20.GL_FLOAT, null)
        GlUtil.checkGlError()
        when (backdrop.kind) {
            BackdropKind.PICTURE -> {
                val b = picture?.let { BRollImages.decode(it, 1920) } ?: throw IllegalStateException("the background picture is gone")
                // Upright and without holes.
                val flat = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
                Canvas(flat).apply { drawColor(Color.WHITE); drawBitmap(b, 0f, 0f, null) }
                backAspect = flat.width.toFloat() / flat.height
                backTex = GlUtil.createTexture(flat)
                b.recycle()
                flat.recycle()
            }
            BackdropKind.BLUR -> {
                backTex = GlUtil.generateTexture()
                GlUtil.bindTexture(GLES20.GL_TEXTURE_2D, backTex, GLES20.GL_LINEAR)
                GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, PersonMask.BACK, PersonMask.BACK, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
                GlUtil.checkGlError()
            }
            else -> Unit
        }
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        aspect = inputWidth.toFloat() / inputHeight
        return Size(inputWidth, inputHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        try {
            GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, state, 0)
            GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, state, 1)
            look(inputTexId)
            GlUtil.focusFramebufferUsingCurrentContext(state[0], state[3], state[4])
            draw(inputTexId)
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        } catch (e: RuntimeException) {
            throw VideoFrameProcessingException(e)
        }
    }

    /** Finds the person in this frame. */
    private fun look(inputTexId: Int) {
        GlUtil.focusFramebufferUsingCurrentContext(smallFbo, PersonMask.N, PersonMask.N)
        shrink.use()
        shrink.setSamplerTexIdUniform("uTex", inputTexId, 0)
        shrink.setFloatsUniform("uStep", floatArrayOf(0.25f / PersonMask.N, 0.25f / PersonMask.N))
        shrink.bindAttributesAndUniforms()
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        pixels.rewind()
        GLES20.glReadPixels(0, 0, PersonMask.N, PersonMask.N, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels)
        GlUtil.checkGlError()
        pixels.rewind()
        pixels.get(bytes)
        var moved = 0f
        for (i in 0 until PersonMask.SIZE) {
            for (c in 0..2) rgb[i * 3 + c] = (bytes[i * 4 + c].toInt() and 255) / 255f
            if (i % 7 == 0) moved += abs(rgb[i * 3 + 1] - last[i * 3 + 1])
        }
        val newShot = moved * 7 / PersonMask.SIZE > NEW_SHOT
        // A phone that needs long looks at every second or third frame; the edge still follows the colours of each one.
        val every = if (lookedMs < 45f) 1 else if (lookedMs < 110f) 2 else 3
        if (newShot || frame % every == 0L) {
            val from = SystemClock.elapsedRealtime()
            input.rewind()
            input.asFloatBuffer().put(rgb)
            input.rewind()
            output.rewind()
            finder.run(input, output)
            output.rewind()
            output.asFloatBuffer().get(scores)
            mask.update(scores)
            count.frames++
            if (mask.share() > SOMEBODY) count.withPerson++
            val took = (SystemClock.elapsedRealtime() - from).toFloat()
            lookedMs = if (frame == 0L) took else lookedMs * 0.9f + took * 0.1f
        }
        frame++
        System.arraycopy(rgb, 0, last, 0, rgb.size)
        mask.fit(rgb)
        fit.rewind()
        fit.put(mask.fit)
        fit.rewind()
        GlUtil.bindTexture(GLES20.GL_TEXTURE_2D, fitTex, GLES20.GL_LINEAR)
        GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, PersonMask.N, PersonMask.N, GLES20.GL_RGBA, GLES20.GL_FLOAT, fit)
        if (backdrop.kind == BackdropKind.BLUR) {
            mask.blurredRoom(rgb, aspect, room)
            roomBuffer.rewind()
            roomBuffer.put(room)
            roomBuffer.rewind()
            GlUtil.bindTexture(GLES20.GL_TEXTURE_2D, backTex, GLES20.GL_LINEAR)
            GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, PersonMask.BACK, PersonMask.BACK, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, roomBuffer)
        }
        GlUtil.checkGlError()
    }

    private fun draw(inputTexId: Int) {
        compose.use()
        compose.setSamplerTexIdUniform("uTex", inputTexId, 0)
        compose.setSamplerTexIdUniform("uFit", fitTex, 1)
        // Something has to be there; it is only read when there is a picture.
        compose.setSamplerTexIdUniform("uBack", if (backTex != 0) backTex else fitTex, 2)
        compose.setFloatUniform("uPicture", if (backTex != 0) 1f else 0f)
        // The picture covers the frame; what sticks out is left off evenly.
        val fill = if (backdrop.kind != BackdropKind.PICTURE) floatArrayOf(1f, 1f) else if (backAspect > aspect) floatArrayOf(aspect / backAspect, 1f) else floatArrayOf(1f, backAspect / aspect)
        compose.setFloatsUniform("uFill", fill)
        val (inner, outer) = BackdropLight.of(backdrop)
        compose.setFloatsUniform("uInner", inner)
        compose.setFloatsUniform("uOuter", outer)
        compose.bindAttributesAndUniforms()
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GlUtil.checkGlError()
    }

    override fun release() {
        super.release()
        finder.close()
        try {
            shrink.delete()
            compose.delete()
            GlUtil.deleteFbo(smallFbo)
            for (t in intArrayOf(smallTex, fitTex, backTex)) if (t != 0) GlUtil.deleteTexture(t)
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }
    }

    private companion object {
        const val NEW_SHOT = 0.09f

        /** The part of the picture a person takes up at the least. */
        const val SOMEBODY = 0.015f

        const val VERTEX = """
            attribute vec4 aFramePosition;
            varying vec2 vAt;
            void main() {
              gl_Position = aFramePosition;
              vAt = aFramePosition.xy * 0.5 + 0.5;
            }
        """

        /** The frame at the finder's size, its first row on top: each block is the average of what it covers. */
        const val SHRINK = """
            precision highp float;
            uniform sampler2D uTex;
            uniform vec2 uStep;
            varying vec2 vAt;
            void main() {
              vec2 at = vec2(vAt.x, 1.0 - vAt.y);
              vec3 sum = vec3(0.0);
              for (int y = 0; y < 4; y++) for (int x = 0; x < 4; x++)
                sum += texture2D(uTex, at + (vec2(float(x), float(y)) - 1.5) * uStep).rgb;
              gl_FragColor = vec4(sum / 16.0, 1.0);
            }
        """

        const val COMPOSE = """
            precision highp float;
            uniform sampler2D uTex;
            uniform sampler2D uFit;
            uniform sampler2D uBack;
            uniform float uPicture;
            uniform vec2 uFill;
            uniform vec3 uInner;
            uniform vec3 uOuter;
            varying vec2 vAt;
            void main() {
              vec3 c = texture2D(uTex, vAt).rgb;
              vec2 at = vec2(vAt.x, 1.0 - vAt.y);
              vec4 f = texture2D(uFit, at);
              float person = smoothstep(${PersonMask.FROM}, ${PersonMask.TO}, dot(c, f.rgb) + f.a);
              vec3 back;
              if (uPicture > 0.5) {
                back = texture2D(uBack, (at - 0.5) * uFill + 0.5).rgb;
              } else {
                float d = smoothstep(0.0, 0.75, length((at - vec2(0.5, 0.42)) * 0.9));
                back = mix(uInner, uOuter, d);
              }
              // A grain too fine to see keeps soft backgrounds from breaking up into steps.
              float grain = fract(sin(dot(gl_FragCoord.xy, vec2(12.9898, 78.233))) * 43758.5453) - 0.5;
              gl_FragColor = vec4(mix(back + grain / 128.0, c, person), 1.0);
            }
        """
    }
}
