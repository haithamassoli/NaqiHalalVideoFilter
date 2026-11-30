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

    @Test
    fun arabicProseHasNoLatinDigits() {
        assertEquals(emptyList<String>(), latinDigitsInProse(strings.readText()))
    }

    /** The checker itself: each of these hid a Latin digit from the first version of it. */
    @Test
    fun checkerSeesDigitsBehindEscapesMarkupAndItems() {
        val xml = """
            <resources>
                <string name="ok">جهازك.\n١٠ دقائق بدقة 1080p و%1${'$'}d</string>
                <!-- <string name="commented">10 دقائق</string> -->
                <string name="escape">جهازك.\n10 دقائق</string>
                <string name="tab">\t5 ثوانٍ</string>
                <string name="quote">\'3 أيام\'</string>
                <string name="markup"><b>10</b> دقائق</string>
                <plurals name="plural"><item quantity="other">7 دقائق</item></plurals>
                <string-array name="array"><item>2 ساعتان</item></string-array>
            </resources>
        """.trimIndent()
        assertEquals(
            listOf("escape: 10", "tab: 5", "quote: 3", "markup: 10", "plural: 7", "array: 2"),
            latinDigitsInProse(xml),
        )
    }

    private companion object {
        val comment = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
        val entry = Regex(
            """<(string|plurals|string-array) name="([^"]+)"[^>]*>(.*?)</\1>""",
            RegexOption.DOT_MATCHES_ALL,
        )
        val tag = Regex("<[^>]+>")
        val escape = Regex("""\\(u[0-9a-fA-F]{4}|.)""")
        val format = Regex("""%(\d+\$)?[-#+ 0,(]*\d*(\.\d+)?[a-zA-Z%]""")

        /**
         * `name: token` for every whitespace-separated token in a `<string>`, `<plurals>` or `<string-array>`
         * of [xml] that has a Latin digit and no Latin letter. Markup (`<b>`, `<item>`), backslash escapes
         * (`\n`, `\'`) and format specifiers (`%1$d`) are taken out first, so a digit can't hide behind
         * their letters.
         */
        fun latinDigitsInProse(xml: String): List<String> =
            entry.findAll(comment.replace(xml, "")).flatMap { m ->
                val (_, name, body) = m.destructured
                val text = format.replace(escape.replace(tag.replace(body, " "), " "), " ")
                text.split(Regex("\\s+"))
                    .filter { token -> token.any { it in '0'..'9' } && token.none { it in 'a'..'z' || it in 'A'..'Z' } }
                    .map { "$name: $it" }
            }.toList()
    }
}
