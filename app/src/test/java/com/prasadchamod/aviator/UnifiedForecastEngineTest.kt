package com.prasadchamod.aviator

import org.junit.Assert.*
import org.junit.Test

class UnifiedForecastEngineTest {
    @Test fun requiresAtLeastOneHundredValidRounds() {
        assertNull(UnifiedForecastEngine.analyze(List(99) { 1.5 }.reversed()))
    }

    @Test fun reportsAllAvailableModulesAndFiniteDiagnostics() {
        val rounds = (0 until 260).map { index ->
            if (index % 9 == 0) 4.5 else 1.15 + (index % 5) * 0.07
        }.reversed()
        val result = UnifiedForecastEngine.analyze(rounds)
        assertNotNull(result)
        assertTrue(result!!.prediction.isFinite() && result.prediction >= 1.0)
        assertTrue(result.baselinePrediction.isFinite() && result.baselinePrediction >= 1.0)
        assertEquals(260, result.sampleCount)
        assertTrue(result.confidenceScore in 0..100)
        assertTrue(result.candidates.any { it.module == "Adaptive Learning" })
        assertTrue(result.candidates.any { it.module == "Forecast Intelligence" })
        assertTrue(result.candidates.any { it.module == "On-device ML" })
        assertTrue(result.candidates.all {
            it.prediction.isFinite() && it.holdoutError.isFinite() &&
                it.baselineHoldoutError.isFinite() && it.improvementPercent.isFinite()
        })
    }

    @Test fun rejectedCandidatesNeverReplaceTheBaseline() {
        val rounds = (0 until 260).map { index ->
            1.0 + ((index * 37 + index * index * 13) % 97) / 11.0
        }.reversed()
        val result = UnifiedForecastEngine.analyze(rounds)!!
        if (!result.accepted) {
            assertEquals("Baseline fallback", result.selectedModule)
            assertEquals("Expanding median baseline", result.selectedMethod)
            assertEquals(result.baselinePrediction, result.prediction, 1e-12)
        } else {
            assertTrue(result.candidates.any {
                it.passed && it.module == result.selectedModule &&
                    it.prediction == result.prediction
            })
        }
    }

    @Test fun constantSeriesDoesNotCreateAnArtificialWinner() {
        val result = UnifiedForecastEngine.analyze(List(240) { 2.0 })
        assertNotNull(result)
        assertFalse(result!!.accepted)
        assertEquals(result.baselinePrediction, result.prediction, 1e-12)
    }

    @Test fun ignoresInvalidValuesAndKeepsForecastFinite() {
        val rounds = (0 until 240).map { if (it % 4 == 0) 3.5 else 1.3 }.reversed() +
            listOf(Double.NaN, 0.0, Double.POSITIVE_INFINITY)
        val result = UnifiedForecastEngine.analyze(rounds)
        assertNotNull(result)
        assertTrue(result!!.prediction.isFinite())
        assertTrue(result.prediction >= 1.0)
        assertEquals(240, result.sampleCount)
    }
}
