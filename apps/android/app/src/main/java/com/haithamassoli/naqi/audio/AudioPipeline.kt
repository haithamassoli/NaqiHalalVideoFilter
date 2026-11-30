package com.haithamassoli.naqi.audio

import android.content.Context
import android.media.MediaExtractor
import android.net.Uri
import android.os.PowerManager
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import com.haithamassoli.naqi.media.requireTrackIndex
import com.haithamassoli.naqi.model.FilterOps
import com.haithamassoli.naqi.work.Checkpoint
import com.haithamassoli.naqi.work.Cloud
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * M2 music-removal entry point — the single seam `work/` sees for the audio side. Composes the
 * audio package (AudioDecoder → DemucsSeparator ← HtdemucsSession → AacWriter, gated by MusicGate)
 * into a sampled stats pass for the mono-mix mean/std the demucs driver needs, then a streaming pass
 * that feeds interleaved f32 stereo 44.1k into the chunked overlap-add separator, whose kept-stem
 * output is AAC-encoded into [File] tempM4a. 44.1 kHz end to end since A6 — nothing in this package
 * resamples on egress.
 *
 * Progress is chunk-count-driven (the natural unit — htdemucs chunks dominate wall time): [onProgress]
 * reports 2 after the stats pass, 2..98 across separation chunks, 100 at the end. [isCancelled] is
 * polled between chunks (inside the separator) and in the stream sink; a true reading throws
 * CancellationException so WorkManager sees the job as cancelled. Since C10 the sink poll runs on the
 * DECODER lane, so it stops decoding at once, but the separator only observes it after draining what
 * [DECODE_QUEUE] already banked — `close(cause)` hands over the buffered elements before it rethrows.
 * Bounded by the queue depth; the cost is at most a few extra chunks of inference on a cancel.
 */
object AudioPipeline {

    private const val TAG = "AudioPipeline"

    /** ~1 s at 44.1 kHz. Container durations are routinely loose by a few hundred ms; a second is not. */
    private const val LENGTH_WARN_FRAMES = 44_100L

    /**
     * perf-plan-v5 C10: batches the decode queue holds. **The unit is a music-gate SKIP RUN, not a
     * chunk** — and getting that wrong is what an initial 128 got wrong.
     *
     * The consumer is inside one *inferred* `processChunk` for ~2.3 s, so one chunk of banking is
     * plenty there: the decoder produces a chunk of audio in ~200 ms and idles the other ~2.1 s. But a
     * SKIPPED chunk takes [DemucsSeparator.passthroughChunk] and costs only the unconditional gate,
     * flush and overlap-add — ~90-100 ms against that same ~200 ms of decode. Through a run of skipped
     * chunks the consumer is therefore **decoder-paced**, and it stays that way until the queue runs
     * dry. On the reference run the gate skipped 158 of ~276 chunks, so this is the majority case, not
     * the corner: at 128 batches ≈ 1.09 × [DemucsSeparator.STRIDE] the queue covers one chunk of a run
     * that is typically ~9 long, and ~15 s of decode stays on the critical path.
     *
     * **The unit that sets the number is the DRAIN rate, not the run length.** A sink call carries
     * ~941 frames (one AAC-LC 1024-sample access unit through Sonic 48 k → 44.1 k) = 7.5 kB. Through a
     * skip run the decoder still delivers at ~510 k frames/s while the consumer eats a whole STRIDE per
     * ~96 ms, so each skipped chunk nets `103 194 − 510 109 × 0.096 ≈ 54 071` frames off the queue —
     * **~58 batches per skipped chunk**, not a whole STRIDE. So N batches covers N/58 chunks of
     * unbroken non-music:
     *
     * ```
     * 512 × 941            = 481 690 frames = 4.67 × STRIDE
     * 481 690 / 54 071     = 8.9 consecutive skipped chunks ≈ 21 s of non-music, zero stall
     * 512 × 7.5 kB         = 3.9 MB typical
     * ```
     *
     * 512 is **4× today's coverage for +2.9 MB**, and it re-arms: one separated chunk banks ~1 190
     * batches, so every return to music refills this from empty in under half an inference. That refill
     * figure is also the ceiling on useful depth — past ~1 190 the queue can never be filled at all.
     *
     * ponytail: not 2 048. [Channel] bounds by ELEMENTS, and nothing here knows the codec's output
     * buffer size; if a decoder ever aggregated 16 access units per buffer, each element is 118 kB and
     * 2 048 slots is 247 MB — a 1.51 GB peak against this stage's measured 1.27 GB and the PRD's 1.5 GB
     * budget. 512 caps that branch at 62 MB (4.75 %). Depth also costs cancel latency: `close(cause)`
     * hands over buffered elements first, so the consumer grinds ~4.67 more chunks (~11 s) after a tap.
     *
     * **`decode=` will NOT read 0 on a source with long dialogue stretches, and that is not a bug.**
     * The stall floor is `(skipped × 54 071 − runs × 512 × 941) / 510 109` s — 0 s when runs are short,
     * ~35 s when a 25-minute episode is five long runs. No depth rescues that case (the whole prize
     * between 128 and infinity is ~39 s of a ~700 s stage), so read `decode=` together with the
     * `music gate: skipped N/total` line on the same run. Alone it cannot be interpreted.
     */
    private const val DECODE_QUEUE = 512

