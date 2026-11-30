// The window grid, the input level, the STFT/iSTFT around the mask and the crossfade follow Musicless
// extension/grid.js and dsp.js (https://github.com/ieasybooks/musicless, commit 957acc1, MIT licence,
// copyright (c) 2026 الكتب المُيسّرة).
import Accelerate
import Foundation
import OnnxRuntimeBindings

/// The Fast music remover: Spleeter 2-stem over fixed ~11.9 s windows, keeping
/// the vocals. Same driver shape as `Demucs`: `feed` interleaved stereo 44.1 kHz,
/// `finish`, and `emit` receives exactly `framesFed` frames, soft-clipped.
///
/// Spleeter has no "other" stem, so Fast keeps voices only; sound effects survive
/// only where the gate passes a window through untouched.
///
/// The gate separates a window when it or the window before it scores
/// `MusicGate.threshold` (the "before" is Musicless' carry: music fades out
/// across a seam), or when it scores at least `Demucs.dilation2MinScore` and the
/// next window has music. Otherwise its input passes through, crossfaded like any
/// other window. Deciding window k needs window k+1's score, so input is held one
/// window ahead. Thread-confined, like `Demucs`.
final class Spleeter {
    typealias Infer = (_ magnitude: UnsafePointer<Float>, _ mask: UnsafeMutablePointer<Float>) throws -> Void

    static let nFFT = 4096
    static let hop = 1024
    static let frames = 512
    static let bins = 1024                   // the model sees 0 to ~11 kHz
    static let window = frames * hop         // 524 288 frames, ~11.9 s
    static let overlap = 2 * hop             // 46 ms linear crossfade
    static let stride = window - overlap
    private static let half = nFFT / 2
    private static let cap = stride + window
    private static let gateSlice = Demucs.seg  // what one MusicGate.score call takes
    private static let inputRMS = pow(10.0, -24.0 / 20)
    private static let maxInputGain = pow(10.0, 30.0 / 20)
    static let modelSize = 2 * frames * bins

    private let infer: Infer
    private let musicScore: Demucs.MusicScore?
    private let onChunk: (Int, Int) -> Void
    private let emit: (UnsafePointer<Float>, Int) throws -> Void
    private let totalWindows: Int

    private let inL = UnsafeMutablePointer<Float>.zeroed(cap)
    private let inR = UnsafeMutablePointer<Float>.zeroed(cap)
    private var writePos = 0
    private var endPos = Int.max
    private var off = 0

    private let winL = UnsafeMutablePointer<Float>.zeroed(window)
    private let winR = UnsafeMutablePointer<Float>.zeroed(window)
    private let tailL = UnsafeMutablePointer<Float>.zeroed(overlap)
    private let tailR = UnsafeMutablePointer<Float>.zeroed(overlap)
    private let emitBuf = UnsafeMutablePointer<Float>.zeroed(2 * stride)
    private let mono = UnsafeMutablePointer<Float>.zeroed(gateSlice)

    private static let planeSize = (frames + 1) * bins
    private let specLr = UnsafeMutablePointer<Float>.zeroed(planeSize)
    private let specLi = UnsafeMutablePointer<Float>.zeroed(planeSize)
    private let specRr = UnsafeMutablePointer<Float>.zeroed(planeSize)
    private let specRi = UnsafeMutablePointer<Float>.zeroed(planeSize)
    private let magnitude = UnsafeMutablePointer<Float>.zeroed(modelSize)
    private let mask = UnsafeMutablePointer<Float>.zeroed(modelSize)
    private let inRe = UnsafeMutablePointer<Float>.zeroed(nFFT)
    private let inIm = UnsafeMutablePointer<Float>.zeroed(nFFT)
    private let re = UnsafeMutablePointer<Float>.zeroed(nFFT)
    private let im = UnsafeMutablePointer<Float>.zeroed(nFFT)
    private let revRe = UnsafeMutablePointer<Float>.zeroed(bins)
    private let revIm = UnsafeMutablePointer<Float>.zeroed(bins)
    private let lr = UnsafeMutablePointer<Float>.zeroed(bins)
    private let li = UnsafeMutablePointer<Float>.zeroed(bins)
    private let rr = UnsafeMutablePointer<Float>.zeroed(bins)
    private let ri = UnsafeMutablePointer<Float>.zeroed(bins)
    private let forward = vDSP_DFT_zop_CreateSetup(nil, vDSP_Length(nFFT), .FORWARD)!
    private let inverse = vDSP_DFT_zop_CreateSetup(nil, vDSP_Length(nFFT), .INVERSE)!

