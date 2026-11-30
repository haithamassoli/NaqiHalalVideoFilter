package com.haithamassoli.naqi.benchmark

// Adapted from PennyWise (github.com/sarim2000/pennywiseai-tracker), used with its author's permission.

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.haithamassoli.naqi.BuildConfig
import com.haithamassoli.naqi.data.Prefs

/**
 * The profiling variants only (never release): puts the app where a returning user starts, so the
 * Baseline Profile journeys and the Macrobenchmarks open on the pick screen rather than the tour.
 * It changes no filter setting, so the options the journeys see are the defaults a new user gets.
 * Safe to repeat.
 *   adb shell am broadcast -f 32 -n com.haithamassoli.naqi.perf/com.haithamassoli.naqi.benchmark.BenchmarkSeedReceiver
 */
class BenchmarkSeedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Prefs.markOnboarded(context)
        // "What's new" would otherwise cover the first screen after a version bump.
        Prefs.markWhatsNewSeen(context, BuildConfig.VERSION_CODE)
        // Keeps the daily release check and the weekly yt-dlp update off the network during a timing.
        Prefs.markAppUpdateChecked(context)
        Prefs.markUpdateChecked(context)
        // An ordered broadcast's finish waits for these apply() writes, so `am broadcast` returns after them.
        resultCode = Activity.RESULT_OK
    }
}
