package com.haithamassoli.naqi.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-JVM tests of the chunked overlap-add driver with fake inference lambdas (never ORT).
 * An "identity" model — masked spec of the vocals stem = the input spec, zero time branch — must
 * reproduce the input through normalize → STFT → sum → iSTFT → weighted OLA → denormalize, which
 * exercises every seam of the driver except the real model.
 */
class DemucsSeparatorTest {

    private val SEG = DemucsSeparator.SEG
    private val STRIDE = DemucsSeparator.STRIDE
    private val MAX_SHIFT = DemucsSeparator.MAX_SHIFT
    private val STEM_SPEC = DemucsSeparator.STEM_SPEC

    /**
     * Fake infer that copies the input spec into [stemWeights] fractions of each stem's block.
     *
     * [stemWeights] is keyed by ABSOLUTE stem id (drums=0, bass=1, other=2, vocals=3), because that is
     * how the model is described everywhere — but A4 means the driver now receives only the kept stems,
     * compacted into `keptStems(keepOther)` order, so this writes at the compacted index and silently
     * drops a weight for a stem that is not kept. That drop is not a shortcut: it is exactly what the
     * real [HtdemucsSession] does, which never copies an unkept stem out of ORT at all. One fake per
     * [keepOther] value, since the array sizes differ.
     */
    private class SpecFake(stemWeights: Map<Int, Float>, keepOther: Boolean = false) {
        private val keep = DemucsSeparator.keptStems(keepOther)
        private val weights = stemWeights.mapNotNull { (stem, w) ->
            keep.indexOf(stem).takeIf { it >= 0 }?.let { it to w }
        }
        val specOut = FloatArray(keep.size * DemucsSeparator.STEM_SPEC)
        val timeOut = FloatArray(keep.size * 2 * DemucsSeparator.SEG)
        fun infer(wav: FloatArray, spec: FloatArray): Pair<FloatArray, FloatArray> {
            for ((k, w) in weights) {
                val base = k * spec.size
                for (i in spec.indices) specOut[base + i] = w * spec[i]
            }
            return specOut to timeOut
        }
    }

    private fun stats(x: FloatArray, frames: Int): Pair<Float, Float> {
        var m = 0.0
        for (i in 0 until frames) m += 0.5 * (x[2 * i] + x[2 * i + 1])
        val mean = m / frames
        var v = 0.0
        for (i in 0 until frames) {
            val d = 0.5 * (x[2 * i] + x[2 * i + 1]) - mean
            v += d * d
        }
        return mean.toFloat() to sqrt(v / (frames - 1)).toFloat()
    }

    private fun snrDb(ref: FloatArray, got: FloatArray, n: Int, refScale: Float = 1f): Double {
        var se = 0.0
        var s = 0.0
        for (i in 0 until n) {
            val r = ref[i] * refScale
            val d = r - got[i]
            s += r * r
            se += d * d
        }
        return 10.0 * log10(s / (se + 1e-30))
    }

    /**
     * Drive a separator over [input] ([frames] interleaved stereo) in ragged batches; returns output.
     *
     * [estimatedFrames] is what the CONTAINER would have claimed and defaults to the truth. Since A3 it
     * only drives the progress denominator, and [feedFrames] (default: all of them) is what actually
     * decides the output length — the two are separate parameters here precisely so a test can disagree
     * with the container and check which one wins.
     */
    private fun run(
        input: FloatArray,
        frames: Int,
        keepOther: Boolean,
        infer: (FloatArray, FloatArray) -> Pair<FloatArray, FloatArray>,
        batch: Int = 3333,
        onChunk: (Int, Int) -> Unit = { _, _ -> },
        estimatedFrames: Int = frames,
        feedFrames: Int = frames,
        musicScore: ((FloatArray, Int) -> Float)? = null,
    ): FloatArray {
        val (mean, std) = stats(input, frames)
        val out = FloatArray(2 * frames)
        var cursor = 0
        val sep = DemucsSeparator(
            keepOther, mean, std, estimatedFrames.toLong(), infer, onChunk, musicScore = musicScore,
        ) { buf, n ->
            System.arraycopy(buf, 0, out, cursor, 2 * n)
            cursor += 2 * n
        }
        var fed = 0
        val slice = FloatArray(2 * batch)
        while (fed < feedFrames) {
            val n = minOf(batch, feedFrames - fed)
            System.arraycopy(input, 2 * fed, slice, 0, 2 * n)
            sep.feed(slice, n)
            fed += n
        }
        sep.finish()
        assertEquals("emits exactly what it was fed", 2 * feedFrames, cursor)
        assertEquals(feedFrames.toLong(), sep.framesFed)
        return out
    }

