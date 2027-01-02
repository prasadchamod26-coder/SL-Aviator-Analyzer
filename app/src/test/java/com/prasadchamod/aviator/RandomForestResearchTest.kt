package com.prasadchamod.aviator

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class RandomForestResearchTest {
    @Test fun requiresSufficientChronologicalHistory() {
        assertNull(RandomForestResearch.analyze(List(119) { 1.5 }))
    }

    @Test fun reportsFiniteMetricsAndUsesForestPredictionWithoutBaselineFallback() {
        val values = (0 until 240).map { i -> if (i % 9 == 0) 7.0 else 1.1 + ((i * 37 + i * i * 13) % 89) / 12.0 }
        val report = RandomForestResearch.analyze(values.reversed())
        assertNotNull(report)
        assertEquals(240, report!!.sampleCount)
        assertEquals(5, report.treeCount)
        assertTrue(report.holdoutCount in 20..48)
        assertTrue(report.prediction.isFinite() && report.prediction >= 1.0)
        assertTrue(report.holdoutLogMae.isFinite() && report.holdoutLogMae >= 0.0)
        assertTrue(report.baselineHoldoutLogMae.isFinite() && report.baselineHoldoutLogMae >= 0.0)
        if (!report.accepted) assertTrue(abs(report.prediction - report.baselinePrediction) > 1e-12)
    }

    @Test fun constantSeriesDoesNotProduceFalseForestWin() {
        val report = RandomForestResearch.analyze(List(240) { 2.0 })
        assertNotNull(report)
        assertFalse(report!!.accepted)
        assertEquals(2.0, report.prediction, 1e-12)
        assertEquals(2.0, report.baselinePrediction, 1e-12)
    }
}
