package com.haithamassoli.naqi.ui.screen

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.haithamassoli.naqi.R
import com.haithamassoli.naqi.URL_IN_TEXT
import com.haithamassoli.naqi.data.Prefs
import com.haithamassoli.naqi.media.displayName
import com.haithamassoli.naqi.media.isAudio
import com.haithamassoli.naqi.model.FilterOps
import com.haithamassoli.naqi.ui.NaqiBottomAction
import com.haithamassoli.naqi.ui.NaqiIconButton
import com.haithamassoli.naqi.ui.NaqiIcons
import com.haithamassoli.naqi.ui.NaqiMenuItem
import com.haithamassoli.naqi.ui.NaqiSegmentedGroup
import com.haithamassoli.naqi.ui.NaqiTopBar
import com.haithamassoli.naqi.ui.NoteLine
import com.haithamassoli.naqi.ui.SectionHeader
import com.haithamassoli.naqi.ui.ToggleTile
import com.haithamassoli.naqi.ui.UpdateCard
import com.haithamassoli.naqi.ui.naqiCardColor
import com.haithamassoli.naqi.ui.naqiSegmentColors
import com.haithamassoli.naqi.ui.theme.NaqiTokens
import com.haithamassoli.naqi.work.JobController
import com.haithamassoli.naqi.work.Queue

