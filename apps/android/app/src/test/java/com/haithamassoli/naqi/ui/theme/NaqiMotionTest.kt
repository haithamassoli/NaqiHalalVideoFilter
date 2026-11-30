package com.haithamassoli.naqi.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Test

class NaqiMotionTest {
    @Test
    fun forwardPageComesInFromTheRightInLeftToRight() {
        assertEquals(360, stepTravelPx(1080, rtl = false))
    }

    @Test
    fun forwardPageComesInFromTheLeftInRightToLeft() {
        assertEquals(-360, stepTravelPx(1080, rtl = true))
    }

    @Test
    fun travelIsAThirdOfTheWidthNeverTheWholeWidth() {
        assertEquals(0, stepTravelPx(0, rtl = false))
        assertEquals(333, stepTravelPx(1000, rtl = false))
        assertEquals(-333, stepTravelPx(1000, rtl = true))
    }
}
