import SwiftUI

/// What arrived on the share intent or the pick-screen link field.
enum SharedSource: Sendable, Equatable {
    case link(String)
    case file(name: String?)
}

/// Quality + filters, matching Android `ShareSheet`. Opens immediately — a
/// network round-trip before the controls would make sharing feel like an
/// app launch. Metadata discovery happens in the queued download.
struct DownloadSheet: View {
    let shared: SharedSource
    var initialOps: FilterOps? = nil
    let onDismiss: () -> Void
    /// Quality, filters, «part of the video» (nil = all of it) and «skip silence».
    let onConfirm: (DownloadQuality, FilterOps, Job.Clip?, Bool) -> Void

    @State private var quality: DownloadQuality = .loadLastUsed()
    @State private var ops: FilterOps = .loadLastUsed()
    /// Whole seconds, rounded up; nil until the link's metadata arrives.
    @State private var durationSec: Int?
    /// The lookup finished. Without a length by then (a direct file link)
    /// there is nothing to pick a range in, so the row goes away.
    @State private var lookedUp = false
    @State private var clipOn = false
    @State private var clipStart = 0.0
    @State private var clipEnd = 0.0
    @AppStorage("naqi.skipSilence") private var skipSilence = false

    private var isLink: Bool {
        if case .link = shared { true } else { false }
    }
    private var audioOnly: Bool { isLink && quality == .audio }
    /// Only a range that is not the whole thing is a clip. The end thumb at
    /// the max means "to the end": the cut clamps it to the file.
    private var clip: Job.Clip? {
        guard clipOn, let durationSec else { return nil }
        let start = Int(clipStart), end = Int(clipEnd)
        return start == 0 && end >= durationSec ? nil : Job.Clip(start: start, end: end)
    }
    /// The switch is on but the length is not known yet: starting now would
    /// silently fetch and filter the whole video.
    private var clipPending: Bool { clipOn && durationSec == nil }
    private var effectiveOps: FilterOps {
        var o = ops
        if audioOnly { o.fit(hasVideo: false) }
        return o
    }

    var body: some View {
        VStack(spacing: 0) {
            Capsule()
                .fill(Naqi.C.outlineVariant)
                .frame(width: 36, height: 4)
                .padding(.top, Naqi.S.s2)
                .padding(.bottom, Naqi.S.s4)

            // Scrolls so the clip sliders fit at the medium detent; the
            // actions stay pinned under it.
            ScrollView {
                VStack(spacing: 0) {
                    header
                    if isLink {
                        qualityRow
                            .padding(.top, Naqi.S.s5)
                        if !lookedUp || durationSec != nil {
                            clipCard
                                .padding(.top, Naqi.S.s3)
                        }
                    }
                    ProcessingModeSection(selection: $ops.processingMode)
                        .padding(.top, Naqi.S.s5)
                    SectionHeader(.shareEyebrowFilters)
                        .padding(.top, Naqi.S.s5)
                    filters
                }
                .padding(.bottom, Naqi.S.s5)
            }
            .scrollBounceBehavior(.basedOnSize)
            actions
        }
        .padding(.horizontal, Naqi.S.gutter)
        .padding(.bottom, Naqi.S.s5)
        .background(Naqi.C.background)
        .onAppear {
            if let initialOps {
                ops.removeMusic = initialOps.removeMusic
                ops.censor = initialOps.censor
                ops.who = initialOps.who
                ops.processingMode = initialOps.processingMode
            }
        }
        .task {
            defer { withAnimation(Naqi.spring) { lookedUp = true } }
            // NativeExtract caches this for an hour, so the queued download
            // that follows does not extract twice.
            guard case .link(let url) = shared,
                  let d = try? await Downloader.extract(url).durationSec, d >= 2 else { return }
            durationSec = Int(d.rounded(.up))
            clipEnd = Double(durationSec!)
        }
    }

    /// «Part of the video»: a switch, then a start and an end slider in whole
    /// seconds, at least one second apart. Disabled until the length is known.
    private var clipCard: some View {
        NaqiCard(padding: 0) {
            ToggleTile(icon: .range, title: .shareClipTitle,
                       desc: durationSec == nil ? .shareClipWaiting : .shareClipDesc,
                       id: "clip.toggle", isOn: $clipOn)
                .disabled(!clipOn && durationSec == nil)
                .opacity(!clipOn && durationSec == nil ? 0.45 : 1)
            if clipOn, let durationSec {
                NaqiRowDivider()
                VStack(spacing: Naqi.S.s2) {
                    clipSlider(.shareClipStart, value: $clipStart, in: 0...Double(durationSec - 1), id: "clip.start")
                        .onChange(of: clipStart) { if clipEnd < clipStart + 1 { clipEnd = clipStart + 1 } }
                    clipSlider(.shareClipEnd, value: $clipEnd, in: 1...Double(durationSec), id: "clip.end")
                        .onChange(of: clipEnd) { if clipStart > clipEnd - 1 { clipStart = clipEnd - 1 } }
                    HStack {
                        Text(.shareClipLength)
                        Spacer()
                        Text(Self.time(Int(clipEnd - clipStart)))
                            .monospacedDigit()
                    }
                    .font(Naqi.F.bodySmall)
                    .foregroundStyle(Naqi.C.onSurfaceVariant)
                }
                .padding(.horizontal, Naqi.S.s4)
                .padding(.vertical, Naqi.S.s3)
            }
        }
        .animation(Naqi.spring, value: clipOn)
    }

