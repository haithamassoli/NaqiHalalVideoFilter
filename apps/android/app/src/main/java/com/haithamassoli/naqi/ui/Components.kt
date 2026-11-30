package com.haithamassoli.naqi.ui

import android.content.Context
import android.text.format.Formatter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.haithamassoli.naqi.R
import com.haithamassoli.naqi.ui.theme.NaqiTokens

// The handful of pieces that appear on more than one screen. Anything used once stays private to its screen.
//
// Material 3 Expressive, applied the same way everywhere:
//  - Groups of rows are segmented lists ([NaqiSegmentedGroup]): each row its own surface, 2dp apart,
//    with large outer corners and small inner ones that morph when pressed. No dividers.
//  - One-of-few choices are connected button groups ([NaqiChoiceGroup]); the selected one turns round.
//  - The screen's one primary action is a 56dp shape-morphing button ([NaqiBottomAction]).
//
// Type scale, used the same way everywhere:
//  - title:   the top bar's title; emphasized styles only where something carries the screen
//  - body:    bodyLarge for a row's label, onSurface
//  - caption: bodyMedium for a row's helper line and section labels, onSurfaceVariant

/** Icon buttons morph to a squircle when pressed, like every other expressive control. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun NaqiIconButton(icon: ImageVector, contentDescription: String?, onClick: () -> Unit, enabled: Boolean = true) {
    IconButton(onClick = onClick, enabled = enabled, shapes = IconButtonDefaults.shapes()) {
        Icon(icon, contentDescription = contentDescription)
    }
}

@Composable
private fun BackButton(onBack: (() -> Unit)?) {
    if (onBack != null) NaqiIconButton(NaqiIcons.ArrowBack, stringResource(R.string.action_back), onBack)
}

/**
 * The home screen's bar: the brand lockup, an optional back arrow, and room for actions. Deeper screens
 * use [NaqiFlexibleTopBar] instead, whose large title collapses into this same bar on scroll.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NaqiTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    titleIcon: ImageVector? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    TopAppBar(
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(NaqiTokens.space2),
            ) {
                // Brand mark, not a control: it sits with the name so the two read as one lockup.
                titleIcon?.let {
                    Icon(it, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                }
                Text(title, style = MaterialTheme.typography.titleLargeEmphasized, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
        navigationIcon = { BackButton(onBack) },
        actions = actions,
        colors = naqiTopBarColors(),
    )
}

/**
 * Every screen past the first: a medium flexible bar whose large title (and optional subtitle) shrinks
 * into a compact bar as the content scrolls under it. Pass the same [scrollBehavior] to the Scaffold's
 * `Modifier.nestedScroll(scrollBehavior.nestedScrollConnection)`.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun NaqiFlexibleTopBar(
    title: String,
    scrollBehavior: TopAppBarScrollBehavior,
    onBack: (() -> Unit)? = null,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    MediumFlexibleTopAppBar(
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        subtitle = subtitle?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        navigationIcon = { BackButton(onBack) },
        actions = actions,
        colors = naqiTopBarColors(),
        scrollBehavior = scrollBehavior,
    )
}

/** Bars sit on the paper background, and stay on it when content scrolls under them. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun naqiTopBarColors() = TopAppBarDefaults.topAppBarColors(
    containerColor = MaterialTheme.colorScheme.background,
    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
)

/**
 * The primary action of a screen, pinned to the bottom so it is reachable without scrolling to it.
 * It is the only filled button on a screen; everything else is tonal, text, or lives in a menu.
 * Medium (56dp) expressive button: fully round at rest, squarer while pressed.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun NaqiBottomAction(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    icon: ImageVector? = null,
    above: @Composable (ColumnScope.() -> Unit)? = null,
) {
    Column(
        Modifier
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
            .padding(horizontal = NaqiTokens.gutter)
            .padding(top = NaqiTokens.space2, bottom = NaqiTokens.space4),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        above?.let {
            it()
            Spacer(Modifier.height(NaqiTokens.space3))
        }
        NaqiPrimaryButton(label, enabled, onClick, Modifier.fillMaxWidth(), icon)
    }
}

/** [NaqiBottomAction]'s button on its own, for sheets that lay out their own action row. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun NaqiPrimaryButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
) {
    val height = ButtonDefaults.MediumContainerHeight
    Button(
        onClick = onClick,
        enabled = enabled,
        shapes = ButtonDefaults.shapesFor(height),
        contentPadding = ButtonDefaults.contentPaddingFor(height, hasStartIcon = icon != null),
        // heightIn, not height: a large font or a long Arabic label may need the room.
        modifier = modifier.heightIn(min = height),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(ButtonDefaults.iconSizeFor(height)))
            Spacer(Modifier.width(ButtonDefaults.iconSpacingFor(height)))
        }
        Text(label, style = ButtonDefaults.textStyleFor(height), maxLines = 2, textAlign = TextAlign.Center)
    }
}

/**
 * Section label: small, muted, and inset by the same 16dp as the rows beneath it, so the label and the
 * first row's text share an edge.
 */
