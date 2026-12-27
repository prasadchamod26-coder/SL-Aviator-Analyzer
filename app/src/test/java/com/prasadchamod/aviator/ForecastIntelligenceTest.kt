package com.prasadchamod.aviator

import org.junit.Assert.*
import org.junit.Test

class ForecastIntelligenceTest {
    @Test fun requiresEnoughHistoryForIndependentHoldout() {
        assertNull(ForecastIntelligence.analyze((1..40).map { it.toDouble() }))
    }

    @Test fun producesFiniteEnsembleAndBaselineWithNormalizedWeights() {
        val values = (1..160).map { if (it % 4 == 0) 4.2 else 1.35 }.reversed()
        val result = ForecastIntelligence.analyze(values)
        assertNotNull(result)
        assertTrue(result!!.prediction.isFinite() && result.prediction >= 1.0)
        assertTrue(result.baselinePrediction.isFinite() && result.baselinePrediction >= 1.0)
        assertEquals(1.0, result.weights.sumOf { it.weight }, 1e-9)
        assertTrue(result.calibrationTests >= 8)
        assertTrue(result.holdoutTests >= 8)
        assertTrue(result.confidenceScore in 0..100)
    }

    @Test fun baselineIsUsedUnlessEnsembleWinsBothCalibrationAndHoldout() {
        val values = (1..180).map { if (it % 9 == 0) 18.0 else 1.08 }.reversed()
        val result = ForecastIntelligence.analyze(values)!!
        if (!result.ensembleAccepted) {
            assertEquals("Expanding median (baseline)", result.selectedMethod)
            assertEquals(result.baselinePrediction, result.prediction, 1e-12)
            assertEquals(result.baselineHoldoutLogError, result.holdoutLogError, 1e-12)
        }
    }

    @Test fun reportsProbabilityBandsAndDriftDiagnostics() {
        val values = (1..100).map { if (it <= 80) 1.2 else 3.0 }.reversed()
        val result = ForecastIntelligence.analyze(values)!!
        assertEquals(100, result.historicalProbabilities.sampleCount)
        assertEquals(4, result.historicalProbabilities.bands.size)
        assertTrue(result.drift.recentBelow2Rate in 0.0..1.0)
        assertTrue(result.drift.priorBelow2Rate in 0.0..1.0)
        assertTrue(result.drift.detected)
    }

    @Test fun ignoresInvalidValuesAndHandlesLargeMultipliers() {
        val values = (1..120).map { if (it % 2 == 0) 2.0 else 1.1 }.reversed() +
            listOf(Double.NaN, 0.2, Double.POSITIVE_INFINITY)
        val result = ForecastIntelligence.analyze(values)
        assertNotNull(result)
        assertTrue(result!!.prediction.isFinite())
        assertTrue(result.weights.all { it.weight.isFinite() && it.weight >= 0.0 })
    }
}
