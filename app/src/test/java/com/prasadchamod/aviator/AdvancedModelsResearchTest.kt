package com.prasadchamod.aviator

import org.junit.Assert.*
import org.junit.Test

class AdvancedModelsResearchTest {
    private fun sampleRounds(): List<Double> =
        (0 until 500).map { index ->
            1.0 + ((index * 37 + index * index * 13) % 97) / 11.0
        }.reversed()

    @Test fun recurrentModelsUseBoundedChronologicalHoldout() {
        val reports = GatedRecurrentResearch.analyze(sampleRounds())
        assertEquals(2, reports.size)
        reports.forEach { report ->
            assertTrue(report.holdoutCount in 24..48)
            assertTrue(report.prediction.isFinite() && report.prediction >= 1.0)
        }
    }

    @Test fun boostedTreesUseBoundedChronologicalHoldout() {
        val report = GradientBoostedTreeResearch.analyze(sampleRounds())
        assertNotNull(report)
        assertTrue(report!!.holdoutCount in 24..48)
        assertTrue(report.prediction.isFinite() && report.prediction >= 1.0)
    }
}