    /**
     * Band-limited noise: MA(2)-filtered per channel, which has an exact spectral null at Nyquist.
     * The model contract drops the Nyquist bin (dsp-spec §1c) — the reference loses it too — so an
     * identity round-trip of full-band white noise is capped near 10·log10(nfft) ≈ 36 dB by design;
     * band-limited input keeps the identity test sensitive to real driver bugs instead.
     */
    private fun noise(frames: Int, seed: Long = 7): FloatArray {
        val rnd = Random(seed)
        val out = FloatArray(2 * frames)
        var prevL = 0f
        var prevR = 0f
        for (i in 0 until frames) {
            val l = rnd.nextFloat() - 0.5f
            val r = rnd.nextFloat() - 0.5f
            out[2 * i] = 0.5f * (l + prevL)
            out[2 * i + 1] = 0.5f * (r + prevR)
            prevL = l
            prevR = r
        }
        return out
    }

    @Test
    fun identityModelRoundTrips() {
        val n = 700_000 // several full chunks plus a short tail
        val input = noise(n)
        val out = run(input, n, keepOther = false, infer = SpecFake(mapOf(3 to 1f))::infer)
        val snr = snrDb(input, out, 2 * n)
        assertTrue("identity SNR $snr dB", snr > 60.0)
    }

    @Test
    fun normalizationRoundTrips() {
        val n = 400_000
        val input = FloatArray(2 * n)
        for (i in 0 until n) {
            val v = 0.25f + 0.3f * sin(2.0 * Math.PI * 440.0 * i / 44100.0).toFloat()
            input[2 * i] = v
            input[2 * i + 1] = 0.8f * v + 0.05f
        }
        val out = run(input, n, keepOther = false, infer = SpecFake(mapOf(3 to 1f))::infer)
        val snr = snrDb(input, out, 2 * n)
        assertTrue("norm SNR $snr dB", snr > 60.0)
    }

    @Test
    fun keepOtherSumsBothStems() {
        val n = 400_000
        val input = noise(n, seed = 11)
        val weights = mapOf(2 to 0.25f, 3 to 0.75f)
        val both = run(input, n, keepOther = true, infer = SpecFake(weights, keepOther = true)::infer)
        assertTrue("vocals+other SNR", snrDb(input, both, 2 * n) > 60.0)

        // Same weights, vocals-only: `other`'s 0.25 is never read back out of the session (A4), so the
        // driver must reconstruct exactly 0.75x the input.
        val vocalsOnly = run(input, n, keepOther = false, infer = SpecFake(weights, keepOther = false)::infer)
        assertTrue("vocals-only 0.75x SNR", snrDb(input, vocalsOnly, 2 * n, refScale = 0.75f) > 60.0)
    }

    @Test
    fun shortInputSingleChunk() {
        val n = 30_000 // < one segment even with the shift pre-pad
        val input = noise(n, seed = 3)
        var total = 0
        val out = run(input, n, keepOther = false, infer = SpecFake(mapOf(3 to 1f))::infer,
            onChunk = { _, t -> total = t })
        assertEquals(1, total)
        for (v in out) assertTrue("finite", v.isFinite())
        assertTrue("short SNR", snrDb(input, out, 2 * n) > 60.0)
    }

