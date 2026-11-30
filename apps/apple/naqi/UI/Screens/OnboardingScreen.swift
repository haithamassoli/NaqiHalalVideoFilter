import SwiftUI

/// First launch only: language, what the app does, then the two choices that
/// matter — blur and music — written straight into `flow.ops`, so the first
/// video opens with them. Everything finer (strictness, whole frame, stems,
/// destination) stays on Options, where there is a video to apply it to.
struct OnboardingScreen: View {
    @Bindable var flow: Flow
    @Binding var language: String
    let finish: () -> Void

    @State private var step = 0
    private let steps = 5

    var body: some View {
        ScrollView {
            ReadableColumn {
                page
                    .id(step)
                    .transition(.asymmetric(insertion: .move(edge: .trailing).combined(with: .opacity),
                                            removal: .opacity))
            }
            .padding(.horizontal, Naqi.S.gutter)
            .padding(.bottom, Naqi.S.s5)
        }
        .scrollBounceBehavior(.basedOnSize)
        .onboardingTopBar { topBar }
        .naqiBottomBar {
            NaqiBottomAction(title: step == steps - 1 ? .onbGetStarted : .actionContinue,
                             id: "onb.next",
                             action: next) { dots }
        }
        .background(Naqi.C.background)
        .sensoryFeedback(.selection, trigger: step)
    }

    private func next() {
        if step == steps - 1 { finish() } else { withAnimation(.smooth) { step += 1 } }
    }

    private var topBar: some View {
        HStack {
            if step > 0 {
                backButton
                    .accessibilityLabel(Text(.actionBack))
                    .transition(.opacity)
            }
            Spacer()
        }
        .padding(.horizontal, Naqi.S.s3)
        .frame(height: 52)
    }

    /// A floating control in the top bar: a Liquid Glass circle where the
    /// system has it, the plain jade chevron before that.
    @ViewBuilder private var backButton: some View {
        let back = { withAnimation(.smooth) { step -= 1 } }
        if #available(iOS 26, macOS 26, *) {
            Button(action: back) {
                Image(systemName: "chevron.backward")
                    .font(.body.weight(.semibold))
                    .frame(width: 32, height: 32)
            }
            .buttonStyle(.glass)
            .buttonBorderShape(.circle)
        } else {
            Button(action: back) {
                Image(systemName: "chevron.backward")
                    .font(.body.weight(.semibold))
                    .foregroundStyle(Naqi.C.primary)
                    .frame(width: 44, height: 44)
                    .contentShape(.rect)
            }
            .buttonStyle(.plain)
        }
    }

    private var dots: some View {
        HStack(spacing: Naqi.S.s2) {
            ForEach(0..<steps, id: \.self) { i in
                Capsule()
                    .fill(i == step ? Naqi.C.primary : Naqi.C.outlineVariant)
                    .frame(width: i == step ? 22 : 7, height: 7)
            }
        }
        .animation(Naqi.spring, value: step)
        .padding(.bottom, Naqi.S.s2)
        .accessibilityHidden(true)
    }

    @ViewBuilder private var page: some View {
        switch step {
        case 0: languagePage
        case 1:
            Page(image: "OnboardingImport", lobes: 9, title: .onbWelcomeTitle, text: .onbWelcomeBody) {
                NaqiGroup {
                    Feature(icon: .shield, lobes: 6, text: .onbFeatBlur)
                    Feature(icon: .musicOff, lobes: 8, text: .onbFeatMusic)
                    Feature(icon: .check, lobes: 10, text: .onbFeatPrivate)
                }
            }
        case 2:
            Page(image: "OnboardingPrivacy", lobes: 7, title: .onbBlurTitle, text: .onbBlurBody) {
                NaqiGroup {
                    ToggleTile(icon: .shield, title: .pickOpFacesTitle, desc: .pickOpFacesDescOff,
                               id: "onb.censor", isOn: $flow.ops.censor)
                    if flow.ops.censor {
                        WhoRow(flow: flow)
                        CensorStyleRow(flow: flow)
                    }
                }
            }
        case 3:
            Page(image: "OnboardingMusic", lobes: 6, title: .onbMusicTitle, text: .onbMusicBody) {
                NaqiGroup {
                    ToggleTile(icon: .musicOff, title: .pickOpMusicTitle, desc: .pickOpMusicDesc,
                               id: "onb.music", isOn: $flow.ops.removeMusic)
                }
            }
        default:
            Page(image: "OnboardingReady", lobes: 12, title: .onbReadyTitle, text: .onbReadyBody) {
                TrustSeal()
            }
        }
    }

    /// Written before anything is translated, so both names are shown in their
    /// own script and the title carries both languages.
    private var languagePage: some View {
        VStack(spacing: Naqi.S.s5) {
            ZStack {
                ScallopBackdrop(lobes: 10)
                NaqiMark().fill(Naqi.C.primary)
                    .frame(width: 72, height: 72)
            }
            .frame(width: 136, height: 136)
            .padding(.top, Naqi.S.s5)
            .accessibilityHidden(true)
            VStack(spacing: Naqi.S.s2) {
                Text(verbatim: "نقي · Naqi")
                    .font(Naqi.F.display)
                    .foregroundStyle(Naqi.C.onSurface)
                Text(verbatim: "اختر اللغة · Choose your language")
                    .font(Naqi.F.bodyMedium)
                    .foregroundStyle(Naqi.C.onSurfaceVariant)
            }
            .multilineTextAlignment(.center)
            LanguagePicker(language: $language)
        }
    }
}

