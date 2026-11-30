package com.haithamassoli.naqi.data

import com.haithamassoli.naqi.data.DeviceOem.Companion.detect
import com.haithamassoli.naqi.data.DeviceOem.Companion.showCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/**
 * Detection is a substring match over `Build.MANUFACTURER` and `Build.BRAND`, so the traps are the
 * order of the entries (Honor reporting Huawei), sub-brands that report their parent, and the default
 * locale lowercasing the names. Pairs below are what real devices report.
 */
class DeviceOemTest {

    @Test
    fun honorReportingHuaweiIsStillHonor() {
        assertEquals(DeviceOem.HONOR, detect("HUAWEI", "HONOR"))
        assertEquals(DeviceOem.HONOR, detect("HONOR", "HONOR"))
        assertEquals(DeviceOem.HUAWEI, detect("HUAWEI", "HUAWEI"))
    }

    @Test
    fun subBrandsMapToTheirParentManager() {
        assertEquals(DeviceOem.XIAOMI, detect("Xiaomi", "Xiaomi"))
        assertEquals(DeviceOem.XIAOMI, detect("Xiaomi", "Redmi"))
        assertEquals(DeviceOem.XIAOMI, detect("Xiaomi", "POCO"))
        assertEquals(DeviceOem.OPPO, detect("OPPO", "OPPO"))
        assertEquals(DeviceOem.OPPO, detect("realme", "realme"))
        assertEquals(DeviceOem.ONEPLUS, detect("OnePlus", "OnePlus"))
        assertEquals(DeviceOem.VIVO, detect("vivo", "vivo"))
        assertEquals(DeviceOem.VIVO, detect("vivo", "iQOO"))
        assertEquals(DeviceOem.SAMSUNG, detect("samsung", "samsung"))
        assertEquals(DeviceOem.TRANSSION, detect("TECNO MOBILE LIMITED", "TECNO"))
        assertEquals(DeviceOem.TRANSSION, detect("INFINIX MOBILITY LIMITED", "Infinix"))
        assertEquals(DeviceOem.TRANSSION, detect("ITEL", "Itel"))
        assertEquals(DeviceOem.ASUS, detect("asus", "asus"))
    }

    @Test
    fun stockLikePhonesNeedNoExtraStep() {
        assertNull(detect("Google", "google"))
        assertNull(detect("Sony", "Sony"))
        assertNull(detect("Nothing", "Nothing"))
        assertNull(detect("HMD Global", "Nokia"))
    }

    /** When unsure, show the hint: an unknown maker gets the generic App info how-to. */
    @Test
    fun unknownMakersGetTheGenericHint() {
        assertEquals(DeviceOem.OTHER, detect("motorola", "motorola"))
        assertEquals(DeviceOem.OTHER, detect("LENOVO", "Lenovo"))
        assertEquals(DeviceOem.OTHER, detect("", ""))
    }

    /** "itel" is inside OUKITEL and Bitel; those phones have no Phone Master app, so no Transsion how-to. */
    @Test
    fun aliasesMatchWholeWordsOnly() {
        assertEquals(DeviceOem.OTHER, detect("OUKITEL", "OUKITEL"))
        assertEquals(DeviceOem.OTHER, detect("Bitel", "Bitel"))
        assertEquals(DeviceOem.TRANSSION, detect("ITEL MOBILE LIMITED", "itel"))
        assertEquals(DeviceOem.OTHER, detect("Sonyx", "Sonyx"))
    }

    /** Turkish lowercases "I" to a dotless "ı", which would turn "XIAOMI" into "xıaomı". */
    @Test
    fun matchingIgnoresTheDefaultLocale() {
        val saved = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            assertEquals(DeviceOem.XIAOMI, detect("XIAOMI", "XIAOMI"))
            assertEquals(DeviceOem.TRANSSION, detect("INFINIX", "INFINIX"))
        } finally {
            Locale.setDefault(saved)
        }
    }

    @Test
    fun everyComponentIsAPackageSlashClass() {
        val shape = Regex("""[a-z][\w.]*/[a-z][\w.]*\.[A-Z]\w*""")
        DeviceOem.entries.flatMap { it.components }.forEach { assertTrue(it, shape.matches(it)) }
    }

    @Test
    fun onlySamsungIsCoveredByTheExemption() {
        assertFalse(DeviceOem.SAMSUNG.needsStep(batteryUnrestricted = true))
        assertTrue(DeviceOem.SAMSUNG.needsStep(batteryUnrestricted = false))
        DeviceOem.entries.filter { it != DeviceOem.SAMSUNG }.forEach {
            assertTrue(it.name, it.needsStep(batteryUnrestricted = true))
        }
    }

    @Test
    fun cardWaitsForTheBatteryCardAndStaysGoneOnceDoneOnThisDevice() {
        fun show(
            oem: DeviceOem? = DeviceOem.XIAOMI,
            unrestricted: Boolean = true,
            batteryCard: Boolean = false,
            doneOn: String? = null,
        ) = showCard(oem, unrestricted, batteryCard, doneOn, device = "phone")

        assertTrue(show())
        assertFalse(show(oem = null))
        assertFalse(show(unrestricted = false, batteryCard = true))
        // The battery card was dismissed without granting: the maker's step still matters.
        assertTrue(show(unrestricted = false))
        assertFalse(show(doneOn = "phone"))
        // A backup restored onto another phone: the step was never done there.
        assertTrue(show(doneOn = "old-phone"))
        assertFalse(show(oem = DeviceOem.SAMSUNG))
        assertTrue(show(oem = DeviceOem.SAMSUNG, unrestricted = false))
    }
}