@Composable
fun SectionHeader(text: String, trailing: @Composable (() -> Unit)? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 32.dp)
            .padding(start = NaqiTokens.space4, bottom = NaqiTokens.space2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.titleSmallEmphasized,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )
        trailing?.invoke()
    }
}

/**
 * The one card surface: white on the paper background in light, one step up from the background in
 * dark. Flat — no outline — so grouping comes from the surface alone.
 */
@Composable
fun naqiCardColor(): Color {
    val cs = MaterialTheme.colorScheme
    return if (cs.background.luminance() > 0.5f) cs.surfaceContainerLowest else cs.surfaceContainer
}

/** A single block of mixed content (progress, a notice, a result) on [naqiCardColor]. */
@Composable
fun NaqiCard(
    modifier: Modifier = Modifier,
    contentPadding: Dp = NaqiTokens.space4,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .background(naqiCardColor(), NaqiTokens.shapeCard)
            .padding(contentPadding),
        content = content,
    )
}

/** Separator inside a [NaqiCard]; segmented groups don't need one. */
@Composable
fun NaqiRowDivider(inset: Dp = NaqiTokens.space4) {
    HorizontalDivider(
        Modifier.padding(start = inset, end = inset),
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant,
    )
}

// ---------------------------------------------------------------------------------------------------
// Segmented lists

/** Collects the rows of a [NaqiSegmentedGroup]; each row is handed the shapes for its position. */
class NaqiSegmentScope internal constructor() {
    internal val items = mutableListOf<Pair<Any?, @Composable (ListItemShapes) -> Unit>>()

    /**
     * One row. Give rows that come and go a stable [key], so the rows after them keep their state
     * (and their press animation) instead of inheriting a neighbour's.
     */
    fun item(key: Any? = null, content: @Composable (shapes: ListItemShapes) -> Unit) {
        items += key to content
    }
}

/**
 * A Material 3 Expressive segmented list: the rows of one decision, each on its own surface, 2dp apart.
 * The first and last get the large outer corners, the rest small ones, so the group still reads as one
 * block. Rows are declared in a builder, so a row can be conditional without anyone counting indices.
 */
@Composable
fun NaqiSegmentedGroup(modifier: Modifier = Modifier, content: NaqiSegmentScope.() -> Unit) {
    val items = NaqiSegmentScope().apply(content).items
    val inner = naqiSegmentInnerShapes()
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        items.forEachIndexed { i, (k, row) ->
            key(k ?: i) { row(ListItemDefaults.segmentedShapes(i, items.size, inner)) }
        }
    }
}

/**
 * The corners a segmented row has where it meets a neighbour: extra-small, not the library's square
 * default, so each row still reads as its own surface across the 2dp gap. Pass to
 * [ListItemDefaults.segmentedShapes] when building rows outside a [NaqiSegmentedGroup] (a lazy list).
 */
@Composable
fun naqiSegmentInnerShapes(): ListItemShapes =
    ListItemDefaults.shapes(shape = MaterialTheme.shapes.extraSmall)

/**
 * Colours for a segmented row on [naqiCardColor]. [tintSelected] gives a selected row the secondary
 * container — right for single-choice rows; a switch row keeps one colour, since its switch shows the state.
 */
@Composable
fun naqiSegmentColors(tintSelected: Boolean = true): ListItemColors {
    val cs = MaterialTheme.colorScheme
    val card = naqiCardColor()
    return if (tintSelected) {
        ListItemDefaults.segmentedColors(containerColor = card, disabledContainerColor = card)
    } else {
        ListItemDefaults.segmentedColors(
            containerColor = card,
            disabledContainerColor = card,
            selectedContainerColor = card,
            selectedContentColor = cs.onSurface,
            selectedLeadingContentColor = cs.onSurfaceVariant,
            selectedTrailingContentColor = cs.onSurfaceVariant,
            selectedOverlineContentColor = cs.onSurfaceVariant,
            selectedSupportingContentColor = cs.onSurfaceVariant,
        )
    }
}