    @Test
    fun timeBranchPassesThrough() {
        val n = 500_000
        val input = noise(n, seed = 5)
        // One kept stem (vocals), so A4's compaction puts it at block 0 — not at the graph's stem 3.
        val specOut = FloatArray(STEM_SPEC) // stays zero
        val timeOut = FloatArray(2 * SEG)
        val infer = { wav: FloatArray, _: FloatArray ->
            System.arraycopy(wav, 0, timeOut, 0, SEG)     // vocals ch0
            System.arraycopy(wav, SEG, timeOut, SEG, SEG) // vocals ch1
            specOut to timeOut
        }
        val out = run(input, n, keepOther = false, infer = infer)
        assertTrue("time-branch SNR", snrDb(input, out, 2 * n) > 60.0)
    }

    // ---- A3 / correctness item 7.5: the length comes from the stream, not from the container ----

    /**
     * The bug 7.5 names: a stream that stops early used to be zero-padded up to the DECLARED total, so a
     * truncated decode produced a full-length file with silence on the end and nothing said so. The
     * output must now be exactly as long as what arrived, and the frames it does contain must be the same
     * ones an honest run would have produced.
     */
    @Test
    fun shortStreamIsNotZeroPadded() {
        val n = 700_000
        val fed = 500_000
        val input = noise(n, seed = 31)
        val out = run(input, n, keepOther = false, infer = SpecFake(mapOf(3 to 1f))::infer,
            estimatedFrames = n, feedFrames = fed)
        // run() already asserted the emitted count; this asserts the content is real audio and not the
        // padding it used to be — the tail is the loudest place a silence pad would show up.
        assertTrue("short-stream SNR", snrDb(input, out, 2 * fed) > 60.0)
    }

    /** The opposite direction: a container that under-reports must not truncate the real stream. */
    @Test
    fun longStreamIsNotTruncated() {
        val n = 500_000
        val input = noise(n, seed = 32)
        val out = run(input, n, keepOther = false, infer = SpecFake(mapOf(3 to 1f))::infer,
            estimatedFrames = n / 2)
        assertTrue("under-reported SNR", snrDb(input, out, 2 * n) > 60.0)
    }

    // ---- A1: the music gate's passthrough (`plan-v2` §5.5) ----

    /**
     * The load-bearing claim of the passthrough: it writes into the SAME overlap-add accumulator under
     * the SAME triangular weights, so `Σ g·x / Σ g` returns the input. If the wsum bookkeeping differed
     * from [DemucsSeparator.inferChunk]'s by so much as one cell, flush would divide by the wrong weight
     * and this would show up as a seam every STRIDE samples.
     *
     * The infer lambda is booby-trapped: with no music anywhere the model must never be called at all.
     */
    @Test
    fun fullySkippedRunReturnsTheInput() {
        val n = 700_000
        val input = noise(n, seed = 33)
        val out = run(
            input, n, keepOther = false,
            infer = { _, _ -> throw AssertionError("inference ran on a music-free chunk") },
            musicScore = { _, _ -> 0f },
        )
        assertTrue("passthrough SNR", snrDb(input, out, 2 * n) > 60.0)
    }

    @Test
    fun absentGateSeparatesEveryChunk() {
        val n = 300_000
        val input = noise(n)
        val fake = SpecFake(mapOf(3 to 1f))
        var calls = 0
        run(input, n, keepOther = false, infer = { w, s -> calls++; fake.infer(w, s) })
        assertEquals(((n + MAX_SHIFT + STRIDE - 1L) / STRIDE).toInt(), calls)
    }