    private func clipSlider(_ label: LocalizedStringResource, value: Binding<Double>,
                            in range: ClosedRange<Double>, id: String) -> some View {
        VStack(spacing: 0) {
            HStack {
                Text(label)
                Spacer()
                Text(Self.time(Int(value.wrappedValue))).monospacedDigit()
            }
            .font(Naqi.F.labelMedium)
            .foregroundStyle(Naqi.C.onSurface)
            Slider(value: value, in: range, step: 1)
                .tint(Naqi.C.primary)
                .accessibilityLabel(Text(label))
                .accessibilityValue(Text(Self.time(Int(value.wrappedValue))))
                .accessibilityIdentifier(id)
        }
    }

    static func time(_ seconds: Int) -> String {
        Duration.seconds(seconds).formatted(.time(pattern: seconds >= 3600 ? .hourMinuteSecond : .minuteSecond))
    }

    private var header: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title)
                .font(Naqi.F.titleMedium)
                .foregroundStyle(Naqi.C.onSurface)
                .lineLimit(2)
            if case .link(let url) = shared, let host = URL(string: url)?.host {
                Text(host.replacingOccurrences(of: "www.", with: ""))
                    .font(Naqi.F.bodySmall)
                    .foregroundStyle(Naqi.C.onSurfaceVariant)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private var title: String {
        switch shared {
        case .file(let name): name ?? String(localized: .shareUntitled)
        case .link: String(localized: .shareUntitled)
        }
    }

    private var qualityRow: some View {
        VStack(alignment: .leading, spacing: Naqi.S.s2) {
            SectionHeader(.shareEyebrowQuality)
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 0) {
                    ForEach(DownloadQuality.allCases, id: \.self) { q in
                        Button {
                            withAnimation(Naqi.spring) { quality = q }
                        } label: {
                            HStack(spacing: 4) {
                                if quality == q {
                                    Image(systemName: "checkmark")
                                        .font(.caption.bold())
                                }
                                Text(q.label)
                            }
                            .font(Naqi.F.labelMedium)
                            .foregroundStyle(quality == q ? Naqi.C.onPrimary : Naqi.C.onSurface)
                            .padding(.horizontal, Naqi.S.s3)
                            .padding(.vertical, Naqi.S.s2)
                            .frame(minWidth: 72, minHeight: 36)
                            .background(quality == q ? Naqi.C.primary : Color.clear,
                                        in: .rect)
                        }
                        .buttonStyle(.plain)
                        .accessibilityAddTraits(quality == q ? [.isButton, .isSelected] : .isButton)
                        .accessibilityIdentifier("quality.\(q.rawValue)")
                    }
                }
                .background(Naqi.C.surfaceContainer, in: .capsule)
                .overlay(Capsule().strokeBorder(Naqi.C.outlineVariant, lineWidth: Naqi.Border.hairline))
                .clipShape(.capsule)
            }
        }
    }

    private var filters: some View {
        NaqiCard(padding: 0) {
            ToggleTile(icon: .musicOff, title: .pickOpMusicTitle, isOn: $ops.removeMusic)
            NaqiRowDivider()
            ToggleTile(icon: .shield, title: .pickOpFacesTitle, isOn: Binding(
                get: { audioOnly ? false : ops.censor },
                set: { ops.censor = $0 }
            ))
                .disabled(audioOnly)
                .opacity(audioOnly ? 0.45 : 1)
            if audioOnly {
                NaqiRowDivider()
                ToggleTile(icon: .skipSilence, title: .shareSkipSilenceTitle,
                           desc: .shareSkipSilenceDesc, id: "skip.toggle", isOn: $skipSilence)
            }
        }
        .animation(Naqi.spring, value: audioOnly)
    }

    private var actions: some View {
        HStack(spacing: Naqi.S.s3) {
            Button(action: onDismiss) {
                Text(.actionCancel)
                    .font(Naqi.F.labelLarge)
                    .foregroundStyle(Naqi.C.primary)
                    .frame(minHeight: 52)
            }
            .buttonStyle(.plain)
            Button {
                var next = effectiveOps
                if audioOnly { next.censor = false }
                guard !clipPending else { return }
                onConfirm(quality, next, clip, audioOnly && skipSilence)
            } label: {
                Text(isLink ? .actionDownload : .actionFilter)
                    .font(Naqi.F.labelLarge)
                    .frame(maxWidth: .infinity, minHeight: 52)
            }
            .buttonStyle(NaqiPrimaryButtonStyle(enabled: (isLink || effectiveOps.isValid) && !clipPending))
            .disabled((!isLink && !effectiveOps.isValid) || clipPending)
            .accessibilityIdentifier("action.download")
        }
    }
}

extension DownloadQuality {
    var label: LocalizedStringResource {
        switch self {
        case .best: .shareQualityBest
        case .p1080: .shareQuality1080
        case .p720: .shareQuality720
        case .p480: .shareQuality480
        case .audio: .shareQualityAudio
        }
    }
}

#Preview {
    DownloadSheet(shared: .link("https://youtu.be/dQw4w9WgXcQ"),
                  onDismiss: {}, onConfirm: { _, _, _, _ in })
}
