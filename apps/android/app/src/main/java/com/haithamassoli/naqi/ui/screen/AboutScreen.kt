package com.haithamassoli.naqi.ui.screen

import android.net.Uri
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.haithamassoli.naqi.BuildConfig
import com.haithamassoli.naqi.R
import com.haithamassoli.naqi.data.Battery
import com.haithamassoli.naqi.data.DeviceOem
import com.haithamassoli.naqi.data.Prefs
import com.haithamassoli.naqi.download.Downloader
import com.haithamassoli.naqi.i18n.bidiIsolate
import com.haithamassoli.naqi.ml.ModelSmoke
import com.haithamassoli.naqi.ml.SmokeReport
import com.haithamassoli.naqi.ui.ActionTile
import com.haithamassoli.naqi.ui.ContentTile
import com.haithamassoli.naqi.ui.ExpandRow
import com.haithamassoli.naqi.ui.NaqiCard
import com.haithamassoli.naqi.ui.NaqiFlexibleTopBar
import com.haithamassoli.naqi.ui.NaqiSegmentedGroup
import com.haithamassoli.naqi.ui.SectionHeader
import com.haithamassoli.naqi.ui.ToggleTile
import com.haithamassoli.naqi.ui.theme.NaqiTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * About + open-source licences, the link to the repository, the only place the user can force a
 * yt-dlp update, and — since this redesign — where the model smoke report lives. That report is a
 * diagnostic: useful when a device misbehaves, noise on the screen where someone is trying to pick
 * a video.
 *
 * The attribution text is the repository's own `NOTICE`, copied into assets by the build rather than
 * retyped as a string resource — see `app/build.gradle.kts`. It is deliberately not translated: a
 * licence notice is a legal document, and a translated one would be a second, unreviewed version of it.
 * It is collapsed by default: a screen of legal text between the user and everything below it helps
 * nobody, and the obligation is that it be reachable, not that it be unavoidable.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    var notice by remember { mutableStateOf("") }
    var showNotice by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        notice = withContext(Dispatchers.IO) {
            runCatching { context.assets.open("NOTICE").bufferedReader().use { it.readText() } }
                .getOrDefault("")
        }
    }

    var smoke by remember { mutableStateOf<SmokeReport?>(null) }

    // The exemption lives in the system, so it is re-read on every resume rather than remembered: the
    // user flips it in a system screen. Hoisted because the manufacturer row depends on it too.
    var unrestricted by remember { mutableStateOf(Battery.unrestricted(context)) }
    LifecycleResumeEffect(Unit) {
        unrestricted = Battery.unrestricted(context)
        onPauseOrDispose {}
    }
    LaunchedEffect(Unit) { smoke = withContext(Dispatchers.Default) { ModelSmoke.run(context) } }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { NaqiFlexibleTopBar(stringResource(R.string.about_title), scrollBehavior, onBack = onBack) },
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
    ) { pad ->
        Column(
            Modifier
                .padding(pad)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = NaqiTokens.gutter)
                .padding(top = NaqiTokens.space4, bottom = NaqiTokens.space7),
        ) {
            // The brand lockup, once, where there is room for it.
            Wordmark()
            Spacer(Modifier.height(NaqiTokens.space3))
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    stringResource(R.string.pick_tagline),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(NaqiTokens.space2))
                Text(
                    stringResource(R.string.about_version, bidiIsolate(BuildConfig.VERSION_NAME), BuildConfig.VERSION_CODE),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    stringResource(R.string.about_license),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(NaqiTokens.sectionGap))
            SectionHeader(stringResource(R.string.settings_eyebrow))
            NaqiSegmentedGroup {
                item(key = "battery") { BatteryToggle(unrestricted, it) }
                // The manufacturer's extra step, beside the exemption it builds on; always reachable
                // here, even after "I've done this" took the card off the Activity screen.
                val oem = DeviceOem.current
                if (oem != null && oem.needsStep(unrestricted)) item(key = "oem") { OemTile(oem, it) }
                item(key = "endCard") { EndCardToggle(it) }
            }

            Spacer(Modifier.height(NaqiTokens.sectionGap))
            SectionHeader(stringResource(R.string.about_eyebrow_contact))
            NaqiSegmentedGroup {
                item { shapes ->
                    val feedbackSubject = stringResource(R.string.about_feedback_subject)
                    LinkTile(
                        title = stringResource(R.string.about_feedback_title),
                        desc = stringResource(R.string.about_feedback_desc),
                        onClick = { uriHandler.openUri(feedbackMailto(feedbackSubject)) },
                        shapes = shapes,
                    )
                }
            }

            Spacer(Modifier.height(NaqiTokens.sectionGap))
            SectionHeader(stringResource(R.string.about_eyebrow_downloader))
            NaqiCard { DownloaderCard() }

            Spacer(Modifier.height(NaqiTokens.sectionGap))
            SectionHeader(stringResource(R.string.pick_diag_title))
            NaqiCard { Diagnostics(smoke) }

            Spacer(Modifier.height(NaqiTokens.sectionGap))
            SectionHeader(stringResource(R.string.about_eyebrow_licenses))
            // The repository and the notices are one obligation (where the source is, what it owes),
            // so they are one group; the opened notice joins it as a third segment.
            NaqiSegmentedGroup {
                item(key = "repo") { shapes ->
                    LinkTile(
                        title = stringResource(R.string.about_repo_title),
                        desc = stringResource(R.string.about_repo_desc),
                        onClick = { uriHandler.openUri(REPO_URL) },
                        shapes = shapes,
                    )
                }
                item(key = "notices") { shapes ->
                    ExpandRow(
                        title = stringResource(R.string.about_notices_title),
                        expanded = showNotice,
                        onToggle = { showNotice = !showNotice },
                        shapes = shapes,
                    )
                }
                if (showNotice) {
                    item(key = "noticeText") { shapes ->
                        ContentTile(shapes) {
                            Text(
                                notice.ifBlank { stringResource(R.string.about_notice_missing) },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * The mark, shown once on the about screen rather than above every visit to the pick screen. It sits
 * in a scalloped badge: the same expressive shape family as the pick target, so the two screens that
 * carry the brand share a silhouette.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Wordmark() {
    val cs = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        // The mark is the bowl of ن with a play triangle for its dot. It stands alone, without the
        // name: the tagline under it says what Naqi is, and a wordmark here only said it twice.
        Box(
            Modifier
                .size(96.dp)
                .background(cs.primaryContainer, MaterialShapes.Cookie12Sided.toShape()),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_naqi_mark),
                contentDescription = null,
                tint = cs.primary,
                modifier = Modifier.size(52.dp),
            )
        }
    }
}

private const val REPO_URL = "https://github.com/haithamassoli/NaqiHalalVideoFilter"
private const val FEEDBACK_EMAIL = "haitham.b.assoli@gmail.com"

/**
 * A mailto link with the subject filled in and the app/device line under a gap for the user's text,
 * so a report arrives with the version it is about. mailto's own query, not ACTION_SENDTO extras:
 * every mail client reads the query; the extras are ignored by some.
 */
private fun feedbackMailto(subject: String): String {
    val body = "\n\n—\nNaqi ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · " +
        "Android ${Build.VERSION.RELEASE} · ${Build.MANUFACTURER} ${Build.MODEL}"
    return "mailto:$FEEDBACK_EMAIL?subject=${Uri.encode(subject)}&body=${Uri.encode(body)}"
}

/** A segmented row that opens a link: title and description, with action_open trailing. */
@Composable
private fun LinkTile(title: String, desc: String, onClick: () -> Unit, shapes: ListItemShapes) {
    val open = stringResource(R.string.action_open)
    ActionTile(
        title = title,
        desc = desc,
        // runCatching: a device with no browser or mail app must not take the app down on a tap.
        onClick = { runCatching(onClick) },
        shapes = shapes,
        trailing = { Text(open, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) },
        onClickLabel = open,
    )
}

/** yt-dlp's installed version and the button that replaces it with the current nightly release. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DownloaderCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Null until read; the version only exists once an update has run at least once (it is written by
    // the updater, not read out of the bundled zipapp).
    var ytdlpVersion by remember { mutableStateOf<String?>(null) }
    var updating by remember { mutableStateOf(false) }
    var updateResult by remember { mutableStateOf<String?>(null) }
    val updateOk = stringResource(R.string.about_update_ok)
    val updateFailed = stringResource(R.string.about_update_failed)
    LaunchedEffect(Unit) {
        ytdlpVersion = withContext(Dispatchers.IO) { Downloader.version(context) }
    }

    Text(
        stringResource(
            R.string.about_ytdlp_version,
            ytdlpVersion ?: stringResource(R.string.about_ytdlp_unknown),
        ),
        style = MaterialTheme.typography.bodyLarge,
    )
    Text(
        stringResource(R.string.about_ytdlp_desc),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    updateResult?.let {
        Spacer(Modifier.height(NaqiTokens.space2))
        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
    }
    Spacer(Modifier.height(NaqiTokens.space3))
    OutlinedButton(
        enabled = !updating,
        shapes = ButtonDefaults.shapes(),
        modifier = Modifier.fillMaxWidth(),
        onClick = {
            updating = true
            updateResult = null
            scope.launch {
                val status = runCatching { Downloader.update(context) }
                ytdlpVersion = withContext(Dispatchers.IO) { Downloader.version(context) }
                updateResult = if (status.isSuccess) updateOk else updateFailed
                updating = false
            }
        },
    ) {
        // The update has no progress to report, only "still going", so it gets the indeterminate
        // indicator beside the label rather than a bar that would have to pretend.
        if (updating) {
            LoadingIndicator(Modifier.size(24.dp))
            Spacer(Modifier.width(NaqiTokens.space2))
        }
        Text(stringResource(if (updating) R.string.about_updating else R.string.about_update))
    }
}

/** Mirrors the system's battery-optimization exemption for Naqi — see [Battery]. */
@Composable
private fun BatteryToggle(unrestricted: Boolean, shapes: ListItemShapes) {
    val context = LocalContext.current
    ToggleTile(
        title = stringResource(R.string.battery_setting_title),
        desc = stringResource(R.string.battery_setting_desc),
        checked = unrestricted,
        onCheckedChange = { on -> if (on) Battery.request(context) else Battery.openSettings(context) },
        shapes = shapes,
    )
}

/** The manufacturer's own background setting — see [DeviceOem]. Opens its screen, or App info. */
@Composable
private fun OemTile(oem: DeviceOem, shapes: ListItemShapes) {
    val context = LocalContext.current
    LinkTile(
        title = stringResource(oem.titleRes),
        desc = stringResource(oem.howToRes),
        onClick = { oem.open(context) },
        shapes = shapes,
    )
}

@Composable
private fun EndCardToggle(shapes: ListItemShapes) {
    val context = LocalContext.current
    var on by remember { mutableStateOf(Prefs.endCard(context)) }
    ToggleTile(
        title = stringResource(R.string.end_card_setting_title),
        desc = stringResource(R.string.end_card_setting_desc),
        checked = on,
        onCheckedChange = { on = it; Prefs.setEndCard(context, it) },
        shapes = shapes,
    )
}

/** ORT execution providers plus one line per bundled model — what to read out when a device misbehaves. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Diagnostics(smoke: SmokeReport?) {
    val cs = MaterialTheme.colorScheme
    if (smoke == null) {
        // Loading every model takes a few seconds and reports nothing until it is done.
        Row(verticalAlignment = Alignment.CenterVertically) {
            LoadingIndicator(Modifier.size(32.dp))
            Spacer(Modifier.width(NaqiTokens.space2))
            Text(stringResource(R.string.pick_diag_running), style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
        return
    }
    Text(
        stringResource(R.string.pick_diag_eps, smoke.providers.joinToString(", ").ifEmpty { "—" }),
        style = MaterialTheme.typography.bodySmall,
        color = cs.onSurface,
    )
    smoke.models.forEach { r ->
        val (mark, color) = when {
            r.ok -> "✓" to cs.onSurface
            !r.bundled -> "–" to cs.onSurfaceVariant
            else -> "✗" to cs.error
        }
        Text(
            stringResource(R.string.pick_diag_model_line, mark, r.model.assetName.removeSuffix(".onnx"), r.detail),
            style = MaterialTheme.typography.bodySmall,
            color = color,
        )
    }
}