    private static let hann: [Float] = (0..<nFFT).map { Float(0.5 - 0.5 * cos(2 * Double.pi * Double($0) / Double(nFFT))) }
    private static let fade: [Float] = (0..<overlap).map { (Float($0) + 0.5) / Float(overlap) }
    /// 1 / (N · Σ hann²) per sample: the unscaled inverse DFT's 1/N and the iSTFT's normalization in one.
    private static let invWsum: [Float] = {
        var w = [Double](repeating: 0, count: window)
        for f in 0...frames {
            for i in 0..<nFFT {
                let at = f * hop - half + i
                if at >= 0 && at < window { w[at] += Double(hann[i]) * Double(hann[i]) }
            }
        }
        return w.map { Float(1 / (Double(nFFT) * ($0 > 1e-11 ? $0 : 1))) }
    }()

    private var prevScore: Float = 0
    private var curScore: Float = -1  // not scored yet
    private var nextScore: Float = -1

    private(set) var framesFed = 0
    private(set) var emitted = 0
    private(set) var windowsDone = 0
    private(set) var skippedWindows = 0
    private(set) var nonFinite = 0
    private(set) var inferMs = 0.0
    private(set) var dspMs = 0.0
    private(set) var gateMs = 0.0

    init(estimatedFrames: Int, infer: @escaping Infer, musicScore: Demucs.MusicScore? = nil,
         onChunk: @escaping (Int, Int) -> Void = { _, _ in },
         emit: @escaping (UnsafePointer<Float>, Int) throws -> Void) {
        self.infer = infer
        self.musicScore = musicScore
        self.onChunk = onChunk
        self.emit = emit
        totalWindows = max(1, (estimatedFrames + Self.stride - 1) / Self.stride)
    }

    deinit {
        for p in [inL, inR, winL, winR, tailL, tailR, emitBuf, mono, specLr, specLi, specRr, specRi,
                  magnitude, mask, inRe, inIm, re, im, revRe, revIm, lr, li, rr, ri] { p.deallocate() }
        vDSP_DFT_DestroySetup(forward)
        vDSP_DFT_DestroySetup(inverse)
    }

    func feed(_ interleaved: UnsafePointer<Float>, frames: Int) throws {
        var src = 0
        while src < frames {
            let n = min(frames - src, off + Self.stride + Self.window - writePos)
            for i in 0..<n {
                let cell = (writePos + i) % Self.cap
                inL[cell] = interleaved[2 * (src + i)]
                inR[cell] = interleaved[2 * (src + i) + 1]
            }
            writePos += n
            src += n
            framesFed += n
            if writePos == off + Self.stride + Self.window { try processWindow() }
        }
    }

    func finish() throws {
        endPos = writePos
        while off < endPos { try processWindow() }
    }

    private var available: Int { min(writePos, endPos) }

    private func processWindow() throws {
        let k = windowsDone
        let real = min(Self.window, available - off)
        for i in 0..<Self.window {
            if i < real {
                let cell = (off + i) % Self.cap
                winL[i] = inL[cell]; winR[i] = inR[cell]
            } else { winL[i] = 0; winR[i] = 0 }
        }
        if try shouldSeparate() { try separateWindow() } else { skippedWindows += 1 }

        for i in 0..<Self.overlap {
            let rise = Self.fade[i]
            if k > 0 { winL[i] = winL[i] * rise + tailL[i]; winR[i] = winR[i] * rise + tailR[i] }
            tailL[i] = winL[Self.stride + i] * (1 - rise)
            tailR[i] = winR[Self.stride + i] * (1 - rise)
        }
        let count = min(Self.stride, available - off)
        for i in 0..<max(count, 0) {
            emitBuf[2 * i] = Demucs.softclip(finite(winL[i]))
            emitBuf[2 * i + 1] = Demucs.softclip(finite(winR[i]))
        }
        if count > 0 { try emit(emitBuf, count); emitted += count }
        off += Self.stride
        windowsDone += 1
        onChunk(windowsDone, max(totalWindows, windowsDone))
    }

    private func shouldSeparate() throws -> Bool {
        guard musicScore != nil else { return true }
        let started = ContinuousClock.now
        if curScore < 0 { curScore = try score(from: off) }
        nextScore = try score(from: off + Self.stride)
        gateMs += msSince(started)
        let t = MusicGate.threshold
        let music = curScore >= t || prevScore >= t || (curScore >= Demucs.dilation2MinScore && nextScore >= t)
        prevScore = curScore
        curScore = nextScore
        return music
    }