    /**
     * Encode batches in flight. One flush emits at most `2 * STRIDE` floats = 826 kB, so 2 slots is
     * 1.65 MB: one being encoded, one queued. `encode=` likewise now measures the separator BLOCKING
     * here, not encoding, and should come back near 0.
     */
    private const val ENCODE_QUEUE = 2

    /**
     * One batch of interleaved f32 stereo crossing a thread boundary, **with its own copy**.
     *
     * The copy is not optional and it is not the trade. [AudioDecoder] reuses its `stereo`/`outFloat`
     * hot arrays across sink calls and [DemucsSeparator] reuses one `emitBuf` across flushes, so
     * neither array survives the call it arrived in. The cost is 643 s × 44 100 × 2 × 4 B = 227 MB per
     * side over a 10-minute job, ~1.2 MB/s — against 82 s of wall this removes from the critical path.
     * A pooled ring would save only ART's zero-fill on that and would cost an ownership protocol.
     */
    private class Pcm(val buf: FloatArray, val n: Int)

    /**
     * perf-plan-v5 C10. Decode on its own thread, feed the separator on this one.
     *
     * **The measurement this exists for.** `separate` was 385 420 ms on the S23 (perf-plan-v4 §11), of
     * which ORT was 270 177 and `decode` 55 589 + `encode` 26 584 — and all three ran on ONE thread,
     * because [AudioDecoder.stream]'s sink called `separator.feed` inline and the separator's `emit`
     * called the AAC writer inline. So while ORT held 6 of the S23's 8 cores for ~2.3 s, the audio
     * decoder did nothing; while the decoder blocked on MediaCodec, ORT did nothing. Neither counter is
     * arithmetic — `decode` is 1.73 ms per 20 ms Opus packet and `encode` is 3.63 ms per 16 kB buffer,
     * i.e. both are codec round trips — so they hide behind inference almost entirely.
     *
     * **Byte-identical output.** Nothing here touches an arithmetic path: the separator still sees the
     * same batches in the same order on one logical thread, and the encoder still sees the same frame
     * counts in the same order, so the same `samplesOut` PTS walk produces the same `.m4a`. Only the
     * scheduling moves. [DemucsSeparator] and [MusicGate] require serialization rather than a fixed
     * thread id, and a coroutine hop supplies the happens-before that makes those equivalent — the same
     * arrangement `FrameSampler.sample` already runs pass 1 under.
     *
     * @return the same `decodeNs` the serial code logged, with a NEW meaning: it is now the consumer's
     *   time STARVED of input rather than its time spent decoding. Near 0 means [DECODE_QUEUE] is deep
     *   enough; a large value means the decoder cannot keep up and is the real floor.
     */
    private suspend fun feedFromDecoder(
        context: Context,
        uri: Uri,
        isCancelled: () -> Boolean,
        feed: (FloatArray, Int) -> Unit,
    ): Long = coroutineScope {
        val pcmQ = Channel<Pcm>(DECODE_QUEUE)
        // limitedParallelism(1): MediaCodec and its extractor are serial objects, and this keeps the
        // whole decode on one IO lane instead of borrowing a fresh pool thread after every suspension.
        launch(Dispatchers.IO.limitedParallelism(1)) {
            try {
                AudioDecoder.stream(context, uri, isCancelled) { buf, n ->
                    if (isCancelled()) throw CancellationException()
                    // Blocking, not offer-and-drop: this IS the backpressure, and the sink is a plain
                    // (non-suspend) lambda inside AudioDecoder's own loop.
                    pcmQ.trySendBlocking(Pcm(buf.copyOf(2 * n), n)).getOrThrow()
                }
                pcmQ.close()
            } catch (t: Throwable) {
                // WITH the cause. A bare close() would read to the consumer as a clean end of stream,
                // and `DemucsSeparator.finish` would then resolve the track length from a TRUNCATED
                // feed and publish a short film as a complete one (correctness item 7.5).
                pcmQ.close(t)
                throw t
            }
        }
        var feedNs = 0L
        val tStream = System.nanoTime()
        try {
            for (b in pcmQ) { // rethrows the decoder's own cause when it closed with one
                val tFeed = System.nanoTime()
                feed(b.buf, b.n)
                feedNs += System.nanoTime() - tFeed
            }
        } finally {
            // Unpark a decoder blocked in trySendBlocking if THIS side died. Scope cancellation cannot
            // interrupt that blocking send; only closing the channel can.
            pcmQ.cancel()
        }
        System.nanoTime() - tStream - feedNs
    }

