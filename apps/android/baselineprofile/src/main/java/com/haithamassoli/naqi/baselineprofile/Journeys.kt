package com.haithamassoli.naqi.baselineprofile

// Adapted from PennyWise (github.com/sarim2000/pennywiseai-tracker), used with its author's permission.

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until

/** benchmarkRelease and nonMinifiedRelease install as this id (app/build.gradle.kts). */
internal const val PACKAGE = "com.haithamassoli.naqi.perf"
private const val TIMEOUT_MS = 30_000L

/**
 * A source for the options journey (BenchmarkPick in the app). It does not exist: the options screen
 * shows every control without it, and no journey presses Start, so no filter job ever runs.
 */
private const val PICK = "file:///data/local/tmp/naqi-benchmark-none.mp4"

// English labels (values/strings.xml); the device must run in English (docs/performance.md).
private const val ACTIVITY = "Activity" // jobs_title: the pick screen's top-bar button, the jobs screen's title
private const val CONTINUE = "Continue" // action_continue
private const val MUSIC = "Remove music" // pick_op_music_title
private const val OPTIONS = "Options" // opt_title
private const val START = "Start" // action_start
private const val PICK_EYEBROW = "Choose what to filter" // pick_eyebrow_choose
private const val NEW_JOB = "Filter another video" // jobs_new_job: the jobs screen's bottom button

/** Skips the tour through the app's profiling-only receiver. Run before any Rule resets the profiles. */
internal fun seedApp() {
    val output = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        .executeShellCommand("am broadcast -f 32 -n $PACKAGE/com.haithamassoli.naqi.benchmark.BenchmarkSeedReceiver")
    check("result=-1" in output) { "Seeding failed: $output" }
}

/** Cold start, ending once the pick screen has drawn its choices. */
internal fun MacrobenchmarkScope.startToPick() {
    pressHome()
    startActivityAndWait()
    waitForPick()
}

/** Cold start with a source already picked, so Continue is enabled. */
internal fun MacrobenchmarkScope.startToPickWithSource() {
    pressHome()
    startActivityAndWait { it.putExtra("bench_pick", PICK) }
    waitForPick()
}

internal fun MacrobenchmarkScope.waitForPick() {
    find(PICK_EYEBROW)
    device.waitForIdle()
}

/**
 * Pick → Options → back. Each launch opens with no filter on, so Continue waits for one: the journey
 * turns music removal on, the way a user would. Start is only looked at, never pressed.
 */
internal fun MacrobenchmarkScope.openOptionsAndBack() {
    // The button node carries enabled; its label is a child that always reports enabled.
    val ready = By.clickable(true).enabled(true).hasDescendant(By.text(CONTINUE))
    if (device.findObject(ready) == null) {
        // The row's title and description merge into one node, hence contains.
        checkNotNull(device.wait(Until.findObject(By.textContains(MUSIC)), TIMEOUT_MS)) { "\"$MUSIC\" never appeared" }.click()
    }
    checkNotNull(device.wait(Until.findObject(ready), TIMEOUT_MS)) { "Continue never enabled" }.click()
    find(OPTIONS)
    find(START)
    device.waitForIdle()
    device.pressBack()
    waitForPick()
}

/** Pick → Activity (the jobs screen) → back. */
internal fun MacrobenchmarkScope.openJobsAndBack() {
    find(ACTIVITY).click()
    find(NEW_JOB)
    device.waitForIdle()
    device.pressBack()
    waitForPick()
}

private fun MacrobenchmarkScope.find(text: String) =
    checkNotNull(device.wait(Until.findObject(By.text(text)), TIMEOUT_MS)) { "\"$text\" never appeared" }
