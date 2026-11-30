@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package com.haithamassoli.naqi.ui.screen

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.RangeSliderState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.net.toUri
import com.haithamassoli.naqi.R
import com.haithamassoli.naqi.data.Prefs
import com.haithamassoli.naqi.download.Downloader
import com.haithamassoli.naqi.model.FilterOps
import com.haithamassoli.naqi.ui.ContentTile
import com.haithamassoli.naqi.ui.ExpandRow
import com.haithamassoli.naqi.ui.NaqiIcons
import com.haithamassoli.naqi.ui.NaqiPrimaryButton
import com.haithamassoli.naqi.ui.NaqiSegmentedGroup
import com.haithamassoli.naqi.ui.SectionHeader
import com.haithamassoli.naqi.ui.ToggleTile
import com.haithamassoli.naqi.ui.theme.NaqiTokens
import com.haithamassoli.naqi.work.JobController
import com.haithamassoli.naqi.work.Preflight
import com.haithamassoli.naqi.work.Queue

/** What arrived on the share intent. */
sealed interface Shared {
    /** `ACTION_SEND text/plain` — a link to fetch. */
    data class Link(val url: String) : Shared

    // NOTE: the mime is deliberately not written with a star anywhere in a comment in this file —
    // Kotlin block comments NEST, so a "video/" followed by a star opens one and swallows the rest.
    /** `ACTION_SEND` with a `video/` mime — a file that already exists; no download, no quarantine. */
    data class LocalFile(val uri: Uri, val name: String?) : Shared
}

/**
 * The one sheet both share flows land in (PRD flows A and B).
 *
 * It opens immediately, matching Seal's quick path: a network round-trip before showing the controls
 * would make sharing feel like an app launch. Metadata arrives *behind* the controls instead —
 * [Downloader.probe] fills in the title, duration and size when it lands, and the download it queues
 * starts from that same extraction. Nothing waits on it; Download works the moment the sheet opens.
 *
 * The two flows differ in three places and are otherwise the same screen: a file has no Quality (there
 * is nothing to choose — the file exists), its primary button says Filter, and that button is disabled
 * when both filters are off, because filtering nothing is a no-op the user should not be able to queue.
 *
 * Quality is a scrollable row of chips, and the filters are switch rows in one segmented group. Detailed
 * controls stay behind its Advanced options row so the quick path remains short.
 */
