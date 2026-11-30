import SwiftUI

/// Quality + filters, matching Android `ShareSheet`. Opens immediately — a
/// network round-trip before the controls would make sharing feel like an
/// app launch. Metadata discovery happens in the queued download.
struct DownloadSheet: View {
    /// The link typed or pasted into the pick screen's field.
    let url: String
    var initialOps: FilterOps? = nil
    let onDismiss: () -> Void
    /// Quality, filters, «part of the video» (nil = all of it) and «skip silence».
    let onConfirm: (DownloadQuality, FilterOps, Job.Clip?, Bool) -> Void

    @State private var quality: DownloadQuality = .loadLastUsed()
    @State private var ops: FilterOps = .loadLastUsed()
    /// Whole seconds, rounded down, so every range the sliders offer exists
    /// in the file; nil until the link's metadata arrives.
    @State private var durationSec: Int?
    /// The lookup finished. Without a length by then (a direct file link)
    /// there is nothing to pick a range in, so the row goes away.
    @State private var lookedUp = false
    @State private var clipOn = false
    @State private var clipStart = 0.0
    @State private var clipEnd = 0.0
    @AppStorage("naqi.skipSilence") private var skipSilence = false

    private var audioOnly: Bool { quality == .audio }
    /// Only a range that is not the whole thing is a clip. The end thumb at
    /// the max means "to the end", fractional second included: the cut clamps
    /// the rounded-up end to the file.
    private var clip: Job.Clip? {
        guard clipOn, let durationSec else { return nil }
        let start = Int(clipStart), end = Int(clipEnd)
        if start == 0 && end >= durationSec { return nil }
        return Job.Clip(start: start, end: end >= durationSec ? durationSec + 1 : end)
    }
    private var effectiveOps: FilterOps {
        var o = ops
        if audioOnly { o.fit(hasVideo: false) }
        return o
    }