/** A row's label: the body style one weight up, so it leads its helper line. */
@Composable
fun RowTitle(title: String) {
    Text(title, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium))
}

/** A row's helper line. Colour comes from the list item, so a disabled row dims it for free. */
@Composable
fun RowDesc(desc: String) {
    Text(desc, style = MaterialTheme.typography.bodyMedium)
}

/** Label plus optional helper line, for custom rows that are not list items. */
@Composable
fun RowText(title: String, desc: String?, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val cs = MaterialTheme.colorScheme
    Column(modifier) {
        Text(
            title,
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
            color = if (enabled) cs.onSurface else cs.onSurface.copy(alpha = 0.38f),
        )
        if (desc != null) {
            Text(
                desc,
                style = MaterialTheme.typography.bodyMedium,
                color = if (enabled) cs.onSurfaceVariant else cs.onSurfaceVariant.copy(alpha = 0.38f),
            )
        }
    }
}

/**
 * A segmented row with a switch. The whole row is the one target and reports itself as a switch to
 * TalkBack (the library's checked list item would call it a checkbox). It does not tint or reshape
 * when on: the switch carries the state.
 */
@Composable
fun ToggleTile(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    shapes: ListItemShapes,
    desc: String? = null,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    SegmentedListItem(
        checked = checked,
        onCheckedChange = onCheckedChange,
        shapes = shapes.copy(selectedShape = shapes.shape),
        modifier = Modifier.semantics { role = Role.Switch },
        enabled = enabled,
        colors = naqiSegmentColors(tintSelected = false),
        leadingContent = icon?.let { { Icon(it, contentDescription = null) } },
        supportingContent = desc?.let { { RowDesc(it) } },
        trailingContent = { Switch(checked = checked, onCheckedChange = null, enabled = enabled) },
    ) { RowTitle(title) }
}

/**
 * A single-choice segmented row: the selected one fills with the secondary container and rounds all
 * four corners, and keeps a radio button so the choice still reads without colour.
 */
@Composable
fun RadioTile(
    title: String,
    selected: Boolean,
    onSelect: () -> Unit,
    shapes: ListItemShapes,
    desc: String? = null,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    SegmentedListItem(
        selected = selected,
        onClick = onSelect,
        shapes = shapes,
        enabled = enabled,
        colors = naqiSegmentColors(),
        leadingContent = icon?.let { { Icon(it, contentDescription = null) } },
        supportingContent = desc?.let { { RowDesc(it) } },
        trailingContent = { RadioButton(selected = selected, onClick = null, enabled = enabled) },
    ) { RowTitle(title) }
}

/** A segmented row that does one thing when tapped: open a link, a screen, a picker. */
@Composable
fun ActionTile(
    title: String,
    onClick: () -> Unit,
    shapes: ListItemShapes,
    desc: String? = null,
    icon: ImageVector? = null,
    trailing: @Composable (() -> Unit)? = null,
    onClickLabel: String? = null,
) {
    SegmentedListItem(
        onClick = onClick,
        shapes = shapes,
        modifier = if (onClickLabel != null) Modifier.semantics { onClick(label = onClickLabel) { onClick(); true } } else Modifier,
        colors = naqiSegmentColors(),
        leadingContent = icon?.let { { Icon(it, contentDescription = null) } },
        supportingContent = desc?.let { { RowDesc(it) } },
        trailingContent = trailing,
    ) { RowTitle(title) }
}

/** A segmented row of custom content that is not itself a target (a selector, a slider, a readout). */
@Composable
fun ContentTile(shapes: ListItemShapes, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(naqiCardColor(), shapes.shape)
            .padding(horizontal = NaqiTokens.space4, vertical = NaqiTokens.space3),
        content = content,
    )
}

/**
 * The row that opens and closes a collapsed group of settings ("Advanced"). A disclosure, not a
 * setting: it reports expanded/collapsed to TalkBack and turns its chevron to match.
 */
