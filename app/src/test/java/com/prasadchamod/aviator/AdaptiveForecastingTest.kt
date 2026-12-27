package com.prasadchamod.aviator

import org.junit.Assert.*
import org.junit.Test

class AdaptiveForecastingTest {
    @Test fun requiresEnoughHistoryForOutOfSampleEvaluation() {
        assertNull(AdaptiveForecasting.analyze((1..17).map { it.toDouble() }))
    }

    @Test fun returnsFiniteForecastAndOutOfSampleScores() {
        // Median 25 needs 25 training rounds plus at least 8 out-of-sample rounds.
        val rounds = (1..40).map { if (it % 3 == 0) 3.2 else 1.4 }.reversed()
        val result = AdaptiveForecasting.analyze(rounds)
        assertNotNull(result)
        assertTrue(result!!.predicted.isFinite())
        assertTrue(result.predicted >= 1.0)
        assertTrue(result.observations >= 8)
        assertTrue(result.candidateResults.any { it.method == "Expanding median (baseline)" })
        assertTrue(result.candidateResults.any { it.method == "EWMA 0.25" })
        assertTrue(result.candidateResults.any { it.method == "Median 25" })
    }

    @Test fun filtersInvalidValuesAndDoesNotCrash() {
        val rounds = (1..25).map { if (it % 2 == 0) 2.0 else 1.2 }.reversed() + listOf(Double.NaN, 0.5)
        val result = AdaptiveForecasting.analyze(rounds)
        assertNotNull(result)
        assertTrue(result!!.selectedRelativeError.isFinite())
    }

    @Test fun selectedMethodMustNotBeWorseThanBaseline() {
        val rounds = (1..40).map { if (it % 5 == 0) 8.0 else 1.3 }.reversed()
        val result = AdaptiveForecasting.analyze(rounds)!!
        assertTrue(result.selectedRelativeError <= result.baselineRelativeError + 1e-12)
    }
}
