package com.reelcap.app.audio

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * What a voice still needs once the music is out of it: silence where nobody talks or sings (a faint beat is most
 * noticeable there), and the loudness of a finished reel. The music took up most of the old loudness, so the voice
 * by itself would sound like it was turned down.
 */
object VoiceLevel {
    /** Loudness of the parts with a voice in them, in dB below the loudest a file can hold. About what reels are mastered to. */
    const val TARGET_DB = -15f

    /** Never more than this much louder: with hardly any voice there, only noise would come up. */
    private const val MOST_GAIN_DB = 28f
    private const val CEILING = 0.89f // -1 dB: MP3 and AAC overshoot a little

    /** Quieter than the voice by this much and it isn't the voice; gone altogether [GATE_RANGE_DB] below that. */
    private const val GATE_DB = 26f
    private const val GATE_RANGE_DB = 9f

    /** Finishes [x] in place. */
    fun finish(x: FloatArray, rate: Int): FloatArray {
        val step = rate / 100
        val env = envelope(x, step)
        val voice = loudness(env)
        if (voice <= SILENT_DB) return x
        gate(x, step, env, voice)
        val gain = min(TARGET_DB - voice, MOST_GAIN_DB)
        val g = 10f.pow(gain / 20f)
        for (i in x.indices) x[i] *= g
        limit(x, rate)
        return x
    }

    /** Loudness of every 10 ms, in dB, heard over 50 ms. Rumble doesn't count: it is not what makes a voice loud. */
    internal fun envelope(x: FloatArray, step: Int): FloatArray {
        val n = (x.size + step - 1) / step
        val power = FloatArray(n)
        // A gentle low cut at about 90 Hz.
        val a = exp(-2.0 * Math.PI * 90.0 / (step * 100)).toFloat()
        var low = 0f
        for (f in 0 until n) {
            var sum = 0f
            val from = f * step
            val to = min(from + step, x.size)
            for (i in from until to) {
                low = low * a + x[i] * (1 - a)
                val v = x[i] - low
                sum += v * v
            }
            power[f] = sum / max(1, to - from)
        }
        return FloatArray(n) { f ->
            var s = 0f
            var c = 0
            for (k in max(0, f - 2)..min(n - 1, f + 2)) { s += power[k]; c++ }
            10f * log10(s / c + 1e-12f)
        }
    }

    /** Loudness of the parts where there is something to hear, the way broadcasters measure it: pauses don't count. */
    internal fun loudness(env: FloatArray): Float {
        fun mean(above: Float): Float {
            var sum = 0.0
            var n = 0
            for (e in env) if (e > above) { sum += 10.0.pow(e / 10.0); n++ }
            return if (n == 0) SILENT_DB else (10 * log10(sum / n)).toFloat()
        }
        val rough = mean(SILENT_DB)
        return if (rough <= SILENT_DB) rough else mean(rough - 12f)
    }

    /** Fades out what lies far below the [voice]. Opens a little ahead of each word and closes slowly after it. */
    private fun gate(x: FloatArray, step: Int, env: FloatArray, voice: Float) {
        val n = env.size
        val open = FloatArray(n) { f -> ((env[f] - (voice - GATE_DB - GATE_RANGE_DB)) / GATE_RANGE_DB).coerceIn(0f, 1f) }
        // Held open around everything that is heard, so soft starts and ends of words stay.
        val held = FloatArray(n)
        for (f in 0 until n) {
            var m = 0f
            for (k in max(0, f - HOLD_AFTER)..min(n - 1, f + HOLD_BEFORE)) if (open[k] > m) m = open[k]
            held[f] = m
        }
        var g = held.firstOrNull() ?: return
        var last = g
        for (f in 0 until n) {
            g += (held[f] - g) * if (held[f] > g) 0.5f else 0.12f
            val from = f * step
            val to = min(from + step, x.size)
            // Squared, so what is let halfway through is really faint.
            for (i in from until to) {
                val v = last + (g - last) * (i - from) / step
                x[i] *= v * v
            }
            last = g
        }
    }

    /** Rounds off the peaks that are left over the top, looking a few milliseconds ahead so nothing cracks. */
    internal fun limit(x: FloatArray, rate: Int) {
        val ahead = rate / 200 // 5 ms
        val release = 1f - exp(-1f / (rate * 0.08f))
        // The lowest gain that is needed in the next few milliseconds: a queue of candidates, each lower than the one before.
        val queue = IntArray(ahead + 2)
        var head = 0
        var size = 0
        fun need(i: Int): Float { val a = abs(x[i]); return if (a > CEILING) CEILING / a else 1f }
        val needs = FloatArray(ahead + 2)
        var next = 0
        var gain = 1f
        for (i in x.indices) {
            while (next < x.size && next <= i + ahead) {
                val v = need(next)
                while (size > 0 && needs[(head + size - 1) % queue.size] >= v) size--
                val at = (head + size) % queue.size
                queue[at] = next; needs[at] = v
                size++; next++
            }
            while (size > 0 && queue[head] < i) { head = (head + 1) % queue.size; size-- }
            val target = if (size > 0) needs[head] else 1f
            // Down in a straight enough line to be there when the peak is, up slowly.
            gain = if (target < gain) max(target, gain - (1f - target) / ahead) else gain + (target - gain) * release
            x[i] = (x[i] * gain).coerceIn(-CEILING, CEILING)
        }
    }

    /** Loudness of [x] from start to end, in dB. */
    fun rms(x: FloatArray): Float {
        var s = 0.0
        for (v in x) s += v * v
        return (20 * log10(sqrt(s / x.size.coerceAtLeast(1)) + 1e-9)).toFloat()
    }

    private const val SILENT_DB = -70f
    private const val HOLD_BEFORE = 6 // x 10 ms
    private const val HOLD_AFTER = 18
}
