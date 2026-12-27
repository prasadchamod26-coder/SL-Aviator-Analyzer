package com.prasadchamod.aviator

import org.junit.Assert.*
import org.junit.Test

class AccuracyAnalyticsTest {
    @Test fun returnsObservedFrequenciesAndWilsonIntervals() {
        val result = AccuracyAnalytics.analyze(listOf(1.2, 1.8, 2.5, 6.0, 12.0))!!
        assertEquals(5, result.sampleCount)
        assertEquals(2, result.bands.first { it.label == "<2x" }.count)
        result.bands.forEach {
            assertTrue(it.probability in 0.0..1.0)
            assertTrue(it.lower95 in 0.0..it.upper95)
            assertTrue(it.upper95 <= 1.0)
        }
    }
    @Test fun marksSmallSamplesAsInsufficient() {
        assertFalse(AccuracyAnalytics.analyze((1..99).map { 1.5 })!!.sufficientlySampled)
        assertTrue(AccuracyAnalytics.analyze((1..100).map { 1.5 })!!.sufficientlySampled)
    }
    @Test fun ignoresInvalidRounds() {
        val result = AccuracyAnalytics.analyze(listOf(1.2, Double.NaN, 0.5, Double.POSITIVE_INFINITY))!!
        assertEquals(1, result.sampleCount)
        assertEquals(1.0, result.bands.first { it.label == "<2x" }.probability, 1e-9)
    }
    @Test fun rejectsEmptyHistory() { assertNull(AccuracyAnalytics.analyze(emptyList())) }
}
