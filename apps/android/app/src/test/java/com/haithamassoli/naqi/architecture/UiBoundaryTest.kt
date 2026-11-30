package com.haithamassoli.naqi.architecture

// Adapted from PennyWise (github.com/sarim2000/pennywiseai-tracker), used with its author's permission.

import com.haithamassoli.naqi.architecture.AppSources.APP
import com.haithamassoli.naqi.architecture.AppSources.assertNone
import com.haithamassoli.naqi.architecture.AppSources.inPackages
import com.haithamassoli.naqi.architecture.AppSources.violations
import org.junit.Test

/**
 * `ui` sits on top: screens may import the filter pipeline, never the other way round. Each test
 * below asserts a boundary that holds today; see its KDoc for why it is worth keeping.
 */
class UiBoundaryTest {

    /**
     * The filter pipeline and its stores do not import `ui`, so a job can run, and be tested, without
     * a screen. `work` and `download` are left out on purpose: their notifications reuse two text
     * formatters from `ui` (`durationText`, `downloadStatsText`).
     */
    @Test
    fun `the pipeline does not import ui`() {
        val subjects = inPackages(
            "$APP.analysis", "$APP.audio", "$APP.data", "$APP.i18n", "$APP.media",
            "$APP.ml", "$APP.publish", "$APP.render", "$APP.update",
        )
        assertNone(
            "These packages must not import ui. Move the helper out of ui (to i18n or the package " +
                "that needs it), or pass the value in as a parameter:",
            violations(subjects, listOf("$APP.ui")),
        )
    }

    /**
     * Screens reach ONNX Runtime, ML Kit, Media3 and yt-dlp only through `ml`, `analysis`, `audio`,
     * `render` and `download`, which own the sessions, threads and model files those engines need.
     */
    @Test
    fun `ui does not drive the inference, media or download engines directly`() {
        assertNone(
            "ui must not import an engine. Add what the screen needs to the wrapping package:",
            violations(
                inPackages("$APP.ui"),
                listOf("ai.onnxruntime", "com.google.mlkit", "androidx.media3", "com.yausername"),
            ),
        )
    }
}
