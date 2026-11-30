package com.haithamassoli.naqi.architecture

// Adapted from PennyWise (github.com/sarim2000/pennywiseai-tracker), used with its author's permission.

import com.haithamassoli.naqi.architecture.AppSources.APP
import com.haithamassoli.naqi.architecture.AppSources.assertNone
import com.haithamassoli.naqi.architecture.AppSources.files
import com.haithamassoli.naqi.architecture.AppSources.isInPackage
import com.haithamassoli.naqi.architecture.AppSources.violations
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposeBoundaryTest {

    /**
     * Jetpack Compose is imported only by `ui` and the two activities in the root package that host
     * it. The workers, pipeline and stores stay free of it, so none of them can hold UI state.
     */
    @Test
    fun `compose stays in ui and the activities`() {
        val subjects = files.filterNot { it.isInPackage("$APP.ui") || it.packagee?.name == APP }
        assertTrue("Compose rule matched no files.", subjects.isNotEmpty())
        assertNone(
            "Only ui and the activities may import androidx.compose. Move the UI code to ui:",
            violations(subjects, listOf("androidx.compose")),
        )
    }
}