    var body: some View {
        // Scrolls so the clip sliders fit at the medium detent; the title and
        // Cancel stay pinned above it and Download below it. The system draws
        // the grabber (`presentationDragIndicator` on the presenter).
        ScrollView {
            VStack(spacing: 0) {
                qualityRow
                if !lookedUp || durationSec != nil {
                    clipCard
                        .padding(.top, Naqi.S.s3)
                }
                NaqiGroup {
                    ProcessingModeRow(selection: $ops.processingMode)
                }
                .padding(.top, Naqi.S.s5)
                SectionHeader(.shareEyebrowFilters)
                    .padding(.top, Naqi.S.s5)
                filters
            }
            .padding(.horizontal, Naqi.S.gutter)
            .padding(.top, Naqi.S.s2)
            .padding(.bottom, Naqi.S.s5)
        }
        .scrollBounceBehavior(.basedOnSize)
        .sheetTopBar { header }
        .naqiBottomBar(hardEdge: true) {
            NaqiBottomAction(title: .actionDownload, id: "action.download", action: {
                onConfirm(quality, effectiveOps, clip, audioOnly && skipSilence)
            })
        }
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
            guard let d = try? await Downloader.extract(url).durationSec, d >= 2 else { return }
            durationSec = Int(d)
            clipEnd = Double(durationSec!)
        }
    }

    /// «Part of the video»: a switch, then a start and an end slider in whole
    /// seconds, at least one second apart. Disabled until the length is known.
    private var clipCard: some View {
        NaqiGroup {
            ToggleTile(icon: .range, title: .shareClipTitle,
                       desc: durationSec == nil ? .shareClipWaiting : .shareClipDesc,
                       id: "clip.toggle", isOn: $clipOn)
                .disabled(!clipOn && durationSec == nil)
                .opacity(!clipOn && durationSec == nil ? 0.45 : 1)
            if clipOn, let durationSec {
                VStack(spacing: Naqi.S.s2) {
                    clipSlider(.shareClipStart, value: $clipStart, in: 0...Double(durationSec - 1), id: "clip.start")
                        .onChange(of: clipStart) { if clipEnd < clipStart + 1 { clipEnd = clipStart + 1 } }
                    clipSlider(.shareClipEnd, value: $clipEnd, in: 1...Double(durationSec), id: "clip.end")
                        .onChange(of: clipEnd) { if clipStart > clipEnd - 1 { clipStart = clipEnd - 1 } }
                    HStack {
                        Text(.shareClipLength)
                        Spacer()
                        Text(clockText(.seconds(Int(clipEnd - clipStart))))
                            .monospacedDigit()
                    }
                    .font(Naqi.F.bodySmall)
                    .foregroundStyle(Naqi.C.onSurfaceVariant)
                }
                .padding(.horizontal, Naqi.S.s4)
                .padding(.vertical, Naqi.S.s3)
                .naqiRow()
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
                Text(clockText(.seconds(Int(value.wrappedValue)))).monospacedDigit()
            }
            .font(Naqi.F.labelMedium)
            .foregroundStyle(Naqi.C.onSurface)
            Slider(value: value, in: range, step: 1)
                .tint(Naqi.C.primary)
                .accessibilityLabel(Text(label))
                .accessibilityValue(Text(clockText(.seconds(Int(value.wrappedValue)))))
                .accessibilityIdentifier(id)
        }
    }

    /// What is being downloaded, and the way out. Pinned above the scroll so
    /// Cancel is always one tap away, as it was under the old pinned row.
    private var header: some View {
        HStack(alignment: .center, spacing: Naqi.S.s3) {
            VStack(alignment: .leading, spacing: 2) {
                Text(String(localized: .shareUntitled))
                    .font(Naqi.F.titleMedium)
                    .foregroundStyle(Naqi.C.onSurface)
                    .lineLimit(2)
                if let host = URL(string: url)?.host {
                    Text(host.replacingOccurrences(of: "www.", with: ""))
                        .font(Naqi.F.bodySmall)
                        .foregroundStyle(Naqi.C.onSurfaceVariant)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            cancelButton
        }
    }

    /// A floating control in the sheet's top bar: Liquid Glass where the
    /// system has it, the jade text button before that.
    @ViewBuilder private var cancelButton: some View {
        if #available(iOS 26, macOS 26, *) {
            Button(action: onDismiss) {
                Text(.actionCancel)
                    .font(Naqi.F.labelLarge)
                    .frame(minHeight: 30)
            }
            .buttonStyle(.glass)
            .keyboardShortcut(.cancelAction)
        } else {
            Button(action: onDismiss) {
                Text(.actionCancel)
                    .font(Naqi.F.labelLarge)
                    .foregroundStyle(Naqi.C.primary)
                    .frame(minHeight: 44)
                    .contentShape(.rect)
            }
            .buttonStyle(.plain)
            .keyboardShortcut(.cancelAction)
        }
    }

    /// Android-style chips that wrap onto a second line rather than clip:
    /// five labels do not fit one line at every text size and window width.
    private var qualityRow: some View {
        VStack(alignment: .leading, spacing: 0) {
            SectionHeader(.shareEyebrowQuality)
            ChipFlowLayout {
                ForEach(DownloadQuality.allCases, id: \.self) { q in
                    Button {
                        withAnimation(Naqi.spring) { quality = q }
                    } label: {
                        Text(q.label)
                    }
                    .buttonStyle(ChipButtonStyle(selected: quality == q))
                    .accessibilityAddTraits(quality == q ? [.isButton, .isSelected] : .isButton)
                    .accessibilityIdentifier("quality.\(q.rawValue)")
                }
            }
            .accessibilityElement(children: .contain)
        }
    }

    private var filters: some View {
        NaqiGroup {
            ToggleTile(icon: .musicOff, title: .pickOpMusicTitle, isOn: $ops.removeMusic)
            ToggleTile(icon: .shield, title: .pickOpFacesTitle, isOn: Binding(
                get: { audioOnly ? false : ops.censor },
                set: { ops.censor = $0 }
            ))
                .disabled(audioOnly)
                .opacity(audioOnly ? 0.45 : 1)
            if audioOnly {
                ToggleTile(icon: .skipSilence, title: .shareSkipSilenceTitle,
                           desc: .shareSkipSilenceDesc, id: "skip.toggle", isOn: $skipSilence)
            }
        }
        .animation(Naqi.spring, value: audioOnly)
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

// MARK: - Chips

/// Lays its children out in reading order and starts a new line when the next
/// one would not fit — the wrap of Android's chip group. A child wider than the
/// whole line is offered the line's width, so its label wraps instead.
///
/// Used by the download and publish sheets; a candidate for Components.
struct ChipFlowLayout: Layout {
    var spacing: CGFloat = Naqi.S.s2
    var lineSpacing: CGFloat = Naqi.S.s2

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        arrange(width: proposal.width ?? .infinity, subviews).size
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let layout = arrange(width: bounds.width, subviews)
        for (subview, frame) in zip(subviews, layout.frames) {
            subview.place(at: CGPoint(x: bounds.minX + frame.minX, y: bounds.minY + frame.minY),
                          proposal: ProposedViewSize(frame.size))
        }
    }

    private func arrange(width: CGFloat, _ subviews: Subviews) -> (frames: [CGRect], size: CGSize) {
        var frames: [CGRect] = []
        var x: CGFloat = 0, y: CGFloat = 0, lineHeight: CGFloat = 0, widest: CGFloat = 0
        for subview in subviews {
            var size = subview.sizeThatFits(.unspecified)
            if size.width > width {
                size = subview.sizeThatFits(ProposedViewSize(width: width, height: nil))
                size.width = min(size.width, width)
            }
            if x > 0 && x + size.width > width {
                x = 0
                y += lineHeight + lineSpacing
                lineHeight = 0
            }
            frames.append(CGRect(origin: CGPoint(x: x, y: y), size: size))
            x += size.width + spacing
            lineHeight = max(lineHeight, size.height)
            widest = max(widest, x - spacing)
        }
        return (frames, CGSize(width: widest, height: y + lineHeight))
    }
}

/// One chip: a capsule at least 44 pt tall, jade-filled with light text when
/// selected, the highest container tone when not, and a small squash while
/// pressed. No check mark: a chip that grew when picked would reflow the
/// lines and move the others under the finger.
struct ChipButtonStyle: ButtonStyle {
    let selected: Bool
    /// The fill alone says which chip is chosen; with Differentiate Without
    /// Colour on, the chosen one also carries a check.
    @Environment(\.accessibilityDifferentiateWithoutColor) private var noColour

    func makeBody(configuration: Configuration) -> some View {
        HStack(spacing: Naqi.S.s1) {
            if selected && noColour {
                Image(systemName: "checkmark").font(.footnote.weight(.bold))
                    .accessibilityHidden(true)
            }
            configuration.label
        }
            .font(Naqi.F.labelLarge)
            .multilineTextAlignment(.center)
            .foregroundStyle(selected ? Naqi.C.onPrimary : Naqi.C.onSurface)
            .padding(.horizontal, Naqi.S.s4)
            .padding(.vertical, Naqi.S.s2)
            .frame(minWidth: 56, minHeight: 44)
            .background(selected ? Naqi.C.primary : Naqi.C.surfaceContainerHighest, in: .capsule)
            .contentShape(.capsule)
            .scaleEffect(configuration.isPressed ? 0.95 : 1)
            .animation(Naqi.spring, value: configuration.isPressed)
            .animation(Naqi.spring, value: selected)
    }
}

// MARK: - Top bar

private extension View {
    /// Pins `bar` to the top of the sheet, the counterpart of
    /// `naqiBottomBar`: a safe-area bar over the scroll-edge effect on iOS 26
    /// and macOS 26, a solid inset on the page colour before that.
    @ViewBuilder
    func sheetTopBar<Bar: View>(@ViewBuilder _ bar: () -> Bar) -> some View {
        let padded = bar()
            .padding(.horizontal, Naqi.S.gutter)
            .padding(.top, Naqi.S.s5)
            .padding(.bottom, Naqi.S.s3)
        if #available(iOS 26, macOS 26, *) {
            safeAreaBar(edge: .top) { padded }
        } else {
            safeAreaInset(edge: .top, spacing: 0) { padded.background(Naqi.C.background) }
        }
    }
}

#Preview {
    DownloadSheet(url: "https://youtu.be/dQw4w9WgXcQ",
                  onDismiss: {}, onConfirm: { _, _, _, _ in })
}
