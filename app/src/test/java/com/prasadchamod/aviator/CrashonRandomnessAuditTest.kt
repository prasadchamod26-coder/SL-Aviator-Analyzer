package com.prasadchamod.aviator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashonRandomnessAuditTest {
    @Test
    fun requiresAtLeastThirtyValidRounds() {
        assertNull(CrashonRandomnessAudit.analyze(List(29) { 1.0 + it }))
    }

    @Test
    fun detectsStrongAlternatingLagOneCorrelation() {
        val values = List(100) { if (it % 2 == 0) 1.2 else 3.4 }
        val result = CrashonRandomnessAudit.analyze(values)
        assertNotNull(result)
        assertEquals(-1.0, result!!.correlations.first { it.lag == 1 }.correlation, 1e-9)
        assertFalse(result.correlations.first { it.lag == 1 }.insideNoiseBand)
    }

    @Test
    fun constantSequenceDoesNotProduceNan() {
        val result = CrashonRandomnessAudit.analyze(List(40) { 2.0 })
        assertNotNull(result)
        assertTrue(result!!.correlations.all { it.correlation.isFinite() })
        assertTrue(result.correlations.all { it.correlation == 0.0 })
    }

    @Test
    fun filtersInvalidValuesAndUsesValidSampleCount() {
        val values = List(35) { 1.0 + it } + listOf(Double.NaN, Double.POSITIVE_INFINITY, 0.5)
        val result = CrashonRandomnessAudit.analyze(values)
        assertNotNull(result)
        assertEquals(35, result!!.sampleCount)
        assertEquals(1.96 / kotlin.math.sqrt(35.0), result.confidenceBound, 1e-12)
    }
}