    /**
     * PRD "Thermal: chunked work yields between segments; no hard fail on throttle, just slower."
     * Called between htdemucs chunks — the only natural seam, since one chunk is an uninterruptible
     * ONNX run. Blocking sleep is the point: the CPU must go idle for the SoC to shed heat, and this
     * thread has nothing else to do.
     *
     * [demoteWhile] is S1's thermal demotion (`plan-v2` §5.8). Once a video branch runs alongside this
     * one, a 2 s yield no longer idles the SoC — the sibling simply takes the cores back, so the pause
     * buys nothing and the device keeps heating. At SEVERE the separator therefore blocks at this chunk
     * boundary until the caller says the sibling is done, which IS the demotion to sequential the plan
     * asks for, using the seam that already exists rather than a new one.
     */
    private fun thermalYield(context: Context, isCancelled: () -> Boolean, demoteWhile: () -> Boolean) {
        if (isCancelled()) return
        val pm = context.getSystemService(PowerManager::class.java) ?: return
        val pause = when (pm.currentThermalStatus) {
            PowerManager.THERMAL_STATUS_NONE, PowerManager.THERMAL_STATUS_LIGHT -> return
            PowerManager.THERMAL_STATUS_MODERATE -> 500L
            else -> 2_000L // SEVERE and above: back off hard rather than let the system kill us
        }
        if (pm.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE && demoteWhile()) {
            Log.w(TAG, "thermal status ${pm.currentThermalStatus} — demoting to sequential at this chunk")
            while (demoteWhile() && !isCancelled()) runCatching { Thread.sleep(500L) }
        }
        Log.i(TAG, "thermal status ${pm.currentThermalStatus} — yielding ${pause}ms")
        runCatching { Thread.sleep(pause) }
    }

    /**
     * The one number `plan-v2` §5.9 says has to exist before anyone ranks A5: how the separate stage
     * actually splits between the Kotlin STFT, ORT, and the iSTFT + overlap-add. Logged at the end of a
     * run rather than per chunk — the separator cannot be referenced from inside its own constructor's
     * `onChunk`, and a resumed run logs its own segment's split anyway.
     *
     * M2 (`perf-plan-v4` §2) adds everything after `istft+ola` on the first line and the whole second
     * one. Those three counters left **110 699 ms (24.6 %) of a 449 376 ms stage unattributed**, and on
     * a music-removal job the audio branch alone is the wall (§1 shape C), so that residual pays 1:1 —
     * C2, C3 and C4 are all ranked off what these say. What is still outside every counter: the sampled
     * stats pass at the top of the run, `writer.finish()`, and for the resumable path [encodePcm].
     */
    private fun logStageSplit(
        s: DemucsSeparator,
        decodeNs: Long,
        yieldNs: Long,
        sessionCreateNs: Long,
        gateOpenNs: Long,
    ) {
        Log.i(
            TAG,
            "separate split: stft=${s.stftNs / 1_000_000}ms ort=${s.inferNs / 1_000_000}ms " +
                "istft+ola=${s.olaNs / 1_000_000}ms gate=${s.gateNs / 1_000_000}ms " +
                "gather=${s.gatherNs / 1_000_000}ms flush=${s.flushNs / 1_000_000}ms " +
                "encode=${s.encodeNs / 1_000_000}ms",
        )
        Log.i(
            TAG,
            "separate residual: decode=${decodeNs / 1_000_000}ms yield=${yieldNs / 1_000_000}ms " +
                "sessionCreateMs=${sessionCreateNs / 1_000_000} gateOpenMs=${gateOpenNs / 1_000_000}",
        )
    }

    /**
     * The three things only the caller can say about a finished separator run:
     *
     * - **the A1 skip rate**, which is the number that tells the next person whether the gate was worth
     *   it on real content (`plan-v2` §4.5 measured the duty cycle on a corpus; this measures THIS film);
     * - **non-finite samples**, tolerated by the separator and silenced, so otherwise invisible;
     * - **correctness item 7.5** — the stream delivered a different number of frames than the container
     *   claimed. Since A3 that shortens the output honestly instead of zero-padding it to the declared
     *   length, so this is a warning and not a failure: [estFrames] is an estimate and a source whose
     *   container duration is loose must not lose a job over it.
     *
     * — plus, since M2, the four wall counters only the caller holds; see [logStageSplit].
     */
    private fun logRun(
        s: DemucsSeparator,
        estFrames: Long,
        decodeNs: Long,
        yieldNs: Long,
        sessionCreateNs: Long,
        gateOpenNs: Long,
    ) {
        val pct = if (s.chunksDone > 0) 100 * s.skippedChunks / s.chunksDone else 0
        Log.i(TAG, "music gate: skipped ${s.skippedChunks}/${s.chunksDone} chunks ($pct%) fed=${s.framesFed} frames")
        if (s.nonFinite > 0) Log.w(TAG, "separator produced ${s.nonFinite} non-finite samples (silenced)")
        val delta = s.framesFed - estFrames
        if (estFrames > 0 && abs(delta) > LENGTH_WARN_FRAMES) {
            Log.w(TAG, "stream delivered ${s.framesFed} frames, container said $estFrames (delta $delta)")
        }
        logStageSplit(s, decodeNs, yieldNs, sessionCreateNs, gateOpenNs)
    }

