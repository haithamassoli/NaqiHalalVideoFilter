package com.haithamassoli.naqi.ui.screen

import android.app.Activity
import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import android.text.format.DateUtils
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.core.graphics.drawable.toBitmap
import com.haithamassoli.naqi.i18n.bidiIsolate
import com.haithamassoli.naqi.media.containerDurationMs
import com.haithamassoli.naqi.publish.PublishPreset
import com.haithamassoli.naqi.ui.NaqiRowDivider
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.work.WorkInfo
import com.haithamassoli.naqi.R
import com.haithamassoli.naqi.data.Battery
import com.haithamassoli.naqi.data.DeviceOem
import com.haithamassoli.naqi.data.Prefs
import com.haithamassoli.naqi.publish.Splitter
import com.haithamassoli.naqi.ui.NaqiBottomAction
import com.haithamassoli.naqi.ui.NaqiCard
import com.haithamassoli.naqi.ui.NaqiIcons
import com.haithamassoli.naqi.ui.NaqiMenuItem
import com.haithamassoli.naqi.ui.NaqiFlexibleTopBar
import com.haithamassoli.naqi.ui.NaqiIconButton
import com.haithamassoli.naqi.ui.RowText
import com.haithamassoli.naqi.ui.naqiSegmentColors
import com.haithamassoli.naqi.ui.naqiSegmentInnerShapes
import com.haithamassoli.naqi.ui.SectionHeader
import com.haithamassoli.naqi.ui.durationText
import com.haithamassoli.naqi.ui.theme.NaqiTokens
import com.haithamassoli.naqi.work.FilterWorker
import com.haithamassoli.naqi.work.JobController
import com.haithamassoli.naqi.work.Publish
import com.haithamassoli.naqi.work.Queue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Step 3: the running/finished job plus everything Naqi has already saved. Job state is read straight
 * from WorkManager, so the screen survives leaving and re-entering the app while a job runs.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun JobsScreen(
    onNewJob: () -> Unit,
    /**
     * Re-enqueue the same job (`long-film-plan.md` Phase 2). Null when the app has no picked video to
     * resume with — after process death the saved state can be gone even though the segments are not.
     */
    onResume: (() -> Unit)? = null,
    /** Ask to delete the source, via the same confirm dialog the notification action opens. */
    onDeleteOriginal: (Uri, String?) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current

    val workFlow = remember { JobController.observe(context) }
    val workInfos by workFlow.collectAsState(initial = emptyList())
    val info = JobController.currentWork(workInfos)
    val running = info?.state?.isFinished == false
    val succeeded = info?.state == WorkInfo.State.SUCCEEDED
    val failed = info?.state == WorkInfo.State.FAILED
    val outputName = info?.outputData?.getString(FilterWorker.KEY_OUTPUT_NAME)
    val outputUri = info?.outputData?.getString(FilterWorker.KEY_OUTPUT_URI)
    // Absent for a download: the quarantine is Naqi's own temp, already gone, and never the user's file.
    val sourceUri = info?.outputData?.getString(FilterWorker.KEY_SOURCE_URI)?.takeIf { it.isNotEmpty() }
    // Once ever, on the first video that ends with the card: read before marking, so it stays up for this visit.
    val endCardHint = remember(outputUri) {
        info?.outputData?.getBoolean(FilterWorker.KEY_END_CARD, false) == true && !Prefs.endCardHintSeen(context)
    }
    LaunchedEffect(endCardHint) { if (endCardHint) Prefs.markEndCardHintSeen(context) }
    // A @StringRes id, so a failure re-localizes if the language changes after the job failed; 0 = absent.
    val outputMessageId = info?.outputData?.getInt(FilterWorker.KEY_OUTPUT_MESSAGE, 0) ?: 0
    val resumable = info?.outputData?.getBoolean(FilterWorker.KEY_RESUMABLE, false) ?: false
    val progress = info?.progress?.getInt(FilterWorker.KEY_PROGRESS, 0) ?: 0
    val stageText = info?.progress?.getString(FilterWorker.KEY_STAGE).orEmpty()
    // Put as a Long by the worker, so it must be read as one — getInt would silently read 0 forever.
    // 0 is also the worker's own "too early to say", and both cases mean the same thing here: show nothing.
    val etaMs = info?.progress?.getLong(FilterWorker.KEY_ETA_MS, 0L) ?: 0L

    // Shared items: the queue the user is waiting on. Empty entirely when nothing was ever shared, so
    // the picker path looks exactly as it did.
    val queue by Queue.items.collectAsState()
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { Queue.load(context) } }
    val queueId = JobController.queueIdOf(info)
    val runningQueueItem = queue.firstOrNull { it.id == queueId }
    val showSaved = succeeded && queueId == null
    val onCancel: (() -> Unit)? = when {
        queueId == null -> { { JobController.cancel(context) } }
        runningQueueItem != null -> { { JobController.cancelItem(context, runningQueueItem) } }
        else -> null // The queue is still loading; never cancel the whole chain by mistake.
    }

    // Always a MediaStore content:// row (work/Publish.kt), so it is safe to hand to other apps as is.
    val savedUri = remember(outputUri) { outputUri?.takeIf { it.isNotEmpty() }?.toUri() }

    // Re-read on resume: "Allow" leaves for a system dialog, and the card must be gone when the user
    // comes back from granting it.
    var showBatteryCard by remember { mutableStateOf(false) }
    // The manufacturer's own battery manager, next in line once the system exemption is answered: it
    // closes hours-long jobs even on an exempted app. Also re-read on resume, for the same reason.
    var showOemCard by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        val unrestricted = Battery.unrestricted(context)
        showBatteryCard = !unrestricted && !Prefs.batteryCardDismissed(context)
        showOemCard = DeviceOem.showCard(
            oem = DeviceOem.current,
            batteryUnrestricted = unrestricted,
            batteryCardShowing = showBatteryCard,
            doneOnDevice = Prefs.oemStepDoneOn(context),
            device = Build.DEVICE,
        )
        onPauseOrDispose {}
    }

    var library by remember { mutableStateOf(emptyList<LibraryItem>()) }
    // Bumped after a delete, so the list re-reads MediaStore instead of guessing what is left.
    var libraryVersion by remember { mutableIntStateOf(0) }
    // Re-read on every job state change so a fresh save shows up without a manual refresh; the queue
    // size too, because a queued item leaves the queue at the moment its output lands in the library.
    LaunchedEffect(info?.state, outputName, queue.size, libraryVersion) {
        library = withContext(Dispatchers.IO) { loadLibrary(context) }
    }

    var pendingDelete by remember { mutableStateOf<LibraryItem?>(null) }
    var publishing by remember { mutableStateOf<Triple<Uri, String, String?>?>(null) }
    publishing?.let { (uri, name, preset) -> PublishSheet(uri, name, onDismiss = { publishing = null }, initial = preset) }
    val scope = rememberCoroutineScope()
    val systemDelete = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        if (it.resultCode == Activity.RESULT_OK) libraryVersion++
    }
    pendingDelete?.let { item ->
        DeleteOutputDialog(
            name = item.name,
            onDismiss = { pendingDelete = null },
            onConfirm = {
                pendingDelete = null
                val uri = item.uri ?: return@DeleteOutputDialog
                scope.launch {
                    val result = withContext(Dispatchers.IO) { runCatching { deleteOutput(context, uri) } }
                    when (val sender = result.getOrNull()) {
                        null -> if (result.isSuccess) {
                            libraryVersion++
                        } else {
                            Toast.makeText(context, R.string.jobs_delete_failed, Toast.LENGTH_SHORT).show()
                        }
                        else -> systemDelete.launch(IntentSenderRequest.Builder(sender).build())
                    }
                }
            },
        )
    }

    // The large title shrinks into the bar as the list scrolls under it, and stays shrunk until the
    // list is back at the top.
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { NaqiFlexibleTopBar(stringResource(R.string.jobs_title), scrollBehavior, onBack = onNewJob) },
        bottomBar = {
            NaqiBottomAction(
                label = stringResource(R.string.jobs_new_job),
                enabled = true,
                onClick = onNewJob,
                icon = NaqiIcons.Add,
            )
        },
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
    ) { pad ->
        // Lazy: the library is every file Naqi ever saved, and a plain scrolling Column composed all
        // of them up front.
        LazyColumn(
            Modifier
                .padding(pad)
                .fillMaxSize(),
            contentPadding = PaddingValues(
                start = NaqiTokens.gutter,
                end = NaqiTokens.gutter,
                top = NaqiTokens.space2,
                bottom = NaqiTokens.space5,
            ),
        ) {
            if (showBatteryCard) item(key = "battery") {
                BatteryCard(
                    onAllow = { Battery.request(context) },
                    onLater = { Prefs.dismissBatteryCard(context); showBatteryCard = false },
                )
                Spacer(Modifier.height(NaqiTokens.sectionGap))
            }
            val oem = DeviceOem.current
            if (showOemCard && oem != null) item(key = "oem") {
                OemCard(
                    oem = oem,
                    onOpen = { oem.open(context) },
                    onDone = { Prefs.markOemStepDone(context, Build.DEVICE); showOemCard = false },
                )
                Spacer(Modifier.height(NaqiTokens.sectionGap))
            }
            item(key = "status") {
                when {
                    running -> JobProgressCard(stageText, progress, etaMs, onCancel)
                    showSaved -> SavedCard(outputName, savedUri, sourceUri, endCardHint, onDeleteOriginal, context) { uri, preset ->
                        publishing = Triple(uri, outputName.orEmpty(), preset)
                    }
                    failed -> NaqiCard {
                        Text(
                            stringResource(if (outputMessageId != 0) outputMessageId else R.string.err_generic),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                        // A long job that died past its first segment kept every finished segment on disk.
                        // Resuming re-runs only what is missing — the whole point of Phase 2.
                        if (resumable && onResume != null) {
                            Spacer(Modifier.height(NaqiTokens.space2))
                            Text(
                                stringResource(R.string.jobs_resume_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(NaqiTokens.space3))
                            // Tonal, not filled: the screen's one filled button is the pinned bottom action.
                            FilledTonalButton(
                                onClick = onResume,
                                shapes = ButtonDefaults.shapes(),
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            ) { Text(stringResource(R.string.action_resume)) }
                        }
                    }
                    // Nothing to report and nothing queued: one muted line, not an empty card that looks
                    // like something went missing.
                    queue.isEmpty() -> Text(
                        stringResource(R.string.jobs_none_running),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = NaqiTokens.space4),
                    )
                }
            }

            if (queue.isNotEmpty()) item(key = "queue") {
                Column {
                    if (running || showSaved || failed) Spacer(Modifier.height(NaqiTokens.sectionGap))
                    QueueCard(queue)
                }
            }

            item(key = "library-header") {
                Column {
                    Spacer(Modifier.height(NaqiTokens.sectionGap))
                    SectionHeader(stringResource(R.string.jobs_library))
                    if (library.isEmpty()) {
                        Text(
                            stringResource(R.string.jobs_library_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = NaqiTokens.space4),
                        )
                    }
                }
            }
            // One segmented list: a lazy list cannot wrap its items in a single parent (the way
            // NaqiSegmentedGroup does), so each row is handed the shape for its place in the list and a
            // 2dp gap below every row but the last keeps them reading as one group.
            itemsIndexed(library, key = { _, item -> item.uri?.toString() ?: item.name }) { index, item ->
                LibraryRow(
                    item,
                    shapes = ListItemDefaults.segmentedShapes(index, library.size, naqiSegmentInnerShapes()),
                    onOpen = { item.uri?.let { view(context, it) } },
                    onDelete = { pendingDelete = item },
                    onPublish = { item.uri?.let { publishing = Triple(it, item.name, null) } },
                    // A deleted row fades out and the rest slide up, instead of the list jumping.
                    modifier = Modifier
                        .animateItem()
                        .padding(bottom = if (index < library.lastIndex) ListItemDefaults.SegmentedGap else 0.dp),
                )
            }
        }
    }
}

