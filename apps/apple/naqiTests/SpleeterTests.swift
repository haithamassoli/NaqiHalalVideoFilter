import Foundation
import Testing
@testable import naqi

/// The Fast driver with fake masks (never ORT): reconstruction, the gate's
/// window decisions, and exact output length.
@Suite("Spleeter")
struct SpleeterTests {
    private let s = Spleeter.stride

    /// Stereo sines below the model's 11 kHz band, so a mask of 1 gives the input back.
    private func tone(_ frames: Int, level: (Int) -> Float = { _ in 1 }) -> [Float] {
        (0..<(2 * frames)).map { i in
            let f = i / 2, t = Double(f) / 44_100
            let x = i % 2 == 0 ? 0.3 * sin(2 * .pi * 440 * t) : 0.2 * sin(2 * .pi * 1_250 * t + 1)
            return Float(x) * level(f)
        }
    }

    private func run(_ input: [Float], batch: Int = 4_410, mask: Float = 1,
                     score: Demucs.MusicScore? = nil) throws -> (out: [Float], sep: Spleeter, inferred: Int) {
        var out: [Float] = []
        var inferred = 0
        let frames = input.count / 2
        let sep = Spleeter(estimatedFrames: frames, infer: { _, m in
            inferred += 1
            m.update(repeating: mask, count: Spleeter.modelSize)
        }, musicScore: score, emit: { p, n in out.append(contentsOf: UnsafeBufferPointer(start: p, count: 2 * n)) })
        try input.withUnsafeBufferPointer { b in
            var at = 0
            while at < frames {
                let n = min(batch, frames - at)
                try sep.feed(b.baseAddress! + 2 * at, frames: n)
                at += n
            }
        }
        try sep.finish()
        return (out, sep, inferred)
    }

    @Test("A unit mask reconstructs in-band input, every frame, nothing more")
    func unitMask() throws {
        let x = tone(3 * s + 12_345)
        let r = try run(x)
        #expect(r.out.count == x.count)
        #expect(r.inferred == 4)
        var sig = 0.0, err = 0.0
        for i in x.indices { sig += Double(x[i] * x[i]); err += Double((x[i] - r.out[i]) * (x[i] - r.out[i])) }
        #expect(10 * log10(sig / err) > 60)
    }

    @Test("Music-free windows pass through and are never inferred")
    func passthrough() throws {
        let x = tone(3 * s + 5)
        let r = try run(x, mask: 0, score: { _, _ in 0 })
        #expect(r.inferred == 0)
        #expect(r.sep.skippedWindows == 4)
        #expect(r.out.count == x.count)
        #expect(zip(x, r.out).allSatisfy { abs($0 - $1) < 1e-6 })
    }

    @Test("Music, its quiet lead-in and the window after it are separated")
    func gateDecisions() throws {
        // Loud in window 3 (music), a little louder in part of window 2 (unsure lead-in).
        let x = tone(5 * s + 10_000) { f in
            if (3 * s + 10_000)..<(3 * s + 200_000) ~= f { return 4 }
            if (2 * s + 100_000)..<(2 * s + 110_000) ~= f { return 1.2 }
            return 0.5
        }
        let r = try run(x, mask: 0, score: { mono, n in
            var peak: Float = 0
            for i in 0..<n { peak = max(peak, abs(mono[i])) }
            return peak > 0.5 ? 0.9 : peak > 0.15 ? 0.05 : 0
        })
        #expect(r.out.count == x.count)
        #expect(r.inferred == 3)
        #expect(r.sep.skippedWindows == 3)
        // Each window's interior, clear of the crossfades: silenced iff separated.
        let frames = x.count / 2
        for k in 0...5 {
            for f in stride(from: k * s + 4_096, to: min((k + 1) * s, frames) - 1, by: 997) {
                for c in 0...1 {
                    if (2...4).contains(k) { #expect(r.out[2 * f + c] == 0, "window \(k) frame \(f)") }
                    else { #expect(r.out[2 * f + c] == x[2 * f + c], "window \(k) frame \(f)") }
                }
            }
        }
    }

    @Test("Out-of-phase stereo is not folded to silence before the gate")
    func outOfPhase() throws {
        let frames = s + 1_000
        // Loud right, an inverted copy at -0.3 on the left (fold 0.25): only the right channel can trip the fake gate.
        let x: [Float] = (0..<(2 * frames)).map { i in
            let v = Float(sin(2 * .pi * 440 * Double(i / 2) / 44_100))
            return i % 2 == 0 ? -0.3 * v : 0.8 * v
        }
        let r = try run(x, mask: 0, score: { mono, n in
            for i in 0..<n where abs(mono[i]) > 0.5 { return 0.9 }
            return 0
        })
        #expect(r.inferred == 2)
    }
}
