import SwiftUI

/// Project terms and third-party model restrictions have to be reachable from
/// the app itself, not only from the repository.
struct AboutScreen: View {
    var body: some View {
        ScrollView {
            ReadableColumn {
                VStack(alignment: .leading, spacing: Naqi.S.s5) {
                    AboutHeader()
                    NaqiCard {
                        Text(.aboutVersion(Self.shortVersion, Self.build))
                            .font(Naqi.F.bodyMedium)
                            .foregroundStyle(Naqi.C.onSurface)
                        Text(.aboutLicense)
                            .font(Naqi.F.bodySmall)
                            .foregroundStyle(Naqi.C.onSurfaceVariant)
                            .padding(.top, Naqi.S.s2)
                    }
                    // App Review expects the privacy policy to be reachable
                    // from inside the app, not only from the App Store listing.
                    // For an app that collects nothing, the whole policy fits
                    // on a card — so it is stated here rather than linked to a
                    // page that could rot.
                    VStack(alignment: .leading, spacing: 0) {
                        SectionHeader(.aboutEyebrowPrivacy)
                        NaqiCard {
                            Text(.aboutPrivacyTitle)
                                .font(Naqi.F.titleSmall)
                                .foregroundStyle(Naqi.C.onSurface)
                            Text(LinkPaste.isOffered ? .aboutPrivacyBody : .aboutPrivacyBodyShare)
                                .font(Naqi.F.bodySmall)
                                .foregroundStyle(Naqi.C.onSurfaceVariant)
                                .padding(.top, 2)
                        }
                    }
                    // Same gate as the paste field; the weekly auto-update in
                    // RootView keeps running while the card is hidden.
                    if LinkPaste.isOffered {
                        VStack(alignment: .leading, spacing: 0) {
                            SectionHeader(.aboutEyebrowDownloader)
                            YtDlpCard()
                        }
                    }
                    VStack(alignment: .leading, spacing: 0) {
                        SectionHeader(.aboutEyebrowUpdates)
                        NaqiCard {
                            Text(.aboutReleasesTitle)
                                .font(Naqi.F.titleSmall)
                                .foregroundStyle(Naqi.C.onSurface)
                            Text(.aboutReleasesDesc)
                                .font(Naqi.F.bodySmall)
                                .foregroundStyle(Naqi.C.onSurfaceVariant)
                                .padding(.top, 2)
                        }
                    }
                    VStack(alignment: .leading, spacing: 0) {
                        SectionHeader(.aboutEyebrowFeedback)
                        NaqiGroup { FeedbackCard() }
                    }
                    VStack(alignment: .leading, spacing: 0) {
                        SectionHeader(.aboutEyebrowLicenses)
                        NaqiGroup {
                            NavigationLink(value: Flow.Step.licenses) {
                                LinkRow(title: .aboutNoticesTitle, desc: .aboutNoticesDesc,
                                        symbol: "chevron.forward")
                            }
                            .buttonStyle(NaqiRowButtonStyle())
                        }
                    }
                    VStack(alignment: .leading, spacing: 0) {
                        SectionHeader(.pickDiagTitle)
                        NaqiGroup {
                            NavigationLink(value: Flow.Step.diagnostics) {
                                LinkRow(title: .diagRun, symbol: "chevron.forward")
                            }
                            .buttonStyle(NaqiRowButtonStyle())
                        }
                    }
                }
            }
            .padding(.horizontal, Naqi.S.gutter)
            .padding(.vertical, Naqi.S.s5)
        }
        .background(Naqi.C.background)
        .navigationTitle(Text(.aboutTitle))
        .naqiNavigationChrome(large: true)
    }

    static var shortVersion: String {
        Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "0"
    }
    static var build: Int32 {
        Int32(Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String ?? "") ?? 0
    }
}

/// The brand at the top of About: the mark in the app's scallop, then the
/// two names and the tagline — `Wordmark`'s content, with the mark given the
/// same solid shape the pick target wears.
private struct AboutHeader: View {
    @ScaledMetric(relativeTo: .largeTitle) private var mark: CGFloat = 52