    /**
     * Decode [uri]'s audio → the A1 music gate → htdemucs chunked overlap-add → keep only [keepStems]
     * ("vocals" | "vocals_other") → AAC-LC 44.1 kHz 192 kbps into [tempM4a]. Empty/undecodable audio
     * fails with a clear message rather than emitting a silent .m4a — from the stats pass when it can
     * decode nothing at all, and from the frame count the separator was actually fed otherwise.
     *
     * [demoteWhile] is S1's hook and defaults to "no sibling branch"; see [thermalYield].
     */
    suspend fun removeMusic(
        context: Context,
        uri: Uri,
        keepStems: String,
        tempM4a: File,
        onProgress: (Int) -> Unit,
        isCancelled: () -> Boolean,
        jobDir: File? = null,
        demoteWhile: () -> Boolean = { false },
    ) = withContext(Dispatchers.Default) {
        if (keepStems == FilterOps.KEEP_FAST) {
            removeMusicFast(context, uri, tempM4a, onProgress, isCancelled, demoteWhile)
            return@withContext
        }
        // Long sources try the server first; any failure there lands back here, on the phone.
        if (Cloud.removeMusic(context, uri, keepStems, tempM4a, onProgress, isCancelled)) return@withContext
        if (jobDir != null) {
            removeMusicResumable(context, uri, keepStems, tempM4a, onProgress, isCancelled, jobDir, demoteWhile)
            return@withContext
        }
        val stats = AudioDecoder.stats(context, uri, isCancelled)
        val estFrames = AudioDecoder.estimateFrames(context, uri)
        Log.i(TAG, "stats: mean=${stats.mean} std=${stats.std} firstPtsUs=${stats.firstPtsUs} estFrames=$estFrames")
        var lastPct = 2
        onProgress(lastPct)

        val keepOther = keepStems == "vocals_other"
        val tOpen = System.nanoTime()
        // Every length since the Fast/Strong split: YAMNet can miss quiet music under speech, which
        // only the ±2-chunk dilation covers. Null => separate everything.
        val gate = MusicGate.open(context)
        val tGate = System.nanoTime()
        try {
            // A4: the session copies only the kept stems out of ORT, so it is built from the same set the
            // separator keeps — one derivation, no way for the two to disagree about what the arrays hold.
            HtdemucsSession(context, DemucsSeparator.keptStems(keepOther)).use { session ->
                val sessionCreateNs = System.nanoTime() - tGate // the ctor ran before use{} was entered
                // Sources with an AAC priming edit report a small NEGATIVE first PTS; MediaMuxer rejects
                // negative sample times, and our re-encode introduces its own priming anyway — clamp to 0.
                val writer = AacWriter(tempM4a, stats.firstPtsUs.coerceAtLeast(0L))
                try {
                    var yieldNs = 0L
                    // Reset AFTER thermalYield, so a throttle pause is not billed to the next chunk.
                    var tChunk = System.nanoTime()
                    coroutineScope {
                        // perf-plan-v5 C10's egress half — see [feedFromDecoder] for the ingress half
                        // and for why neither changes a byte of the output. The writer is CONSTRUCTED
                        // above and CLOSED in the finally below, both on this thread; every
                        // `write`/`finish` runs on the one IO lane launched here, and `launch` plus this
                        // scope's join are the two happens-before edges that make that safe.
                        val encQ = Channel<Pcm>(ENCODE_QUEUE)
                        launch(Dispatchers.IO.limitedParallelism(1)) {
                            try {
                                for (b in encQ) writer.write(b.buf, b.n)
                                writer.finish()
                            } finally {
                                encQ.cancel() // unpark a separator blocked in emit if this side died
                            }
                        }
                        val separator = DemucsSeparator(
                            keepOther = keepOther,
                            mean = stats.mean,
                            std = stats.std,
                            estimatedFrames = estFrames,
                            infer = session::infer,
                            onChunk = { done, total ->
                                Log.i(TAG, "chunk $done/$total ${(System.nanoTime() - tChunk) / 1_000_000}ms")
                                // Post only when the integer percent actually moves: ~4800 chunks on a film
                                // map onto 96 distinct values, and every call is a setProgressAsync + a
                                // setForegroundAsync. The identical bug in analyze measured −12.2 % when
                                // fixed (`perf-plan.md` 1.1); `plan-v2` §5.9 asks for the same guard here.
                                val pct = 2 + 96 * done / total // 0..total -> 2..98
                                if (pct != lastPct) { lastPct = pct; onProgress(pct) }
                                val tYield = System.nanoTime()
                                thermalYield(context, isCancelled, demoteWhile)
                                tChunk = System.nanoTime()
                                yieldNs += tChunk - tYield // M2: Thread.sleep plus one thermal binder call
                            },
                            musicScore = gate?.let { it::score },
                            emit = { buf, n -> encQ.trySendBlocking(Pcm(buf.copyOf(2 * n), n)).getOrThrow() },
                        )
                        val decodeNs = feedFromDecoder(context, uri, isCancelled, separator::feed)
                        separator.finish()
                        // The stats pass no longer decodes the whole track (A3), so this is where an
                        // undecodable stream is finally provable — and it costs nothing, since an empty
                        // stream means the loop above did nothing.
                        if (separator.framesFed == 0L) error("Could not decode any audio from this video.")
                        logRun(
                            separator, estFrames, decodeNs = decodeNs, yieldNs = yieldNs,
                            sessionCreateNs = sessionCreateNs, gateOpenNs = tGate - tOpen,
                        )
                        // Ends the encoder's loop, which then calls writer.finish(); this scope joins it
                        // before returning, so the finally below cannot close the writer under it.
                        encQ.close()
                    }
                    onProgress(100)
                } finally {
                    runCatching { writer.close() } // safe after finish or on error; don't mask the original throw
                }
            }
        } finally {
            runCatching { gate?.close() }
        }
    }

