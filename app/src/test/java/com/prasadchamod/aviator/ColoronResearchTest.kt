package com.prasadchamod.aviator

import org.junit.Assert.*
import org.junit.Test

class ColoronResearchTest {
    @Test fun mapsScreenshotNumberColours() {
        assertEquals("Violet/Red", ColoronResearch.colorFor(0))
        assertEquals("Violet/Green", ColoronResearch.colorFor(5))
        assertEquals("Green", ColoronResearch.colorFor(1))
        assertEquals("Red", ColoronResearch.colorFor(8))
        assertNull(ColoronResearch.colorFor(10))
    }

    @Test fun validatesManualRound() {
        assertEquals("Green", ColoronResearch.validate("202612290710", "61143", "3")?.resultColor)
        assertNull(ColoronResearch.validate("", "61143", "3"))
        assertNull(ColoronResearch.validate("202612290710", "0", "3"))
        assertNull(ColoronResearch.validate("202612290710", "61143", "10"))
    }

    @Test fun requiresAtLeastOneHundredUniqueRounds() {
        val small = (0 until 99).map {
            ColoronRound(it.toString(), 100L, 3, "Green", it.toLong())
        }
        assertNull(ColoronResearch.analyze(small))
        val enough = (0 until 100).map {
            ColoronRound(it.toString(), 100L, 3, "Green", it.toLong())
        }
        assertEquals(100, ColoronResearch.analyze(enough)?.sampleCount)
    }

    @Test fun duplicatePeriodsAreCountedOnce() {
        val rounds = (0 until 100).map {
            ColoronRound(it.toString(), 100L, 3, "Green", it.toLong())
        } + ColoronRound("0", 200L, 2, "Red", 101L)
        assertEquals(100, ColoronResearch.analyze(rounds)?.sampleCount)
    }
}
