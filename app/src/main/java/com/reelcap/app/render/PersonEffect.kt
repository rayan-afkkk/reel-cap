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
import com.reelcap.app.data.BackdropSpan
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/** How many frames were looked at, and in how many of them there was somebody. */
class PersonCount {
    @Volatile var frames = 0
    @Volatile var withPerson = 0

    fun add(share: Float) {
        frames++
        if (share > SOMEBODY) withPerson++
    }

    val nobody: Boolean get() = withPerson * 10 < frames

    private companion object {
        /** The part of the picture a person takes up at the least. */
        const val SOMEBODY = 0.015f
    }
}

/** Where a new background goes: from when to when, what it is, and what never moves meanwhile. */
class PersonPart(val span: BackdropSpan, val still: StillParts?)

/**
 * Cuts the person out of the frames in [parts] and puts the background of each part behind them; every other frame stays
 * as filmed. Frame times are times in the filmed video.
 */
class PersonEffect(private val finder: PersonFinder, private val parts: List<PersonPart>, private val picture: (Backdrop) -> File?, private val count: PersonCount) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram = program { BackdropShader(finder, parts, picture, count) }
}

/** Cuts the person out of every frame and hands the piece to [into]; the frame itself goes on unchanged. */
class CutoutEffect(private val finder: PersonFinder, private val still: StillParts?, private val count: PersonCount, private val into: CutoutWriter) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram = program { CutoutShader(finder, still, count, into) }
}

/** Looks closely at the first frame it gets and leaves what it saw in [into]; for [StillParts]. */
class LookEffect(private val finder: PersonFinder, private val aspect: Float, private val into: MutableList<PersonLook>) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram = program { LookShader(finder, aspect, into) }
}

private inline fun program(make: () -> GlShaderProgram): GlShaderProgram = try {
    make()
} catch (e: Exception) {
    throw VideoFrameProcessingException(e)
}

/** What the three have in common: small copies of a frame, read back from the graphics chip. */
private abstract class PersonShader : BaseGlShaderProgram(false, 1) {
    private val shrink: GlProgram
    private val copy: GlProgram
    private val state = IntArray(5)
    protected var aspect = 1f
    protected var outW = 0
    protected var outH = 0

    init {
        if (GlUtil.getContextMajorVersion() < 3) throw UnsupportedOperationException("needs OpenGL ES 3")
        shrink = shader(SHRINK)
        copy = shader(COPY)
    }

    protected fun shader(fragment: String) = GlProgram(VERTEX, fragment).apply {
        setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
    }

    /** A small picture on the graphics chip that a frame is drawn into and read back from. */
    protected inner class Small(val w: Int, val h: Int) {
        private val tex = GlUtil.createTexture(w, h, false)
        private val fbo = GlUtil.createFboForTexture(tex)
        private val pixels = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
        private val bytes = ByteArray(w * h * 4)
        val rgb = FloatArray(w * h * 3)

        fun read(inputTexId: Int) {
            GlUtil.focusFramebufferUsingCurrentContext(fbo, w, h)
            shrink.use()
            shrink.setSamplerTexIdUniform("uTex", inputTexId, 0)
            shrink.setFloatsUniform("uStep", floatArrayOf(0.25f / w, 0.25f / h))
            shrink.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            pixels.rewind()
            GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels)
            GlUtil.checkGlError()
            pixels.rewind()
            pixels.get(bytes)
            for (i in 0 until w * h) for (c in 0..2) rgb[i * 3 + c] = (bytes[i * 4 + c].toInt() and 255) / 255f
        }