    /**
     * The Fast mode: decode → YAMNet gate → Spleeter vocals → AAC, streamed like [removeMusic]. No stats
     * pass (Spleeter levels each window itself) and no server.
     *
     * ponytail: no resume. A long film killed mid-run starts its audio over; Spleeter runs several times
     * faster than htdemucs, so that costs minutes where htdemucs' resume saves hours. Add a PCM scratch
     * like [removeMusicResumable] if a kill on a Fast film is ever reported.
     */
    private suspend fun removeMusicFast(
        context: Context,
        uri: Uri,
        tempM4a: File,
        onProgress: (Int) -> Unit,
        isCancelled: () -> Boolean,
        demoteWhile: () -> Boolean,
    ) {
        val estFrames = AudioDecoder.estimateFrames(context, uri)
        var lastPct = 2
        onProgress(lastPct)
        val gate = MusicGate.open(context) // null => separate everything
        try {
            SpleeterSession(context).use { session ->
                val writer = AacWriter(tempM4a, firstAudioPtsUs(context, uri))
                try {
                    coroutineScope {
                        // Egress on its own lane, as in removeMusic.
                        val encQ = Channel<Pcm>(ENCODE_QUEUE)
                        launch(Dispatchers.IO.limitedParallelism(1)) {
                            try {
                                for (b in encQ) writer.write(b.buf, b.n)
                                writer.finish()
                            } finally {
                                encQ.cancel()
                            }
                        }
                        val s = SpleeterSeparator(
                            estimatedFrames = estFrames,
                            infer = session::infer,
                            onChunk = { done, total ->
                                val pct = 2 + 96 * done / total
                                if (pct != lastPct) { lastPct = pct; onProgress(pct) }
                                thermalYield(context, isCancelled, demoteWhile)
                            },
                            musicScore = gate?.let { it::score },
                            emit = { buf, n -> encQ.trySendBlocking(Pcm(buf.copyOf(2 * n), n)).getOrThrow() },
                        )
                        val t0 = System.nanoTime()
                        val decodeNs = feedFromDecoder(context, uri, isCancelled, s::feed)
                        s.finish()
                        if (s.framesFed == 0L) error("Could not decode any audio from this video.")
                        Log.i(
                            TAG,
                            "fast: skipped ${s.skippedWindows}/${s.windowsDone} windows, ${s.framesFed} frames in " +
                                "${(System.nanoTime() - t0) / 1_000_000}ms (ort=${s.inferNs / 1_000_000}ms " +
                                "dsp=${s.dspNs / 1_000_000}ms gate=${s.gateNs / 1_000_000}ms " +
                                "decode=${decodeNs / 1_000_000}ms nonFinite=${s.nonFinite})",
                        )
                        encQ.close()
                    }
                    onProgress(100)
                } finally {
                    runCatching { writer.close() }
                }
            }
        } finally {
            runCatching { gate?.close() }
        }
    }

