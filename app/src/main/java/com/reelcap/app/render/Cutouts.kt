package com.reelcap.app.render

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import androidx.compose.runtime.mutableIntStateOf
import com.reelcap.app.caption.SceneRect
import com.reelcap.app.caption.SpeakerCut
import com.reelcap.app.data.Project
import com.reelcap.app.data.TimeMap
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * The names of the files with the speaker cut out for scenes they stand in front of. Each holds one stretch of the filmed
 * video, a little longer than what was needed, so a scene can be nudged without cutting them out again.
 */
object CutoutFiles {
    const val PREFIX = "cutout1_"

    fun name(videoBytes: Long, range: LongRange) = "$PREFIX${videoBytes.toString(36)}_${range.first}_${range.last}.bin"

    /** The stretch in the file called [name], if it was cut out of the video that is [videoBytes] long. */
    fun range(name: String, videoBytes: Long): LongRange? {
        val part = name.removePrefix(PREFIX).removeSuffix(".bin").split('_')
        if (!name.startsWith(PREFIX) || !name.endsWith(".bin") || part.size != 3 || part[0] != videoBytes.toString(36)) return null
        return (part[1].toLongOrNull() ?: return null)..(part[2].toLongOrNull() ?: return null)
    }

    /** What to cut out when [need] is needed: a bit more on both sides, on whole quarters of a second. */
    fun padded(need: LongRange, durationMs: Long): LongRange =
        ((need.first - 200) / 250 * 250).coerceAtLeast(0)..minOf((need.last + 200 + 249) / 250 * 250, maxOf(durationMs, need.last))
}

/** Writes the speaker, frame by frame. Used by the thread that draws. */
class CutoutWriter(private val file: File, private val fromMs: Long) {
    private var out: DataOutputStream? = null
    var frames = 0
        private set
    /** When the first and the last one are, in the filmed video. */
    var firstMs = 0L
        private set
    var lastMs = 0L
        private set
    private var bitmap: Bitmap? = null
    private var line = ByteArray(0)
    private var gone = ByteArray(0)
    private val jpeg = ByteArrayOutputStream(1 shl 17)
    private val deflater = Deflater(Deflater.BEST_SPEED)
    private var packed = ByteArray(1 shl 16)

    /** From the top, also when a video has to be opened another way after a first go. */
    fun begin() {
        out?.close()
        frames = 0
        out = DataOutputStream(file.outputStream().buffered(1 shl 16)).apply { writeInt(MAGIC) }
    }

    /**
     * One frame of [w] x [h]: [cw] x [ch] of it from ([l], [t]) on are in [rgba], the colours without the old room in them
     * and how much of the person there is. With nobody in it [cw] is 0.
     */
    fun add(timeUs: Long, w: Int, h: Int, l: Int, t: Int, cw: Int, ch: Int, rgba: ByteBuffer) {
        val o = out ?: return
        val at = fromMs + timeUs / 1000
        if (frames == 0) firstMs = at
        lastMs = at
        o.writeInt(at.toInt())
        for (v in intArrayOf(w, h, l, t, cw, ch)) o.writeShort(v)
        frames++
        if (cw <= 0 || ch <= 0) { o.writeInt(0); o.writeInt(0); return }
        val size = cw * ch
        if (line.size < size * 4) { line = ByteArray(size * 4); gone = ByteArray(size) }
        rgba.get(line, 0, size * 4)
        // How much is NOT the person: see the reader.
        for (i in 0 until size) { gone[i] = (255 - (line[i * 4 + 3].toInt() and 255)).toByte(); line[i * 4 + 3] = -1 }
        val b = bitmap?.takeIf { it.width == cw && it.height == ch } ?: Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888).also { bitmap?.recycle(); it.setHasAlpha(false); bitmap = it }
        b.copyPixelsFromBuffer(ByteBuffer.wrap(line, 0, size * 4))
        jpeg.reset()
        b.compress(Bitmap.CompressFormat.JPEG, 90, jpeg)
        deflater.reset()
        deflater.setInput(gone, 0, size)
        deflater.finish()
        var n = 0
        while (!deflater.finished()) {
            if (n == packed.size) packed = packed.copyOf(n * 2)
            n += deflater.deflate(packed, n, packed.size - n)
        }
        o.writeInt(jpeg.size())
        o.writeInt(n)
        jpeg.writeTo(o)
        o.write(packed, 0, n)
    }

    /** Closes the file. Throws when nothing was written. */
    fun finish() {
        release()
        if (frames == 0) throw IOException("no frames were cut out")
    }

    fun release() {
        out?.close()
        out = null
        deflater.end()
        bitmap?.recycle()
        bitmap = null
    }

    internal companion object { const val MAGIC = 0x4544_4331 }
}

