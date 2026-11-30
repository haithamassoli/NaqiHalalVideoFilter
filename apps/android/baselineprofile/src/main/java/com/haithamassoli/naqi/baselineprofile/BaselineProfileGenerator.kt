package com.haithamassoli.naqi.baselineprofile

// Adapted from PennyWise (github.com/sarim2000/pennywiseai-tracker), used with its author's permission.

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** `./gradlew :app:generateReleaseBaselineProfile` runs these; see docs/performance.md. */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule val rule = BaselineProfileRule()

    @Before fun seed() = seedApp()

    // Only this journey feeds the startup profile (DEX layout); it must stay startup-only.
    @Test fun startup() = rule.collect(PACKAGE, includeInStartupProfile = true, filterPredicate = ::notSeedCode) {
        startToPick()
    }

    @Test fun navigation() = rule.collect(PACKAGE, filterPredicate = ::notSeedCode) {
        startToPickWithSource()
        openOptionsAndBack()
        openJobsAndBack()
    }
}

// The seed receiver and its hook live only in the profiling variants; release has no use for them.
private fun notSeedCode(rule: String) = "BenchmarkSeed" !in rule && "BenchmarkPick" !in rule
