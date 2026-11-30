// The window grid, the input level, the STFT/iSTFT around the mask and the crossfade follow Musicless
// extension/grid.js and dsp.js (https://github.com/ieasybooks/musicless, commit 957acc1, MIT licence,
// copyright (c) 2026 الكتب المُيسّرة); the streaming, the music gate and the Kotlin are Naqi's.
package com.haithamassoli.naqi.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sqrt

/**
 * The FAST music remover: Spleeter 2-stem (vocals / accompaniment) over fixed ~11.9 s windows, keeping
 * the vocals. Same driver shape as [DemucsSeparator] — feed interleaved f32 stereo 44.1 kHz in any
 * batches, [finish], and [emit] receives exactly [framesFed] frames, soft-clipped — so the pipeline
 * swaps one for the other.
 *
 * Spleeter has no "other" stem: it keeps voices only. Sound effects survive only where the gate passes
 * a window through untouched.
 *
 * **The gate** ([musicScore], null = separate every window) scores each window's mono fold. A window
 * is separated when it, or the window before it, scores [MusicGate.THRESHOLD] or more (the "before"
 * is Musicless' carry: music beds fade out across a seam), or when it scores at least
 * [DemucsSeparator.DILATE2_MIN_SCORE] and the next window has music (a fade-in the classifier is unsure
 * of). Otherwise its input passes through, crossfaded like any other window, so a skipped run
 * reconstructs the input exactly. The decision for window k needs window k+1's score, so input is held
 * one window ahead.
 *
 * Contract: SERIALIZED, like [DemucsSeparator]; [infer] and [emit] run inline on the caller.
 */
