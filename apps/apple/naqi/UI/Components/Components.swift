import SwiftUI

// Automation ids read `<kind>.<name>`: `toggle.grayscale`, `select.destPhotos`,
// `slider.strictness`, `action.start`, plus the fixed `seal.trust` and
// `progress.wavy`. A component given no `id` falls back to its title's
// string-catalog key, so every call site is addressable before it is named.

// MARK: - Card

/// One flat surface with large continuous corners, no border and no shadow —
/// for a card that mixes content (the resume card, the progress card). A
/// list of rows goes in a `NaqiGroup` instead.
struct NaqiCard<Content: View>: View {
    var padding: CGFloat = Naqi.S.s4
    @ViewBuilder var content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 0) { content }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(padding)
            .naqiCard()
    }
}

// MARK: - Row groups

/// Where a row sits in its `NaqiGroup`. `nil` in the environment means the
/// row stands alone and rounds every corner.
struct NaqiRowPosition: Equatable, Sendable {
    let index: Int
    let count: Int
    var isFirst: Bool { index == 0 }
    var isLast: Bool { index == count - 1 }
}

extension EnvironmentValues {
    @Entry var naqiRowPosition: NaqiRowPosition?
}

/// A list of rows drawn as separate surfaces with a 2 pt gap: large corners
/// on the outside of the group, small ones between two rows. The rows read as
/// one group without a divider, and each can change shape on its own — a
/// pressed or selected row rounds all four corners. This is the content
/// layer: it stays a solid surface on every system, because glass is for the
/// bars and floating controls above the content, never for the content.
///
/// Every direct child is one row. A row component (`ToggleTile`, `SelectRow`,
/// `DisclosureRow`, `SliderRow`) paints its own surface; any other child
/// paints it with `.naqiRow()`.
struct NaqiGroup<Content: View>: View {
    @ViewBuilder var content: Content

