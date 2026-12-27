package com.prasadchamod.aviator

import org.junit.Assert.*
import org.junit.Test

class OnDeviceMlResearchTest {
    @Test fun requiresEnoughChronologicalHistory() {
        assertNull(OnDeviceMlResearch.analyze((1..99).map { it.toDouble() }.reversed()))
    }

    @Test fun evaluatesCandidatesOnSeparateCalibrationAndFinalHoldout() {
        val values = (0 until 238).map { index ->
            if (index % 7 == 0) 5.0 else 1.25 + (index % 5) * 0.08
        }
        val report = OnDeviceMlResearch.analyze(values.reversed())
        assertNotNull(report)
        assertEquals(238, report!!.sampleCount)
        assertTrue(report.holdoutCount >= 20)
        assertTrue(report.prediction.isFinite() && report.prediction >= 1.0)
        assertTrue(report.baselinePrediction.isFinite() && report.baselinePrediction >= 1.0)
        assertTrue(report.modelLogMae.isFinite() && report.modelLogMae >= 0.0)
        assertTrue(report.baselineLogMae.isFinite() && report.baselineLogMae >= 0.0)
    }

    @Test fun constantSeriesDoesNotCountAsAnMlWin() {
        val report = OnDeviceMlResearch.analyze(List(240) { 2.0 })
        assertNotNull(report)
        assertFalse(report!!.accepted)
        assertEquals(report.baselinePrediction, report.prediction, 1e-12)
    }

    @Test fun rejectedCandidateKeepsBaselinePrediction() {
        val values = (0 until 240).map { index ->
            // Deterministic irregular sequence with no useful next-round signal.
            1.0 + ((index * 37 + index * index * 13) % 97) / 11.0
        }
        val report = OnDeviceMlResearch.analyze(values.reversed())
        assertNotNull(report)
        if (!report!!.accepted) {
            assertEquals(report.baselinePrediction, report.prediction, 1e-12)
        }
    }

    @Test fun ignoresInvalidValuesWithoutProducingInvalidPredictions() {
        val values = (0 until 220).map { if (it % 3 == 0) 3.0 else 1.4 }.reversed() +
            listOf(Double.NaN, 0.0, Double.POSITIVE_INFINITY)
        val report = OnDeviceMlResearch.analyze(values)
        assertNotNull(report)
        assertTrue(report!!.prediction.isFinite())
        assertTrue(report.prediction >= 1.0)
    }
}