class SpleeterSeparator(
    /** The container's frame count: a progress denominator only, as in [DemucsSeparator]. */
    estimatedFrames: Long,
    /** |X| shaped (2, 1, [FRAMES], [BINS]) in, the vocal mask of the same shape written to `mask`. */
    private val infer: (magnitude: FloatArray, mask: FloatArray) -> Unit,
    private val onChunk: (done: Int, total: Int) -> Unit,
    private val musicScore: ((mono: FloatArray, frames: Int) -> Float)? = null,
    private val emit: (interleaved: FloatArray, frames: Int) -> Unit,
) {
    private val totalWindows = ((estimatedFrames + STRIDE - 1) / STRIDE).toInt().coerceAtLeast(1)

    // Input ring: window k and the lookahead window k+1, addressed by absolute frame.
    private val inL = FloatArray(CAP)
    private val inR = FloatArray(CAP)
    private var writePos = 0L
    private var endPos = Long.MAX_VALUE
    private var off = 0L // first frame of the next window

    private val winL = FloatArray(WINDOW)
    private val winR = FloatArray(WINDOW)
    private val tailL = FloatArray(OVERLAP)
    private val tailR = FloatArray(OVERLAP)
    private val emitBuf = FloatArray(2 * STRIDE)
    private val mono = FloatArray(GATE_SLICE)

    // Spectra of bins < BINS for FRAMES + 1 frames, the model input and its output.
    private val specLr = FloatArray((FRAMES + 1) * BINS)
    private val specLi = FloatArray((FRAMES + 1) * BINS)
    private val specRr = FloatArray((FRAMES + 1) * BINS)
    private val specRi = FloatArray((FRAMES + 1) * BINS)
    private val magnitude = FloatArray(2 * FRAMES * BINS)
    private val mask = FloatArray(2 * FRAMES * BINS)
    private val re = FloatArray(N_FFT)
    private val im = FloatArray(N_FFT)

    private var prevScore = 0f
    private var curScore = -1f // -1: not scored yet
    private var nextScore = -1f

    var windowsDone = 0
        private set
    var skippedWindows = 0
        private set
    var nonFinite = 0L
        private set
    var inferNs = 0L
        private set
    var dspNs = 0L
        private set
    var gateNs = 0L
        private set

    val framesFed: Long get() = writePos

    fun feed(interleaved: FloatArray, frames: Int) {
        var src = 0
        while (src < frames) {
            val n = min((frames - src).toLong(), off + STRIDE + WINDOW - writePos).toInt()
            for (i in 0 until n) {
                val cell = ((writePos + i) % CAP).toInt()
                inL[cell] = interleaved[2 * (src + i)]
                inR[cell] = interleaved[2 * (src + i) + 1]
            }
            writePos += n
            src += n
            if (writePos == off + STRIDE + WINDOW) processWindow()
        }
    }

    fun finish() {
        endPos = writePos
        while (off < endPos) processWindow()
    }

    private fun processWindow() {
        val k = windowsDone
        val real = min(WINDOW.toLong(), min(writePos, endPos) - off).toInt()
        for (i in 0 until WINDOW) {
            if (i < real) {
                val cell = ((off + i) % CAP).toInt()
                winL[i] = inL[cell]; winR[i] = inR[cell]
            } else { winL[i] = 0f; winR[i] = 0f }
        }
        if (separate()) separateWindow() else skippedWindows++ // a skipped window keeps its input as is

        for (i in 0 until OVERLAP) {
            val rise = FADE[i]
            if (k > 0) { winL[i] = winL[i] * rise + tailL[i]; winR[i] = winR[i] * rise + tailR[i] }
            tailL[i] = winL[STRIDE + i] * (1 - rise)
            tailR[i] = winR[STRIDE + i] * (1 - rise)
        }
        val count = min(STRIDE.toLong(), min(writePos, endPos) - off).toInt()
        for (i in 0 until count) {
            emitBuf[2 * i] = softclip(finite(winL[i]))
            emitBuf[2 * i + 1] = softclip(finite(winR[i]))
        }
        if (count > 0) emit(emitBuf, count)
        off += STRIDE
        windowsDone++
        onChunk(windowsDone, maxOf(totalWindows, windowsDone))
    }

    private fun separate(): Boolean {
        musicScore ?: return true
        val t0 = System.nanoTime()
        if (curScore < 0) curScore = score(off)
        nextScore = score(off + STRIDE)
        gateNs += System.nanoTime() - t0
        val t = MusicGate.THRESHOLD
        val music = curScore >= t || prevScore >= t ||
            (curScore >= DemucsSeparator.DILATE2_MIN_SCORE && nextScore >= t)
        prevScore = curScore
        curScore = nextScore
        return music
    }

    /** Max gate score over the real frames of the window starting at [from], in slices the gate accepts. */
    private fun score(from: Long): Float {
        val gate = musicScore!!
        val n = min(WINDOW.toLong(), min(writePos, endPos) - from).toInt()
        if (n <= 0) return 0f // past the end: nothing there
        var best = 0f
        var start = 0
        while (true) {
            val len = min(GATE_SLICE, n - start)
            var mid = 0.0
            var side = 0.0
            for (i in 0 until len) {
                val cell = ((from + start + i) % CAP).toInt()
                mono[i] = 0.5f * (inL[cell] + inR[cell])
                val s = 0.5f * (inL[cell] - inR[cell])
                mid += mono[i] * mono[i]
                side += s * s
            }
            // Out-of-phase channels cancel in the fold and would score as silence: hear one channel instead.
            if (side > mid) for (i in 0 until len) mono[i] = inL[((from + start + i) % CAP).toInt()]
            best = maxOf(best, gate(mono, len))
            if (best >= MusicGate.THRESHOLD || start + len >= n) return best
            start = maxOf(0, minOf(start + GATE_SLICE, n - GATE_SLICE)) // last slice flush with the end
        }
    }

    /** Replace [winL]/[winR] with the window's vocals. */
    private fun separateWindow() {
        val t0 = System.nanoTime()
        analyze()
        val t1 = System.nanoTime()
        infer(magnitude, mask)
        val t2 = System.nanoTime()
        synthesize()
        inferNs += t2 - t1
        dspNs += (t1 - t0) + (System.nanoTime() - t2)
    }

    private fun analyze() {
        var sum = 0.0
        for (i in 0 until WINDOW) sum += winL[i] * winL[i] + winR[i] * winR[i]
        val rms = sqrt(sum / (2 * WINDOW)) + 1e-9
        val gain = (INPUT_RMS / rms).coerceIn(1 / MAX_INPUT_GAIN, MAX_INPUT_GAIN).toFloat()
        for (f in 0..FRAMES) {
            val origin = f * HOP - HALF
            for (i in 0 until N_FFT) {
                val at = reflect(origin + i)
                re[i] = winL[at] * HANN[i]
                im[i] = winR[at] * HANN[i]
            }
            Fft.forward(re, im)
            // Two real channels packed into one complex FFT: split them by symmetry.
            for (b in 0 until BINS) {
                val m = (N_FFT - b) % N_FFT
                val lr = 0.5f * (re[b] + re[m])
                val li = 0.5f * (im[b] - im[m])
                val rr = 0.5f * (im[b] + im[m])
                val ri = -0.5f * (re[b] - re[m])
                val at = f * BINS + b
                specLr[at] = lr; specLi[at] = li; specRr[at] = rr; specRi[at] = ri
                if (f < FRAMES) {
                    magnitude[at] = sqrt(lr * lr + li * li) * gain
                    magnitude[FRAMES * BINS + at] = sqrt(rr * rr + ri * ri) * gain
                }
            }
        }
    }

    private fun synthesize() {
        winL.fill(0f)
        winR.fill(0f)
        for (f in 0..FRAMES) {
            re.fill(0f)
            im.fill(0f)
            val mf = min(f, FRAMES - 1) * BINS
            for (b in 0 until BINS) {
                val at = f * BINS + b
                val ml = mask[mf + b]
                val mr = mask[FRAMES * BINS + mf + b]
                val lr = specLr[at] * ml
                val li = specLi[at] * ml
                val rr = specRr[at] * mr
                val ri = specRi[at] * mr
                // W = L + iR; its mirror bin carries conj(L) + i conj(R).
                re[b] = lr - ri
                im[b] = li + rr
                if (b > 0) { re[N_FFT - b] = lr + ri; im[N_FFT - b] = rr - li }
            }
            Fft.inverse(re, im) // includes 1/N
            val origin = f * HOP - HALF
            for (i in 0 until N_FFT) {
                val at = origin + i
                if (at < 0 || at >= WINDOW) continue
                winL[at] += re[i] * HANN[i]
                winR[at] += im[i] * HANN[i]
            }
        }
        for (i in 0 until WINDOW) { winL[i] *= INV_WSUM[i]; winR[i] *= INV_WSUM[i] }
    }

    private fun finite(x: Float): Float = if (x.isFinite()) x else { nonFinite++; 0f }

    companion object {
        const val N_FFT = 4096
        const val HOP = 1024
        const val FRAMES = 512
        const val BINS = 1024 // the model sees 0 to ~11 kHz
        const val WINDOW = FRAMES * HOP // 524 288 frames, ~11.9 s
        const val OVERLAP = 2 * HOP // 46 ms linear crossfade
        const val STRIDE = WINDOW - OVERLAP
        private const val HALF = N_FFT / 2
        private const val CAP = STRIDE + WINDOW
        /** What one [MusicGate.score] call can take. */
        private const val GATE_SLICE = DemucsSeparator.SEG
        private val INPUT_RMS = Math.pow(10.0, -24.0 / 20)
        private val MAX_INPUT_GAIN = Math.pow(10.0, 30.0 / 20)

        private val HANN = FloatArray(N_FFT) { (0.5 - 0.5 * cos(2 * PI * it / N_FFT)).toFloat() }
        private val FADE = FloatArray(OVERLAP) { (it + 0.5f) / OVERLAP }

        /** 1 / Σ hann² over the frames covering each sample: the iSTFT's normalization, the same every window. */
        private val INV_WSUM = DoubleArray(WINDOW).also { w ->
            for (f in 0..FRAMES) for (i in 0 until N_FFT) {
                val at = f * HOP - HALF + i
                if (at in 0 until WINDOW) w[at] += HANN[i].toDouble() * HANN[i]
            }
        }.let { w -> FloatArray(WINDOW) { (if (w[it] > 1e-11) 1 / w[it] else 1.0).toFloat() } }

        private fun reflect(i: Int) = if (i < 0) -i else if (i >= WINDOW) 2 * (WINDOW - 1) - i else i
    }
}