/**
 * Step 1: choose the video and which operations to run. Tuning for those operations lives on the
 * options screen, so nothing here writes anything but [FilterOps.removeMusic]/[FilterOps.censorWho].
 *
 * Everything that is not one of those two decisions was pushed off the screen: language and about into
 * the overflow menu, the model smoke report into [AboutScreen]. What is left fits on a phone without
 * scrolling, and Continue is pinned so it never has to be scrolled to.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PickOpsScreen(
    pickedUri: Uri?,
    pickedName: String?,
    ops: FilterOps,
    onPicked: (Uri, String?) -> Unit,
    onOpsChange: (FilterOps) -> Unit,
    onContinue: () -> Unit,
    onJobs: () -> Unit,
    onAbout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current

    // Off is [FilterOps.NONE], which erases *which* faces were picked, so the toggle remembers the last
    // real choice or off-then-on would silently change a "Women" run to something else. Seeded from
    // Prefs rather than a constant, so the pick survives the Options detour, the back button and the
    // process — a fresh install is the only thing that gets FilterOps.DEFAULT_WHO.
    val who = remember { mutableStateOf(Prefs.lastWho(context)) }
        .apply { if (ops.censorFaces) value = ops.censorWho }
        .value

    // An audio source has no video track, so music removal is the only op it can run — the pick sets it
    // rather than leaving the user to discover that "Censor faces" fails preflight with "no video track".
    val isAudio = remember(pickedUri) { pickedUri != null && context.isAudio(pickedUri) }

    // The other answer to "where does the video come from?". Everything past the URL — quality, the
    // filters, the queue — is what a shared link already lands in, so this only has to produce a URL and
    // open the same sheet. That sheet asks its own filter questions (seeded from Prefs); the toggles
    // below belong to the picked file.
    // rememberTextFieldState is saveable, so the typed link survives rotation and process death.
    val link = rememberTextFieldState()
    var linkError by rememberSaveable { mutableStateOf<Int?>(null) }
    var linkSheet by rememberSaveable { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current

    // An error describes the text it was raised for, so it clears once the text differs from that.
    // Compared against the rejected text rather than "any emission": a keystroke and Go can land before
    // this collector runs, and that stale emission must not wipe the error the Go just raised.
    var rejectedText by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(link) {
        snapshotFlow { link.text.toString() }.collect { text ->
            if (linkError != null && text != rejectedText) linkError = null
        }
    }

    fun submitLink() {
        val url = URL_IN_TEXT.find(link.text)?.value
        rejectedText = link.text.toString()
        linkError = when {
            url == null -> R.string.share_no_url
            // Same rule as the share intent: the same link twice is one item, not two.
            Queue.isActive(context, url) || JobController.isQueued(context, url) ->
                R.string.share_already_queued

            else -> null
        }
        // Keep the keyboard up on a rejection — the text still needs fixing.
        if (linkError == null) {
            focus.clearFocus()
            linkSheet = url
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            if (context.isAudio(uri)) onOpsChange(ops.copy(removeMusic = true, censorWho = FilterOps.NONE))
            onPicked(uri, context.displayName(uri))
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            NaqiTopBar(
                title = stringResource(R.string.app_name),
                titleIcon = ImageVector.vectorResource(R.drawable.ic_naqi_mark),
                actions = {
                    TextButton(onClick = onJobs, shapes = ButtonDefaults.shapes()) {
                        Text(stringResource(R.string.jobs_title))
                    }
                    OverflowMenu(onAbout = onAbout)
                },
            )
        },
        bottomBar = {
            NaqiBottomAction(
                label = stringResource(R.string.action_continue),
                // Both are required: a job without a video has nothing to filter, one without an op nothing to do.
                enabled = pickedUri != null && ops.any,
                onClick = onContinue,
                above = { NoteLine(NaqiIcons.Check, stringResource(R.string.pick_reassurance)) },
            )
        },
        modifier = modifier,
    ) { pad ->
        Column(
            Modifier
                .padding(pad)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = NaqiTokens.gutter)
                .padding(top = NaqiTokens.space2, bottom = NaqiTokens.sectionGap),
        ) {
            // Renders nothing unless there is an update to offer, so on almost every launch this
            // costs the screen no room at all.
            UpdateCard(Modifier.padding(bottom = NaqiTokens.sectionGap))

            // (a) The source. Empty: one large, obvious target. Picked: a compact row that names the
            // file and offers to change it, so the filter choices move up to where the thumb is.
            val pick = { picker.launch(arrayOf("video/*", "audio/*")) }
            if (pickedUri == null) {
                PickTarget(onClick = pick)
            } else {
                PickedRow(fileName = pickedName, audio = isAudio, onClick = pick)
            }
            // ponytail: the link field stays hidden for the first 3 days after install; sharing a link
            // into the app still works. Delete this gate when it is no longer needed.
            val linkFieldVisible = remember {
                val installed = context.packageManager.getPackageInfo(context.packageName, 0).firstInstallTime
                System.currentTimeMillis() - installed >= 3L * 24 * 60 * 60 * 1000
            }
            if (linkFieldVisible) {
                // Tighter than the gap below: file and link are one decision with two answers.
                Spacer(Modifier.height(NaqiTokens.space3))
                LinkField(state = link, error = linkError, onSubmit = ::submitLink)
            }
            Spacer(Modifier.height(NaqiTokens.sectionGap))

            // (b) What to filter. Tuning for each lives on the next screen.
            SectionHeader(stringResource(R.string.pick_eyebrow_choose))
            // One group, two rows: the pair is a single decision about what this run does. Keyed, so
            // hiding the faces row for an audio pick can't hand its switch state to the music row.
            NaqiSegmentedGroup {
                item(key = "music") { shapes ->
                    ToggleTile(
                        title = stringResource(R.string.pick_op_music_title),
                        desc = stringResource(R.string.pick_op_music_desc),
                        icon = NaqiIcons.MusicOff,
                        checked = ops.removeMusic,
                        onCheckedChange = { onOpsChange(ops.copy(removeMusic = it)) },
                        shapes = shapes,
                    )
                }
                // Hidden, not disabled, for an audio source: there is no frame to censor, so the row
                // could only ever say no.
                if (!isAudio) {
                    item(key = "faces") { shapes ->
                        ToggleTile(
                            title = stringResource(R.string.pick_op_faces_title),
                            // The subtitle states the current choice instead of claiming "every face", which
                            // Women/Men would make a lie (plan-censor-who §2.1). Off gets the plain description
                            // of the op: ToggleTile renders `desc` at full emphasis either way, so an off row
                            // saying "Everyone · and flagged scenes." would assert censoring that is not running.
                            desc = if (ops.censorFaces)
                                stringResource(R.string.pick_op_faces_desc, stringResource(whoLabelRes(who)))
                            else stringResource(R.string.pick_op_faces_desc_off),
                            icon = NaqiIcons.Shield,
                            checked = ops.censorFaces,
                            onCheckedChange = {
                                onOpsChange(ops.copy(censorWho = if (it) who else FilterOps.NONE))
                            },
                            shapes = shapes,
                        )
                    }
                }
            }
        }
    }

    linkSheet?.let { url ->
        ShareSheet(
            shared = Shared.Link(url),
            // The toggles sit under both sources, so a link honours what the user already set here
            // instead of asking the same question twice. Untouched toggles pass null and let the
            // sheet keep its own saved defaults.
            initialOps = ops.takeIf { it.any },
            onDismiss = { linkSheet = null },
            onQueued = { linkSheet = null; link.clearText(); onJobs() },
        )
    }
}

/**
 * The link half of the source decision: one field, one action, no header. The placeholder carries the
 * "or", and the trailing button is a plain icon button because the pinned Continue is the screen's one
 * filled action and nothing else may compete with it. A pill, like every other control on the screen.
 */