/** Reads what [CutoutWriter] wrote. Only its frames' times and places are kept in memory. Used by one thread at a time. */
class CutoutReader(file: File) : AutoCloseable {
    private class Frame(val ms: Int, val l: Int, val t: Int, val w: Int, val h: Int, val at: Long, val jpeg: Int, val gone: Int)

    private val data = RandomAccessFile(file, "r")
    private val frames = ArrayList<Frame>()
    private var width = 1
    private var height = 1
    private val inflater = Inflater()
    private var bytes = ByteArray(1 shl 17)
    private var gone = ByteArray(0)
    private var mask: Bitmap? = null
    /**
     * Takes away what the mask covers. The other way round (keeping what it covers, DST_IN) does nothing: Android paints a
     * picture of opacities only where it covers, and leaves everything else as it is.
     */
    private val erase = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }

    /** The shape of the filmed picture, and what the speaker takes up in all of it. */
    val aspect: Float
    val body: SceneRect

    init {
        try {
            val head = ByteArray(24)
            val b = ByteBuffer.wrap(head)
            if (data.readInt() != CutoutWriter.MAGIC) throw IOException("not a cut-out")
            var at = 4L
            val end = data.length()
            while (at + head.size <= end) {
                data.seek(at)
                data.readFully(head)
                b.rewind()
                val ms = b.int
                width = b.short.toInt(); height = b.short.toInt()
                val f = Frame(ms, b.short.toInt(), b.short.toInt(), b.short.toInt(), b.short.toInt(), at + head.size, b.int, b.int)
                at = f.at + f.jpeg + f.gone
                if (at > end) break
                frames += f
            }
            if (frames.isEmpty()) throw IOException("an empty cut-out")
        } catch (e: Exception) {
            data.close()
            throw e
        }
        aspect = width.toFloat() / height.coerceAtLeast(1)
        val some = frames.filter { it.w > 0 }
        fun most(v: List<Int>, share: Float) = v.sorted().let { it[((it.size - 1) * share).toInt()] }
        // Where the head usually is at its highest, not the one time a hand went up.
        body = if (some.isEmpty()) SceneRect(0.2f, 0.2f, 0.8f, 1f) else SceneRect(
            most(some.map { it.l }, 0.1f).toFloat() / width, most(some.map { it.t }, 0.1f).toFloat() / height,
            most(some.map { it.l + it.w }, 0.9f).toFloat() / width, most(some.map { it.t + it.h }, 0.9f).toFloat() / height,
        )
    }

    val size: Int get() = frames.size

    fun timeOf(i: Int): Int = frames[i].ms

    /** The number of the frame on at [ms] in the filmed video. */
    fun indexAt(ms: Long): Int {
        var lo = 0
        var hi = frames.lastIndex
        while (lo < hi) { val mid = (lo + hi + 1) / 2; if (frames[mid].ms <= ms + 2) lo = mid else hi = mid - 1 }
        return lo
    }

    fun box(i: Int): SceneRect = frames[i].let { SceneRect(it.l.toFloat() / width, it.t.toFloat() / height, (it.l + it.w).toFloat() / width, (it.t + it.h).toFloat() / height) }

    /** Frame [i] of the speaker, in [reuse] if it is big enough. Null when nobody is in it. */
    fun read(i: Int, reuse: Bitmap?): Bitmap? {
        val f = frames[i]
        if (f.w <= 0) return null
        val all = f.jpeg + f.gone
        if (bytes.size < all) bytes = ByteArray(all + all / 4)
        data.seek(f.at)
        data.readFully(bytes, 0, all)
        val out = decode(f, reuse) ?: return null
        val size = f.w * f.h
        val m = mask?.takeIf { it.allocationByteCount >= size }?.also { it.reconfigure(f.w, f.h, Bitmap.Config.ALPHA_8) }
            ?: Bitmap.createBitmap(f.w, f.h, Bitmap.Config.ALPHA_8).also { mask?.recycle(); mask = it }
        if (gone.size < size) gone = ByteArray(size)
        inflater.reset()
        inflater.setInput(bytes, f.jpeg, f.gone)
        var n = 0
        while (n < size) { val r = inflater.inflate(gone, n, size - n); if (r <= 0) break; n += r }
        m.copyPixelsFromBuffer(ByteBuffer.wrap(gone, 0, size))
        out.setHasAlpha(true)
        Canvas(out).drawBitmap(m, 0f, 0f, erase)
        return out
    }

    private fun decode(f: Frame, reuse: Bitmap?): Bitmap? {
        val options = BitmapFactory.Options().apply {
            inMutable = true
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inBitmap = reuse?.takeIf { !it.isRecycled && it.allocationByteCount >= f.w * f.h * 4 }
        }
        return try {
            BitmapFactory.decodeByteArray(bytes, 0, f.jpeg, options)
        } catch (_: IllegalArgumentException) {
            options.inBitmap = null
            BitmapFactory.decodeByteArray(bytes, 0, f.jpeg, options)
        }
    }

    override fun close() {
        data.close()
        inflater.end()
        mask?.recycle()
        mask = null
    }
}

