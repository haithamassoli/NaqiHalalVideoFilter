package com.haithamassoli.naqi.audio

import kotlin.math.abs

/**
 * Skip silence: shortens every quiet stretch to at most [keepFrames], in place, on the interleaved f32
 * stereo stream [AudioDecoder] produces and [AacWriter] eats. [AacWriter] stamps PTS from the frames it
 * is given, so dropping frames here is the whole edit — no timestamps to rewrite.
 *
 * A frame is quiet when both channels sit under [threshold]; the per-sample peak test ExoPlayer's
 * SilenceSkippingAudioProcessor uses for the same feature. The first [keepFrames] of each quiet run stay,
 * so a sentence keeps a natural pause and the cut always lands inside near-silence (no audible click).
 *
 * Every quiet run keeps its head, so the output is never empty while the input is not (an all-silent
 * file still encodes to a playable 0.5 s).
 *
 * ponytail: peak gate, fixed numbers. A recording whose room tone peaks above -45 dBFS is never cut;
 * raise [threshold] or move to a windowed RMS if real downloads show that.
 */
class SilenceGate(
    private val threshold: Float = 0.0056f, // -45 dBFS
    private val keepFrames: Int = 22_050,   // 0.5 s at 44.1 kHz
) {
    private var quietRun = 0L

    /** Stereo frames dropped so far. */
    var dropped = 0L
        private set

    /** Compacts the first [frames] stereo frames of [buf] in place; returns how many were kept. */
    fun apply(buf: FloatArray, frames: Int): Int {
        var out = 0
        for (i in 0 until frames) {
            val l = buf[2 * i]
            val r = buf[2 * i + 1]
            quietRun = if (abs(l) < threshold && abs(r) < threshold) quietRun + 1 else 0
            if (quietRun <= keepFrames) {
                buf[2 * out] = l
                buf[2 * out + 1] = r
                out++
            }
        }
        dropped += frames - out
        return out
    }
}