    /**
     * Transcode [uri]'s audio track to AAC-LC 44.1 kHz 192 kbps into [tempM4a] — [removeMusic] with the
     * separator deleted (`long-film-followups.md` item 1).
     *
     * One caller, one reason: [Remux.concat] copies the audio track sample-for-sample and framework
     * `MediaMuxer` carries only AAC/AMR, so an AC-3/E-AC-3/DTS film — or ANY MKV/WebM, which is Opus or
     * Vorbis — used to have to give up the segmented route entirely. That meant correct output with **no
     * resume on a ~3 h job**, which is the exact failure Phase 2 exists to remove. Transcode that one track
     * up front and the concat copies THAT instead.
     *
     * **This replaces one transcode with one transcode, not passthrough with a transcode.** The
     * unsegmented fallback had Transformer silently re-encoding the same track inside every export
     * already; bit-identical passthrough was never on offer for a source the muxer cannot carry. A source
     * it CAN carry never reaches here and still gets its own bytes back verbatim.
     *
     * [AudioDecoder.stream] emits exactly what [AacWriter] eats — interleaved f32 stereo 44.1 kHz, both
     * fixed constants — so the two compose with no glue but the soft clip; see the sink.
     *
     * ponytail: two ceilings, both inherited from reusing the separator's ingress/egress verbatim.
     * (1) A >2-channel source is **limited, not merely guarded** — the soft clip maps the un-normalized
     * BS.775 downmix's peaks into [0.95, 1), and a synthetic 5.1 asset measured +10.7 dBFS before it, so a
     * loud passage loses several dB of dynamics. Still strictly better than the hard clip that would
     * otherwise happen, and a source the muxer CAN copy never comes through here.
     * (2) A 48 kHz source is still resampled down to 44.1 by [AudioDecoder] for nothing — 44.1 is
     * htdemucs's rate and there is no htdemucs here — and it is now a one-way trip, since A6 deleted the
     * 44.1 -> 48 leg on the way back out. Half the damage gone; the remaining half is a decoder-side
     * change. The upgrade path for both ceilings is the same and is a different shape of change: run this
     * as an audio-only media3 Transformer export, which downmixes with proper gain and keeps the source
     * rate. Worth it if a real 5.1 film ever sounds wrong — no such asset exists in `qa-assets/` to
     * measure against today.
     */
    suspend fun transcodeToAac(
        context: Context,
        uri: Uri,
        tempM4a: File,
        /** «Skip silence»: drop long quiet stretches on the way through. See [SilenceGate]. */
        gate: SilenceGate? = null,
        isCancelled: () -> Boolean,
    ) = withContext(Dispatchers.Default) {
        val writer = AacWriter(tempM4a, firstAudioPtsUs(context, uri))
        try {
            var frames = 0L
            AudioDecoder.stream(context, uri, isCancelled) { buf, n ->
                // AacWriter.write's contract is "already soft-clipped upstream", and deleting the separator
                // deletes the only thing that ever satisfied it. This is not belt-and-braces: AudioDecoder's
                // >2-channel BS.775 downmix is deliberately UN-normalized (level is irrelevant to the
                // separator, which divides and re-multiplies by the same std), so a 5.1 film — precisely the
                // source this function exists for — arrives at |x| up to ~2.4 and AacWriter's int16
                // quantizer would hard-clip every peak. In place: buf is AudioDecoder's own hot buffer,
                // fully rewritten before each sink call.
                for (i in 0 until 2 * n) buf[i] = softclip(buf[i])
                writer.write(buf, gate?.apply(buf, n) ?: n)
                frames += n
            }
            // Checked BEFORE finish(): with no samples the encoder never emits INFO_OUTPUT_FORMAT_CHANGED,
            // so the muxer is never started and the .m4a has no moov for the concat to open — a confusing
            // failure two stages later instead of a clear one here.
            if (frames == 0L) error("Could not decode any audio from this video.")
            writer.finish()
            Log.i(TAG, "transcodeToAac: $frames frames, ${gate?.dropped ?: 0} silent dropped -> ${tempM4a.length()}B")
        } finally {
            runCatching { writer.close() } // safe after finish or on error; don't mask the original throw
        }
    }

    /**
     * The source audio track's first sample PTS, without decoding anything — the epoch [AacWriter] stamps
     * from, so the transcoded track lands where the source's own track did and keeps whatever inter-track
     * offset it authored.
     *
     * [AudioDecoder] derives this exact value from `extractor.sampleTime` on its first read, but only
     * hands it back once the WHOLE track is decoded, and [AacWriter] needs it in its constructor.
     * [removeMusic] reads it off the stats pass it has to run anyway; there is no stats pass here, and a
     * second full decode of a 155-min film's audio to learn one Long is not a trade worth making.
     *
     * Honestly: this is 0 on every asset measured here, and it only differs from 0 on a source whose audio
     * track starts later than its video. It is kept because that source exists and would otherwise have its
     * audio pulled early by exactly that offset, not because it has ever been observed to matter.
     */
    private fun firstAudioPtsUs(context: Context, uri: Uri): Long {
        val ext = MediaExtractor()
        return try {
            ext.setDataSource(context, uri, null)
            ext.selectTrack(ext.requireTrackIndex("audio/"))
            // Negative on a source carrying an AAC priming edit. MediaMuxer rejects negative sample times
            // and our own re-encode introduces its own priming anyway — same clamp, same reason, as
            // removeMusic's stats.firstPtsUs.coerceAtLeast(0L).
            ext.sampleTime.coerceAtLeast(0L)
        } finally {
            runCatching { ext.release() }
        }
    }

