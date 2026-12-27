package com.prasadchamod.aviator

import kotlin.math.pow

data class ProbabilityBand(
    val label: String,
    val count: Int,
    val probability: Double,
    val lower95: Double,
    val upper95: Double
)

data class AccuracyAnalyticsResult(
    val sampleCount: Int,
    val sufficientlySampled: Boolean,
    val bands: List<ProbabilityBand>
)

/** Historical frequencies with Wilson 95% intervals; never a next-round prediction. */
object AccuracyAnalytics {
    private const val MIN_RELIABLE_SAMPLE = 100
    private val buckets = listOf(
        Triple("<2x", 1.0, 2.0),
        Triple("2x–5x", 2.0, 5.0),
        Triple("5x–10x", 5.0, 10.0),
        Triple("10x+", 10.0, Double.POSITIVE_INFINITY)
    )

    fun analyze(values: List<Double>): AccuracyAnalyticsResult? {
        val valid = values.filter { it.isFinite() && it >= 1.0 }
        if (valid.isEmpty()) return null
        val n = valid.size
        val bands = buckets.map { (label, lower, upper) ->
            val count = valid.count { it >= lower && it < upper }
            val interval = wilsonInterval(count, n)
            ProbabilityBand(label, count, count.toDouble() / n, interval.first, interval.second)
        }
        return AccuracyAnalyticsResult(n, n >= MIN_RELIABLE_SAMPLE, bands)
    }

    private fun wilsonInterval(successes: Int, total: Int): Pair<Double, Double> {
        val z = 1.96
        val p = successes.toDouble() / total
        val z2 = z.pow(2)
        val denominator = 1.0 + z2 / total
        val center = (p + z2 / (2.0 * total)) / denominator
        val margin = z * kotlin.math.sqrt(p * (1.0 - p) / total + z2 / (4.0 * total * total)) / denominator
        return (center - margin).coerceIn(0.0, 1.0) to (center + margin).coerceIn(0.0, 1.0)
    }
}