        fun close() {
            GlUtil.deleteFbo(fbo)
            GlUtil.deleteTexture(tex)
        }
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        outW = inputWidth
        outH = inputHeight
        aspect = inputWidth.toFloat() / inputHeight
        return Size(inputWidth, inputHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        try {
            GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, state, 0)
            GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, state, 1)
            val draw = prepare(inputTexId, presentationTimeUs)
            GlUtil.focusFramebufferUsingCurrentContext(state[0], state[3], state[4])
            if (draw != null) draw() else {
                copy.use()
                copy.setSamplerTexIdUniform("uTex", inputTexId, 0)
                copy.bindAttributesAndUniforms()
            }
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GlUtil.checkGlError()
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        } catch (e: Exception) {
            throw VideoFrameProcessingException(e)
        }
    }

    /** Does the work for this frame and gives back what sets up its drawing, or null when it goes on as it came. */
    protected abstract fun prepare(inputTexId: Int, timeUs: Long): (() -> Unit)?

    protected abstract fun close()

    override fun release() {
        super.release()
        try {
            shrink.delete()
            copy.delete()
            close()
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }
    }

    protected companion object {
        const val VERTEX = """
            attribute vec4 aFramePosition;
            varying vec2 vAt;
            void main() {
              gl_Position = aFramePosition;
              vAt = aFramePosition.xy * 0.5 + 0.5;
            }
        """

        const val COPY = """
            precision highp float;
            uniform sampler2D uTex;
            varying vec2 vAt;
            void main() { gl_FragColor = vec4(texture2D(uTex, vAt).rgb, 1.0); }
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

        /**
         * How much of the person there is at a place, smoothly between the blocks, and the person's colour there without
         * the light of the old room: what is left of it in an edge is what gives a cut-out away.
         */
        const val PERSON = """
            precision highp float;
            uniform sampler2D uTex;
            uniform sampler2D uMask;
            uniform sampler2D uOwn;
            uniform sampler2D uAround;
            uniform vec2 uBlocks;
            varying vec2 vAt;
            float personAt(vec2 at) {
              vec2 p = at * uBlocks - 0.5;
              vec2 f = fract(p);
              vec2 i = floor(p);
              vec2 f2 = f * f;
              vec2 f3 = f2 * f;
              vec2 w0 = (1.0 - 3.0 * f + 3.0 * f2 - f3) / 6.0;
              vec2 w1 = (4.0 - 6.0 * f2 + 3.0 * f3) / 6.0;
              vec2 w3 = f3 / 6.0;
              vec2 w2 = 1.0 - w0 - w1 - w3;
              vec2 g0 = w0 + w1;
              vec2 g1 = w2 + w3;
              vec2 a = (i - 0.5 + w1 / g0) / uBlocks;
              vec2 b = (i + 1.5 + w3 / g1) / uBlocks;
              float m = g0.y * (g0.x * texture2D(uMask, a).r + g1.x * texture2D(uMask, vec2(b.x, a.y)).r)
                      + g1.y * (g0.x * texture2D(uMask, vec2(a.x, b.y)).r + g1.x * texture2D(uMask, b).r);
              return smoothstep(${PersonMask.FROM}, ${PersonMask.TO}, m);
            }
            vec3 ownColour(vec3 c, vec2 at, float a) {
              vec3 own = texture2D(uOwn, at).rgb;
              vec3 room = texture2D(uAround, at).rgb;
              return clamp(own + a * (c - (a * own + (1.0 - a) * room)), 0.0, 1.0);
            }
        """
    }
}

/** Looks at frames one after the other and keeps the cut-out in textures. */
private class Cutter(private val finder: PersonFinder, val mask: PersonMask, private val count: PersonCount) {
    private val found = FloatArray(mask.size)
    private val last = FloatArray(mask.size * 3)
    private val maskTex = texture(mask.w, mask.h, GLES30.GL_R16F, GLES30.GL_RED, GLES20.GL_FLOAT)
    private val ownTex = texture(mask.tintW, mask.tintH, GLES20.GL_RGBA, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE)
    private val aroundTex = texture(mask.tintW, mask.tintH, GLES20.GL_RGBA, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE)
    private val floats = ByteBuffer.allocateDirect(mask.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val bytes = ByteBuffer.allocateDirect(mask.own.size).order(ByteOrder.nativeOrder())
    private var frame = 0L
    private var lookedMs = 0f

    fun next(rgb: FloatArray) {
        var moved = 0f
        var i = 1
        while (i < rgb.size) { moved += abs(rgb[i] - last[i]); i += 21 }
        val newShot = moved * 21 / rgb.size > NEW_SHOT
        // A phone that needs long looks at every second or third frame.
        val every = if (lookedMs < 60f) 1 else if (lookedMs < 220f) 2 else 3
        val looks = newShot || frame % every == 0L
        if (looks) {
            val from = SystemClock.elapsedRealtime()
            finder.look(rgb, mask.w, mask.h, found)
            val took = (SystemClock.elapsedRealtime() - from).toFloat()
            lookedMs = if (frame == 0L) took else lookedMs * 0.9f + took * 0.1f
        }
        frame++
        System.arraycopy(rgb, 0, last, 0, rgb.size)
        mask.update(found, rgb)
        if (looks) count.add(mask.share())
        mask.tints(rgb)
        floats.rewind()
        floats.put(mask.person)
        floats.rewind()
        fill(maskTex, mask.w, mask.h, GLES30.GL_RED, GLES20.GL_FLOAT, floats)
        for ((tex, from) in listOf(ownTex to mask.own, aroundTex to mask.around)) {
            bytes.rewind()
            bytes.put(from)
            bytes.rewind()
            fill(tex, mask.tintW, mask.tintH, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, bytes)
        }
        GlUtil.checkGlError()
    }

    fun bind(p: GlProgram, inputTexId: Int) {
        p.setSamplerTexIdUniform("uTex", inputTexId, 0)
        p.setSamplerTexIdUniform("uMask", maskTex, 1)
        p.setSamplerTexIdUniform("uOwn", ownTex, 2)
        p.setSamplerTexIdUniform("uAround", aroundTex, 3)
        p.setFloatsUniform("uBlocks", floatArrayOf(mask.w.toFloat(), mask.h.toFloat()))
    }

    fun close() { for (t in intArrayOf(maskTex, ownTex, aroundTex)) GlUtil.deleteTexture(t) }

    companion object {
        private const val NEW_SHOT = 0.09f

        fun texture(w: Int, h: Int, inside: Int, format: Int, type: Int): Int {
            val tex = GlUtil.generateTexture()
            GlUtil.bindTexture(GLES20.GL_TEXTURE_2D, tex, GLES20.GL_LINEAR)
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, inside, w, h, 0, format, type, null)
            GlUtil.checkGlError()
            return tex
        }

        fun fill(tex: Int, w: Int, h: Int, format: Int, type: Int, from: java.nio.Buffer) {
            GlUtil.bindTexture(GLES20.GL_TEXTURE_2D, tex, GLES20.GL_LINEAR)
            GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, w, h, format, type, from)
        }
    }
}

private class LookShader(private val finder: PersonFinder, private val shape: Float, private val into: MutableList<PersonLook>) : PersonShader() {
    private var done = false

    override fun prepare(inputTexId: Int, timeUs: Long): (() -> Unit)? {
        if (done) return null
        done = true
        val (w, h) = PersonMask.blocks(shape)
        val (bw, bh) = PersonMask.blocks(shape, closer = true)
        val close = Small(bw, bh)
        val usual = Small(w, h)
        try {
            close.read(inputTexId)
            usual.read(inputTexId)
            val person = FloatArray(bw * bh)
            finder.look(close.rgb, bw, bh, person)
            synchronized(into) { into += PersonLook(usual.rgb, PersonMask.resize(person, bw, bh, w, h)) }
        } finally {
            close.close()
            usual.close()
        }
        return null
    }

    override fun close() = Unit
}

private class BackdropShader(private val finder: PersonFinder, private val parts: List<PersonPart>, private val picture: (Backdrop) -> File?, private val count: PersonCount) : PersonShader() {
    private val compose = shader(PERSON + COMPOSE)
    private var small: Small? = null
    private var cutter: Cutter? = null
    private var now: PersonPart? = null
    private var backTex = 0
    private var backAspect = 1f
    private var roomBuffer: ByteBuffer? = null

    override fun prepare(inputTexId: Int, timeUs: Long): (() -> Unit)? {
        val part = parts.firstOrNull { timeUs / 1000 in it.span.fromMs until it.span.toMs } ?: return null
        val s = small ?: PersonMask.blocks(aspect).let { (w, h) -> Small(w, h) }.also { small = it }
        if (part !== now) begin(part, s)
        val cut = cutter ?: return null
        s.read(inputTexId)
        cut.next(s.rgb)
        val backdrop = part.span.backdrop
        if (backdrop.kind == BackdropKind.BLUR) {
            cut.mask.blurRoom(s.rgb)
            val buffer = roomBuffer ?: ByteBuffer.allocateDirect(cut.mask.room.size).order(ByteOrder.nativeOrder()).also { roomBuffer = it }
            buffer.rewind()
            buffer.put(cut.mask.room)
            buffer.rewind()
            Cutter.fill(backTex, cut.mask.roomW, cut.mask.roomH, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buffer)
        }
        return {
            compose.use()
            cut.bind(compose, inputTexId)
            // Something has to be there; it is only read when there is a picture.
            compose.setSamplerTexIdUniform("uBack", if (backTex != 0) backTex else inputTexId, 4)
            compose.setFloatUniform("uPicture", if (backTex != 0) 1f else 0f)
            // The picture covers the frame; what sticks out is left off evenly.
            val fill = if (backdrop.kind != BackdropKind.PICTURE) floatArrayOf(1f, 1f) else if (backAspect > aspect) floatArrayOf(aspect / backAspect, 1f) else floatArrayOf(1f, backAspect / aspect)
            compose.setFloatsUniform("uFill", fill)
            val (inner, outer) = BackdropLight.of(backdrop)
            compose.setFloatsUniform("uInner", inner)
            compose.setFloatsUniform("uOuter", outer)
            compose.bindAttributesAndUniforms()
        }
    }

    private fun begin(part: PersonPart, s: Small) {
        cutter?.close()
        if (backTex != 0) GlUtil.deleteTexture(backTex)
        backTex = 0
        now = part
        val mask = PersonMask(s.w, s.h, part.still)
        cutter = Cutter(finder, mask, count)
        when (part.span.backdrop.kind) {
            BackdropKind.PICTURE -> {
                val b = picture(part.span.backdrop)?.let { BRollImages.decode(it, 1920) } ?: throw IllegalStateException("the background picture is gone")
                // Upright and without holes.
                val flat = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
                Canvas(flat).apply { drawColor(Color.WHITE); drawBitmap(b, 0f, 0f, null) }
                backAspect = flat.width.toFloat() / flat.height
                backTex = GlUtil.createTexture(flat)
                b.recycle()
                flat.recycle()
            }
            BackdropKind.BLUR -> backTex = Cutter.texture(mask.roomW, mask.roomH, GLES20.GL_RGBA, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE)
            else -> Unit
        }
    }

    override fun close() {
        compose.delete()
        small?.close()
        cutter?.close()
        if (backTex != 0) GlUtil.deleteTexture(backTex)
    }

    private companion object {
        const val COMPOSE = """
            uniform sampler2D uBack;
            uniform float uPicture;
            uniform vec2 uFill;
            uniform vec3 uInner;
            uniform vec3 uOuter;
            void main() {
              vec3 c = texture2D(uTex, vAt).rgb;
              vec2 at = vec2(vAt.x, 1.0 - vAt.y);
              float person = personAt(at);
              vec3 back;
              if (uPicture > 0.5) {
                back = texture2D(uBack, (at - 0.5) * uFill + 0.5).rgb;
              } else {
                float d = smoothstep(0.0, 0.75, length((at - vec2(0.5, 0.42)) * 0.9));
                back = mix(uInner, uOuter, d);
              }
              // A grain too fine to see keeps soft backgrounds from breaking up into steps.
              float grain = fract(sin(dot(gl_FragCoord.xy, vec2(12.9898, 78.233))) * 43758.5453) - 0.5;
              gl_FragColor = vec4(mix(back + grain / 128.0, ownColour(c, at, person), person), 1.0);
            }
        """
    }
}

private class CutoutShader(private val finder: PersonFinder, private val still: StillParts?, private val count: PersonCount, private val into: CutoutWriter) : PersonShader() {
    private val cut = shader(PERSON + CUT)
    private var small: Small? = null
    private var cutter: Cutter? = null
    private var tex = 0
    private var fbo = 0
    private var pixels = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder())

    init { into.begin() }

    override fun prepare(inputTexId: Int, timeUs: Long): (() -> Unit)? {
        val s = small ?: PersonMask.blocks(aspect).let { (w, h) -> Small(w, h) }.also { small = it }
        val c = cutter ?: Cutter(finder, PersonMask(s.w, s.h, still), count).also { cutter = it }
        if (tex == 0) {
            tex = GlUtil.createTexture(outW, outH, false)
            fbo = GlUtil.createFboForTexture(tex)
        }
        s.read(inputTexId)
        c.next(s.rgb)
        val b = c.mask.bounds()
        if (b == null) { into.add(timeUs, outW, outH, 0, 0, 0, 0, pixels); return null }
        // The smooth edge reaches a little further than the blocks.
        val l = ((b[0] - 2) * outW / s.w).coerceAtLeast(0)
        val t = ((b[1] - 2) * outH / s.h).coerceAtLeast(0)
        val w = ((b[2] + 2) * outW / s.w + 1).coerceAtMost(outW) - l
        val h = ((b[3] + 2) * outH / s.h + 1).coerceAtMost(outH) - t
        GlUtil.focusFramebufferUsingCurrentContext(fbo, outW, outH)
        cut.use()
        c.bind(cut, inputTexId)
        cut.bindAttributesAndUniforms()
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        if (pixels.capacity() < w * h * 4) pixels = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
        pixels.rewind()
        GLES20.glReadPixels(l, t, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels)
        GlUtil.checkGlError()
        pixels.rewind()
        into.add(timeUs, outW, outH, l, t, w, h, pixels)
        return null
    }

    override fun close() {
        cut.delete()
        small?.close()
        cutter?.close()
        if (fbo != 0) GlUtil.deleteFbo(fbo)
        if (tex != 0) GlUtil.deleteTexture(tex)
    }

    private companion object {
        /** The person alone, the first row on top as a picture has it, with how much of them there is as the opacity. */
        const val CUT = """
            void main() {
              vec3 c = texture2D(uTex, vec2(vAt.x, 1.0 - vAt.y)).rgb;
              float person = personAt(vAt);
              gl_FragColor = vec4(ownColour(c, vAt, person), person);
            }
        """
    }
}
