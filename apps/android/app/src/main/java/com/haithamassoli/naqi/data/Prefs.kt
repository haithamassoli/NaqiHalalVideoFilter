package com.haithamassoli.naqi.data

import android.content.Context
import com.haithamassoli.naqi.download.Downloader
import com.haithamassoli.naqi.model.FilterOps

/**
 * What the share sheet was set to last time.
 *
 * The sheet always opens — there is no zero-tap path — so the only thing that makes repeated shares
 * bearable is that it opens already set the way the user last left it.
 *
 * ponytail: `SharedPreferences`, not the PRD's "one JSON file". It IS one file, the platform already
 * does the atomic write and the background flush, and it costs no serialization code at all. Six
 * scalars do not need a schema. Revisit if this ever has to hold a list.
 */
object Prefs {

    private const val FILE = "naqi_share_prefs"

    private const val KEY_REMOVE_MUSIC = "remove_music"
    private const val KEY_CENSOR_WHO = "censor_who"
    private const val KEY_CENSOR_NSFW = "censor_nsfw"
    private const val KEY_SOLID_COLOR = "solid_color"
    private const val KEY_ONBOARDED = "onboarded"
    private const val KEY_BATTERY_CARD_DISMISSED = "battery_card_dismissed"
    private const val KEY_OEM_STEP_DONE_ON = "oem_step_done_on"
    private const val KEY_END_CARD = "end_card"
    private const val KEY_END_CARD_HINT_SEEN = "end_card_hint_seen"
    private const val KEY_WHATS_NEW_SEEN = "whats_new_seen_code"

    /** Read-only legacy: what [KEY_CENSOR_WHO] replaced. Still read so an upgrade keeps the last pick. */
    private const val KEY_CENSOR_WOMEN = "censor_women"
    private const val KEY_QUALITY = "quality"
    // New key forces one NIGHTLY check after upgrading from the former stable channel.
    private const val KEY_LAST_UPDATE_CHECK = "last_nightly_update_check"
    private const val KEY_APP_UPDATE_CHECK = "app_update_check"
    private const val KEY_APP_UPDATE_SKIPPED = "app_update_skipped"
    private const val KEY_APP_UPDATE_ID = "app_update_download_id"
    private const val KEY_APP_UPDATE_VERSION = "app_update_version"

    /** Weekly, per the PRD. Long enough not to nag, short enough to beat a broken extractor. */
    private const val UPDATE_INTERVAL_MS = 7L * 24 * 60 * 60 * 1000

    /**
     * Daily for the app itself, not weekly like yt-dlp: this one costs a single unauthenticated GET
     * and the thing it catches — a release that fixes something — is worth knowing about sooner.
     */
    private const val APP_UPDATE_INTERVAL_MS = 24L * 60 * 60 * 1000

    /** No download in flight. -1 is safe: [android.app.DownloadManager] ids start at 1. */
    const val NO_DOWNLOAD = -1L

    /**
     * Last-used ops. Defaults to both filters on — the reason someone installed Naqi — which is why
     * neither key falls back to [FilterOps]'s own defaults (`FilterOps.kt:30-34`).
     *
     * The legacy key is read only when it is actually there: an upgrade keeps whatever the old boolean
     * said, a fresh install gets [FilterOps.DEFAULT_WHO].
     */
    fun ops(context: Context): FilterOps = with(prefs(context)) {
        FilterOps(
            removeMusic = getBoolean(KEY_REMOVE_MUSIC, true),
            censorWho = FilterOps.whoOrNull(getString(KEY_CENSOR_WHO, null))
                ?: if (contains(KEY_CENSOR_WOMEN)) FilterOps.whoFromLegacy(getBoolean(KEY_CENSOR_WOMEN, true))
                else FilterOps.DEFAULT_WHO,
            censorNsfw = getBoolean(KEY_CENSOR_NSFW, true),
            wholeFrameBlur = getBoolean("whole_frame", false),
            bodyBlur = getBoolean("body_blur", false),
            bodyPrecise = getBoolean("body_precise", false),
            solidColor = getInt(KEY_SOLID_COLOR, FilterOps.BLUR),
        )
    }

    /**
     * The last *real* Who pick, for the two places that turn censoring back on and must not answer the
     * question themselves: the faces toggle on step 1 and the share sheet's. Never [FilterOps.NONE] —
     * "off" is the toggle's state, not a choice of whom to cover.
     */
    fun lastWho(context: Context): String =
        FilterOps.whoOrNull(prefs(context).getString(KEY_CENSOR_WHO, null))
            ?.takeIf { it != FilterOps.NONE } ?: FilterOps.DEFAULT_WHO

    /** Remembers a Who pick made in the main flow, which has no [save] of its own to ride along on. */
    fun saveWho(context: Context, who: String) {
        if (who != FilterOps.NONE) prefs(context).edit().putString(KEY_CENSOR_WHO, who).apply()
    }

    fun quality(context: Context): Downloader.Quality =
        Downloader.Quality.of(prefs(context).getString(KEY_QUALITY, null))

    /** «Skip silence» on audio downloads, remembered like [quality]. Off until the user turns it on. */
    fun skipSilence(context: Context): Boolean = prefs(context).getBoolean("skip_silence", false)

    fun save(context: Context, ops: FilterOps, quality: Downloader.Quality, skipSilence: Boolean = skipSilence(context)) {
        prefs(context).edit()
            .putBoolean("skip_silence", skipSilence)
            .putBoolean(KEY_REMOVE_MUSIC, ops.removeMusic)
            .putString(KEY_CENSOR_WHO, ops.censorWho)
            .putBoolean(KEY_CENSOR_NSFW, ops.censorNsfw)
            .putBoolean("whole_frame", ops.wholeFrameBlur)
            .putBoolean("body_blur", ops.bodyBlur)
            .putBoolean("body_precise", ops.bodyPrecise)
            .putInt(KEY_SOLID_COLOR, ops.solidColor)
            .putString(KEY_QUALITY, quality.name)
            .apply()
    }