    var body: some View {
        Group(subviews: content) { rows in
            VStack(spacing: Naqi.R.gap) {
                ForEach(Array(rows.enumerated()), id: \.element.id) { index, row in
                    row.environment(\.naqiRowPosition, NaqiRowPosition(index: index, count: rows.count))
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// The shape of a row at `position`. `rounded` is the pressed or selected
/// state: every corner takes the group's outer radius.
func naqiRowShape(_ position: NaqiRowPosition?, rounded: Bool = false) -> UnevenRoundedRectangle {
    let top = rounded || position?.isFirst ?? true ? Naqi.R.card : Naqi.R.inner
    let bottom = rounded || position?.isLast ?? true ? Naqi.R.card : Naqi.R.inner
    return UnevenRoundedRectangle(topLeadingRadius: top, bottomLeadingRadius: bottom,
                                  bottomTrailingRadius: bottom, topTrailingRadius: top,
                                  style: .continuous)
}

/// Paints a row's surface in the shape its place in the group asks for.
struct NaqiRowChrome: ViewModifier {
    var pressed = false
    var selected = false
    @Environment(\.naqiRowPosition) private var position

    func body(content: Content) -> some View {
        let shape = naqiRowShape(position, rounded: pressed || selected)
        content
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(selected ? Naqi.C.selectedRow : Naqi.C.surface, in: shape)
            .overlay { shape.fill(Naqi.C.onSurface.opacity(pressed ? 0.06 : 0)) }
            .contentShape(shape)
            .animation(Naqi.spring, value: pressed)
            .animation(Naqi.spring, value: selected)
    }
}

extension View {
    /// The row surface for a child of a `NaqiGroup` that is not one of the
    /// row components. It paints only; the row keeps its own padding.
    func naqiRow(selected: Bool = false) -> some View {
        modifier(NaqiRowChrome(selected: selected))
    }
}

/// A whole-row button: the surface morphs to fully rounded while pressed.
struct NaqiRowButtonStyle: ButtonStyle {
    var selected = false

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .modifier(NaqiRowChrome(pressed: configuration.isPressed, selected: selected))
    }
}

/// The bold jade label above a group. One style on every screen, aligned
/// with the row text inside the group below it.
struct SectionHeader<Trailing: View>: View {
    let title: LocalizedStringResource
    @ViewBuilder var trailing: Trailing

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: Naqi.S.s2) {
            Text(title)
                .font(Naqi.F.section)
                .foregroundStyle(Naqi.C.primary)
                .accessibilityAddTraits(.isHeader)
            Spacer(minLength: 0)
            trailing
        }
        .padding(.horizontal, Naqi.S.s4)
        .padding(.bottom, Naqi.S.s2)
    }
}

extension SectionHeader where Trailing == EmptyView {
    init(_ title: LocalizedStringResource) {
        self.init(title: title) { EmptyView() }
    }
}

/// The caption under a card: what the group above it means, in one place
/// instead of repeated on every row.
struct SectionFooter: View {
    let text: LocalizedStringResource
    var color: Color = Naqi.C.onSurfaceVariant

    init(_ text: LocalizedStringResource, color: Color = Naqi.C.onSurfaceVariant) {
        self.text = text
        self.color = color
    }

    var body: some View {
        Text(text)
            .font(Naqi.F.bodySmall)
            .foregroundStyle(color)
            .fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, Naqi.S.s4)
            .padding(.top, Naqi.S.s2)
    }
}

// MARK: - Trust seal

/// The centred capsule on the onboarding welcome page. The "·" is drawn here and
/// baked into neither string — the two halves are separate resources so each
/// translates on its own.
struct TrustSeal: View {
    var body: some View {
        HStack(spacing: Naqi.S.s2) {
            Text(.pickSealOnDevice)
            Text(verbatim: "·").foregroundStyle(Naqi.C.primary.opacity(0.55))
            Text(.pickSealPrivate)
        }
        .font(Naqi.F.labelMedium)
        .tracking(Naqi.F.labelTracking)
        .foregroundStyle(Naqi.C.primary)
        .padding(.horizontal, Naqi.S.s4)
        .padding(.vertical, Naqi.S.s2)
        .background(Naqi.C.primary.opacity(0.10), in: .capsule)
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("seal.trust")
    }
}

/// Mark, Arabic and Latin names, and the tagline: the wide Pick layout's
/// brand panel and the top of About.
struct Wordmark: View {
    var body: some View {
        VStack(spacing: Naqi.S.s2) {
            NaqiMark().fill(Naqi.C.primary).frame(width: 56, height: 56)
            Text(.pickWordmarkAr)
                .font(Naqi.F.display)
                .foregroundStyle(Naqi.C.primary)
            // The gap exists because the ن of نقي drops a dot below its
            // baseline and the Latin line would otherwise sit in it.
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

// MARK: - Rows

/// One row of an `OperationCard`. The **whole row** is the toggle target, not
/// just the switch, and `desc` is rendered at full emphasis whether the row is
/// on or off — a greyed-out description of what is happening would be as much
/// of a lie as the wrong sentence.
struct ToggleTile: View {
    let icon: NaqiIcon.Glyph?
    let title: LocalizedStringResource
    var desc: LocalizedStringResource?
    var id: String?
    @Binding var isOn: Bool

    /// Tied to the title's own text style, so the glyph grows with the title
    /// beside it. The row itself has no fixed height, so it just grows.
    @ScaledMetric(relativeTo: .subheadline) private var glyph: CGFloat = 22

    var body: some View {
        Button {
            withAnimation(Naqi.spring) { isOn.toggle() }
        } label: {
            HStack(spacing: 0) {
                // A quiet glyph, no tinted bubble: jade when the row is on,
                // muted when it is off, so the state reads at a glance.
                if let icon {
                    NaqiIcon(icon)
                        .fill(isOn ? Naqi.C.primary : Naqi.C.onSurfaceVariant)
                        .frame(width: glyph, height: glyph)
                        .accessibilityHidden(true)
                        .padding(.trailing, Naqi.S.s3)
                }
                VStack(alignment: .leading, spacing: 2) {
                    Text(title)
                        .font(Naqi.F.titleSmall)
                        .foregroundStyle(Naqi.C.onSurface)
                    if let desc {
                        Text(desc)
                            .font(Naqi.F.bodySmall)
                            .foregroundStyle(Naqi.C.onSurfaceVariant)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                Toggle("", isOn: $isOn)
                    .labelsHidden()
                    // macOS would render a checkbox. The operation rows are the
                    // brand's one switch, jade-filled, on both platforms.
                    .toggleStyle(.switch)
                    .tint(Naqi.C.primary)
                    .allowsHitTesting(false)
                    .padding(.leading, Naqi.S.s3)
            }
            .padding(.horizontal, Naqi.S.s4)
            .padding(.vertical, Naqi.S.s3)
            .frame(minHeight: 56)
        }
        .buttonStyle(NaqiRowButtonStyle())
        .accessibilityRepresentation {
            // The id goes *inside*: the representation substitutes this row's
            // accessibility node with the Toggle's, so anything attached to the
            // row outside would be attached to the node that got replaced.
            Toggle(isOn: $isOn) { Text(title) }
                .accessibilityIdentifier(id ?? title.key)
        }
    }
}

/// The selection mark of a pick-one row: a jade check when selected, nothing
/// when not — the iOS grouped-list convention. The slot keeps its width either
/// way, so the row text never shifts when the choice moves.
struct SelectDot: View {
    let isSelected: Bool

    /// Scaled with the row title beside it.
    @ScaledMetric(relativeTo: .subheadline) private var check: CGFloat = 17

    var body: some View {
        NaqiIcon(.check)
            .fill(Naqi.C.primary)
            .frame(width: check, height: check)
            .opacity(isSelected ? 1 : 0)
            .scaleEffect(isSelected ? 1.0 : 0.6)
            .frame(width: 24)
            .animation(Naqi.spring, value: isSelected)
            .accessibilityHidden(true)
    }
}

/// A pick-one row: title over description, a check at the trailing edge. The
/// selected row is tinted and fully rounded, so the choice reads from its
/// shape as well as from the check.
struct SelectRow: View {
    let title: LocalizedStringResource
    var desc: LocalizedStringResource?
    let isSelected: Bool
    var id: String?
    let select: () -> Void

    var body: some View {
        Button(action: select) {
            HStack(spacing: Naqi.S.s3) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(title)
                        .font(Naqi.F.titleSmall)
                        .foregroundStyle(Naqi.C.onSurface)
                    if let desc {
                        Text(desc)
                            .font(Naqi.F.bodySmall)
                            .foregroundStyle(Naqi.C.onSurfaceVariant)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                SelectDot(isSelected: isSelected)
            }
            .padding(.horizontal, Naqi.S.s4)
            .padding(.vertical, Naqi.S.s3)
            .frame(minHeight: 56)
        }
        .buttonStyle(NaqiRowButtonStyle(selected: isSelected))
        .accessibilityAddTraits(isSelected ? [.isButton, .isSelected] : .isButton)
        .accessibilityIdentifier(id ?? title.key)
    }
}

/// The slider is the only writer of `strictness` and `blurAmount`, so the guard
/// lives here — but it is a clamp, not a rounding: 0…100 is a wire range shared
/// with the persisted job data, and a 101 would reach the NSFW gate.
func clampedSliderValue(_ raw: Double) -> Int {
    // Clamped in Double space so an infinity lands on the bound it is on the
    // wrong side of, not on zero. NaN has no bound and answers the minimum.
    guard !raw.isNaN else { return 0 }
    return Int(min(100, max(0, raw)).rounded())
}

/// Title and its value, a description, then a 0…100 slider that rounds to Int.
struct SliderRow: View {
    let title: LocalizedStringResource
    let desc: LocalizedStringResource
    /// What the number *means*. The visible `desc` is a separate element that
    /// VoiceOver reads before reaching the slider, so it cannot double as the
    /// hint: "Strictness, 50" alone gives no direction to drag in.
    var hint: LocalizedStringResource?
    var id: String?
    @Binding var value: Int

    private var proxy: Binding<Double> {
        Binding(get: { Double(value) }, set: { value = clampedSliderValue($0) })
    }

    var body: some View {
        VStack(alignment: .leading, spacing: Naqi.S.s2) {
            HStack(spacing: Naqi.S.s2) {
                Text(title)
                    .font(Naqi.F.titleSmall)
                    .foregroundStyle(Naqi.C.onSurface)
                Spacer(minLength: 0)
                Text(.optSliderValue(Int32(value)))
                    .font(Naqi.F.titleSmall)
                    .monospacedDigit()
                    .foregroundStyle(Naqi.C.onSurfaceVariant)
            }
            Text(desc)
                .font(Naqi.F.bodySmall)
                .foregroundStyle(Naqi.C.onSurfaceVariant)
                // Without this the slider's flexible width wins the layout
                // negotiation and the sentence truncates instead of wrapping —
                // visible only in the iPad two-column layout.
                .fixedSize(horizontal: false, vertical: true)
            // The slider, not the VStack, carries the identity: it is the only
            // element of the row a test or VoiceOver can act on.
            Slider(value: proxy, in: 0...100, step: 1)
                .tint(Naqi.C.primary)
                .accessibilityLabel(Text(title))
                // No optional form of the modifier; an empty hint is no hint.
                .accessibilityHint(hint.map { Text($0) } ?? Text(verbatim: ""))
                .accessibilityIdentifier(id ?? title.key)
        }
        .padding(.horizontal, Naqi.S.s4)
        .padding(.vertical, Naqi.S.s3)
        .naqiRow()
    }
}

/// Centred icon + sentence. Used for the reassurance line under the primary CTA.
struct NoteLine: View {
    let icon: NaqiIcon.Glyph
    let text: LocalizedStringResource

    /// Inline with the sentence, so it tracks the sentence's own text style.
    @ScaledMetric(relativeTo: .footnote) private var glyph: CGFloat = 15

    var body: some View {
        HStack(spacing: Naqi.S.s1) {
            NaqiIcon(icon)
                .fill(Naqi.C.primary)
                .frame(width: glyph, height: glyph)
                .accessibilityHidden(true)
            Text(text)
                .font(Naqi.F.bodySmall)
                .foregroundStyle(Naqi.C.onSurfaceVariant)
        }
        .frame(maxWidth: .infinity, alignment: .center)
        .multilineTextAlignment(.center)
        .accessibilityElement(children: .combine)
    }
}

// MARK: - Bottom action bar

/// The screen's one primary action, pinned to the bottom with an optional
/// line above it.
///
/// iOS 26 and macOS 26: a floating Liquid Glass button — `.glassProminent`
/// in jade, or `.glass` for a way out (Progress's Cancel) — over the content,
/// which scrolls under it behind the system's scroll-edge blur. Attach it with
/// `naqiBottomBar` so the bar is a real safe-area bar. Older systems keep the
/// solid slab on the page colour.
struct NaqiBottomAction<Above: View>: View {
    let title: LocalizedStringResource
    var enabled: Bool = true
    var id: String?
    var secondary = false
    let action: () -> Void
    @ViewBuilder var above: Above

    var body: some View {
        // Capped rather than edge-to-edge: a full-width bar across a 13" iPad
        // reads as a banner, not as a button.
        ReadableColumn {
            VStack(spacing: Naqi.S.s2) {
                above
                button
                    .disabled(!enabled)
                    .accessibilityIdentifier(id ?? title.key)
            }
        }
        .padding(.horizontal, Naqi.S.gutter)
        .padding(.top, Naqi.S.s3)
        .padding(.bottom, Naqi.S.s2)
        .modifier(LegacyBarBackground())
    }

    @ViewBuilder private var button: some View {
        if #available(iOS 26, macOS 26, *) {
            if secondary {
                Button(action: action) { glassLabel }
                    .buttonStyle(.glass)
            } else {
                Button(action: action) {
                    glassLabel.foregroundStyle(enabled ? Naqi.C.onPrimary : Naqi.C.onSurfaceVariant)
                }
                .buttonStyle(.glassProminent)
            }
        } else if secondary {
            Button(action: action) { label }
                .buttonStyle(NaqiSecondaryButtonStyle())
        } else {
            Button(action: action) { label }
                .buttonStyle(NaqiPrimaryButtonStyle(enabled: enabled))
        }
    }

    private var label: some View {
        Text(title)
            .font(Naqi.F.labelLarge)
            .frame(maxWidth: .infinity, minHeight: 52)
    }

    /// The glass styles bring their own capsule and padding; the label only
    /// has to fill the width and reach the 52 pt target.
    private var glassLabel: some View {
        Text(title)
            .font(Naqi.F.labelLarge)
            .frame(maxWidth: .infinity, minHeight: 38)
    }
}

extension NaqiBottomAction where Above == EmptyView {
    init(title: LocalizedStringResource, enabled: Bool = true, id: String? = nil,
         secondary: Bool = false, action: @escaping () -> Void) {
        self.init(title: title, enabled: enabled, id: id, secondary: secondary,
                  action: action) { EmptyView() }
    }
}

/// The solid slab behind the bottom action, before Liquid Glass. From iOS 26
/// the bar has no background of its own: the system draws the scroll-edge
/// effect under it.
private struct LegacyBarBackground: ViewModifier {
    func body(content: Content) -> some View {
        if #available(iOS 26, macOS 26, *) {
            content
        } else {
            content.background(Naqi.C.background)
        }
    }
}

extension View {
    /// Pins `bar` to the bottom edge. On iOS 26 / macOS 26 it is a safe-area
    /// bar, so content scrolls under it behind the scroll-edge effect; before
    /// that it is an inset with a solid background. Apply it to the
    /// `ScrollView`, not to a container around it, or the edge effect has no
    /// scroll view to read.
    ///
    /// `hardEdge` swaps the soft scroll-edge blur for the hard one. A sheet
    /// wants it: at the medium detent its busiest controls sit right under
    /// the button, and the soft fade leaves them legible through the glass.
    @ViewBuilder
    func naqiBottomBar<Bar: View>(hardEdge: Bool = false, @ViewBuilder _ bar: () -> Bar) -> some View {
        if #available(iOS 26, macOS 26, *) {
            safeAreaBar(edge: .bottom, content: bar)
                .scrollEdgeEffectStyle(hardEdge ? .hard : .automatic, for: .bottom)
        } else {
            safeAreaInset(edge: .bottom, spacing: 0, content: bar)
        }
    }

    /// The navigation bar every pushed screen wears. iOS 26 draws it as Liquid
    /// Glass over the scrolled content, so nothing is painted on it; before
    /// that it is filled with the page colour, as it always was. `large` is
    /// the collapsing large title of a list screen (Options, Activity,
    /// Settings, About), the counterpart of Android's flexible top bar.
    @ViewBuilder
    func naqiNavigationChrome(large: Bool = false) -> some View {
        #if os(iOS)
        if #available(iOS 26, *) {
            navigationBarTitleDisplayMode(large ? .large : .inline)
        } else {
            navigationBarTitleDisplayMode(large ? .large : .inline)
                .toolbarBackground(Naqi.C.background, for: .navigationBar)
        }
        #else
        self
        #endif
    }
}

/// The primary action inside content (Resume, Publish): a jade capsule that
/// squares off a little while pressed — the press morph of the Android
/// redesign's buttons.
struct NaqiPrimaryButtonStyle: ButtonStyle {
    var enabled = true

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .foregroundStyle(enabled ? Naqi.C.onPrimary : Naqi.C.onSurfaceVariant)
            .background(enabled ? Naqi.C.primary : Naqi.C.surfaceContainerHighest,
                        in: .rect(cornerRadius: configuration.isPressed ? Naqi.R.buttonPressed : Naqi.R.button,
                                  style: .continuous))
            .scaleEffect(configuration.isPressed ? 0.98 : 1)
            .animation(Naqi.spring, value: configuration.isPressed)
    }
}

/// The secondary action: jade text on a faint jade fill, no outline, the same
/// capsule and press morph as the primary one.
struct NaqiSecondaryButtonStyle: ButtonStyle {
    var tint: Color = Naqi.C.primary

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .foregroundStyle(tint)
            .background(tint.opacity(configuration.isPressed ? 0.18 : 0.12),
                        in: .rect(cornerRadius: configuration.isPressed ? Naqi.R.buttonPressed : Naqi.R.button,
                                  style: .continuous))
            .scaleEffect(configuration.isPressed ? 0.98 : 1)
            .animation(Naqi.spring, value: configuration.isPressed)
    }
}

