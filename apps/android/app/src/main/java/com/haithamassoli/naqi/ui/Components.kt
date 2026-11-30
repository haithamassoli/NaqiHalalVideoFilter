package com.haithamassoli.naqi.ui

import android.content.Context
import android.text.format.Formatter
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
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
// Type scale, used the same way everywhere:
//  - title:   titleLarge, the one screen title in the top bar
//  - body:    bodyLarge for a row's label, onSurface
//  - caption: bodyMedium for a row's helper line and section labels, onSurfaceVariant

/**
 * Every screen wears the same bar: a title, an optional back arrow, and room for actions.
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
                Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
        navigationIcon = {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(NaqiIcons.ArrowBack, contentDescription = stringResource(R.string.action_back))
                }
            }
        },
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
            scrolledContainerColor = MaterialTheme.colorScheme.background,
        ),
    )
}

/**
 * The primary action of a screen, pinned to the bottom so it is reachable without scrolling to it.
 * It is the only filled button on a screen; everything else is a text button or lives in a menu.
 */
@Composable
fun NaqiBottomAction(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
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
        Button(
            onClick = onClick,
            enabled = enabled,
            shape = NaqiTokens.shapeCard,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
        ) { Text(label, style = MaterialTheme.typography.titleMedium) }
    }
}

/**
 * Section label: small, muted, and inset by the same 16dp as the rows of the card beneath it, so the
 * label and the first row's text share an edge.
 */
@Composable
fun SectionHeader(text: String, trailing: @Composable (() -> Unit)? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 32.dp)
            .padding(start = NaqiTokens.space4, bottom = NaqiTokens.space1),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        trailing?.invoke()
    }
}

/** The selection indicator for single-choice rows. */
@Composable
fun SelectDot(selected: Boolean) {
    val cs = MaterialTheme.colorScheme
    val scale by animateFloatAsState(
        targetValue = if (selected) 1f else 0.9f,
        animationSpec = NaqiTokens.calmSpring(),
        label = "selectDotScale",
    )
    val bgColor by animateColorAsState(
        targetValue = if (selected) cs.primary else Color.Transparent,
        animationSpec = NaqiTokens.calmSpring(),
        label = "selectDotBg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) Color.Transparent else cs.outline,
        animationSpec = NaqiTokens.calmSpring(),
        label = "selectDotBorder",
    )

    Box(
        Modifier
            .scale(scale)
            .size(22.dp)
            .clip(CircleShape)
            .background(bgColor)
            .border(1.5.dp, borderColor, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Icon(NaqiIcons.Check, null, tint = cs.onPrimary, modifier = Modifier.size(14.dp))
    }
}

/**
 * The one card surface: white on the paper background in light, one step up from the background in
 * dark. Flat — no outline — so grouping comes from the surface and thin dividers alone.
 */
@Composable
fun naqiCardColor(): Color {
    val cs = MaterialTheme.colorScheme
    return if (cs.background.luminance() > 0.5f) cs.surfaceContainerLowest else cs.surfaceContainer
}

/** A grouped block of rows on [naqiCardColor]. */
@Composable
fun NaqiCard(
    modifier: Modifier = Modifier,
    contentPadding: Dp = NaqiTokens.space4,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(NaqiTokens.shapeCard)
            .background(naqiCardColor())
            .padding(contentPadding),
        content = content,
    )
}

/** Separator between rows of one card; inset so it reads as a grouping, not a cut. */
@Composable
fun NaqiRowDivider(inset: Dp = NaqiTokens.space4) {
    HorizontalDivider(
        Modifier.padding(start = inset, end = inset),
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant,
    )
}

/** Label plus optional helper line — the text column every row on a card uses. */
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
 * A row with a switch. The optional icon is quiet — a plain glyph in the muted text colour, no tinted
 * bubble — so the switch is what carries the state.
 */
@Composable
fun ToggleTile(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    desc: String? = null,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = NaqiTokens.rowMinHeight)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(horizontal = NaqiTokens.space4, vertical = NaqiTokens.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                icon,
                null,
                tint = if (enabled) cs.onSurfaceVariant else cs.onSurfaceVariant.copy(alpha = 0.38f),
                modifier = Modifier.size(24.dp),
            )
            Spacer(Modifier.width(NaqiTokens.space4))
        }
        RowText(title, desc, Modifier.weight(1f), enabled)
        Spacer(Modifier.width(NaqiTokens.space3))
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

/**
 * The row that opens and closes a collapsed group of settings ("Advanced"). A disclosure, not a
 * setting: it reports expanded/collapsed to TalkBack and turns its chevron to match.
 */
@Composable
fun ExpandRow(title: String, expanded: Boolean, onToggle: () -> Unit, desc: String? = null) {
    val cs = MaterialTheme.colorScheme
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, NaqiTokens.calmSpring(), label = "chevron")
    val state = stringResource(if (expanded) R.string.state_expanded else R.string.state_collapsed)
    val action = stringResource(if (expanded) R.string.action_collapse else R.string.action_expand)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = NaqiTokens.rowMinHeight)
            .clickable(role = Role.Button, onClickLabel = action, onClick = onToggle)
            .semantics { stateDescription = state }
            .padding(horizontal = NaqiTokens.space4, vertical = NaqiTokens.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowText(title, desc, Modifier.weight(1f))
        Spacer(Modifier.width(NaqiTokens.space3))
        Icon(NaqiIcons.ExpandMore, null, tint = cs.onSurfaceVariant, modifier = Modifier.rotate(rotation))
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
