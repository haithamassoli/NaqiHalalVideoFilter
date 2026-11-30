package com.haithamassoli.naqi.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.work.Data
import androidx.work.WorkInfo
import com.haithamassoli.naqi.R
import com.haithamassoli.naqi.download.DownloadWorker
import com.haithamassoli.naqi.ui.NaqiIconButton
import com.haithamassoli.naqi.ui.NaqiIcons
import com.haithamassoli.naqi.ui.NaqiSegmentedGroup
import com.haithamassoli.naqi.ui.SectionHeader
import com.haithamassoli.naqi.ui.downloadStatsText
import com.haithamassoli.naqi.ui.naqiSegmentColors
import com.haithamassoli.naqi.work.FilterWorker
import com.haithamassoli.naqi.work.JobController
import com.haithamassoli.naqi.work.Queue

/**
 * The share queue, shown above the single-job card on the jobs screen.
 *
 * Deliberately not its own screen: the queue and the running job are the same question ("what is Naqi
 * doing?"), and splitting them would mean the user has to know which of two places to look. The legacy
 * picker path renders exactly as before — this section is simply absent when nothing was ever shared.
 *
 * **One list, one row per item.** It used to be a full bordered card per item — title, state, error and
 * a row of text buttons, ~130dp each — so three shared links filled the screen before the running job
 * was even visible. Now: one segmented list, one compact row per item, a status glyph carrying the state
 * that used to need its own line, and exactly one action per row. A finished item leaves the queue for
 * the library ([com.haithamassoli.naqi.work.QueuedWorker.finished]). "Clear failed" moved into the
 * section header, where it reads as a list action instead of a stray button under the last item.
 *
 * State comes from `queue.json` rather than `WorkInfo`, because a queue-driven run always returns
 * success; see [Queue].
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun QueueCard(items: List<Queue.Item>) {
    val context = LocalContext.current
    // One download runs at a time, so the running download's progress belongs to the DOWNLOADING row.
    val downloads by remember { JobController.observeDownloads(context) }.collectAsState(initial = emptyList())
    val live = downloads.firstOrNull { it.state == WorkInfo.State.RUNNING }?.progress

    SectionHeader(
        stringResource(R.string.queue_eyebrow),
        trailing = {
            if (items.any { it.state.isTerminal }) {
                TextButton(onClick = { Queue.clearTerminal(context) }, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(R.string.queue_clear_failed), style = MaterialTheme.typography.labelLarge)
                }
            }
        },
    )
    NaqiSegmentedGroup {
        items.forEach { q ->
            // Keyed by id: when an item finishes and leaves, the rows below keep their own state.
            item(key = q.id) { shapes ->
                QueueRow(q, stateLabel(q.state, items), live.takeIf { q.state == Queue.State.DOWNLOADING }, shapes)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun QueueRow(item: Queue.Item, stateLabel: Int, live: Data?, shapes: ListItemShapes) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val failed = item.state == Queue.State.FAILED
    val percent = live?.getInt(FilterWorker.KEY_PROGRESS, 0) ?: 0
    val stats = live?.let {
        downloadStatsText(
            context,
            it.getLong(DownloadWorker.KEY_DL_DONE, -1),
            it.getLong(DownloadWorker.KEY_DL_TOTAL, -1),
            it.getLong(DownloadWorker.KEY_DL_BPS, -1),
            it.getLong(FilterWorker.KEY_ETA_MS, 0),
        )
    }?.takeIf { it.isNotEmpty() }

    // Not clickable: the row only reports. Its one action is the trailing button.
    SegmentedListItem(
        shapes = shapes,
        colors = naqiSegmentColors(),
        leadingContent = { StatusGlyph(item.state, percent) },
        supportingContent = {
            // A failure says why on this line rather than adding a third one; the state name would only
            // repeat what the red glyph already says.
            val error = item.error?.takeIf { it != 0 }
            Text(
                stats ?: stringResource(error ?: stateLabel),
                style = MaterialTheme.typography.bodySmall,
                color = if (failed) cs.error else cs.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        // Exactly one action per row. A failed item offers the only thing worth doing to it; getting rid
        // of it is "Clear failed" in the header, which does the lot.
        trailingContent = {
            if (failed) {
                TextButton(onClick = { JobController.retry(context, item) }, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(R.string.action_retry))
                }
            } else {
                NaqiIconButton(NaqiIcons.Close, stringResource(R.string.action_cancel), onClick = { JobController.cancelItem(context, item) })
            }
        },
    ) {
        Text(
            item.title ?: stringResource(R.string.share_untitled),
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 24dp of state: a morphing shape while it works, a ring that fills while it downloads, a scalloped
 * tick when it lands, a plain round cross when it doesn't. Done and failed differ in outline as well as
 * colour, so the two still read apart without it.
 *
 * Every variant is drawn inside one fixed 24dp box, so the titles beside them share one edge whatever
 * the state. Both indicators default to a 48dp container; sized down here, they scale with it.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun StatusGlyph(state: Queue.State, percent: Int) {
    val cs = MaterialTheme.colorScheme
    val glyph = 24.dp
    Box(Modifier.size(glyph), contentAlignment = Alignment.Center) {
        when (state) {
            // Determinate once a download reports a size; an indeterminate shape while it resolves
            // formats or filters, since neither has a number worth showing here.
            Queue.State.DOWNLOADING, Queue.State.FILTERING -> if (state == Queue.State.DOWNLOADING && percent > 0) {
                // The library's wave is drawn for 48dp; at half the size it needs half the stroke and
                // wavelength, or the ring closes up into a blob.
                val stroke = with(LocalDensity.current) { Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round) }
                CircularWavyProgressIndicator(
                    progress = { percent / 100f },
                    modifier = Modifier.size(glyph),
                    color = cs.primary,
                    trackColor = cs.surfaceContainerHighest,
                    stroke = stroke,
                    trackStroke = stroke,
                    gapSize = 2.dp,
                    wavelength = 8.dp,
                )
            } else {
                LoadingIndicator(Modifier.size(glyph), color = cs.primary)
            }

            Queue.State.DONE -> Box(
                Modifier
                    .size(glyph)
                    .clip(MaterialShapes.Cookie9Sided.toShape())
                    .background(cs.primary),
                contentAlignment = Alignment.Center,
            ) { Icon(NaqiIcons.Check, null, tint = cs.onPrimary, modifier = Modifier.size(14.dp)) }

            Queue.State.FAILED -> Box(
                Modifier
                    .size(glyph)
                    .clip(CircleShape)
                    .background(cs.error),
                contentAlignment = Alignment.Center,
            ) { Icon(NaqiIcons.Close, null, tint = cs.onError, modifier = Modifier.size(14.dp)) }

            // Waiting: an empty ring, so a queued item reads as "nothing is happening to this yet".
            else -> Box(
                Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .border(2.dp, cs.outlineVariant, CircleShape),
            )
        }
    }
}

private fun stateLabel(state: Queue.State, items: List<Queue.Item>) = when (state) {
    Queue.State.PENDING_DOWNLOAD -> if (items.any { it.state == Queue.State.DOWNLOADING }) {
        R.string.queue_state_waiting_download
    } else {
        R.string.queue_state_pending_download
    }
    Queue.State.DOWNLOADING -> R.string.stage_downloading
    Queue.State.PENDING_FILTER -> if (items.any { it.state == Queue.State.FILTERING }) {
        R.string.queue_state_waiting_filter
    } else {
        R.string.queue_state_pending_filter
    }
    Queue.State.FILTERING -> R.string.queue_state_filtering
    Queue.State.DONE -> R.string.queue_state_done
    Queue.State.FAILED -> R.string.queue_state_failed
}