    /**
     * Dilation, both directions. One music-positive chunk must force the model over ITSELF and over the
     * two chunks on each side, and over nothing else.
     *
     * The gate is asked about chunks strictly in ascending order, one new one per processed chunk, so a
     * counter recovers which chunk each question is about without reaching into the separator. The
     * BACKWARD half is the interesting one: the separator cannot re-read the input ring that far back, so
     * it has to be answering from remembered decisions — if it were rescoring, chunk 3 could not know
     * that chunk 5 is music at the moment it decides.
     */
    @Test
    fun dilationForcesTheNeighboursOfAMusicChunk() {
        val n = 700_000
        val input = noise(n, seed = 34)
        val fake = SpecFake(mapOf(3 to 1f))
        var inferred = 0
        var asked = 0
        val musicChunk = 5
        run(
            input, n, keepOther = false,
            infer = { w, s -> inferred++; fake.infer(w, s) },
            musicScore = { _, len ->
                assertTrue("scored window is real audio", len > 0)
                // Every non-music chunk scores above C1's DILATE2_MIN_SCORE, so the far tier stays armed
                // and this test still measures the dilation WIDTH and nothing else. The two-tier split
                // has its own test below.
                if (asked++ == musicChunk) 0.9f else 0.05f
            },
        )
        val total = ((n + MAX_SHIFT + STRIDE - 1L) / STRIDE).toInt()
        val expected = (0 until total).count { c -> musicChunk in (c - 2)..(c + 2) }
        assertEquals("only the dilated window is separated", expected, inferred)
        // Chunks past the end of the stream are never handed to the model: they hold no audio to score.
        assertEquals("scored every chunk that has input, and no others", total, asked)
    }

    // ---- C1: the two-tier dilation (`perf-plan-v4` §5) ----

    /**
     * Which chunks went to the model, given one gate score per chunk in ask order.
     *
     * `onChunk` fires once per processed chunk with `done == chunksDone` already incremented, so
     * `done - 1` is the chunk that just resolved and a move in the inference counter across that call is
     * "this chunk was separated". Indexing [scores] by the ask counter is the same trick
     * [dilationForcesTheNeighboursOfAMusicChunk] uses, and it throws if the separator ever asks about
     * more chunks than the caller described.
     */
    private fun separatedChunks(scores: List<Float>): List<Int> {
        val n = 700_000
        val fake = SpecFake(mapOf(3 to 1f))
        var asked = 0
        var inferred = 0
        var seen = 0
        val hits = ArrayList<Int>()
        run(
            noise(n, seed = 35), n, keepOther = false,
            infer = { w, s -> inferred++; fake.infer(w, s) },
            onChunk = { done, _ ->
                if (inferred > seen) hits.add(done - 1)
                seen = inferred
            },
            musicScore = { _, _ -> scores[asked++] },
        )
        return hits
    }

    /**
     * C1's whole rule, over a synthetic score sequence: chunk 3 is the only music, chunks 2 and 4 are
     * dead silent, chunk 1 has a little in it and chunk 5 has essentially nothing.
     *
     * - **±1 is hard.** Chunks 2 and 4 score 0.0 and are separated anyway — that is the fade case, and
     *   nothing about the two-tier rule is allowed to weaken it.
     * - **±2 is conditional.** Chunk 1 (0.05) is rescued; chunk 5 (0.001, an order of magnitude below
     *   white noise's measured 0.0240) is not. The device measurement behind the 0.02 constant is 20
     *   dropped chunks all scoring ≤ 0.0139, which is this case.
     * - chunks 0 and 6 are outside the window entirely and stay skipped in both runs.
     */
    @Test
    fun farDilationOnlyRescuesChunksWithSomethingInThem() {
        // By chunk: 0=0.0, 1=0.05, 2=0.0, 3=0.9 (the music), 4=0.0, 5=0.001, 6=0.0
        val quiet = listOf(0f, 0.05f, 0f, 0.9f, 0f, 0.001f, 0f)
        assertEquals("±1 hard, ±2 conditional", listOf(1, 2, 3, 4), separatedChunks(quiet))

        // The dial, and the only thing that moves: chunk 5 now clears DILATE2_MIN_SCORE.
        val audible = quiet.toMutableList().also { it[5] = 0.03f }
        assertEquals("±2 rescues a chunk above the floor", listOf(1, 2, 3, 4, 5), separatedChunks(audible))
    }

    // ---- Phase 2 resume (`long-film-plan.md`) ----