// MARK: - Segmented

/// A pick-one strip of two or three short labels, at least 48 pt tall at every
/// text size: connected buttons with a 2 pt gap. The ends of the strip are
/// round, the inner corners small, and the selected button fills jade and
/// rounds into a capsule — the Android redesign's connected button group, in
/// place of a segmented control whose 32 pt track is too small a target. A
/// label that no longer fits at a large text size wraps rather than truncates.
struct NaqiSegmented<Value: Hashable>: View {
    let options: [(value: Value, label: LocalizedStringResource)]
    @Binding var selection: Value
    /// What VoiceOver calls the group ("Processing speed"); the visible title
    /// above it is a separate element.
    var label: LocalizedStringResource?
    var id: String?

    var body: some View {
        HStack(spacing: Naqi.R.gap) {
            ForEach(Array(options.enumerated()), id: \.element.value) { index, option in
                let selected = selection == option.value
                Button {
                    withAnimation(Naqi.spring) { selection = option.value }
                } label: {
                    Text(option.label)
                        .font(Naqi.F.titleSmall)
                        .lineLimit(2)
                        .multilineTextAlignment(.center)
                        .fixedSize(horizontal: false, vertical: true)
                        .padding(.horizontal, Naqi.S.s2)
                        .padding(.vertical, Naqi.S.s1)
                        .frame(maxWidth: .infinity, minHeight: 48)
                }
                .buttonStyle(ConnectedSegmentStyle(selected: selected,
                                                   first: index == 0,
                                                   last: index == options.count - 1))
                .accessibilityAddTraits(selected ? [.isButton, .isSelected] : .isButton)
            }
        }
        .accessibilityElement(children: .contain)
        .modifier(GroupIdentity(label: label, id: id))
    }
}

