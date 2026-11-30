package com.haithamassoli.naqi

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The debug build carries LeakCanary, whose "Leaks" launcher entry gives Naqi's package a second
 * MAIN/LAUNCHER activity. A launch by package name then lands on the system chooser, which breaks the
 * emulator smoke test and any script that starts the debug app that way. src/debug/res turns it off.
 */
class LeakCanaryLauncherTest {

    @Test
    fun `the debug build hides LeakCanary's launcher entry`() {
        val file = listOf("app/src/debug/res/values/leakcanary.xml", "src/debug/res/values/leakcanary.xml")
            .map(::File).firstOrNull { it.isFile }
        assertTrue("src/debug/res/values/leakcanary.xml is gone.", file != null)
        val xml = file!!.readText().replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")
        assertTrue(
            "leak_canary_add_launcher_icon must be false in the debug build.",
            Regex("""<bool\s+name="leak_canary_add_launcher_icon">\s*false\s*</bool>""").containsMatchIn(xml),
        )
    }
}