    var body: some View {
        VStack(spacing: Naqi.S.s2) {
            ZStack {
                NaqiScallop(lobes: 12, depth: 0.05).fill(Naqi.C.selectedRow)
                NaqiMark().fill(Naqi.C.primary).frame(width: mark, height: mark)
            }
            .frame(width: mark * 1.9, height: mark * 1.9)
            .accessibilityHidden(true)
            .padding(.bottom, Naqi.S.s2)
            Text(.pickWordmarkAr)
                .font(Naqi.F.display)
                .foregroundStyle(Naqi.C.primary)
            Text(.pickWordmarkLatin)
                .font(Naqi.F.titleMedium)
                .foregroundStyle(Naqi.C.onSurfaceVariant)
            Text(.pickTagline)
                .font(Naqi.F.bodySmall)
                .foregroundStyle(Naqi.C.onSurfaceVariant)
                .padding(.top, Naqi.S.s2)
        }
        .multilineTextAlignment(.center)
        .frame(maxWidth: .infinity)
    }
}

/// A tappable About row: title over an optional description, and a trailing
/// glyph that says where the tap goes. The row's surface comes from the
/// `NaqiRowButtonStyle` of the link or button around it.
private struct LinkRow: View {
    let title: LocalizedStringResource
    var desc: LocalizedStringResource?
    let symbol: String