    /** False until the first-launch tour is finished; set once and never cleared. */
    fun onboarded(context: Context): Boolean = prefs(context).getBoolean(KEY_ONBOARDED, false)

    fun markOnboarded(context: Context) {
        prefs(context).edit().putBoolean(KEY_ONBOARDED, true).apply()
    }

    /** "Not now" on the Activity screen's battery card; the setting stays reachable from the menu. */
    fun batteryCardDismissed(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BATTERY_CARD_DISMISSED, false)

    fun dismissBatteryCard(context: Context) {
        prefs(context).edit().putBoolean(KEY_BATTERY_CARD_DISMISSED, true).apply()
    }

    /** `Build.DEVICE` where the user said they did the manufacturer step (see [DeviceOem.showCard]). */
    fun oemStepDoneOn(context: Context): String? = prefs(context).getString(KEY_OEM_STEP_DONE_ON, null)

    fun markOemStepDone(context: Context, device: String) {
        prefs(context).edit().putString(KEY_OEM_STEP_DONE_ON, device).apply()
    }

    /** The 2 s Naqi card at the end of a re-encoded video. On unless the user turned it off. */
    fun endCard(context: Context): Boolean = prefs(context).getBoolean(KEY_END_CARD, true)

    fun setEndCard(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_END_CARD, on).apply()
    }

    /** The Saved card's "you can turn the card off" line is shown on the first video that has the card. */
    fun endCardHintSeen(context: Context): Boolean = prefs(context).getBoolean(KEY_END_CARD_HINT_SEEN, false)

    fun markEndCardHintSeen(context: Context) {
        prefs(context).edit().putBoolean(KEY_END_CARD_HINT_SEEN, true).apply()
    }

    /**
     * The `versionCode` whose "What's new" dialog was last shown or skipped (see `update/WhatsNew.kt`);
     * null when the key was never written: a fresh install, or an update from a build without the dialog.
     */
    fun whatsNewSeenCode(context: Context): Int? = with(prefs(context)) {
        if (contains(KEY_WHATS_NEW_SEEN)) getInt(KEY_WHATS_NEW_SEEN, 0) else null
    }

    fun markWhatsNewSeen(context: Context, versionCode: Int) {
        prefs(context).edit().putInt(KEY_WHATS_NEW_SEEN, versionCode).apply()
    }

    /** Long videos' music removal on the server (`audio/CloudSeparator`). On unless turned off. */
    fun cloud(context: Context): Boolean = prefs(context).getBoolean("cloud_music", true)

    fun setCloud(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean("cloud_music", on).apply()
    }

    /** Random per-install id the server's per-device daily cap counts against. Not tied to the user. */
    fun deviceId(context: Context): String = with(prefs(context)) {
        getString("device_id", null) ?: java.util.UUID.randomUUID().toString().also { edit().putString("device_id", it).apply() }
    }

    /** Has it been a week since the last yt-dlp update check? */
    fun updateDue(context: Context): Boolean =
        System.currentTimeMillis() - prefs(context).getLong(KEY_LAST_UPDATE_CHECK, 0L) > UPDATE_INTERVAL_MS

    /** When yt-dlp last updated successfully; 0 = never. */
    fun lastUpdateCheck(context: Context): Long = prefs(context).getLong(KEY_LAST_UPDATE_CHECK, 0L)

    fun markUpdateChecked(context: Context) {
        prefs(context).edit().putLong(KEY_LAST_UPDATE_CHECK, System.currentTimeMillis()).apply()
    }

    /** Has it been a day since the last GitHub release check? */
    fun appUpdateDue(context: Context): Boolean =
        System.currentTimeMillis() - prefs(context).getLong(KEY_APP_UPDATE_CHECK, 0L) > APP_UPDATE_INTERVAL_MS

    fun markAppUpdateChecked(context: Context) {
        prefs(context).edit().putLong(KEY_APP_UPDATE_CHECK, System.currentTimeMillis()).apply()
    }

    /**
     * The version the user dismissed the update card for, if any. Stored as the version rather than
     * a boolean so the card comes back on its own for the *next* release — dismissing means "not
     * this one", not "never again".
     */
    fun appUpdateSkipped(context: Context): String? = prefs(context).getString(KEY_APP_UPDATE_SKIPPED, null)

    fun skipAppUpdate(context: Context, version: String) {
        prefs(context).edit().putString(KEY_APP_UPDATE_SKIPPED, version).apply()
    }

    /** The in-flight APK download, so a cold start re-attaches to it instead of offering it again. */
    fun appUpdateDownloadId(context: Context): Long = prefs(context).getLong(KEY_APP_UPDATE_ID, NO_DOWNLOAD)

    fun appUpdateDownloadVersion(context: Context): String? =
        prefs(context).getString(KEY_APP_UPDATE_VERSION, null)

    fun setAppUpdateDownload(context: Context, id: Long, version: String?) {
        prefs(context).edit()
            .putLong(KEY_APP_UPDATE_ID, id)
            .putString(KEY_APP_UPDATE_VERSION, version)
            .apply()
    }

    /** How many times the user shared with a "prepare to post" option — what orders its chips. */
    fun presetUses(context: Context, id: String): Int = prefs(context).getInt("preset_uses_$id", 0)

    fun countPresetUse(context: Context, id: String) {
        prefs(context).edit().putInt("preset_uses_$id", presetUses(context, id) + 1).apply()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}
