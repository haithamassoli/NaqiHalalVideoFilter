package com.haithamassoli.naqi.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.sin

/** Pure-JVM tests of the Spleeter driver with fake masks (never ORT). */
class SpleeterSeparatorTest {

    private val S = SpleeterSeparator.STRIDE

    /** Stereo sines below the model's 11 kHz band, so a mask of 1 must give the input back. */
    private fun tone(frames: Int) = FloatArray(2 * frames) { i ->
        val t = (i / 2).toDouble() / 44_100
        (if (i % 2 == 0) 0.3 * sin(2 * PI * 440 * t) else 0.2 * sin(2 * PI * 1_250 * t + 1)).toFloat()
    }

    private class Run(val out: FloatArray, val sep: SpleeterSeparator, val inferred: Int)

    private fun run(
        input: FloatArray,
        batch: Int = 4_410,
        maskValue: Float = 1f,
        score: ((FloatArray, Int) -> Float)? = null,
    ): Run {
        val frames = input.size / 2
        val out = ArrayList<Float>(input.size)
        var inferred = 0
        val sep = SpleeterSeparator(
            estimatedFrames = frames.toLong(),
            infer = { _, mask -> inferred++; mask.fill(maskValue) },
            onChunk = { _, _ -> },
            musicScore = score,
            emit = { buf, n -> for (i in 0 until 2 * n) out += buf[i] },
        )
        var at = 0
        while (at < frames) {
            val n = minOf(batch, frames - at)
            sep.feed(input.copyOfRange(2 * at, 2 * (at + n)), n)
            at += n
        }
        sep.finish()
        return Run(out.toFloatArray(), sep, inferred)
    }

    private fun snrDb(ref: FloatArray, got: FloatArray): Double {
        var s = 0.0; var e = 0.0
        for (i in ref.indices) { s += ref[i] * ref[i]; val d = ref[i] - got[i]; e += d * d }
        return 10 * log10(s / e.coerceAtLeast(1e-30))
    }

    @Test
    fun unitMaskReconstructsInBandInput() {
        val x = tone(3 * S + 12_345) // four windows, a short last one
        val r = run(x)
        assertEquals(x.size, r.out.size)
        assertEquals(4, r.inferred)
        assertTrue("SNR ${snrDb(x, r.out)}", snrDb(x, r.out) > 60)
    }

    @Test
    fun zeroMaskSilences() {
        val r = run(tone(S + 100), maskValue = 0f)
        assertTrue(r.out.all { it == 0f })
    }

    @Test
    fun batchSizeDoesNotChangeOutput() {
        val x = tone(2 * S + 777)
        assertTrue(run(x, batch = 1_024).out.contentEquals(run(x, batch = 100_003).out))
    }

    @Test
    fun musicFreeWindowsPassThroughExactly() {
        val x = tone(3 * S + 5)
        val r = run(x, maskValue = 0f, score = { _, _ -> 0f })
        assertEquals(0, r.inferred)
        assertEquals(4, r.sep.skippedWindows)
        // Exact but for float rounding in the crossfade (x·rise + x·(1 − rise)).
        assertEquals(x.size, r.out.size)
        assertTrue(x.indices.all { kotlin.math.abs(x[it] - r.out[it]) < 1e-6f })
    }

    @Test
    fun musicWindowIsSeparatedWithCarryAndQuietLeadIn() {
        // Six windows. The level marks what the fake gate reports: loud in window 3 (music), a
        // little louder in a stretch of window 2 (unsure lead-in), quiet elsewhere (no music).
        val frames = 5 * S + 10_000
        val x = FloatArray(2 * frames) { i ->
            val f = i / 2
            val level = when (f) {
                in 3 * S + 10_000 until 3 * S + 200_000 -> 0.6f
                in 2 * S + 100_000 until 2 * S + 110_000 -> 0.2f
                else -> 0.1f
            }
            level * sin(2 * PI * 440 * f / 44_100).toFloat()
        }
        val r = run(x, maskValue = 0f, score = { mono, n ->
            val peak = (0 until n).maxOf { kotlin.math.abs(mono[it]) }
            if (peak > 0.5f) 0.9f else if (peak > 0.15f) 0.05f else 0f
        })
        // 2 (lead-in before music), 3 (music) and 4 (carry) are separated; 0, 1 and 5 pass through.
        assertEquals(3, r.inferred)
        assertEquals(3, r.sep.skippedWindows)
        val inside = 2 * (3 * S + 1_000)
        assertEquals(0f, r.out[inside], 0f)
        val passed = 2 * (S / 2)
        assertEquals(x[passed], r.out[passed], 0f)
        val passed5 = 2 * (5 * S + 5_000)
        assertEquals(x[passed5], r.out[passed5], 0f)
    }
}