@Composable
private fun LinkField(state: TextFieldState, error: Int?, onSubmit: () -> Unit) {
    OutlinedTextField(
        state = state,
        modifier = Modifier.fillMaxWidth(),
        placeholder = { Text(stringResource(R.string.pick_link_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingIcon = {
            NaqiIconButton(
                icon = NaqiIcons.Download,
                contentDescription = stringResource(R.string.pick_link_action),
                onClick = onSubmit,
                enabled = state.text.isNotBlank(),
            )
        },
        isError = error != null,
        supportingText = if (error != null) {
            { Text(stringResource(error)) }
        } else {
            null
        },
        lineLimits = TextFieldLineLimits.SingleLine,
        shape = NaqiTokens.shapePill,
        // Extra start room so the text clears the pill's curve instead of hugging it.
        contentPadding = OutlinedTextFieldDefaults.contentPaddingWithoutLabel(start = NaqiTokens.space5),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
        // Go submits even when blank, so an empty field answers with "no link found" instead of nothing.
        onKeyboardAction = { onSubmit() },
    )
}

/**
 * Language and about. Both are things a user opens once and never again, so they cost an icon rather
 * than two full-width cards on the busiest screen. One expressive menu group: the items share a
 * surface with rounded ends, and the Box anchors the popup to the button rather than to the bar. No
 * leading icons: the icon set only has one that fits (Share), and one indented label among three
 * reads as a mistake.
 *
 * ponytail: system per-app language picker (API 33+); an in-app switcher needs appcompat, add when
 * pre-33 users complain.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun OverflowMenu(onAbout: () -> Unit) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    val hasLanguage = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val count = if (hasLanguage) 3 else 2
    // Index of each entry within the group, for its corner shape; language is the optional first one.
    val first = if (hasLanguage) 1 else 0

    Box {
        NaqiIconButton(NaqiIcons.More, stringResource(R.string.action_more), onClick = { open = true })
        DropdownMenuPopup(expanded = open, onDismissRequest = { open = false }) {
            // Scrolls, as the old DropdownMenu did, so a short window with large text can still reach
            // the last entry.
            Column(Modifier.verticalScroll(rememberScrollState())) {
                DropdownMenuGroup(shapes = MenuDefaults.groupShape(0, 1)) {
                    if (hasLanguage) {
                        NaqiMenuItem(stringResource(R.string.opt_language), 0, count, onClick = {
                            open = false
                            runCatching {
                                context.startActivity(
                                    Intent(
                                        Settings.ACTION_APP_LOCALE_SETTINGS,
                                        Uri.fromParts("package", context.packageName, null),
                                    ),
                                )
                            }
                        })
                    }
                    // Attribution has to be reachable from the app itself, not only from the repository —
                    // GPL-3.0 and an AGPL-3.0 model are not obligations a README discharges.
                    NaqiMenuItem(stringResource(R.string.about_open), first, count, onClick = { open = false; onAbout() })
                    // Both store links: the person it is sent to may be on either platform.
                    val shareMessage = stringResource(R.string.share_app_message)
                    NaqiMenuItem(stringResource(R.string.share_app), first + 1, count, onClick = {
                        open = false
                        val send = Intent(Intent.ACTION_SEND)
                            .setType("text/plain")
                            .putExtra(Intent.EXTRA_TEXT, "$shareMessage\n\nAndroid: $PLAY_STORE_URL\niOS: $APP_STORE_URL")
                        runCatching { context.startActivity(Intent.createChooser(send, null)) }
                    })
                }
            }
        }
    }
}

private const val PLAY_STORE_URL = "https://play.google.com/store/apps/details?id=com.haithamassoli.naqi"
private const val APP_STORE_URL = "https://apps.apple.com/app/id6798173054"

/**
 * The empty state: the one thing this screen exists for, as a wide, unmistakable target. Its focal
 * point is a scalloped cookie that turns and tightens under the finger, so the press lands on the
 * thing that says "add something here". It stays still otherwise: idle motion on the first screen
 * would pull the eye away from reading it.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PickTarget(onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val turn by animateFloatAsState(if (pressed) 40f else 0f, NaqiTokens.calmSpring(), label = "cookieTurn")
    val scale by animateFloatAsState(if (pressed) 0.9f else 1f, NaqiTokens.calmSpring(), label = "cookieScale")
    val cookie = MaterialShapes.Cookie9Sided.toShape()

    Column(
        Modifier
            .fillMaxWidth()
            .clip(NaqiTokens.shapeCard)
            .background(naqiCardColor())
            .clickable(interactionSource = interaction, indication = ripple(), role = Role.Button, onClick = onClick)
            .padding(horizontal = NaqiTokens.space4, vertical = NaqiTokens.space6),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(80.dp), contentAlignment = Alignment.Center) {
            // Only the shape turns; the plus stays upright.
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        rotationZ = turn
                        scaleX = scale
                        scaleY = scale
                    }
                    .background(cs.primary, cookie),
            )
            Icon(NaqiIcons.Add, contentDescription = null, tint = cs.onPrimary, modifier = Modifier.size(36.dp))
        }
        Spacer(Modifier.height(NaqiTokens.space4))
        Text(
            stringResource(R.string.pick_video_none),
            style = MaterialTheme.typography.titleLargeEmphasized,
            color = cs.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(NaqiTokens.space1))
        Text(
            stringResource(R.string.pick_video_formats),
            style = MaterialTheme.typography.bodyMedium,
            color = cs.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * The picked state: a standalone segmented row with the name and a "Change" affordance. The whole row
 * is the target (one tap, one TalkBack stop), and "Change" is its visible label rather than a second
 * button inside it.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PickedRow(fileName: String?, audio: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val change = stringResource(R.string.action_change)
    SegmentedListItem(
        onClick = onClick,
        shapes = ListItemDefaults.segmentedShapes(0, 1),
        modifier = Modifier.semantics {
            role = Role.Button
            onClick(label = change) { onClick(); true }
        },
        colors = naqiSegmentColors(),
        leadingContent = {
            Box(
                Modifier
                    .size(40.dp)
                    .background(cs.primaryContainer, MaterialShapes.Cookie6Sided.toShape()),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (audio) NaqiIcons.Audio else NaqiIcons.Video,
                    contentDescription = null,
                    tint = cs.onPrimaryContainer,
                    modifier = Modifier.size(22.dp),
                )
            }
        },
        trailingContent = { Text(change, style = MaterialTheme.typography.labelLarge, color = cs.primary) },
    ) {
        Text(
            // A provider may not expose a display name; the video is still picked, so don't look unpicked.
            fileName ?: stringResource(R.string.pick_video_selected),
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
