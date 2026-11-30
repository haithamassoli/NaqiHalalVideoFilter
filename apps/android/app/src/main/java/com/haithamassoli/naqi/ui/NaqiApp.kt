package com.haithamassoli.naqi.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.haithamassoli.naqi.BuildConfig
import com.haithamassoli.naqi.data.Prefs
import com.haithamassoli.naqi.update.WhatsNew
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.haithamassoli.naqi.model.FilterOps
import com.haithamassoli.naqi.ui.screen.AboutScreen
import com.haithamassoli.naqi.ui.screen.JobsScreen
import com.haithamassoli.naqi.ui.screen.OnboardingScreen
import com.haithamassoli.naqi.ui.screen.OptionsScreen
import com.haithamassoli.naqi.ui.screen.PickOpsScreen
import com.haithamassoli.naqi.work.JobController

private enum class Step { Pick, Options, Jobs, About }

/**
 * The whole app: three linear steps over one piece of shared state (the picked video + its [FilterOps]).
 * A `when` plus a [BackHandler] covers this — a nav library would add a dependency and a route DSL to
 * express a straight line.
 */
@Composable
fun NaqiApp(
    /** Changes whenever a notification body asks to show the activities screen. */
    activitiesRequest: Int = 0,
    /** Hands a source back to the activity's confirm-then-delete; the Saved card's only use for it. */
    onDeleteOriginal: (Uri, String?) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
    /** A source already picked on a fresh start. Only the profiling variants pass one (BenchmarkPick). */
    initialPick: Uri? = null,
) {
    // rememberSaveable, not remember: a filter job runs for minutes, so rotation and process death
    // are both likely mid-job. Plain remember would drop the user back on Pick with no route to the
    // running job — and the only way forward there (Start) REPLACEs the very job they were watching.
    var step by rememberSaveable {
        mutableStateOf(if (activitiesRequest > 0) Step.Jobs else Step.Pick)
    }
    var pickedUri by rememberSaveable { mutableStateOf(initialPick) }
    var pickedName by rememberSaveable { mutableStateOf<String?>(null) }
    var ops by rememberSaveable { mutableStateOf(FilterOps()) }

    LaunchedEffect(activitiesRequest) {
        if (activitiesRequest > 0) step = Step.Jobs
    }

    // Process death loses even saved state, so re-attach to a live job on a cold start. Downloads are
    // watched too, not just filter jobs: a share that only queued a download would otherwise leave the
    // user staring at the pick screen with no sign that anything happened.
    val context = LocalContext.current
    val jobs by remember { JobController.observe(context) }.collectAsState(initial = emptyList())
    val downloads by remember { JobController.observeDownloads(context) }.collectAsState(initial = emptyList())
    var attached by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(jobs, downloads) {
        if (attached) return@LaunchedEffect
        if ((jobs + downloads).any { !it.state.isFinished }) {
            step = Step.Jobs
            attached = true
        }
    }

    // First launch only. After everything above so the hooks keep a stable order; the tour's picks
    // seed this session's ops, and it wrote them to Prefs for every later one.
    var onboarded by rememberSaveable { mutableStateOf(Prefs.onboarded(context)) }

    // Release notes once per versionCode, after an update only. Keyed on onboarded: during the tour
    // this marks the version seen (a fresh install), so finishing the tour shows nothing. Not marked
    // until dismissed, so a rotation before then simply decides SHOW again.
    var whatsNew by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(onboarded) {
        val notes = if (onboarded) withContext(Dispatchers.IO) { WhatsNew.read(context) } else emptyList()
        val seen = Prefs.whatsNewSeenCode(context)
        when (WhatsNew.decide(BuildConfig.VERSION_CODE, seen, onboarded, notes.isNotEmpty())) {
            WhatsNew.Action.SHOW -> whatsNew = notes
            WhatsNew.Action.MARK_SEEN -> Prefs.markWhatsNewSeen(context, BuildConfig.VERSION_CODE)
            WhatsNew.Action.NONE -> Unit
        }
    }

    if (!onboarded) {
        OnboardingScreen(onDone = { ops = it; onboarded = true }, modifier = modifier)
        return
    }

    // Both later steps go back to the start: options is a detour off pick, and jobs ends the flow.
    BackHandler(enabled = step != Step.Pick) { step = Step.Pick }

    when (step) {
        Step.About -> AboutScreen(onBack = { step = Step.Pick }, modifier = modifier)

        Step.Pick -> PickOpsScreen(
            pickedUri = pickedUri,
            pickedName = pickedName,
            ops = ops,
            onPicked = { uri, name -> pickedUri = uri; pickedName = name },
            onOpsChange = { ops = it },
            onContinue = { step = Step.Options },
            onJobs = { step = Step.Jobs },
            onAbout = { step = Step.About },
            modifier = modifier,
        )

        // Never null here: Continue is disabled until a video is picked.
        Step.Options -> pickedUri?.let { uri ->
            OptionsScreen(
                inputUri = uri,
                ops = ops,
                onOpsChange = { ops = it },
                onBack = { step = Step.Pick },
                onStarted = { step = Step.Jobs },
                modifier = modifier,
            )
        }

        // Resuming re-enqueues the SAME (source, options), which lands on the same JobStore key and skips
        // every segment already finished. Unavailable if the picked video is gone from saved state.
        Step.Jobs -> JobsScreen(
            onNewJob = { step = Step.Pick },
            onResume = pickedUri?.let { uri -> { JobController.start(context, ops, uri.toString()) } },
            onDeleteOriginal = onDeleteOriginal,
            modifier = modifier,
        )
    }

    if (whatsNew.isNotEmpty()) {
        WhatsNewDialog(
            items = whatsNew,
            onDismiss = {
                whatsNew = emptyList()
                Prefs.markWhatsNewSeen(context, BuildConfig.VERSION_CODE)
            },
        )
    }
}
