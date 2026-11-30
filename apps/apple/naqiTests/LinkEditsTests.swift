import AVFoundation
import Foundation
import Testing
@testable import naqi

/// «Skip silence» and «part of the video» on link jobs.
@Suite("Link edits", .serialized)
struct LinkEditsTests {

    @Test("the gate keeps the first keepFrames of each quiet run, across buffers")
    func gate() {
        var gate = SilenceGate(threshold: 0.01, keepFrames: 10)
        // 5 loud, 100 quiet, 5 loud → 5 + 10 + 5.
        var buf = [Float](repeating: 0, count: 2 * 110)
        for i in 0..<110 where i < 5 || i >= 105 { buf[2 * i] = 0.5; buf[2 * i + 1] = 0.5 }
        let n = buf.withUnsafeMutableBufferPointer { gate.apply($0.baseAddress!, frames: 110, into: $0.baseAddress!) }
        #expect(n == 20)
        #expect(gate.dropped == 90)
        #expect((0..<n).map { buf[2 * $0] } == Array(repeating: 0.5, count: 5) + Array(repeating: 0, count: 10)
                + Array(repeating: 0.5, count: 5))
        // A 30-frame silence in three batches: only the first 10 frames survive.
        var quiet = [Float](repeating: 0, count: 20)
        var out = [Float](repeating: 0, count: 20)
        var gate2 = SilenceGate(threshold: 0.01, keepFrames: 10)
        let kept = (0..<3).map { _ in
            quiet.withUnsafeMutableBufferPointer { q in
                out.withUnsafeMutableBufferPointer { gate2.apply(q.baseAddress!, frames: 10, into: $0.baseAddress!) }
            }
        }
        #expect(kept == [10, 0, 0])
        // One channel above the threshold is sound.
        var one: [Float] = [0, 0.2]
        #expect(one.withUnsafeMutableBufferPointer { gate2.apply($0.baseAddress!, frames: 1, into: $0.baseAddress!) } == 1)
    }

    @Test("skip silence shortens a 3 s pause to half a second")
    func skipSilenceEncodes() async throws {
        let rate = 44_100.0
        let src = Fixtures.scratch("skip-src.m4a")
        let format = try #require(AVAudioFormat(standardFormatWithSampleRate: rate, channels: 1))
        let frames = AVAudioFrameCount(rate * 5)
        let buffer = try #require(AVAudioPCMBuffer(pcmFormat: format, frameCapacity: frames))
        buffer.frameLength = frames
        let s = try #require(buffer.floatChannelData?[0])
        for i in 0..<Int(frames) {
            let t = Double(i) / rate
            s[i] = t < 1 || t >= 4 ? 0.25 * sinf(2 * .pi * 440 * Float(t)) : 0
        }
        // Scoped: AVAudioFile finishes the container only when it is released.
        do {
            let file = try AVAudioFile(forWriting: src, settings: [
                AVFormatIDKey: kAudioFormatMPEG4AAC, AVSampleRateKey: rate, AVNumberOfChannelsKey: 1,
            ])
            try file.write(from: buffer)
        }
        let out = Fixtures.scratch("skip-out.m4a")
        try await AudioPipeline.skipSilence(src, to: out, isCancelled: { false })
        let seconds = try await AVURLAsset(url: out).load(.duration).seconds
        // 1 s + 0.5 s + 1 s; AAC padding and the tone's own edges add a little.
        #expect(abs(seconds - 2.5) < 0.15, "got \(seconds) s")
    }

    @Test("a clip is cut on the requested seconds, re-encoded")
    func clipCutsExactly() async throws {
        let src = try #require(Fixtures.qaVideo)
        let out = Fixtures.scratch("clip-1-3.mp4")
        try await Remux.clip(src, range: CMTimeRange(start: CMTime(value: 1, timescale: 1),
                                                     end: CMTime(value: 3, timescale: 1)),
                             audioOnly: false, to: out)
        let asset = AVURLAsset(url: out)
        #expect(abs(try await asset.load(.duration).seconds - 2) < 0.1)
        let video = try #require(try await asset.loadTracks(withMediaType: .video).first)
        // Re-encoded from the cut: the first sample sits at zero, nothing hidden before it.
        #expect(try await video.load(.timeRange).start.seconds.magnitude < 0.05)
    }

    @Test("edits extend the checkpoint key only when set, and old queue rows decode")
    func editsKey() throws {
        let plain = Job.captureLink("https://example.com/v", quality: .best, ops: FilterOps(),
                                    destination: .photos)
        #expect(plain.editsKey == nil)
        let clipped = Job.captureLink("https://example.com/v", quality: .best, ops: FilterOps(),
                                      destination: .photos, clip: Job.Clip(start: 5, end: 11))
        #expect(clipped.editsKey == "clip-5-11")
        // Skip silence only exists on audio-only jobs.
        #expect(Job.captureLink("https://example.com/v", quality: .best, ops: FilterOps(),
                                destination: .photos, skipSilence: true).skipSilence == nil)
        #expect(Job.captureLink("https://example.com/v", quality: .audio, ops: FilterOps(),
                                destination: .photos, skipSilence: true).editsKey == "skip")
        #expect(Checkpoint.key(source: plain.source, ops: plain.ops, edits: plain.editsKey)
                == Checkpoint.key(source: plain.source, ops: plain.ops))
        #expect(Checkpoint.key(source: clipped.source, ops: clipped.ops, edits: clipped.editsKey)
                != Checkpoint.key(source: plain.source, ops: plain.ops))

        var json = try JSONSerialization.jsonObject(with: JSONEncoder().encode(plain)) as! [String: Any]
        json.removeValue(forKey: "clip")
        json.removeValue(forKey: "skipSilence")
        let old = try JSONDecoder().decode(Job.self, from: JSONSerialization.data(withJSONObject: json))
        #expect(old.clip == nil && old.skipSilence == nil)
    }
}
