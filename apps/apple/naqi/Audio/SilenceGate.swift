import AVFoundation
import CoreMedia
import Foundation
import os

/// «Skip silence»: shortens every quiet stretch of interleaved f32 stereo to
/// at most `keepFrames`. The AAC writer is stamped from the count of frames it
/// was given, so dropping frames here is the whole edit.
///
/// A frame is quiet when both channels sit under `threshold` — a per-sample
/// peak test, same numbers as Android. The first `keepFrames` of
/// each quiet run stay, so a sentence keeps a natural pause and every cut lands
/// inside near-silence (no click). Every quiet run keeps its head, so a
/// non-empty input never comes out empty.
///
/// ponytail: peak gate, fixed numbers (the Android app's). Room tone peaking
/// above -45 dBFS is never cut; raise `threshold` or move to a windowed RMS if
/// real downloads show that.
struct SilenceGate {
    var threshold: Float = 0.0056   // -45 dBFS
    var keepFrames = 22_050         // 0.5 s at 44.1 kHz
    private var quietRun = 0
    private(set) var dropped = 0

    /// Copies the kept frames of `src` into `dst` (which may be `src`) and
    /// returns how many there are. The quiet run carries across calls.
    mutating func apply(_ src: UnsafePointer<Float>, frames: Int, into dst: UnsafeMutablePointer<Float>) -> Int {
        var out = 0
        for i in 0..<frames {
            let l = src[2 * i], r = src[2 * i + 1]
            quietRun = abs(l) < threshold && abs(r) < threshold ? quietRun + 1 : 0
            if quietRun <= keepFrames {
                dst[2 * out] = l
                dst[2 * out + 1] = r
                out += 1
            }
        }
        dropped += frames - out
        return out
    }
}

extension AudioPipeline {
    /// Decode `input`'s audio, drop silence past `SilenceGate.keepFrames`, and
    /// write AAC to `output`. Streamed, one decoded buffer at a time.
    static func skipSilence(_ input: URL, to output: URL,
                            isCancelled: @escaping @Sendable () -> Bool) async throws {
        let asset = AVURLAsset(url: input)
        defer { withExtendedLifetime(asset) {} }
        guard let track = try await asset.loadTracks(withMediaType: .audio).first else {
            throw MediaError.noAudioTrack
        }
        nonisolated(unsafe) let decoder = try AudioDecoder(track: track)
        try decoder.start()
        let writer = try OutputWriter(url: output)
        writer.addEncodedAudio(sampleRate: Double(Models.Demucs.sampleRate), channels: 2,
                               sourceBitrate: 192_000)
        try writer.start()
        nonisolated(unsafe) let sink = writer.audioInput!
        let format = try lpcmFormat()
        let gate = Confined(SilenceGate())
        let kept = Confined(0)
        let scratch = Confined<[Float]>([])
        do {
            try await pump(sink, label: "skip-silence") {
                if isCancelled() { throw MediaError.cancelled }
                guard let (pcm, frames) = try decoder.next() else { return false }
                if scratch.v.count < 2 * frames { scratch.v = [Float](repeating: 0, count: 2 * frames) }
                let sb: CMSampleBuffer? = try scratch.v.withUnsafeMutableBufferPointer { buf in
                    let n = gate.v.apply(pcm, frames: frames, into: buf.baseAddress!)
                    guard n > 0 else { return nil }
                    let pts = CMTime(value: CMTimeValue(kept.v), timescale: CMTimeScale(Models.Demucs.sampleRate))
                    kept.v += n
                    return try sampleBuffer(buf.baseAddress!, frames: n, pts: pts, format: format)
                }
                if let sb, !sink.append(sb) { throw MediaError.writerFailed("append audio") }
                return true
            }
            try await writer.finish()
        } catch {
            writer.cancel()
            throw error
        }
        let rate = Double(Models.Demucs.sampleRate)
        Log.audio.info("""
            skip silence: kept \(Double(kept.v) / rate, format: .fixed(precision: 2))s, \
            dropped \(Double(gate.v.dropped) / rate, format: .fixed(precision: 2))s
            """)
    }
}