/// One button of a connected group. Leading and trailing radii, so the round
/// end follows the reading direction in Arabic.
private struct ConnectedSegmentStyle: ButtonStyle {
    let selected: Bool
    let first: Bool
    let last: Bool

    func makeBody(configuration: Configuration) -> some View {
        let outer: CGFloat = 24
        let pressed = configuration.isPressed && !selected
        let leading = selected || first ? outer : (pressed ? 12 : Naqi.R.inner)
        let trailing = selected || last ? outer : (pressed ? 12 : Naqi.R.inner)
        let shape = UnevenRoundedRectangle(topLeadingRadius: leading, bottomLeadingRadius: leading,
                                           bottomTrailingRadius: trailing, topTrailingRadius: trailing,
                                           style: .continuous)
        return configuration.label
            .foregroundStyle(selected ? Naqi.C.onPrimary : Naqi.C.onSurface)
            .background(selected ? Naqi.C.primary : Naqi.C.surfaceContainerHighest, in: shape)
            .contentShape(shape)
            .animation(Naqi.spring, value: configuration.isPressed)
            .animation(Naqi.spring, value: selected)
    }
}

/// An optional accessibility label and identifier on a container: there is
/// no optional form of either modifier.
private struct GroupIdentity: ViewModifier {
    let label: LocalizedStringResource?
    let id: String?