    var body: some View {
        HStack(spacing: Naqi.S.s3) {
            VStack(alignment: .leading, spacing: 2) {
                Text(title)
                    .font(Naqi.F.titleSmall)
                    .foregroundStyle(Naqi.C.primary)
                if let desc {
                    Text(desc)
                        .font(Naqi.F.bodySmall)
                        .foregroundStyle(Naqi.C.onSurfaceVariant)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            Image(systemName: symbol)
                .font(.footnote.weight(.semibold))
                .foregroundStyle(Naqi.C.onSurfaceVariant)
                .accessibilityHidden(true)
        }
        .padding(.horizontal, Naqi.S.s4)
        .padding(.vertical, Naqi.S.s3)
        .frame(minHeight: 56)
        .contentShape(.rect)
    }
}

/// Opens a pre-filled mail. With no mail account set up the system has nothing
/// to hand a `mailto:` to and the tap would silently do nothing, so the address
/// is copied instead and the card says so.
private struct FeedbackCard: View {
    static let address = "haitham.b.assoli@gmail.com"
    @Environment(\.openURL) private var openURL
    @State private var copied = false

    var body: some View {
        Button {
            openURL(Self.url) { accepted in
                guard !accepted else { return }
                #if os(macOS)
                NSPasteboard.general.clearContents()
                NSPasteboard.general.setString(Self.address, forType: .string)
                #else
                UIPasteboard.general.string = Self.address
                #endif
                copied = true
            }
        } label: {
            LinkRow(title: .aboutFeedbackTitle,
                    desc: copied ? .aboutFeedbackCopied(Self.address) : .aboutFeedbackDesc,
                    symbol: copied ? "doc.on.doc" : "envelope")
        }
        .buttonStyle(NaqiRowButtonStyle())
    }

    /// Version and OS go in the body so a bug report arrives with the two
    /// facts that are always asked for first. Nothing else is attached — the
    /// privacy card promises the app collects nothing, and the user sees and
    /// can delete this line before sending.
    static var url: URL {
        #if os(macOS)
        let os = "macOS"
        #else
        let os = "iOS"
        #endif
        var c = URLComponents()
        c.scheme = "mailto"
        c.path = address
        c.queryItems = [
            URLQueryItem(name: "subject", value: String(localized: .aboutFeedbackSubject)),
            URLQueryItem(name: "body", value: "\n\n—\nNaqi \(AboutScreen.shortVersion) (\(AboutScreen.build)) · \(os) \(ProcessInfo.processInfo.operatingSystemVersionString)"),
        ]
        return c.url!
    }
}

/// Weekly auto-check is fire-and-forget in RootView; this is the manual button
/// for when a link stops working before the week is up.
private struct YtDlpCard: View {
    @State private var version: String?
    @State private var status: LocalizedStringResource?
    @State private var busy = false

    var body: some View {
        NaqiCard {
            Text(.aboutYtdlpVersion(version ?? String(localized: .aboutYtdlpUnknown)))
                .font(Naqi.F.titleSmall)
                .foregroundStyle(Naqi.C.onSurface)
            Text(.aboutYtdlpDesc)
                .font(Naqi.F.bodySmall)
                .foregroundStyle(Naqi.C.onSurfaceVariant)
                .padding(.top, 2)
            Button {
                Task { await update() }
            } label: {
                Text(busy ? .aboutUpdating : .aboutUpdate)
                    .font(Naqi.F.labelLarge)
                    .frame(maxWidth: .infinity, minHeight: 44)
            }
            .buttonStyle(NaqiSecondaryButtonStyle())
            .disabled(busy)
            .padding(.top, Naqi.S.s3)
            if let status {
                Text(status)
                    .font(Naqi.F.bodySmall)
                    .foregroundStyle(Naqi.C.onSurfaceVariant)
                    .padding(.top, Naqi.S.s2)
            }
        }
        .task { version = await Downloader.version() }
    }

    private func update() async {
        busy = true
        defer { busy = false }
        do {
            version = try await Downloader.update()
            status = .aboutUpdateOk
        } catch {
            status = .aboutUpdateFailed
        }
    }
}

/// Terms for exactly the five non-Apple artifacts in this build. Links point
/// at upstream terms; Naqi's own licence cannot broaden what their owners
/// permit.
struct ThirdPartyLicensesScreen: View {
    var body: some View {
        ScrollView {
            ReadableColumn {
                VStack(alignment: .leading, spacing: Naqi.S.s4) {
                    Text(.licensesIntro)
                        .font(Naqi.F.bodyMedium)
                        .foregroundStyle(Naqi.C.onSurfaceVariant)
                        .fixedSize(horizontal: false, vertical: true)
                        .padding(.horizontal, Naqi.S.s4)

                    // One entry per artifact, one group: each its own surface.
                    NaqiGroup {
                        notice(title: .licensesYtdlpTitle,
                               terms: .licensesYtdlpTerms,
                               source: "https://github.com/yt-dlp/yt-dlp")
                        notice(title: .licensesOnnxTitle,
                               terms: .licensesOnnxTerms,
                               source: "https://github.com/microsoft/onnxruntime-swift-package-manager/tree/1.24.2")
                        notice(title: .licensesFfmpegTitle,
                               terms: .licensesFfmpegTerms,
                               source: "https://github.com/tylerjonesio/ffmpeg-kit-spm/tree/6053b0e4f8607314ff5e14e0b18fc250c0f87c9b")
                        notice(title: .licensesDemucsTitle,
                               terms: .licensesDemucsTerms,
                               source: "https://github.com/facebookresearch/demucs")
                        notice(title: .licensesNsfwTitle,
                               terms: .licensesNsfwTerms,
                               source: "https://github.com/GantMan/nsfw_model")
                        notice(title: .licensesYamnetTitle,
                               terms: .licensesYamnetTerms,
                               source: "https://github.com/tensorflow/models/tree/master/research/audioset/yamnet")
                        notice(title: .licensesInsightFaceTitle,
                               terms: .licensesInsightFaceTerms,
                               source: "https://github.com/deepinsight/insightface/tree/master/model_zoo")
                        notice(title: .licensesPersonTitle,
                               terms: .licensesPersonTerms,
                               source: "https://github.com/ultralytics/ultralytics/blob/v8.4.29/LICENSE")
                    }

                    SectionFooter(.licensesPersonalOnly)
                        .padding(.top, -Naqi.S.s4)
                }
            }
            .padding(.horizontal, Naqi.S.gutter)
            .padding(.vertical, Naqi.S.s5)
        }
        .background(Naqi.C.background)
        .navigationTitle(Text(.licensesTitle))
        .naqiNavigationChrome(large: true)
    }

    private func notice(title: LocalizedStringResource,
                        terms: LocalizedStringResource,
                        source: String) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(title)
                .font(Naqi.F.titleSmall)
                .foregroundStyle(Naqi.C.onSurface)
            Text(terms)
                .font(Naqi.F.bodySmall)
                .foregroundStyle(Naqi.C.onSurfaceVariant)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.top, 2)
            if let url = URL(string: source) {
                Link(destination: url) {
                    HStack(spacing: Naqi.S.s2) {
                        Text(.licensesSource)
                        Image(systemName: "arrow.up.right.square")
                            .accessibilityHidden(true)
                    }
                    .font(Naqi.F.labelMedium)
                    .foregroundStyle(Naqi.C.primary)
                    .frame(minHeight: 44)
                    .contentShape(.rect)
                }
                .padding(.top, Naqi.S.s1)
            }
        }
        .padding(.horizontal, Naqi.S.s4)
        .padding(.top, Naqi.S.s3)
        .padding(.bottom, Naqi.S.s1)
        .naqiRow()
    }
}