/** The speaker for the export and for saved pictures: every frame is waited for. Used by one thread. */
class CutoutFrames(private val p: Project, private val map: TimeMap, files: List<Pair<LongRange, File>>) : AutoCloseable {
    private val open = files.map { (range, file) -> range to CutoutReader(file) }
    private val filter: ColorFilter? = gradeFilter(p)
    private var last: Pair<CutoutReader, Int>? = null
    private var shown: Bitmap? = null
    private var spare: Bitmap? = null

    fun at(editedMs: Long): SpeakerCut? {
        val ms = map.toSource(editedMs)
        val r = (open.firstOrNull { ms in it.first } ?: return null).second
        val i = r.indexAt(ms)
        if (last != r to i) {
            spare = shown ?: spare
            shown = r.read(i, spare)
            last = r to i
        }
        return shown?.let { SpeakerCut(it, r.box(i), r.body, r.aspect, p.lookAt(ms)?.flip == true, filter) }
    }

    override fun close() {
        open.forEach { it.second.close() }
        shown?.recycle()
        spare?.recycle()
        shown = null
        spare = null
    }

    companion object {
        fun gradeFilter(p: Project): ColorFilter? =
            if (p.grade.isIdentity) null else android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix(ColorMath.forAndroid(ColorMath.matrix(p.grade))))
    }
}

/**
 * The speaker for the preview. Frames are read ahead in the background, and the screen shows the newest one that is
 * there: it never waits. [ticks] goes up when a frame arrives that was asked for. Call it on the main thread.
 */
class CutoutPreview {
    class Shown(val bitmap: Bitmap, val box: SceneRect, val body: SceneRect, val aspect: Float)
    private class Ready(val shown: Shown?, val bitmap: Bitmap?) {
        /** The screen's frame this was last drawn in. */
        var seen = NEVER
    }