    func body(content: Content) -> some View {
        content
            .accessibilityLabel(label.map { Text($0) } ?? Text(verbatim: ""))
            .accessibilityIdentifier(id ?? "")
    }
}

// MARK: - Disclosure

/// The header row of a collapsed group ("Advanced"): a title and a chevron
/// that turns when it opens. The chevron points down and flips up, so it reads
/// the same in a right-to-left layout.
struct DisclosureRow: View {
    let title: LocalizedStringResource
    var desc: LocalizedStringResource?
    @Binding var isExpanded: Bool
    var id: String?

    var body: some View {
        Button {
            withAnimation(.snappy) { isExpanded.toggle() }
        } label: {
            HStack(spacing: Naqi.S.s3) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(title)
                        .font(Naqi.F.titleSmall)
                        .foregroundStyle(Naqi.C.onSurface)
                    if let desc {
                        Text(desc)
                            .font(Naqi.F.bodySmall)
                            .foregroundStyle(Naqi.C.onSurfaceVariant)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                Image(systemName: "chevron.down")
                    .font(.footnote.weight(.semibold))
                    .foregroundStyle(Naqi.C.onSurfaceVariant)
                    .rotationEffect(.degrees(isExpanded ? 180 : 0))
                    .accessibilityHidden(true)
            }
            .padding(.horizontal, Naqi.S.s4)
            .padding(.vertical, Naqi.S.s3)
            .frame(minHeight: 56)
        }
        .buttonStyle(NaqiRowButtonStyle())
        .accessibilityValue(Text(isExpanded ? LocalizedStringResource.stateExpanded : .stateCollapsed))
        .accessibilityIdentifier(id ?? title.key)
    }
}