    /**
     * Drive a separator that pretends [resumeFrames] frames are already on disk, and return the frames it
     * actually emits (i.e. those from [resumeFrames] on), plus how many chunks really ran inference.
     */
    private fun runResumed(
        input: FloatArray,
        frames: Int,
        resumeFrames: Long,
        mean: Float,
        std: Float,
        musicScore: ((FloatArray, Int) -> Float)? = null,
    ): Triple<FloatArray, Int, Int> {
        val fake = SpecFake(mapOf(3 to 1f))
        var inferCalls = 0
        var chunkCalls = 0
        val tail = FloatArray(2 * (frames - resumeFrames).toInt())
        var cursor = 0
        val sep = DemucsSeparator(
            keepOther = false, mean = mean, std = std, estimatedFrames = frames.toLong(),
            infer = { w, s -> inferCalls++; fake.infer(w, s) },
            onChunk = { _, _ -> chunkCalls++ },
            resumeFrames = resumeFrames,
            musicScore = musicScore,
        ) { buf, n ->
            System.arraycopy(buf, 0, tail, cursor, 2 * n)
            cursor += 2 * n
        }
        var fed = 0
        val slice = FloatArray(2 * 3333)
        while (fed < frames) {
            val n = minOf(3333, frames - fed)
            System.arraycopy(input, 2 * fed, slice, 0, 2 * n)
            sep.feed(slice, n)
            fed += n
        }
        sep.finish()
        assertEquals("emitted exactly the un-written tail", tail.size, cursor)
        return Triple(tail, inferCalls, chunkCalls)
    }

    /**
     * The load-bearing claim: a resumed run reproduces the tail of an uninterrupted run **bit for bit**.
     * Compared with `toRawBits`, not a tolerance — anything less would hide the exact off-by-one-chunk
     * error the skip formula exists to avoid.
     */
    @Test
    fun resumeIsBitExactAtChunkBoundaries() {
        val n = 700_000
        val input = noise(n, seed = 21)
        val (mean, std) = stats(input, n)
        val reference = run(input, n, keepOther = false, infer = SpecFake(mapOf(3 to 1f))::infer)

        // Every value a real checkpoint can hold: flush stops at the next chunk's start, so the emitted
        // count after chunk c is (c+1)*STRIDE - MAX_SHIFT.
        var boundaries = 0
        for (c in 1..6) {
            val resumeFrames = (c + 1).toLong() * STRIDE - MAX_SHIFT
            if (resumeFrames <= 0 || resumeFrames >= n) continue
            boundaries++
            val (tail, inferCalls, _) = runResumed(input, n, resumeFrames, mean, std)
            for (i in tail.indices) {
                val expected = reference[2 * resumeFrames.toInt() + i]
                assertEquals(
                    "resume@$resumeFrames sample $i: ${expected.toRawBits()} vs ${tail[i].toRawBits()}",
                    expected.toRawBits(), tail[i].toRawBits(),
                )
            }
            // This assertion is the other half of the proof, and it is what gives the bit-exact comparison
            // above its teeth. ceil(SEG/STRIDE) = 2 chunks can cover one output position, so exactly the
            // chunk before the resume point must be re-run. Skip one too MANY and the comparison above
            // fails (the ring is missing a contribution); skip one too FEW and this count is wrong. Both
            // directions of an off-by-one in the formula are therefore caught — without a test-only hook
            // to force a wrong skip count, which would be shipped code existing only for a test.
            val totalChunks = ((n + MAX_SHIFT + STRIDE - 1L) / STRIDE).toInt()
            assertEquals("resume@$resumeFrames redoes exactly one chunk", totalChunks - c, inferCalls)
        }
        assertTrue("exercised several boundaries", boundaries >= 4)
    }

    /** Off-boundary resume points are not something a checkpoint produces, but must still be exact. */
    @Test
    fun resumeIsBitExactAtArbitraryPoints() {
        val n = 500_000
        val input = noise(n, seed = 22)
        val (mean, std) = stats(input, n)
        val reference = run(input, n, keepOther = false, infer = SpecFake(mapOf(3 to 1f))::infer)
        for (resumeFrames in listOf(1L, 12_345L, 100_000L, 250_000L, 499_999L)) {
            val (tail, _, _) = runResumed(input, n, resumeFrames, mean, std)
            for (i in tail.indices) {
                assertEquals(
                    "resume@$resumeFrames sample $i",
                    reference[2 * resumeFrames.toInt() + i].toRawBits(), tail[i].toRawBits(),
                )
            }
        }
    }