    /// Max gate score over the real frames of the window starting at `from`, in slices the gate accepts.
    private func score(from: Int) throws -> Float {
        guard let musicScore else { return 1 }
        let n = min(Self.window, available - from)
        if n <= 0 { return 0 }
        var best: Float = 0
        var start = 0
        while true {
            let len = min(Self.gateSlice, n - start)
            var mid: Float = 0, side: Float = 0
            for i in 0..<len {
                let cell = (from + start + i) % Self.cap
                mono[i] = 0.5 * (inL[cell] + inR[cell])
                let s = 0.5 * (inL[cell] - inR[cell])
                mid += mono[i] * mono[i]
                side += s * s
            }
            // Out-of-phase channels cancel in the fold and would score as silence: hear one channel instead.
            if side > mid { for i in 0..<len { mono[i] = inL[(from + start + i) % Self.cap] } }
            best = max(best, try musicScore(mono, len))
            if best >= MusicGate.threshold || start + len >= n { return best }
            start = max(0, min(start + Self.gateSlice, n - Self.gateSlice))
        }
    }

    private func separateWindow() throws {
        let t0 = ContinuousClock.now
        analyze()
        let t1 = ContinuousClock.now
        try infer(magnitude, mask)
        let t2 = ContinuousClock.now
        synthesize()
        inferMs += msSince(t1) - msSince(t2)
        dspMs += msSince(t0) - msSince(t1) + msSince(t2)
    }

    private func analyze() {
        var sum: Float = 0, sumR: Float = 0
        vDSP_svesq(winL, 1, &sum, vDSP_Length(Self.window))
        vDSP_svesq(winR, 1, &sumR, vDSP_Length(Self.window))
        let rms = (Double(sum + sumR) / Double(2 * Self.window)).squareRoot() + 1e-9
        var gain = Float(min(Self.maxInputGain, max(1 / Self.maxInputGain, Self.inputRMS / rms)))
        let n = Self.nFFT, nb = Self.bins, plane = Self.frames * nb
        var half: Float = 0.5, minusHalf: Float = -0.5
        Self.hann.withUnsafeBufferPointer { hp in
            let hann = hp.baseAddress!
            for f in 0...Self.frames {
                let origin = f * Self.hop - Self.half
                if origin >= 0 && origin + n <= Self.window {
                    vDSP_vmul(winL + origin, 1, hann, 1, inRe, 1, vDSP_Length(n))
                    vDSP_vmul(winR + origin, 1, hann, 1, inIm, 1, vDSP_Length(n))
                } else {
                    for i in 0..<n {
                        let at = Self.reflect(origin + i)
                        inRe[i] = winL[at] * hann[i]
                        inIm[i] = winR[at] * hann[i]
                    }
                }
                vDSP_DFT_Execute(forward, inRe, inIm, re, im)
                // Two real channels packed into one complex DFT: split them by
                // symmetry. revRe/revIm[b] = re/im[(n - b) % n].
                revRe[0] = re[0]; revIm[0] = im[0]
                (revRe + 1).update(from: re + n - nb + 1, count: nb - 1)
                (revIm + 1).update(from: im + n - nb + 1, count: nb - 1)
                vDSP_vrvrs(revRe + 1, 1, vDSP_Length(nb - 1))
                vDSP_vrvrs(revIm + 1, 1, vDSP_Length(nb - 1))
                let at = f * nb
                vDSP_vasm(re, 1, revRe, 1, &half, specLr + at, 1, vDSP_Length(nb))      // ½(re + rev re)
                vDSP_vsbsm(im, 1, revIm, 1, &half, specLi + at, 1, vDSP_Length(nb))     // ½(im − rev im)
                vDSP_vasm(im, 1, revIm, 1, &half, specRr + at, 1, vDSP_Length(nb))      // ½(im + rev im)
                vDSP_vsbsm(re, 1, revRe, 1, &minusHalf, specRi + at, 1, vDSP_Length(nb)) // −½(re − rev re)
                if f < Self.frames {
                    var l = DSPSplitComplex(realp: specLr + at, imagp: specLi + at)
                    var r = DSPSplitComplex(realp: specRr + at, imagp: specRi + at)
                    vDSP_zvabs(&l, 1, magnitude + at, 1, vDSP_Length(nb))
                    vDSP_zvabs(&r, 1, magnitude + plane + at, 1, vDSP_Length(nb))
                    vDSP_vsmul(magnitude + at, 1, &gain, magnitude + at, 1, vDSP_Length(nb))
                    vDSP_vsmul(magnitude + plane + at, 1, &gain, magnitude + plane + at, 1, vDSP_Length(nb))
                }
            }
        }
    }