    val ticks = mutableIntStateOf(0)

    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "cutouts").apply { priority = Thread.NORM_PRIORITY - 1 } }
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val lock = Any()
    private var files: List<Pair<LongRange, File>> = emptyList()
    /** By file, then frame. */
    private val ready = LinkedHashMap<Pair<File, Int>, Ready>()
    /** No longer needed, oldest first. Their memory is used again once the screen is done with them. */
    private val spare = ArrayDeque<Ready>()
    private var frame = 0L
    private var frameAt = -1L
    /** When each frame of a file is on. */
    private val times = HashMap<File, IntArray>()
    private var want: Pair<File, Long>? = null
    private var running = false
    private var closed = false
    private var last: Pair<File, Ready>? = null
    private val broken = HashSet<File>()

    fun use(list: List<Pair<LongRange, File>>) {
        if (list == files) return
        files = list
        synchronized(lock) { broken.clear(); last = null }
        ticks.intValue++
    }

    /** The speaker at [sourceMs] of the filmed video, or the frame before while that one is being read. */
    fun at(sourceMs: Long): Shown? {
        val file = files.firstOrNull { sourceMs in it.first }?.second
        synchronized(lock) {
            // The same for everything drawn in one frame.
            val now = android.view.animation.AnimationUtils.currentAnimationTimeMillis()
            if (now != frameAt) { frameAt = now; frame++ }
            if (file == null || closed || file in broken) return null
            want = file to sourceMs
            if (!running) { running = true; worker.execute(::read) }
            val of = times[file]
            if (of != null) {
                val i = indexAt(of, sourceMs)
                (i downTo maxOf(0, i - 3)).firstNotNullOfOrNull { ready[file to it] }?.let { last = file to it }
            }
            return last?.takeIf { it.first == file }?.second?.also { it.seen = frame }?.shown
        }
    }

    /**
     * Memory to read the next one into. The screen draws from a picture's memory a little after it was handed one, so a
     * picture is only written over when later frames have gone out without it; or it shows torn.
     */
    private fun free(): Bitmap? {
        val i = spare.indexOfFirst { it !== last?.second && it.seen < frame - 2 }
        val b = if (i >= 0) spare.removeAt(i).bitmap else null
        while (spare.size > 6) spare.removeFirst()
        return b
    }

    private fun indexAt(of: IntArray, ms: Long): Int {
        var lo = 0
        var hi = of.lastIndex
        while (lo < hi) { val mid = (lo + hi + 1) / 2; if (of[mid] <= ms + 2) lo = mid else hi = mid - 1 }
        return lo
    }

    private var reader: Pair<File, CutoutReader>? = null

    private fun read() {
        try {
            while (true) {
                val (file, ms) = synchronized(lock) { want.takeIf { !closed } } ?: break
                val r = reader?.takeIf { it.first == file }?.second ?: run {
                    reader?.second?.close()
                    reader = null
                    CutoutReader(file).also { reader = file to it }
                }
                var missing = -1
                var use: Bitmap? = null
                var now = 0
                synchronized(lock) {
                    if (file !in times) times[file] = IntArray(r.size) { r.timeOf(it) }
                    now = r.indexAt(ms)
                    missing = (now..minOf(now + AHEAD, r.size - 1)).firstOrNull { (file to it) !in ready } ?: -1
                    if (missing >= 0) {
                        // Out goes what is furthest from being shown; its memory is used for the new one.
                        while (ready.size >= ROOM) {
                            val old = ready.keys.firstOrNull { it.first != file || it.second < now - 2 || it.second > now + AHEAD } ?: ready.keys.first()
                            ready.remove(old)?.let { if (it.bitmap != null) spare += it }
                        }
                        use = free()
                    }
                }
                if (missing < 0) {
                    synchronized(lock) { if (want == file to ms || closed) { running = false; return } }
                    continue
                }
                val b = r.read(missing, use)
                synchronized(lock) { ready[file to missing] = Ready(b?.let { Shown(it, r.box(missing), r.body, r.aspect) }, b) }
                if (missing == now) main.post { ticks.intValue++ }
            }
        } catch (e: Exception) {
            // The file is gone or broken: it is made again when the video is looked at the next time.
            android.util.Log.w("EdioBackdrop", "Can't read the cut-out", e)
            synchronized(lock) { want?.first?.let { broken += it } }
        }
        synchronized(lock) { running = false }
    }

    fun close() {
        synchronized(lock) { closed = true }
        worker.execute {
            reader?.second?.close()
            reader = null
        }
        worker.shutdown()
    }

    private companion object {
        const val NEVER = -10L
        const val AHEAD = 4
        const val ROOM = 9
    }
}