    /**
     * The resumable variant (`long-film-plan.md` Phase 2), taken only for a long source so the M2 5-min
     * route above stays byte-identical and device-verified.
     *
     * The separated stream goes to an append-only **int16 LE stereo 44.1 kHz** scratch file instead of
     * straight into the AAC encoder, and one AAC encode reads it back at the end. Two consequences make
     * this the whole mechanism:
     *
     * - **A kill loses at most one htdemucs chunk.** `audio.json` records how many frames are safely on
     *   disk; on resume [DemucsSeparator] re-runs exactly one chunk before that point to rebuild its
     *   overlap-add ring and everything from there is bit-identical to an uninterrupted run.
     * - **The scratch is 44.1 kHz because that is the separator's rate.** Nothing converts it: since A6
     *   the whole chain is 44.1 in and 44.1 out. So 1 scratch frame == 1 separator frame, which is what
     *   makes `framesEmitted * 4` an exact byte offset and the resume seam a plain file append.
     *
     * int16 costs 635 MB per hour of source (measured 87.3 dB round-trip SNR, ~50 dB below what AAC-LC at
     * 192 kbps discards); f32 would double that for nothing, and disk is wall #4.
     *
     * The stats pass is skipped on resume: `mean`/`std` normalize on feed and are inverted on emit, so
     * re-deriving them from a sample that drew different windows would step the level mid-film.
     *
     * **`stats.frames` is the completion marker** (A3). It used to be the whole-track frame count from a
     * full stats decode; the sampled pass cannot count frames, so it writes 0 and the true total is the
     * one [DemucsSeparator.framesFed] learns from the stream, persisted here the moment a COMPLETE run
     * resolves it. Reading 0 therefore means "the separator still owes work", which is the only safe
     * direction: re-running a finished separator costs one audio decode with every chunk skipped, while
     * skipping an unfinished one truncates the user's film. The estimate is never used for that decision.
     */
    private suspend fun removeMusicResumable(
        context: Context,
        uri: Uri,
        keepStems: String,
        tempM4a: File,
        onProgress: (Int) -> Unit,
        isCancelled: () -> Boolean,
        jobDir: File,
        demoteWhile: () -> Boolean,
    ) {
        val pcm = File(jobDir, "audio-g2.pcm") // the name is versioned with Checkpoint's audio-g2.json
        val saved = Checkpoint.readAudio(jobDir)
        val stats = saved?.stats ?: AudioDecoder.stats(context, uri, isCancelled).also {
            Checkpoint.writeAudio(jobDir, 0L, it)
        }
        // The checkpoint is authoritative, but never claim more than the file actually holds: a power loss
        // can leave a size that outran its durable data. One min() is correct in both directions.
        var written = minOf(saved?.framesEmitted ?: 0L, pcm.length() / 4)
        if (pcm.length() != written * 4) {
            RandomAccessFile(pcm, "rw").use { it.setLength(written * 4) }
        }
        // Cosmetic only, and recomputed rather than persisted: once `stats.frames` is non-zero it IS the
        // true length, and before that the container's word for it is all there is.
        val estFrames = if (stats.frames > 0L) stats.frames else AudioDecoder.estimateFrames(context, uri)
        Log.i(TAG, "resumable audio: total=${stats.frames} est=$estFrames alreadyWritten=$written pcm=${pcm.length()}B")
        // Start the bar where the previous run left off, not at 2%. The skip phase re-decodes without
        // reporting anything (it must not — see DemucsSeparator.processChunk), which on a film is a couple
        // of minutes; from 2% that reads as a hang, from the resumed percentage it reads as resuming.
        // Doubles as the seed for the per-chunk guard below, so resuming never re-posts this same value.
        var lastPct = (2 + 88 * written / estFrames.coerceAtLeast(1)).toInt().coerceIn(2, 90)
        onProgress(lastPct)

        var total = stats.frames
        if (total == 0L || written < total) {
            val keepOther = keepStems == "vocals_other"
            // Same M2 instrumentation as removeMusic, and it is here for a reason: `perf-plan-v4` §2 lists
            // "whether removeMusicResumable behaves like removeMusic" as still unknown after a year, and
            // this path being un-instrumented is how it stayed that way.
            val tOpen = System.nanoTime()
            val gate = MusicGate.open(context) // null => separate everything
            val tGate = System.nanoTime()
            try {
                HtdemucsSession(context, DemucsSeparator.keptStems(keepOther)).use { session ->
                    val sessionCreateNs = System.nanoTime() - tGate // the ctor ran before use{} was entered
                    FileOutputStream(pcm, /* append = */ true).use { out ->
                        val quantized = ByteArray(4 * DemucsSeparator.STRIDE) // one flush batch, one write
                        var yieldNs = 0L
                        // As above; discard the first line of a RESUMED run — skipped chunks report nothing.
                        var tChunk = System.nanoTime()
                        val separator = DemucsSeparator(
                            keepOther = keepOther,
                            mean = stats.mean,
                            std = stats.std,
                            estimatedFrames = estFrames,
                            infer = session::infer,
                            onChunk = { done, t ->
                                Log.i(TAG, "chunk $done/$t ${(System.nanoTime() - tChunk) / 1_000_000}ms")
                                // Post only on a real percent change — see removeMusic's onChunk.
                                val pct = 2 + 88 * done / t // 0..t -> 2..90; 90..100 is the AAC pass
                                if (pct != lastPct) { lastPct = pct; onProgress(pct) }
                                // After the flush, so `written` is current. Skipped while stopping, so a
                                // cancel racing JobStore.delete cannot re-create the file it just removed.
                                // `stats` still carries frames=0 here — the true length is only written
                                // once the run below completes.
                                if (!isCancelled()) Checkpoint.writeAudio(jobDir, written, stats)
                                val tYield = System.nanoTime()
                                thermalYield(context, isCancelled, demoteWhile)
                                tChunk = System.nanoTime()
                                yieldNs += tChunk - tYield // M2: Thread.sleep plus one thermal binder call
                            },
                            resumeFrames = written,
                            musicScore = gate?.let { it::score },
                            emit = { interleaved, frames ->
                                var b = 0
                                for (i in 0 until 2 * frames) {
                                    val s = (interleaved[i] * 32767f).roundToInt().coerceIn(-32768, 32767)
                                    quantized[b++] = (s and 0xFF).toByte()
                                    quantized[b++] = ((s shr 8) and 0xFF).toByte()
                                }
                                out.write(quantized, 0, b) // unbuffered: in the page cache once this returns
                                written += frames
                            },
                        )
                        // perf-plan-v5 C10, INGRESS ONLY. This path's `emit` is a page-cache write to the
                        // int16 scratch (~1 s over a whole film), not an AAC encode, so there is no
                        // egress half worth moving — the one AAC pass runs at the end, in [encodePcm].
                        // Skipped chunks still cost ~0; the ring fills from real input either way.
                        val decodeNs = feedFromDecoder(context, uri, isCancelled, separator::feed)
                        separator.finish()
                        if (separator.framesFed == 0L) error("Could not decode any audio from this video.")
                        logRun(
                            separator, estFrames, decodeNs = decodeNs, yieldNs = yieldNs,
                            sessionCreateNs = sessionCreateNs, gateOpenNs = tGate - tOpen,
                        )
                        total = separator.framesFed
                    }
                }
            } finally {
                runCatching { gate?.close() }
            }
            // The completion marker, written only here: `total` is now the length the stream actually had.
            Checkpoint.writeAudio(jobDir, written, AudioDecoder.Stats(total, stats.mean, stats.std, stats.firstPtsUs))
        }
        // Still the invariant that catches a short scratch — now against the length the separator measured
        // (this run) or recorded (a previous complete run), rather than against a declared total.
        check(pcm.length() == total * 4) { "pcm ${pcm.length()} != ${total * 4}" }

        // ONE AAC encode, at the end, over the whole scratch.
        val writer = AacWriter(tempM4a, stats.firstPtsUs.coerceAtLeast(0L))
        try {
            encodePcm(pcm, writer, onProgress, isCancelled)
            writer.finish()
            onProgress(100)
        } finally {
            runCatching { writer.close() }
        }
    }