// MARK: - Layout

/// A readable centred column. iPad and Mac get more air, never a stretched
/// phone: the controls stop growing at `max` and the window grows around them.
struct ReadableColumn<Content: View>: View {
    var max: CGFloat = 560
    @ViewBuilder var content: Content

    var body: some View {
        content
            .frame(maxWidth: max)
            .frame(maxWidth: .infinity)
    }
}

// MARK: - Shapes

/// A circle with soft, evenly spaced lobes — the app's one decorative shape,
/// in the spirit of the Android redesign's "cookie" shapes. It holds a hero
/// glyph (the pick target, the saved badge, the About mark); it is never a
/// control, so it carries no glass.
struct NaqiScallop: Shape {
    var lobes: Int = 9
    /// How far a lobe dips, as a fraction of the radius.
    var depth: CGFloat = 0.07

    func path(in rect: CGRect) -> Path {
        let r = min(rect.width, rect.height) / 2
        let c = CGPoint(x: rect.midX, y: rect.midY)
        var path = Path()
        let steps = 240
        for k in 0...steps {
            let t = CGFloat(k) / CGFloat(steps) * 2 * .pi
            let rr = r * (1 - depth + depth * cos(CGFloat(lobes) * t))
            let p = CGPoint(x: c.x + rr * cos(t - .pi / 2), y: c.y + rr * sin(t - .pi / 2))
            if k == 0 { path.move(to: p) } else { path.addLine(to: p) }
        }
        path.closeSubpath()
        return path
    }
}
