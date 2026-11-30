#if os(iOS)
import SwiftUI

/// The animated half of the launch screen. iOS only shows a static launch
/// screen, and Naqi's is just the page colour (`LaunchBackground`), so this
/// starts on that same colour and the hand-off cannot be seen.
///
/// The bowl of ن is written from right to left, the way the letter is, then
/// its dot lands as a play triangle; the mark lifts and the page fades onto
/// the app. 1.1 s in all, the same timeline as Android's
/// `splash_mark_animated.xml`. The app is already live underneath, so nothing
/// waits on it but the eye.
struct SplashView: View {
    let onFinish: () -> Void

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var drawn: CGFloat = 0
    @State private var dotIn = false
    @State private var leaving = false

    var body: some View {
        ZStack {
            Naqi.C.background
            ZStack {
                SplashBowl(drawn: drawn).fill(Naqi.C.primary)
                SplashDot().fill(Naqi.C.primary)
                    .rotationEffect(.degrees(dotIn ? 0 : -90), anchor: Self.dotAnchor)
                    .scaleEffect(dotIn ? 1 : 0.001, anchor: Self.dotAnchor)
            }
            .aspectRatio(NaqiMark.ink.width / NaqiMark.ink.height, contentMode: .fit)
            .frame(height: 120)
            .scaleEffect(leaving ? 1.12 : 1)
        }
        .ignoresSafeArea()
        .opacity(leaving ? 0 : 1)
        .allowsHitTesting(!leaving)
        .accessibilityHidden(true)
        .task { await play() }
    }

    /// The triangle's centroid as a point in the frame. The frame has the
    /// ink's aspect ratio, so this is exact.
    private static let dotAnchor = UnitPoint(
        x: (NaqiMark.dotCentre.x - NaqiMark.ink.minX) / NaqiMark.ink.width,
        y: (NaqiMark.dotCentre.y - NaqiMark.ink.minY) / NaqiMark.ink.height)

    private func play() async {
        if reduceMotion {
            // The finished mark and a plain fade: no drawing, nothing spins.
            drawn = 1
            dotIn = true
            try? await Task.sleep(for: .milliseconds(400))
            withAnimation(.easeOut(duration: 0.2)) { leaving = true }
            try? await Task.sleep(for: .milliseconds(200))
            onFinish()
            return
        }
        try? await Task.sleep(for: .milliseconds(100))
        // fast_out_slow_in, as on Android.
        withAnimation(.timingCurve(0.4, 0, 0.2, 1, duration: 0.48)) { drawn = 1 }
        try? await Task.sleep(for: .milliseconds(340))
        withAnimation(.spring(duration: 0.4, bounce: 0.45)) { dotIn = true }
        try? await Task.sleep(for: .milliseconds(380))
        withAnimation(.timingCurve(0.3, 0, 0.8, 0.15, duration: 0.28)) { leaving = true }
        try? await Task.sleep(for: .milliseconds(280))
        onFinish()
    }
}

/// Mounts `SplashView` once per window and takes it out of the hierarchy when
/// it has played.
struct LaunchSplash: View {
    @State private var done = Self.skip

    var body: some View {
        if !done { SplashView { done = true } }
    }

    /// The screenshot harness poses a screen at launch; a splash over it would
    /// be what gets captured.
    private static var skip: Bool {
        #if DEBUG
        CommandLine.arguments.contains("-naqiScreen")
        #else
        false
        #endif
    }
}

private struct SplashBowl: Shape {
    var drawn: CGFloat
    var animatableData: CGFloat {
        get { drawn }
        set { drawn = newValue }
    }
    var layoutDirectionBehavior: LayoutDirectionBehavior { .fixed }

    func path(in rect: CGRect) -> Path {
        NaqiMark.bowl(drawn: drawn).applying(NaqiMark.fit(in: rect))
    }
}

private struct SplashDot: Shape {
    var layoutDirectionBehavior: LayoutDirectionBehavior { .fixed }

    func path(in rect: CGRect) -> Path {
        NaqiMark.dot.applying(NaqiMark.fit(in: rect))
    }
}
#endif