    /**
     * Progress must not fire once per SKIPPED chunk — on a film resumed near the end that would be hundreds
     * of instant calls, which spam the log, call thermalYield with nothing hot, and poison the live ETA
     * (JobStats extrapolates elapsed-vs-percent). Exactly ONE extra call is expected and wanted: it lands at
     * the transition out of the skip and hands the UI the resumed percentage.
     */
    @Test
    fun skippedChunksDoNotReportProgress() {
        val n = 700_000
        val input = noise(n, seed = 24)
        val (mean, std) = stats(input, n)
        val resumeFrames = 4L * STRIDE - MAX_SHIFT
        val (_, inferCalls, chunkCalls) = runResumed(input, n, resumeFrames, mean, std)
        assertEquals("one onChunk per inferred chunk, plus one at the transition", inferCalls + 1, chunkCalls)
    }

    /**
     * The fail-open C1 must not have touched. A resumed run lands mid-film with no gate history, so the
     * chunks whose BACKWARD ring reaches behind the resume point were never scored — and "never scored"
     * has to mean "separate", whatever the two-tier rule would otherwise say about a silent chunk.
     *
     * With `skipChunks = 3` the first processed chunk is 3, and chunks 3 and 4 are exactly the two that
     * look back past it. 5 and 6 can see their whole window, the gate calls all of it silence, and they
     * are skipped — which is what makes this an assertion about the fail-open and not about the gate
     * being off. That resume costs DILATE (2) chunks of unnecessary separation once, by design.
     */
    @Test
    fun resumeSeparatesTheChunksItHasNoGateHistoryFor() {
        val n = 700_000
        val input = noise(n, seed = 36)
        val (mean, std) = stats(input, n)
        val resumeFrames = 4L * STRIDE - MAX_SHIFT
        val (_, inferCalls, _) = runResumed(input, n, resumeFrames, mean, std, musicScore = { _, _ -> 0f })
        assertEquals("only the chunks with no history separate", 2, inferCalls)
    }

    @Test
    fun progressIsMonotonicAndComplete() {
        val n = 700_000
        val calls = ArrayList<Pair<Int, Int>>()
        run(noise(n, seed = 9), n, keepOther = false, infer = SpecFake(mapOf(3 to 1f))::infer,
            onChunk = { d, t -> calls.add(d to t) })
        val expectedTotal = ((n + MAX_SHIFT + STRIDE - 1L) / STRIDE).toInt()
        assertEquals(expectedTotal, calls.size)
        calls.forEachIndexed { i, (d, t) ->
            assertEquals(i + 1, d)
            assertEquals(expectedTotal, t)
        }
    }

    @Test
    fun outOfPhaseMusicIsNotFoldedToSilenceByTheGate() {
        // Music on the right, an inverted copy at -0.3 on the left (fold 0.25): only the right channel trips the fake gate.
        val frames = 3 * STRIDE
        val x = FloatArray(2 * frames) { i ->
            val v = sin(2 * Math.PI * 440 * (i / 2) / 44_100).toFloat()
            if (i % 2 == 0) -0.3f * v else 0.8f * v
        }
        val fake = SpecFake(mapOf(3 to 1f))
        val sep = DemucsSeparator(
            keepOther = false, mean = 0f, std = 1f, estimatedFrames = frames.toLong(),
            infer = fake::infer, onChunk = { _, _ -> },
            musicScore = { mono, n -> if ((0 until n).any { kotlin.math.abs(mono[it]) > 0.5f }) 0.9f else 0f },
            emit = { _, _ -> },
        )
        sep.feed(x, frames)
        sep.finish()
        assertEquals(0, sep.skippedChunks)
    }
}
