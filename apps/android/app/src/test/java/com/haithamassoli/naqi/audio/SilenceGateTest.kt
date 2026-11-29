package com.haithamassoli.naqi.audio

import org.junit.Assert.assertEquals
import org.junit.Test

class SilenceGateTest {

    /** [loud] frames of 0.5, then [quiet] frames of 0, then [loud] again; interleaved stereo. */
    private fun signal(loud: Int, quiet: Int) =
        FloatArray(2 * (2 * loud + quiet)) { i -> if (i / 2 < loud || i / 2 >= loud + quiet) 0.5f else 0f }

    @Test
    fun longSilenceShrinksToTheKeptPauseAndSpeechIsUntouched() {
        val gate = SilenceGate(threshold = 0.01f, keepFrames = 10)
        val buf = signal(loud = 5, quiet = 100)
        val kept = gate.apply(buf, buf.size / 2)
        assertEquals(5 + 10 + 5, kept)
        assertEquals(90L, gate.dropped)
        assertEquals(List(5) { 0.5f } + List(10) { 0f } + List(5) { 0.5f }, (0 until kept).map { buf[2 * it] })
    }

    @Test
    fun shortPausesAndRunsSplitAcrossBatchesAreHandledLikeOneStream() {
        val gate = SilenceGate(threshold = 0.01f, keepFrames = 10)
        // A pause shorter than the kept length is not touched.
        val short = signal(loud = 3, quiet = 8)
        assertEquals(14, gate.apply(short, short.size / 2))
        // A 30-frame silence delivered as three batches of 10: only the first 10 survive.
        val quiet = FloatArray(20)
        assertEquals(10, gate.apply(quiet.copyOf(), 10))
        assertEquals(0, gate.apply(quiet.copyOf(), 10))
        assertEquals(0, gate.apply(quiet.copyOf(), 10))
        // One channel above the threshold is sound, not silence.
        assertEquals(1, gate.apply(floatArrayOf(0f, 0.2f), 1))
    }
}
