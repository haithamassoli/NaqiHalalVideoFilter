package com.haithamassoli.naqi.i18n

import java.text.Bidi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [bidiIsolate] against the JDK's own bidi algorithm, which handles isolates the way Android's text
 * stack does: a line's direction comes from its first strong letter outside any isolate.
 */
class BidiIsolateTest {

    private fun ltr(line: String, uiRtl: Boolean = false) = Bidi(
        line,
        if (uiRtl) Bidi.DIRECTION_DEFAULT_RIGHT_TO_LEFT else Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT,
    ).baseIsLeftToRight()

    @Test
    fun aLatinNameHeadingAnArabicLineKeepsItRightToLeft() {
        val name = "clip.mp4"
        assertTrue("the bug: unisolated, the line goes left to right", ltr("$name · تم الحفظ"))
        assertFalse(ltr("${bidiIsolate(name)} · تم الحفظ"))
    }

    @Test
    fun anArabicNameHeadingAnEnglishSentenceKeepsItLeftToRight() {
        val sentence = "%1\$s will be removed from this device and can’t be recovered."
        val name = "تلاوة الفجر"
        assertFalse("the bug: unisolated, the sentence goes right to left", ltr(sentence.format(name)))
        assertTrue(ltr(sentence.format(bidiIsolate(name))))
    }

    @Test
    fun aNameAloneOnItsLineTakesTheUiDirection() {
        assertFalse(ltr(bidiIsolate("clip.mp4"), uiRtl = true))
        assertTrue(ltr(bidiIsolate("تلاوة"), uiRtl = false))
    }

    /** "2024 trip" in an Arabic sentence read as "trip 2024": the year hopped across the title. */
    @Test
    fun aNameKeepsItsOwnOrderInsideAnArabicSentence() {
        val name = "2024 trip"
        fun nameLevels(line: String): List<Int> {
            val bidi = Bidi(line, Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT)
            val start = line.indexOf(name)
            return (start until start + name.length).map(bidi::getLevelAt)
        }
        val template = "سيُحذف %1\$s من هذا الجهاز"
        assertTrue(
            "the bug: unisolated, part of the name runs right to left",
            nameLevels(template.format(name)).any { it % 2 == 1 },
        )
        assertTrue(nameLevels(template.format(bidiIsolate(name))).all { it % 2 == 0 })
    }

    @Test
    fun wrapsInFirstStrongIsolateAndLeavesEmptyAlone() {
        assertEquals("⁨clip.mp4⁩", bidiIsolate("clip.mp4"))
        assertEquals("", bidiIsolate(""))
    }
}