    private func synthesize() {
        winL.update(repeating: 0, count: Self.window)
        winR.update(repeating: 0, count: Self.window)
        let n = Self.nFFT, nb = Self.bins, plane = Self.frames * nb
        // Bins nb ..< n - nb + 1 stay zero: only the low bins and their mirrors are ever written.
        inRe.update(repeating: 0, count: n)
        inIm.update(repeating: 0, count: n)
        Self.hann.withUnsafeBufferPointer { hp in
            let hann = hp.baseAddress!
            for f in 0...Self.frames {
                let at = f * nb, mf = min(f, Self.frames - 1) * nb
                vDSP_vmul(specLr + at, 1, mask + mf, 1, lr, 1, vDSP_Length(nb))
                vDSP_vmul(specLi + at, 1, mask + mf, 1, li, 1, vDSP_Length(nb))
                vDSP_vmul(specRr + at, 1, mask + plane + mf, 1, rr, 1, vDSP_Length(nb))
                vDSP_vmul(specRi + at, 1, mask + plane + mf, 1, ri, 1, vDSP_Length(nb))
                // W = L + iR; its mirror bin carries conj(L) + i conj(R).
                vDSP_vsub(ri, 1, lr, 1, inRe, 1, vDSP_Length(nb))   // lr − ri
                vDSP_vadd(li, 1, rr, 1, inIm, 1, vDSP_Length(nb))   // li + rr
                vDSP_vadd(lr + 1, 1, ri + 1, 1, inRe + n - nb + 1, 1, vDSP_Length(nb - 1))  // lr + ri
                vDSP_vsub(li + 1, 1, rr + 1, 1, inIm + n - nb + 1, 1, vDSP_Length(nb - 1))  // rr − li
                vDSP_vrvrs(inRe + n - nb + 1, 1, vDSP_Length(nb - 1))
                vDSP_vrvrs(inIm + n - nb + 1, 1, vDSP_Length(nb - 1))
                vDSP_DFT_Execute(inverse, inRe, inIm, re, im)
                let origin = f * Self.hop - Self.half
                if origin >= 0 && origin + n <= Self.window {
                    vDSP_vma(re, 1, hann, 1, winL + origin, 1, winL + origin, 1, vDSP_Length(n))
                    vDSP_vma(im, 1, hann, 1, winR + origin, 1, winR + origin, 1, vDSP_Length(n))
                } else {
                    for i in 0..<n {
                        let o = origin + i
                        if o < 0 || o >= Self.window { continue }
                        winL[o] += re[i] * hann[i]
                        winR[o] += im[i] * hann[i]
                    }
                }
            }
        }
        Self.invWsum.withUnsafeBufferPointer { w in
            vDSP_vmul(winL, 1, w.baseAddress!, 1, winL, 1, vDSP_Length(Self.window))
            vDSP_vmul(winR, 1, w.baseAddress!, 1, winR, 1, vDSP_Length(Self.window))
        }
    }

    private func finite(_ x: Float) -> Float {
        if x.isFinite { return x }
        nonFinite += 1
        return 0
    }

    private static func reflect(_ i: Int) -> Int { i < 0 ? -i : i >= window ? 2 * (window - 1) - i : i }
}

/// The ORT side: |X| (2, 1, 512, 1024) in, the vocal mask out, over one reused input tensor.
final class SpleeterSession {
    private let model: OrtModel
    private let data: NSMutableData
    private let value: ORTValue

    init() throws {
        model = try ModelRegistry.model(Models.Spleeter.file, compute: .cpu, threads: Ort.computeThreads)
        data = NSMutableData(length: Spleeter.modelSize * 4)!
        value = try ORTValue(tensorData: data, elementType: .float,
                             shape: [2, 1, Spleeter.frames, Spleeter.bins].map(NSNumber.init(value:)))
    }

    func run(_ magnitude: UnsafePointer<Float>, _ mask: UnsafeMutablePointer<Float>) throws {
        data.mutableBytes.copyMemory(from: magnitude, byteCount: Spleeter.modelSize * 4)
        guard let out = try model.run([Models.Spleeter.input: value])[Models.Spleeter.output]
        else { throw OrtError.outputMissing(Models.Spleeter.output) }
        let bytes = try out.tensorData()
        guard bytes.length == Spleeter.modelSize * 4 else { throw OrtError.outputMissing("spleeter mask size") }
        mask.update(from: bytes.bytes.assumingMemoryBound(to: Float.self), count: Spleeter.modelSize)
    }
}