/// Both names in their own script, on onboarding and in Settings. A pick
/// re-renders this session through the environment and fades into it.
struct LanguagePicker: View {
    @Binding var language: String

    var body: some View {
        NaqiGroup {
            ForEach(AppLanguage.all, id: \.code) { lang in
                // ponytail: the name is its own key; the catalog has no
                // entry, so it resolves to itself in every language.
                SelectRow(title: LocalizedStringResource(stringLiteral: lang.name),
                          isSelected: language == lang.code, id: "onb.lang.\(lang.code)") {
                    guard language != lang.code else { return }
                    crossfade { language = lang.code }
                    AppLanguage.save(lang.code)
                }
            }
        }
    }
}

/// One tour page: picture, headline, one sentence, then whatever it asks.
private struct Page<Content: View>: View {
    let image: String
    /// Each page's scallop has its own lobe count, so the backdrop changes
    /// shape from page to page along with the picture.
    let lobes: Int
    let title: LocalizedStringResource
    let text: LocalizedStringResource
    @ViewBuilder var content: Content

    var body: some View {
        VStack(spacing: Naqi.S.s4) {
            ZStack {
                ScallopBackdrop(lobes: lobes)
                    .padding(Naqi.S.s3)
                Image(image)
                    .resizable()
                    .scaledToFit()
            }
            .frame(width: 196, height: 196)
            .accessibilityHidden(true)
            VStack(spacing: Naqi.S.s2) {
                Text(title)
                    .font(Naqi.F.titleLarge)
                    .foregroundStyle(Naqi.C.onSurface)
                Text(text)
                    .font(Naqi.F.bodyMedium)
                    .foregroundStyle(Naqi.C.onSurfaceVariant)
                    .fixedSize(horizontal: false, vertical: true)
            }
            .multilineTextAlignment(.center)
            content.padding(.top, Naqi.S.s2)
        }
    }
}

private struct Feature: View {
    let icon: NaqiIcon.Glyph
    let lobes: Int
    let text: LocalizedStringResource

    var body: some View {
        HStack(spacing: Naqi.S.s3) {
            NaqiIcon(icon).fill(Naqi.C.primary)
                .frame(width: 22, height: 22)
                .padding(12)
                .background(NaqiScallop(lobes: lobes, depth: 0.08).fill(Naqi.C.selectedRow))
                .accessibilityHidden(true)
            Text(text)
                .font(Naqi.F.titleSmall)
                .foregroundStyle(Naqi.C.onSurface)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(.horizontal, Naqi.S.s4)
        .padding(.vertical, Naqi.S.s3)
        .naqiRow()
    }
}

/// The solid scallop behind a page's picture or the mark: it turns into place
/// as the page arrives — the tour's one bit of play — and simply sits there
/// with Reduce Motion on.
private struct ScallopBackdrop: View {
    let lobes: Int
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var settled = false

    var body: some View {
        NaqiScallop(lobes: lobes)
            .fill(Naqi.C.selectedRow)
            .rotationEffect(.degrees(settled || reduceMotion ? 0 : -40))
            .scaleEffect(settled || reduceMotion ? 1 : 0.85)
            .onAppear { withAnimation(Naqi.spring) { settled = true } }
    }
}

private extension View {
    /// Pins the back button to the top: a safe-area bar over the scroll-edge
    /// effect on iOS 26 and macOS 26, a solid inset on the page colour before.
    @ViewBuilder
    func onboardingTopBar<Bar: View>(@ViewBuilder _ bar: () -> Bar) -> some View {
        if #available(iOS 26, macOS 26, *) {
            safeAreaBar(edge: .top, content: bar)
        } else {
            safeAreaInset(edge: .top, spacing: 0) { bar().background(Naqi.C.background) }
        }
    }
}

/// The app's two localizations. The choice is written where iOS keeps the
/// per-app language, so it holds on the next launch and Settings › Naqi ›
/// Language shows (and can change) it.
enum AppLanguage {
    static let all = [(code: "ar", name: "العربية"), (code: "en", name: "English")]

    static var current: String {
        Bundle.main.preferredLocalizations.first.flatMap { code in all.first { $0.code == code }?.code } ?? "en"
    }

    static func save(_ code: String) {
        UserDefaults.standard.set([code], forKey: "AppleLanguages")
    }
}
