package com.haithamassoli.naqi.architecture

import com.haithamassoli.naqi.architecture.AppSources.APP
import com.haithamassoli.naqi.architecture.AppSources.inPackages
import com.haithamassoli.naqi.architecture.AppSources.isWithin
import com.haithamassoli.naqi.architecture.AppSources.violations
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The boundary tests pass only if their checker can fail; these keep it honest. */
class AppSourcesTest {

    @Test
    fun `isWithin matches the package and its children, not a longer sibling`() {
        assertTrue("$APP.ui".isWithin("$APP.ui"))
        assertTrue("$APP.ui.screen.JobsScreen".isWithin("$APP.ui"))
        assertFalse("$APP.uix".isWithin("$APP.ui"))
        assertFalse("$APP".isWithin("$APP.ui"))
    }

    @Test
    fun `the scope holds this app's sources and nothing from apps or core elsewhere`() {
        assertTrue(AppSources.files.all { it.path.replace('\\', '/').contains("/apps/android/app/src/") })
        assertTrue(AppSources.files.any { it.name == "MainActivity" })
    }

    @Test
    fun `a forbidden import is reported`() {
        // ui is built on Compose, so this boundary is broken by construction.
        val found = violations(inPackages("$APP.ui"), listOf("androidx.compose"))
        assertTrue(found.isNotEmpty())
        assertTrue(found.all { it.startsWith("app/src/main/java/") && ": import androidx.compose" in it })
    }
}
