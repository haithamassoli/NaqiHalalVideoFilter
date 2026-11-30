package com.haithamassoli.naqi.architecture

// Adapted from PennyWise (github.com/sarim2000/pennywiseai-tracker), used with its author's permission.

import com.haithamassoli.naqi.architecture.AppSources.APP
import com.haithamassoli.naqi.architecture.AppSources.assertNone
import com.haithamassoli.naqi.architecture.AppSources.inPackages
import com.haithamassoli.naqi.architecture.AppSources.violations
import org.junit.Test

class EngineBoundaryTest {

    /**
     * The engines (`ml` inference, `media` probing, `analysis` of frames, `render` of the output)
     * know nothing of jobs: no WorkManager, queue, download, publishing, preferences, updates or UI.
     * `work` composes them into a job; keeping them below it means a censor decision can be tested
     * from a frame and an EDL alone. (`audio` is not listed: its pipeline resumes from `work`'s
     * checkpoints and calls the cloud separator.)
     */
    @Test
    fun `the engines do not import the job layer`() {
        val forbidden = listOf(
            "$APP.work", "$APP.download", "$APP.publish", "$APP.data", "$APP.update", "$APP.ui",
            "androidx.work",
        )
        assertNone(
            "ml, media, analysis and render must not import the job layer. Pass the value in instead:",
            violations(inPackages("$APP.ml", "$APP.media", "$APP.analysis", "$APP.render"), forbidden),
        )
    }
}
