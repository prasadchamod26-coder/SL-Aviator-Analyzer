package com.prasadchamod.aviator

import kotlin.math.sqrt

/**
 * Android adaptation of CrashMath Labs' MIT-licensed
 * run_statistical_autocorrelation_audit() from crash-predictor-benchmark.
 *
 * This reports historical lag correlation only. It is not a predictor or
 * a proof that the live game is fair or exploitable.
 */
data class CrashonLagCorrelation(
    val lag: Int,
    val correlation: Double,
    val insideNoiseBand: Boolean
)

data class CrashonRandomnessAuditResult(
    val sampleCount: Int,
    val confidenceBound: Double,
    val correlations: List<CrashonLagCorrelation>
)

object CrashonRandomnessAudit {
    private val auditLags = listOf(1, 2, 5, 10)

    fun analyze(values: List<Double>): CrashonRandomnessAuditResult? {
        val multipliers = values.filter { it.isFinite() && it >= 1.0 }
        if (multipliers.size < 30) return null

        // Same 95% noise-envelope calculation used by the upstream audit.
        val sampleCount = multipliers.size
        val confidenceBound = 1.96 / sqrt(sampleCount.toDouble())
        val results = auditLags.map { lag ->
            val correlation = pearsonCorrelation(
                multipliers.subList(0, sampleCount - lag),
                multipliers.subList(lag, sampleCount)
            )
            CrashonLagCorrelation(
                lag = lag,
                correlation = correlation,
                insideNoiseBand = kotlin.math.abs(correlation) <= confidenceBound
            )
        }
        return CrashonRandomnessAuditResult(sampleCount, confidenceBound, results)
    }

    private fun pearsonCorrelation(x: List<Double>, y: List<Double>): Double {
        if (x.size != y.size || x.size < 2) return 0.0
        val meanX = x.average()
        val meanY = y.average()
        var covariance = 0.0
        var varianceX = 0.0
        var varianceY = 0.0
        for (index in x.indices) {
            val dx = x[index] - meanX
            val dy = y[index] - meanY
            covariance += dx * dy
            varianceX += dx * dx
            varianceY += dy * dy
        }
        val denominator = sqrt(varianceX * varianceY)
        if (denominator == 0.0 || !denominator.isFinite()) return 0.0
        return (covariance / denominator).coerceIn(-1.0, 1.0)
    }
}