@Composable
fun ShareSheet(
    shared: Shared,
    onDismiss: () -> Unit,
    onQueued: () -> Unit,
    /**
     * The two decisions the pick screen already asked for, when the sheet is opened from its link
     * field. Toggles and coverage travel; other saved tuning stays because carrying its
     * whole [FilterOps] would silently reset strictness and blur amount. Null from the share intent,
     * which has no screen behind it.
     */
    initialOps: FilterOps? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val isLink = shared is Shared.Link

    var ops by rememberSaveable {
        val saved = Prefs.ops(context)
        mutableStateOf(
            if (initialOps == null) saved
            else saved.copy(
                removeMusic = initialOps.removeMusic, censorWho = initialOps.censorWho,
                bodyBlur = initialOps.bodyBlur, bodyPrecise = initialOps.bodyPrecise,
                wholeFrameBlur = initialOps.wholeFrameBlur,
            ),
        )
    }
    var quality by rememberSaveable { mutableStateOf(Prefs.quality(context)) }
    var showAdvanced by rememberSaveable { mutableStateOf(false) }
    // What the faces toggle turns back ON to. Turning a filter off must not erase its saved Who choice.
    var lastWho by rememberSaveable { mutableStateOf(Prefs.lastWho(context)) }

    // Kept across quality changes: the re-probe replaces it when it lands, and a failed one keeps the last.
    var info by remember { mutableStateOf<Downloader.Info?>(null) }

    // «Skip silence» is remembered like quality; «Part of the video» is per link, so it always starts off.
    var skipSilence by rememberSaveable { mutableStateOf(Prefs.skipSilence(context)) }
    var clipOn by rememberSaveable { mutableStateOf(false) }
    var clipStart by rememberSaveable { mutableFloatStateOf(0f) }
    var clipEnd by rememberSaveable { mutableFloatStateOf(0f) }

    // Audio has no picture to blur, so the option is disabled rather than obeyed-and-ignored. Disabled
    // rather than hidden: switching quality must not make the row under the user's finger disappear.
    val audioOnly = isLink && quality == Downloader.Quality.AUDIO
    val effectiveOps = if (audioOnly) ops.copy(censorWho = FilterOps.NONE) else ops

    // Re-keyed on what changes the format choice: the size shown is always for what would be fetched.
    // The first run goes to the network; the rest re-select locally from the saved extraction (~0.3 s).
    if (shared is Shared.Link) {
        val processing = Downloader.Processing.of(effectiveOps)
        LaunchedEffect(quality, processing) {
            Downloader.probe(context, shared.url, quality, processing)?.let { info = it }
        }
    }
    val title = (shared as? Shared.LocalFile)?.name ?: info?.title
    // The range needs a length to pick from; until the probe says how long the video is, the row waits.
    val durationSec = info?.durationSec?.takeIf { it > 0 } ?: 0L
    // Clamped once, here, and used for both the slider and the queue: what is shown is what is fetched.
    val rangeStart = clipStart.toLong().coerceIn(0L, (durationSec - 1).coerceAtLeast(0L))
    val rangeEnd = clipEnd.toLong().coerceIn(rangeStart + 1, durationSec.coerceAtLeast(rangeStart + 1))
    // The whole video selected is no clip at all, and keeps the faster whole-file download.
    val clip = if (clipOn && durationSec > 0) {
        Downloader.Clip(rangeStart, rangeEnd).takeIf { it.startSec > 0 || it.endSec < durationSec }
    } else {
        null
    }
    // A part was asked for but the length isn't known yet (or after a restore): never fetch it all instead.
    val clipPending = clipOn && durationSec == 0L
    val fullBytes = info?.sizeBytes?.coerceAtLeast(0L) ?: 0L
    val sizeBytes = clip?.scale(fullBytes, durationSec) ?: fullBytes

    fun queue() {
        // Also reached from the permission callback, which can land after a recreation before the probe
        // does: a part was asked for, so never queue the whole video in its place.
        if (clipPending) return
        Prefs.save(context, ops, quality, skipSilence)
        // Everything goes through the queue, including a local file: one list, one place the user looks,
        // and one set of retry/cancel rules regardless of where the item came from.
        val item = when (shared) {
            is Shared.Link -> Queue.Item(
                url = shared.url,
                title = title,
                state = Queue.State.PENDING_DOWNLOAD,
                ops = effectiveOps,
                quality = quality.name,
                sizeBytes = sizeBytes,
                skipSilence = audioOnly && skipSilence,
                clip = clip,
            )

            is Shared.LocalFile -> Queue.Item(
                sourceUri = shared.uri.toString(),
                title = title,
                state = Queue.State.PENDING_FILTER,
                ops = effectiveOps,
            )
        }
        JobController.enqueue(context, item)
        onQueued()
    }

    // Same contract OptionsScreen uses: start either way, because a denied notification hides the
    // progress but does not stop the job. Asked on the first primary tap, not at share time.
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        queue()
    }

    fun onPrimary() {
        val needsNotif = Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        if (needsNotif) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS) else queue()
    }

    // Space is checked here rather than only in the worker so the refusal arrives before the item is
    // queued — "it failed four items later" is not a useful thing to tell someone about disk space.
    val spaceError = if (isLink) {
        Preflight.checkSpaceForDownload(context, sizeBytes, effectiveOps) ?: 0
    } else {
        0
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        // Hidden first, so the sheet slides up when it appears; no half-open stop, the controls fit.
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
        modifier = modifier,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = NaqiTokens.gutter)
                .padding(bottom = NaqiTokens.space6),
        ) {
            // ---- Header: title + domain ----
            Column {
                Text(
                    title ?: stringResource(R.string.share_untitled),
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                subtitle(shared, info, sizeBytes)?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(Modifier.height(NaqiTokens.space5))

            // ---- Quality (links only) — one row instead of three ----
            if (isLink) {
                SectionHeader(stringResource(R.string.share_eyebrow_quality))
                // Chips, not a connected button group: five equal segments cut "Audio only" to an ellipsis
                // on a phone, so each chip takes its own width and the row wraps — every quality stays in
                // view rather than one hiding past the edge. Single choice, so the row is one radio group
                // to TalkBack; the selected chip fills and turns its corners round.
                FlowRow(
                    Modifier
                        .fillMaxWidth()
                        .selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(NaqiTokens.space2),
                ) {
                    Downloader.Quality.entries.forEach { q ->
                        FilterChip(
                            selected = quality == q,
                            onClick = { quality = q },
                            label = { Text(stringResource(qualityLabel(q)), maxLines = 1) },
                            shapes = FilterChipDefaults.shapes(),
                            modifier = Modifier.semantics { role = Role.RadioButton },
                        )
                    }
                }
                Spacer(Modifier.height(NaqiTokens.space3))
                ClipCard(
                    on = clipOn,
                    durationSec = durationSec,
                    start = rangeStart,
                    end = rangeEnd,
                    onToggle = { on ->
                        clipOn = on
                        // First time open: the whole video, so the user only drags what they want gone.
                        if (on && clipEnd <= 0f) clipEnd = durationSec.toFloat()
                    },
                    onRange = { s, e -> clipStart = s; clipEnd = e },
                )
                Spacer(Modifier.height(NaqiTokens.space5))
            }

            // ---- Filters ----
            SectionHeader(stringResource(R.string.share_eyebrow_filters))
            // Rows that come and go are keyed, so the switches after them keep their own state.
            NaqiSegmentedGroup {
                item("music") { shapes ->
                    ToggleTile(
                        title = stringResource(R.string.pick_op_music_title),
                        icon = NaqiIcons.MusicOff,
                        checked = ops.removeMusic,
                        onCheckedChange = { ops = ops.copy(removeMusic = it) },
                        shapes = shapes,
                    )
                }
                item("faces") { shapes ->
                    ToggleTile(
                        title = stringResource(R.string.pick_op_faces_title),
                        icon = NaqiIcons.Shield,
                        checked = effectiveOps.censorFaces,
                        enabled = !audioOnly,
                        onCheckedChange = { ops = ops.copy(censorWho = if (it) lastWho else FilterOps.NONE) },
                        shapes = shapes,
                    )
                }
                if (effectiveOps.censorFaces && !showAdvanced) {
                    item("nsfw") { shapes ->
                        ToggleTile(
                            title = stringResource(R.string.opt_nsfw_title),
                            checked = ops.censorNsfw,
                            onCheckedChange = { ops = ops.copy(censorNsfw = it) },
                            shapes = shapes,
                        )
                    }
                }
                // Audio only: there is no picture to keep in sync, so silence can simply be cut out.
                if (audioOnly) {
                    item("skipSilence") { shapes ->
                        ToggleTile(
                            title = stringResource(R.string.share_skip_silence_title),
                            desc = stringResource(R.string.share_skip_silence_desc),
                            icon = NaqiIcons.SkipSilence,
                            checked = skipSilence,
                            onCheckedChange = { skipSilence = it },
                            shapes = shapes,
                        )
                    }
                }
                // The disclosure closes the group it belongs to; with every filter off there is nothing to tune.
                if (effectiveOps.any) {
                    item("advanced") { shapes ->
                        ExpandRow(
                            title = stringResource(R.string.share_advanced_options),
                            expanded = showAdvanced,
                            onToggle = { showAdvanced = !showAdvanced },
                            shapes = shapes,
                        )
                    }
                }
            }

            if (showAdvanced) {
                Spacer(Modifier.height(NaqiTokens.space3))
                // Already behind this sheet's own disclosure, so no second "Advanced" inside it.
                FilterOptions(effectiveOps, collapseAdvanced = false) { updated ->
                    if (updated.censorFaces) lastWho = updated.censorWho
                    // Audio-only temporarily disables picture filters; changing an audio option must
                    // not erase the face choice that should return when video quality is selected.
                    ops = if (audioOnly) ops.copy(keepStems = updated.keepStems) else updated
                }
            }

            // ---- Warnings ----
            if (!showAdvanced && effectiveOps.censorFaces && effectiveOps.bodyBlur && !effectiveOps.wholeFrameBlur) {
                Spacer(Modifier.height(NaqiTokens.space3))
                Text(stringResource(if (effectiveOps.bodyPrecise) R.string.opt_precise_warning else R.string.opt_body_warning),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (spaceError != 0) {
                Spacer(Modifier.height(NaqiTokens.space3))
                Text(
                    stringResource(spaceError),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            // ---- Actions: the primary takes the width it deserves ----
            Spacer(Modifier.height(NaqiTokens.space5))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(R.string.action_cancel))
                }
                Spacer(Modifier.width(NaqiTokens.space3))
                NaqiPrimaryButton(
                    label = stringResource(if (isLink) R.string.action_download else R.string.action_filter),
                    // A local file with no filters selected has nothing to do — the file already exists.
                    // A link with no filters is still a download, so it stays enabled.
                    enabled = spaceError == 0 && !clipPending && (isLink || effectiveOps.any),
                    onClick = ::onPrimary,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/**
 * «Part of the video»: a switch row, and once on, a second row with a two-thumb slider over the video's
 * length and the chosen start, end and length spelled out under it. Disabled (not hidden) until the
 * probe has the duration.
 */
@Composable
private fun ClipCard(
    on: Boolean,
    durationSec: Long,
    start: Long,
    end: Long,
    onToggle: (Boolean) -> Unit,
    onRange: (Float, Float) -> Unit,
) {
    NaqiSegmentedGroup {
        item("clip") { shapes ->
            ToggleTile(
                title = stringResource(R.string.share_clip_title),
                desc = stringResource(if (durationSec > 0) R.string.share_clip_desc else R.string.share_clip_waiting),
                icon = NaqiIcons.Range,
                checked = on,
                // Switching it off always works; on needs the length to pick from.
                enabled = on || durationSec > 0,
                onCheckedChange = onToggle,
                shapes = shapes,
            )
        }
        if (on && durationSec > 0) {
            item("range") { shapes -> ContentTile(shapes) { ClipRange(durationSec, start, end, onRange) } }
        }
    }
}

@Composable
private fun ClipRange(durationSec: Long, start: Long, end: Long, onRange: (Float, Float) -> Unit) {
    val max = durationSec.toFloat()
    val s = start.toFloat()
    val e = end.toFloat()
    // A new length is a new track, so the state is remade when the probe reports one. The chosen start
    // and end live (saveably) with the sheet; this state only mirrors them.
    val state = remember(max) { RangeSliderState(startValue = s, endValue = e, trackRange = 0f..max) }
    // The sheet's clamped values are the truth: follow them whenever they move without a drag.
    SideEffect { state.setRange(s, e) }
    RangeSlider(
        state = state,
        // Whole seconds, and never an empty range: the end stays at least a second after the start.
        onValueChange = { r ->
            val ns = r.start.toLong().toFloat()
            val ne = r.endInclusive.toLong().toFloat().coerceAtMost(max)
            if (ne - ns >= 1f) {
                state.setRange(ns, ne)
                onRange(ns, ne)
            }
        },
    )
    Row(Modifier.fillMaxWidth()) {
        val cs = MaterialTheme.colorScheme
        Text(DateUtils.formatElapsedTime(s.toLong()), style = MaterialTheme.typography.labelLarge)
        Text(
            stringResource(R.string.share_clip_length, DateUtils.formatElapsedTime((e - s).toLong())),
            style = MaterialTheme.typography.bodySmall,
            color = cs.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        Text(DateUtils.formatElapsedTime(e.toLong()), style = MaterialTheme.typography.labelLarge)
    }
}

/** Sets both thumbs without either setter clamping against the other's old value. */
private fun RangeSliderState.setRange(start: Float, end: Float) {
    if (start == startValue && end == endValue) return
    if (start > endValue) {
        endValue = end
        startValue = start
    } else {
        startValue = start
        endValue = end
    }
}

/**
 * `youtube.com · 2:26 · 55 MB` for a link, each part once known; nothing for a local file, whose name is
 * already the title. [sizeBytes] is what will actually be fetched — a clip's share of the whole.
 */
@Composable
private fun subtitle(shared: Shared, info: Downloader.Info?, sizeBytes: Long): String? {
    if (shared !is Shared.Link) return null
    val context = LocalContext.current
    return listOfNotNull(
        runCatching { shared.url.toUri().host?.removePrefix("www.") }.getOrNull(),
        info?.durationSec?.takeIf { it > 0 }?.let { DateUtils.formatElapsedTime(it) },
        sizeBytes.takeIf { it > 0 }?.let { Formatter.formatShortFileSize(context, it) },
    ).joinToString(" · ").ifEmpty { null }
}

private fun qualityLabel(q: Downloader.Quality) = when (q) {
    Downloader.Quality.BEST -> R.string.share_quality_best
    Downloader.Quality.P1080 -> R.string.share_quality_1080
    Downloader.Quality.P720 -> R.string.share_quality_720
    Downloader.Quality.P480 -> R.string.share_quality_480
    Downloader.Quality.AUDIO -> R.string.share_quality_audio
}
