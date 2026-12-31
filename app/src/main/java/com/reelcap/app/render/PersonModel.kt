package com.reelcap.app.render

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import com.reelcap.app.data.SetupFile
import com.reelcap.app.data.UserFacingException
import com.reelcap.app.update.Live
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/** The file that finds the person in a picture: fetched once, the first time a background is changed, then kept on the phone. */
object PersonModel {
    /** PP-MattingV2 for people, by PaddleSeg (Apache 2.0). */
    private const val URL_BUILT_IN =
        "https://huggingface.co/t04glovern/ppmattingv2-human-onnx/resolve/4bf7a0e78b8bd81d1c3e6560a1471d91251374c1/model.onnx"
    private const val BYTES = 35_947_281L
    private const val SHA_256 = "dd92d01d9696352ad5036f7f9a4c8515cb7de552f2580e29b3556cf5b9f04cc5"

    fun file(context: Context) = File(context.filesDir, "models/person/matting.onnx")
    fun isReady(context: Context) = file(context).length() > 1_000_000

    suspend fun ensure(context: Context, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        if (isReady(context)) return@withContext
        val out = file(context)
        out.parentFile?.mkdirs()
        // The one it used before, which left holes in people.
        File(out.parentFile, "people.tflite").delete()
        if ((out.parentFile?.usableSpace ?: 0L) in 1 until 90L * 1024 * 1024) {
            throw UserFacingException("Your phone needs about 90 MB free to change the background. Free up some space and try again.")
        }
        val moved = Live.current.links.safePersonSetup
        SetupFile.fetch(moved ?: URL_BUILT_IN, out, BYTES, if (moved == null) SHA_256 else null, onProgress)
    }
}

/** Tells for each block of a small picture how much of it is a person. */
class PersonFinder(model: File) : AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val options = OrtSession.SessionOptions().apply {
        setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(1, 4))
        // Gives its memory back after each look instead of holding on to the most it ever needed.
        setCPUArenaAllocator(false)
        setMemoryPatternOptimization(false)
    }
    private val session = env.createSession(model.absolutePath, options)
    private val name = session.inputNames.first()
    private var input: FloatBuffer = FloatBuffer.allocate(0)
    private var closed = false

    /** [rgb] are [w] x [h] blocks with three numbers 0..1 each, row by row from the top; both sides in steps of 32. */
    @Synchronized
    fun look(rgb: FloatArray, w: Int, h: Int, out: FloatArray) {
        check(!closed) { "stopped" }
        val size = w * h
        if (input.capacity() != size * 3) input = ByteBuffer.allocateDirect(size * 3 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        for (c in 0..2) for (i in 0 until size) input.put(c * size + i, rgb[i * 3 + c] * 2f - 1f)
        input.rewind()
        OnnxTensor.createTensor(env, input, longArrayOf(1, 3, h.toLong(), w.toLong())).use { picture ->
            session.run(mapOf(name to picture)).use { (it[0] as OnnxTensor).floatBuffer.get(out, 0, size) }
        }
    }

    /** Waits for a look that is going on: the engine's memory goes with it. */
    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        session.close()
        options.close()
    }
}