    /**
     * Stream the int16 scratch back through [AacWriter] as f32, unity-gain inverse of the quantizer.
     * Both sides are 44.1 kHz since A6, so this pass now only quantizes and encodes.
     */
    private fun encodePcm(pcm: File, writer: AacWriter, onProgress: (Int) -> Unit, isCancelled: () -> Boolean) {
        val bytes = ByteArray(4 * DemucsSeparator.STRIDE)
        val floats = FloatArray(2 * DemucsSeparator.STRIDE)
        val total = pcm.length().coerceAtLeast(1L)
        var done = 0L
        var lastPct = 89 // this pass only ever posts 90..99; 89 makes the first real value post
        pcm.inputStream().use { ins ->
            while (true) {
                if (isCancelled()) throw CancellationException()
                var n = 0
                while (n < bytes.size) {
                    val k = ins.read(bytes, n, bytes.size - n)
                    if (k < 0) break
                    n += k
                }
                val frames = n / 4
                if (frames == 0) break
                val shorts = ByteBuffer.wrap(bytes, 0, frames * 4).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                for (i in 0 until frames * 2) floats[i] = shorts.get(i) / 32767f
                writer.write(floats, frames)
                done += n
                // Post only on a real percent change — see removeMusic's onChunk.
                val pct = (90 + 10 * done / total).toInt().coerceAtMost(99)
                if (pct != lastPct) { lastPct = pct; onProgress(pct) }
            }
        }
    }
}
