package com.haithamassoli.naqi.architecture

// Adapted from PennyWise (github.com/sarim2000/pennywiseai-tracker), used with its author's permission.

import com.haithamassoli.naqi.architecture.AppSources.APP
import com.haithamassoli.naqi.architecture.AppSources.assertNone
import com.haithamassoli.naqi.architecture.AppSources.files
import com.haithamassoli.naqi.architecture.AppSources.isInPackage
import com.haithamassoli.naqi.architecture.AppSources.violations
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposeBoundaryTest {

    /**
     * Jetpack Compose is imported only by `ui` and the two activities in the root package that host
     * it. The workers, pipeline and stores stay free of it, so none of them can hold UI state. The
     * activities are exempt by name, so the root package's other files (BenchmarkPick) stay under the rule.
     */
    @Test
    fun `compose stays in ui and the activities`() {
        val activities = files.filter { it.packagee?.name == APP && it.name in ACTIVITIES }
        assertEquals(
            "An activity moved or was renamed. Update ACTIVITIES:",
            ACTIVITIES,
            activities.map { it.name }.toSet(),
        )
        val subjects = files.filterNot { it.isInPackage("$APP.ui") || it in activities }
        assertTrue("Compose rule matched no files.", subjects.isNotEmpty())
        assertNone(
            "Only ui and the activities may import androidx.compose. Move the UI code to ui:",
            violations(subjects, listOf("androidx.compose")),
        )
    }

    private companion object {
        /** The two activities that host Compose: the main window and the share sheet's target. */
        val ACTIVITIES = setOf("MainActivity", "ShareActivity")
    }
}