@Composable
fun ExpandRow(title: String, expanded: Boolean, onToggle: () -> Unit, shapes: ListItemShapes, desc: String? = null) {
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, NaqiTokens.calmSpring(), label = "chevron")
    val state = stringResource(if (expanded) R.string.state_expanded else R.string.state_collapsed)
    val action = stringResource(if (expanded) R.string.action_collapse else R.string.action_expand)
    SegmentedListItem(
        onClick = onToggle,
        shapes = shapes,
        modifier = Modifier.semantics {
            stateDescription = state
            onClick(label = action) { onToggle(); true }
        },
        colors = naqiSegmentColors(),
        supportingContent = desc?.let { { RowDesc(it) } },
        trailingContent = { Icon(NaqiIcons.ExpandMore, null, modifier = Modifier.rotate(rotation)) },
    ) { RowTitle(title) }
}

// ---------------------------------------------------------------------------------------------------
// Connected button group

/**
 * One-of-N choice as a connected button group (Material 3 Expressive's replacement for segmented
 * buttons): equal-width toggle buttons 2dp apart, the selected one rounding into a pill. Each reports
 * itself as a radio button, and tapping the selected one again keeps it selected.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun NaqiChoiceGroup(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        labels.forEachIndexed { i, label ->
            val selected = i == selectedIndex
            ToggleButton(
                checked = selected,
                onCheckedChange = { onSelect(i) },
                shapes = when (i) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    labels.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                colors = ToggleButtonDefaults.colors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
                // Tighter than the default 16dp sides: four Arabic labels have to share a phone's width.
                contentPadding = PaddingValues(horizontal = NaqiTokens.space2, vertical = NaqiTokens.space2),
                modifier = Modifier
                    .weight(1f)
                    .semantics {
                        role = Role.RadioButton
                        this.selected = selected
                    },
            ) { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

/** Icon + one line of small print — the trust and reassurance lines. */
@Composable
fun NoteLine(icon: ImageVector, text: String) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = cs.primary, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(NaqiTokens.space1))
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = cs.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * Short wall-clock reading, shared by the up-front estimate (options), the live ETA (jobs) and the
 * progress notification. Picks one of three whole resource strings instead of gluing a number to a
 * unit letter, so Arabic keeps its own digits, word order and unit words rather than inheriting
 * "h"/"min".
 *
 * The notification is built off the Compose tree, hence the plain-[Context] entry point; the
 * composable one is a thin wrapper so there is only ever one set of rules about what "2 h 5 min" means.
 */
fun durationText(context: Context, ms: Long): String {
    val minutes = ms / 60_000
    return when {
        minutes < 1 -> context.getString(R.string.dur_under_min)
        minutes < 60 -> context.getString(R.string.dur_min, minutes)
        else -> context.getString(R.string.dur_h_min, minutes / 60, minutes % 60)
    }
}

@Composable
fun durationText(ms: Long): String = durationText(LocalContext.current, ms)

/**
 * "45 MB / 120 MB · 3.1 MB/s · ~30 s remaining" for a running download, shared by the queue row and the
 * notification. Each part is dropped while yt-dlp hasn't reported it; empty when none is known.
 * `formatShortFileSize` localizes digits and units, so Arabic gets "٤٥ م.ب" rather than "45 MB".
 */
fun downloadStatsText(context: Context, done: Long, total: Long, bytesPerSec: Long, etaMs: Long): String {
    fun size(n: Long) = Formatter.formatShortFileSize(context, n)
    // Seconds matter here: most downloads finish inside the minute that durationText rounds to "under a minute".
    val eta = if (etaMs < 60_000) context.getString(R.string.dur_sec, etaMs / 1000) else durationText(context, etaMs)
    return listOfNotNull(
        done.takeIf { it > 0 }?.let { if (total > 0) context.getString(R.string.dl_done_of_total, size(it), size(total)) else size(it) },
        bytesPerSec.takeIf { it > 0 }?.let { context.getString(R.string.dl_speed, size(it)) },
        eta.takeIf { etaMs > 0 }?.let { context.getString(R.string.jobs_eta_remaining, it) },
    ).joinToString(" · ")
}

/**
 * An action in an expressive menu group: the [index]th of [count] gets the group's corner shape. The
 * plain clickable item, clipped, rather than the library's shaped overload — that one is built on a
 * selectable surface, so TalkBack would call every action "not selected" as if it were a choice.
 */
@Composable
fun NaqiMenuItem(text: String, index: Int, count: Int, onClick: () -> Unit, textColor: Color = Color.Unspecified) {
    DropdownMenuItem(
        text = { Text(text) },
        onClick = onClick,
        modifier = Modifier.clip(MenuDefaults.itemShape(index, count).shape),
        colors = MenuDefaults.itemColors(textColor = textColor),
    )
}
