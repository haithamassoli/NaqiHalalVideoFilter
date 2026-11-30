package com.haithamassoli.naqi.i18n

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Naqi's Arabic writes numbers in Arabic-Indic digits (٠١٢…): Android formats every number for "ar"
 * that way — `%d` in a resource, `formatShortFileSize`, `DateUtils.formatElapsedTime` — and the
 * strings that spell a number out ("المرحلة ١", "٢ غيغابايت") follow suit. The one Latin "10" in
 * prose (the server's "10 minutes") sat on the options screen beside its sliders' ٦٠. Latin digits
 * stay only inside Latin tokens: 1080p, MP4, GPL-3.0-or-later.
 */
class ArabicDigitsTest {

    private val strings = listOf("src/main/res/values-ar/strings.xml", "app/src/main/res/values-ar/strings.xml")
        .map(::File).first { it.isFile }

    private val format = Regex("""%(\d+\$)?[-#+ 0,(]*\d*(\.\d+)?[a-zA-Z%]""")
    private val entry = Regex("""<string name="([^"]+)"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL)

    @Test
    fun arabicProseHasNoLatinDigits() {
        val text = strings.readText().replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")
        val offenders = entry.findAll(text).flatMap { m ->
            val (name, value) = m.destructured
            format.replace(value, " ").split(Regex("\\s+"))
                .filter { token -> token.any { it in '0'..'9' } && token.none { it in 'a'..'z' || it in 'A'..'Z' } }
                .map { "$name: $it" }
        }.toList()
        assertEquals(emptyList<String>(), offenders)
    }
}