/// The M0 device-runtime panel: the only way to run the model smoke test on a
/// real phone. It stays reachable from the overflow menu and from About.
struct DeviceRuntimeView: View {
    @State private var results: [ModelSmoke.Result] = []
    @State private var running = false

    var body: some View {
        ScrollView {
            ReadableColumn {
                VStack(spacing: Naqi.S.section) {
                    NaqiGroup {
                        LabeledContent("CoreML EP", value: Ort.coreMLAvailable ? "available" : "unavailable")
                            .modifier(DiagRow())
                        LabeledContent(String(localized: .diagCores),
                                       value: "\(ProcessInfo.processInfo.activeProcessorCount)")
                            .modifier(DiagRow())
                        LabeledContent(String(localized: .diagMemory),
                                       value: ByteCountFormatter.string(
                                        fromByteCount: Int64(ProcessInfo.processInfo.physicalMemory),
                                        countStyle: .memory))
                            .modifier(DiagRow())
                    }

                    NaqiGroup {
                        ForEach(results, id: \.model) { (r: ModelSmoke.Result) in
                            VStack(alignment: .leading, spacing: 4) {
                                HStack {
                                    Image(systemName: r.ok ? "checkmark.seal.fill" : "xmark.octagon.fill")
                                        .foregroundStyle(r.ok ? Naqi.C.primary : Naqi.C.error)
                                    Text(r.model).font(Naqi.F.titleSmall)
                                    Spacer()
                                    Text(verbatim: "\(Int(r.loadMs))ms load · \(Int(r.inferMs))ms run")
                                        .font(Naqi.F.bodySmall).foregroundStyle(.secondary)
                                }
                                Text(r.error ?? r.detail)
                                    .font(Naqi.F.bodySmall)
                                    .foregroundStyle(r.ok ? AnyShapeStyle(.secondary) : AnyShapeStyle(Naqi.C.error))
                                    .fixedSize(horizontal: false, vertical: true)
                            }
                            .modifier(DiagRow())
                        }
                        if results.isEmpty {
                            Text(running ? .pickDiagRunning : .diagNotRun)
                                .foregroundStyle(.secondary)
                                .modifier(DiagRow())
                        }
                    }
                }
            }
            .padding(.horizontal, Naqi.S.gutter)
            .padding(.top, Naqi.S.s4)
            .padding(.bottom, Naqi.S.s5)
        }
        .background(Naqi.C.background)
        .navigationTitle(Text(.pickDiagTitle))
        .naqiNavigationChrome()
        .toolbar {
            Button { run() } label: { Text(running ? .pickDiagRunning : .diagRun) }
                .disabled(running)
        }
        // Deliberately NOT `.task { run() }`. The smoke loads htdemucs, whose
        // session is ~1.3 GB resident for the process lifetime — held while the
        // user is only browsing, and overlapping the first real job's use of
        // the same graph. It also made every media test suite flaky, because
        // the test host runs this view. It stays behind the button.
    }

    private func run() {
        guard !running else { return }
        running = true
        results = []
        Task.detached(priority: .userInitiated) {
            let r = ModelSmoke.runAll()
            // The panel is diagnostics, not a job: give the memory straight back.
            ModelRegistry.evict(Models.Demucs.file)
            await MainActor.run { results = r; running = false }
        }
    }
}

/// One row of the diagnostics groups: the row padding and surface.
private struct DiagRow: ViewModifier {
    func body(content: Content) -> some View {
        content
            .font(Naqi.F.bodyMedium)
            .foregroundStyle(Naqi.C.onSurface)
            .padding(.horizontal, Naqi.S.s4)
            .padding(.vertical, Naqi.S.s3)
            .frame(minHeight: 48)
            .naqiRow()
    }
}