/** Same shape as the delete-original confirm; this one is about Naqi's own output. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DeleteOutputDialog(name: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.jobs_delete_title)) },
        text = { Text(stringResource(R.string.jobs_delete_body, bidiIsolate(name)), style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                shapes = ButtonDefaults.shapes(),
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text(stringResource(R.string.action_delete)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.action_keep)) }
        },
    )
}

/**
 * Deletes a file Naqi published. Our own MediaStore rows need no permission — until a reinstall drops
 * that ownership, and then the system has to ask. Returns that system prompt, or null when already done.
 */
private fun deleteOutput(context: Context, uri: Uri): IntentSender? = try {
    context.contentResolver.delete(uri, null, null)
    null
} catch (e: SecurityException) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        MediaStore.createDeleteRequest(context.contentResolver, listOf(uri)).intentSender
    } else {
        (e as? RecoverableSecurityException)?.userAction?.actionIntent?.intentSender ?: throw e
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun JobProgressCard(stage: String, progress: Int, etaMs: Long, onCancel: (() -> Unit)?) {
    val cs = MaterialTheme.colorScheme
    val starting = stringResource(R.string.jobs_stage_starting)
    // The worker reports whole percents; easing between them lets the wave glide instead of tick.
    val shown by animateFloatAsState(progress / 100f, ProgressIndicatorDefaults.ProgressAnimationSpec, label = "progress")
    NaqiCard(contentPadding = 0.dp) {
        Column(Modifier.padding(start = NaqiTokens.space4, end = NaqiTokens.space4, top = NaqiTokens.space4)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stage.ifEmpty { starting },
                        style = MaterialTheme.typography.titleMedium,
                        color = cs.onSurface,
                    )
                    // The worker publishes 0 until it has enough throughput to mean the number; show nothing then.
                    if (etaMs > 0) {
                        Text(
                            stringResource(R.string.jobs_eta_remaining, durationText(etaMs)),
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.width(NaqiTokens.space3))
                // The number is what the user came back to this screen for, so it carries the card.
                // Before the first percent there is none worth showing — "0%" reads as stuck — so a
                // morphing shape says "working" in its place, in the same 48dp.
                Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                    if (progress > 0) {
                        Text(
                            stringResource(R.string.jobs_progress_percent, progress),
                            style = MaterialTheme.typography.displaySmallEmphasized,
                            color = cs.primary,
                        )
                    } else {
                        // Decorative: the wave below is the one thing that reports progress to TalkBack.
                        LoadingIndicator(Modifier.size(48.dp).clearAndSetSemantics {}, color = cs.primary)
                    }
                }
            }
            Spacer(Modifier.height(NaqiTokens.space3))
            LinearWavyProgressIndicator(
                // NaN before the first percent: the wave runs indeterminate (and says so to TalkBack)
                // rather than claiming a stuck 0%, then eases into the real value.
                progress = { if (progress > 0) shown else Float.NaN },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp),
                color = cs.primary,
                trackColor = cs.surfaceContainerHighest,
            )
        }
        // Nothing to cancel: close the card at the same 16dp as its other edges instead of reserving
        // an empty 48dp row.
        if (onCancel == null) {
            Spacer(Modifier.height(NaqiTokens.space4))
            return@NaqiCard
        }
        // The text button brings its own padding, so the smaller end and bottom insets leave the visual
        // margin around "Cancel" at the 16dp around everything else.
        Row(
            Modifier
                .fillMaxWidth()
                .padding(end = NaqiTokens.space2, top = NaqiTokens.space1, bottom = NaqiTokens.space1),
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(onClick = onCancel, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.action_cancel)) }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SavedCard(
    name: String?,
    uri: Uri?,
    sourceUri: String?,
    endCardHint: Boolean,
    onDeleteOriginal: (Uri, String?) -> Unit,
    context: Context,
    onPublish: (Uri, String?) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val audio = isAudioOutput(name)
    val thumb by produceState<ImageBitmap?>(null, uri) {
        value = uri?.let {
            withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.loadThumbnail(it, Size(320, 320), null).asImageBitmap() }.getOrNull()
            }
        }
    }
    // Null until read: a tap before then goes through the sheet, which can wait for it.
    val durationMs by produceState<Long?>(null, uri) {
        value = uri?.let { withContext(Dispatchers.IO) { context.containerDurationMs(it) } }
    }
    // Installed apps only, most used first — the same order the sheet's chips use. Audio has nothing
    // to post to a video platform, so it gets the system chooser alone.
    val apps by produceState(emptyList<Pair<PublishPreset, ImageBitmap>>(), audio) {
        if (!audio) value = withContext(Dispatchers.IO) {
            PublishPreset.ALL
                .mapNotNull { p ->
                    p.installedPackage(context)?.let { pkg ->
                        runCatching { p to context.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap() }
                            .getOrNull()
                    }
                }
                .sortedByDescending { Prefs.presetUses(context, it.first.id) }
        }
    }

    NaqiCard {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(NaqiTokens.shapeCard)
                .clickable(enabled = uri != null, onClickLabel = stringResource(R.string.action_open)) {
                    uri?.let { view(context, it) }
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(width = 88.dp, height = 56.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .background(cs.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                thumb?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                // The thumbnail is the Open button now, so it wears a play mark to say so — scalloped,
                // like the Share tile below, so the card's two "do something" marks match.
                Box(
                    Modifier
                        .size(30.dp)
                        .clip(MaterialShapes.Cookie9Sided.toShape())
                        .background(Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(NaqiIcons.Play, null, tint = Color.White, modifier = Modifier.size(18.dp))
                }
            }
            Spacer(Modifier.width(NaqiTokens.space3))
            Column(Modifier.weight(1f)) {
                Text(
                    name.orEmpty(),
                    style = MaterialTheme.typography.bodyLarge,
                    color = cs.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(NaqiTokens.space1))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(NaqiIcons.Check, null, tint = cs.primary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(NaqiTokens.space1))
                    Text(
                        durationMs?.takeIf { it > 0 }
                            ?.let { stringResource(R.string.jobs_saved_meta, DateUtils.formatElapsedTime(it / 1000)) }
                            ?: stringResource(R.string.jobs_saved_label),
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.primary,
                    )
                }
            }
        }
        // No uri (missing key) means nothing to hand out.
        if (uri != null) {
            Spacer(Modifier.height(NaqiTokens.space4))
            // A tap on an app is the whole flow when the video fits it; only a video that has to be cut
            // goes through the sheet, already on that app's chip.
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
            ) {
                apps.forEach { (preset, icon) ->
                    ShareTile(stringResource(preset.labelRes), { Image(icon, null, Modifier.fillMaxSize()) }) {
                        val d = durationMs
                        if (d == null || preset.requiresSplitting(d)) {
                            onPublish(uri, preset.id)
                        } else {
                            Prefs.countPresetUse(context, preset.id)
                            Splitter.share(context, preset, listOf(uri))
                        }
                    }
                }
                ShareTile(
                    stringResource(if (apps.isEmpty()) R.string.action_share else R.string.action_more),
                    {
                        // App icons bring their own launcher mask; Naqi's own tile takes an expressive
                        // shape so it reads as the odd one out — the system chooser, not an app.
                        Box(
                            Modifier
                                .fillMaxSize()
                                .clip(MaterialShapes.Cookie9Sided.toShape())
                                .background(cs.secondaryContainer),
                            contentAlignment = Alignment.Center,
                        ) { Icon(NaqiIcons.Share, null, tint = cs.onSecondaryContainer) }
                    },
                ) { share(context, uri) }
            }
        }
        if (endCardHint) {
            Spacer(Modifier.height(NaqiTokens.space3))
            Text(
                stringResource(R.string.end_card_hint),
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
            )
        }
        // Offered here as well as on the notification, which is gone the moment it is swiped. A hint with
        // its action rather than a lone button: the sentence says why you would delete. It only ASKS —
        // the confirm dialog is the same one the notification action opens, and the deleting happens there.
        if (sourceUri != null) {
            Spacer(Modifier.height(NaqiTokens.space3))
            // The card already insets its content by 16dp; a second inset would float the line.
            NaqiRowDivider(inset = 0.dp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.jobs_original_still_here),
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = { onDeleteOriginal(sourceUri.toUri(), name) },
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.textButtonColors(contentColor = cs.error),
                ) { Text(stringResource(R.string.action_delete)) }
            }
        }
    }
}

