package com.prasadchamod.aviator

import org.junit.Assert.*
import org.junit.Test

class CrashonResearchSuiteTest {
    @Test fun requiresOneHundredRounds() {
        assertNull(CrashonResearchSuite.analyze(List(99) { 1.5 }))
    }

    @Test fun calculatesDistributionAndMarkovTransitionsFromChronologicalRounds() {
        val rounds = (0 until 120).map { when (it % 4) { 0 -> 1.4; 1 -> 2.5; 2 -> 6.0; else -> 12.0 } }
        val report = CrashonResearchSuite.analyze(rounds.reversed())
        assertNotNull(report)
        assertEquals(120, report!!.sampleCount)
        assertEquals(4, report.bands.size)
        assertEquals(1.0, report.bands.sumOf { it.share }, 1e-9)
        assertEquals(30, report.bands.first { it.label == "<2x" }.count)
        // Each of the four repeating bands is followed by the next band 30 times.
        assertEquals(30, report.markovTransitions["<2x"]?.get("2-5x"))
    }

    @Test fun flagsVerifierUnavailableWithoutSeedEvidence() {
        val report = CrashonResearchSuite.analyze(List(120) { 1.5 })
        assertNotNull(report)
        assertFalse(report!!.verifierAvailable)
        assertTrue(report.verifierNote.contains("seeds"))
    }

    @Test fun constantSeriesDoesNotInventCorrelationOrOutliers() {
        val report = CrashonResearchSuite.analyze(List(120) { 2.0 })
        assertNotNull(report)
        assertNull(report!!.lagOneAutocorrelation)
        assertEquals(0, report.outlierCount)
    }
}
