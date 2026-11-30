package com.haithamassoli.naqi.update

import com.haithamassoli.naqi.update.WhatsNew.Action
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class WhatsNewTest {

    @Test
    fun everyBulletStyleIsOneItem() {
        assertEquals(
            listOf("One", "Two", "Three"),
            WhatsNew.parse("• One\n- Two\n* Three\n"),
        )
    }

    @Test
    fun blankLinesAndIndentationAreIgnored() {
        assertEquals(listOf("One", "Two"), WhatsNew.parse("\n\n   •   One  \n\r\n\t- Two\r\n\n"))
    }

    @Test
    fun aTitleBeforeTheFirstBulletIsDropped() {
        assertEquals(listOf("One"), WhatsNew.parse("What's new in 1.10.0\n• One"))
    }

    @Test
    fun aLineWithoutABulletContinuesTheOneAbove() {
        assertEquals(
            listOf("A long bullet that wraps", "Next"),
            WhatsNew.parse("• A long bullet\n  that wraps\n• Next"),
        )
    }

    @Test
    fun emptyBulletsAndEmptyFilesGiveNothing() {
        assertEquals(emptyList<String>(), WhatsNew.parse(""))
        assertEquals(emptyList<String>(), WhatsNew.parse("Title only\n\n"))
        assertEquals(listOf("Real"), WhatsNew.parse("•\n- \n• Real"))
    }

    @Test
    fun aHyphenInsideTheTextStays() {
        assertEquals(listOf("Audio-only downloads"), WhatsNew.parse("• Audio-only downloads"))
    }

    @Test
    fun arabicBulletsParse() {
        assertEquals(listOf("شاشة بدء متحركة."), WhatsNew.parse("• شاشة بدء متحركة."))
    }

    /** The files that ship: both parse, and the Arabic twin has as many bullets as the English. */
    @Test
    fun bundledNotesParseInBothLanguages() {
        val res = listOf("src/main/res", "app/src/main/res").map(::File).first { it.isDirectory }
        val en = WhatsNew.parse(File(res, "raw/whats_new.txt").readText())
        val ar = WhatsNew.parse(File(res, "raw-ar/whats_new.txt").readText())
        assert(en.isNotEmpty()) { "raw/whats_new.txt has no bullets" }
        assertEquals("raw-ar/whats_new.txt must have the same bullets as raw/whats_new.txt", en.size, ar.size)
    }

    @Test
    fun freshInstallDuringTheTourIsMarkedNotShown() {
        assertEquals(Action.MARK_SEEN, WhatsNew.decide(40, seenCode = null, onboarded = false, hasNotes = true))
        assertEquals(Action.MARK_SEEN, WhatsNew.decide(40, seenCode = null, onboarded = false, hasNotes = false))
    }

    @Test
    fun finishingTheTourAfterThatShowsNothing() {
        assertEquals(Action.NONE, WhatsNew.decide(40, seenCode = 40, onboarded = true, hasNotes = true))
    }

    @Test
    fun anUpdateShowsOnce() {
        assertEquals(Action.SHOW, WhatsNew.decide(41, seenCode = 40, onboarded = true, hasNotes = true))
        // After dismissing, the same version is seen.
        assertEquals(Action.NONE, WhatsNew.decide(41, seenCode = 41, onboarded = true, hasNotes = true))
    }

    @Test
    fun anUpdateFromABuildWithoutTheDialogShows() {
        assertEquals(Action.SHOW, WhatsNew.decide(41, seenCode = null, onboarded = true, hasNotes = true))
    }

    @Test
    fun anUpdateWithoutNotesIsMarkedSoTheNextOneShows() {
        assertEquals(Action.MARK_SEEN, WhatsNew.decide(41, seenCode = 40, onboarded = true, hasNotes = false))
    }

    @Test
    fun anUpdateDuringAnUnfinishedTourIsNeverShownOverIt() {
        assertEquals(Action.MARK_SEEN, WhatsNew.decide(41, seenCode = 40, onboarded = false, hasNotes = true))
    }

    @Test
    fun aDowngradeShowsNothing() {
        assertEquals(Action.NONE, WhatsNew.decide(40, seenCode = 41, onboarded = true, hasNotes = true))
    }
}
