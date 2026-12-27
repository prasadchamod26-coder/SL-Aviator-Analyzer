package com.prasadchamod.aviator

import org.junit.Assert.*
import org.junit.Test

class AdaptiveForecastingTest {
    @Test fun requiresEnoughHistoryForCalibrationAndIndependentValidation() {
        assertNull(AdaptiveForecasting.analyze((1..40).map { it.toDouble() }))
    }

    @Test fun returnsFiniteForecastAndIndependentHoldoutScores() {
        val rounds = (1..100).map { if (it % 3 == 0) 3.2 else 1.4 }.reversed()
        val result = AdaptiveForecasting.analyze(rounds)
        assertNotNull(result)
        assertTrue(result!!.predicted.isFinite())
        assertTrue(result.predicted >= 1.0)
        assertTrue(result.observations >= 8)
        assertTrue(result.validationObservations >= 8)
        assertTrue(result.validationBaselineError.isFinite())
        assertTrue(result.validationSelectedError.isFinite())
        assertTrue(result.candidateResults.any { it.method == "Expanding median (baseline)" })
        assertTrue(result.candidateResults.any { it.method == "EWMA 0.25" })
        assertTrue(result.candidateResults.any { it.method == "Median 25" })
    }

    @Test fun filtersInvalidValuesAndDoesNotCrash() {
        val rounds = (1..100).map { if (it % 2 == 0) 2.0 else 1.2 }.reversed() +
            listOf(Double.NaN, 0.5, Double.POSITIVE_INFINITY)
        val result = AdaptiveForecasting.analyze(rounds)
        assertNotNull(result)
        assertTrue(result!!.selectedRelativeError.isFinite())
        assertTrue(result.validationSelectedError.isFinite())
    }

    @Test fun rejectedCandidateFallsBackToBaseline() {
        val rounds = (1..120).map { if (it % 7 == 0) 15.0 else 1.05 }.reversed()
        val result = AdaptiveForecasting.analyze(rounds)!!
        if (!result.validationPassed) {
            assertEquals("Expanding median (baseline)", result.selectedMethod)
            assertEquals(result.validationBaselineError, result.validationSelectedError, 1e-12)
        }
    }

    @Test fun selectedCalibrationScoreNeverExceedsBaseline() {
        val rounds = (1..120).map { if (it % 5 == 0) 8.0 else 1.3 }.reversed()
        val result = AdaptiveForecasting.analyze(rounds)!!
        assertTrue(result.selectedRelativeError <= result.baselineRelativeError + 1e-12)
    }
}