@Composable
private fun ShareTile(label: String, icon: @Composable () -> Unit, onClick: () -> Unit) {
    Column(
        Modifier
            .width(76.dp)
            .clip(NaqiTokens.shapeCard)
            .clickable(onClick = onClick)
            .padding(vertical = NaqiTokens.space2),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(48.dp)) { icon() }
        Spacer(Modifier.height(NaqiTokens.space1))
        // Two lines: "Instagram Story" and "Instagram Reels" are told apart by their second word.
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LibraryRow(
    item: LibraryItem,
    shapes: ListItemShapes,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
    onPublish: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val uri = item.uri
    val openLabel = stringResource(R.string.action_open)
    SegmentedListItem(
        onClick = onOpen,
        shapes = shapes,
        enabled = uri != null,
        // The tap is the only way to open, so it has to say so out loud to a screen reader.
        modifier = if (uri != null) modifier.semantics { onClick(label = openLabel) { onOpen(); true } } else modifier,
        colors = naqiSegmentColors(),
        leadingContent = {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(MaterialShapes.Square.toShape())
                    .background(cs.secondaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (isAudioOutput(item.name)) NaqiIcons.MusicOff else NaqiIcons.Video,
                    null, tint = cs.onSecondaryContainer, modifier = Modifier.size(24.dp),
                )
            }
        },
        supportingContent = { Text(formatSize(item.bytes), style = MaterialTheme.typography.bodyMedium) },
        // Tapping the row already opens it, so a trailing "Open" only repeated the row. Share and Delete
        // sit behind one overflow: Delete is destructive and must not be a one-tap peer of Share.
        // [loadLibrary] builds this uri with ContentUris, so it is content:// and safe to hand out as is.
        trailingContent = uri?.let { { LibraryMenu(item, it, onDelete, onPublish) } },
    ) {
        Text(
            item.name,
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * The library row's overflow, as an expressive grouped menu: Share and Prepare to post together, and
 * Delete alone in its own group, in red, so the destructive one sits apart from the other two.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LibraryMenu(item: LibraryItem, uri: Uri, onDelete: () -> Unit, onPublish: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    Box {
        NaqiIconButton(NaqiIcons.More, stringResource(R.string.action_more), onClick = { menu = true })
        DropdownMenuPopup(expanded = menu, onDismissRequest = { menu = false }) {
            // Scrolls, as the old DropdownMenu did: in a short split-screen window with large text the
            // last action (Delete) would otherwise be clipped with no way to reach it.
            Column(Modifier.verticalScroll(rememberScrollState())) {
                // Audio has nothing to post to a video platform, so its first group is Share alone.
                val shareCount = if (isAudioOutput(item.name)) 1 else 2
                DropdownMenuGroup(shapes = MenuDefaults.groupShape(0, 2)) {
                    NaqiMenuItem(stringResource(R.string.action_share), 0, shareCount, onClick = { menu = false; share(context, uri) })
                    if (shareCount == 2) {
                        NaqiMenuItem(stringResource(R.string.action_prepare_publish), 1, shareCount, onClick = { menu = false; onPublish() })
                    }
                }
                Spacer(Modifier.height(MenuDefaults.GroupSpacing))
                DropdownMenuGroup(shapes = MenuDefaults.groupShape(1, 2)) {
                    NaqiMenuItem(stringResource(R.string.action_delete), 0, 1, onClick = { menu = false; onDelete() }, textColor = cs.error)
                }
            }
        }
    }
}

private data class LibraryItem(val name: String, val bytes: Long, val uri: Uri?)

/**
 * The extension, not the mime: this is asked about a *name* the job reported, before there is a uri to
 * ask MediaStore about. `.m4a` is what the audio-only shape writes and the only output that is not an
 * mp4 — [FilterWorker]'s `outputName(uri, ext = "m4a")` is the one place it comes from.
 */
private fun isAudioOutput(name: String?): Boolean = name?.endsWith(".m4a", ignoreCase = true) == true

/** Newest first, straight out of MediaStore — our own contributions need no permission to read back. */
private fun loadLibrary(context: Context): List<LibraryItem> = runCatching {
    // Files, not Video: the audio-only shape publishes into Music/Naqi, which a Video-collection query
    // cannot see — the app would have made a file it then refuses to list. One query over both
    // directories keeps them in one date order; scoped storage still limits the rows to this app's own,
    // which is exactly Naqi's output. MEDIA_TYPE pins it to real media so no stray row can appear.
    val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    context.contentResolver.query(
        collection,
        arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE),
        "(${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? OR ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?) " +
            "AND ${MediaStore.Files.FileColumns.MEDIA_TYPE} IN " +
            "(${MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO}, ${MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO}) " +
            // Publish-ready parts are copies of a video already listed, not new output.
            "AND ${MediaStore.MediaColumns.RELATIVE_PATH} NOT LIKE ?",
        arrayOf(
            "${Environment.DIRECTORY_MOVIES}/Naqi/%",
            "${Environment.DIRECTORY_MUSIC}/Naqi/%",
            "${Environment.DIRECTORY_MOVIES}/${Splitter.PARTS_DIR}/%",
        ),
        "${MediaStore.MediaColumns.DATE_ADDED} DESC",
    )?.use { c ->
        buildList {
            while (c.moveToNext()) {
                add(LibraryItem(c.getString(1), c.getLong(2), ContentUris.withAppendedId(collection, c.getLong(0))))
            }
        }
    }.orEmpty()
}.getOrDefault(emptyList())

/**
 * The output's own mime, falling back to [Publish.MIME_MP4]. Asked of the resolver rather than threaded down
 * from the job: the audio-only shape publishes an `.m4a`, and handing that to a video player is how a
 * finished job looks broken. MediaStore already knows which it is.
 */
private fun mimeOf(context: Context, uri: Uri): String = context.contentResolver.getType(uri) ?: Publish.MIME_MP4

// runCatching: a device with no video player / no share target must not take the app down.
private fun view(context: Context, uri: Uri) {
    val intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, mimeOf(context, uri))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { context.startActivity(intent) }
        .onFailure { Toast.makeText(context, R.string.jobs_open_failed, Toast.LENGTH_SHORT).show() }
}

private fun share(context: Context, uri: Uri) {
    val intent = Intent(Intent.ACTION_SEND)
        .setType(mimeOf(context, uri))
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching {
        context.startActivity(Intent.createChooser(intent, context.getString(R.string.jobs_share_chooser_title)))
    }
}

/**
 * Whole resource strings rather than a number glued to a unit — same rule [durationText] follows, and
 * for the same reason: Arabic wants its own digits AND its own unit word ("غيغابايت"), which
 * `"%.1f GB".format(...)` cannot produce.
 */
@Composable
private fun formatSize(bytes: Long): String =
    if (bytes >= 1_000_000_000) stringResource(R.string.jobs_size_gb, bytes / 1e9f)
    else stringResource(R.string.jobs_size_mb, bytes / 1e6f)

/** Why the battery exemption matters, asked where the user watches the queue — see [Battery]. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BatteryCard(onAllow: () -> Unit, onLater: () -> Unit) {
    NaqiCard {
        RowText(stringResource(R.string.battery_card_title), stringResource(R.string.battery_card_body))
        Spacer(Modifier.height(NaqiTokens.space3))
        // Tonal "Allow" beside a text "Not now": the screen's one filled button is the pinned bottom
        // action, but the card still has a way it would rather you answer.
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(NaqiTokens.space2, Alignment.End),
        ) {
            TextButton(onClick = onLater, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.battery_card_later)) }
            FilledTonalButton(onClick = onAllow, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.battery_card_allow)) }
        }
    }
}

/**
 * The manufacturer's extra step — see [DeviceOem]. Nothing can read whether it was done, so the how-to
 * stays on the card and "I've done this" is the user's word for it; the same row stays in Settings.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun OemCard(oem: DeviceOem, onOpen: () -> Unit, onDone: () -> Unit) {
    NaqiCard {
        RowText(stringResource(R.string.oem_card_title), stringResource(R.string.oem_card_lead))
        Spacer(Modifier.height(NaqiTokens.space2))
        Text(
            stringResource(oem.howToRes),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(NaqiTokens.space3))
        // Same pairing as the battery card: tonal for the way forward, text for "leave me be".
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(NaqiTokens.space2, Alignment.End),
        ) {
            TextButton(onClick = onDone, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.oem_card_done)) }
            FilledTonalButton(onClick = onOpen, shapes = ButtonDefaults.shapes()) { Text(stringResource(R.string.oem_open_settings)) }
        }
    }
}
