package com.haithamassoli.naqi.baselineprofile

// Adapted from PennyWise (github.com/sarim2000/pennywiseai-tracker), used with its author's permission.

import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MemoryUsageMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Require installs every rule in the APK's baseline.prof (the libraries' and ours). Disable installs
 * none and needs warmup iterations (its constructor throws without them), so it shows what a JIT-only
 * install reaches after use. Comparing with and without our profile is two APKs: docs/performance.md.
 */
@OptIn(ExperimentalMetricApi::class)
@RunWith(AndroidJUnit4::class)
class PerformanceBenchmarks {
    @get:Rule val rule = MacrobenchmarkRule()

    @Before fun seed() = seedApp()

    @Test fun startupProfile() = startup(CompilationMode.Partial(BaselineProfileMode.Require))

    @Test fun startupWarmupOnly() = startup(WARMUP_ONLY)

    @Test fun navigationProfile() = navigation(CompilationMode.Partial(BaselineProfileMode.Require))

    @Test fun navigationWarmupOnly() = navigation(WARMUP_ONLY)

    private fun startup(mode: CompilationMode) = rule.measureRepeated(
        packageName = PACKAGE,
        // Memory once the pick screen settles: what the app costs just for being open.
        metrics = listOf(StartupTimingMetric(), MemoryUsageMetric(MemoryUsageMetric.Mode.Last)),
        compilationMode = mode,
        startupMode = StartupMode.COLD,
        iterations = ITERATIONS,
        setupBlock = { pressHome() },
    ) {
        startActivityAndWait()
        waitForPick()
    }

    private fun navigation(mode: CompilationMode) = rule.measureRepeated(
        packageName = PACKAGE,
        metrics = listOf(FrameTimingMetric(), MemoryUsageMetric(MemoryUsageMetric.Mode.Max)),
        compilationMode = mode,
        iterations = ITERATIONS,
        // No startupMode: COLD would kill the app after this block, undoing the launch.
        setupBlock = {
            killProcess()
            startToPickWithSource()
        },
    ) {
        openOptionsAndBack()
        openJobsAndBack()
    }

    private companion object {
        const val ITERATIONS = 10
        val WARMUP_ONLY = CompilationMode.Partial(BaselineProfileMode.Disable, warmupIterations = 3)
    }
}
