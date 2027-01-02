package com.prasadchamod.aviator

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sqrt

data class CrashonBand(val label: String, val count: Int, val share: Double)
data class CrashonResearchReport(
    val sampleCount: Int,
    val bands: List<CrashonBand>,
    val lagOneAutocorrelation: Double?,
    val markovTransitions: Map<String, Map<String, Int>>,
    val currentBand: String,
    val mostCommonNextBand: String?,
    val mostCommonNextBandShare: Double?,
    val markovNextMultiplierEstimate: Double?,
    val outlierCount: Int,
    val outlierRule: String,
    val verifierAvailable: Boolean,
    val verifierNote: String,
    val interpretation: String
)

/**
 * Research adapters for the compatible ideas found in five public crash-game
 * projects. All calculations use only the app's own chronological Crashon
 * archive. This is descriptive research, not a next-round win predictor.
 */
object CrashonResearchSuite {
    private const val MIN_ROUNDS = 100
    private val bandNames = listOf("<2x", "2-5x", "5-10x", "10x+")

    fun analyze(newestFirst: List<Double>): CrashonResearchReport? {
        val values = newestFirst.asReversed().filter { it.isFinite() && it >= 1.0 }
        if (values.size < MIN_ROUNDS) return null
        val counts = values.groupingBy(::band).eachCount()
        val bands = bandNames.map { name ->
            val n = counts[name] ?: 0
            CrashonBand(name, n, n.toDouble() / values.size)
        }
        val transitions = bandNames.associateWith { from ->
            bandNames.associateWith { 0 }.toMutableMap()
        }.toMutableMap()
        for (i in 1 until values.size) {
            val from = band(values[i - 1])
            val to = band(values[i])
            transitions.getValue(from)[to] = (transitions.getValue(from)[to] ?: 0) + 1
        }
        val currentBand = band(values.last())
        val currentTransitions = transitions[currentBand].orEmpty()
        val transitionTotal = currentTransitions.values.sum()
        val topTransition = currentTransitions.maxByOrNull { it.value }?.takeIf { it.value > 0 }
        val nextAfterCurrentBand = values.indices.drop(1)
            .filter { band(values[it - 1]) == currentBand }
            .map { ln(values[it].coerceAtLeast(1.0)) }
        val markovEstimate = nextAfterCurrentBand.takeIf { it.isNotEmpty() }
            ?.sorted()?.let { sorted ->
                val middle = sorted.size / 2
                kotlin.math.exp(if (sorted.size % 2 == 0) (sorted[middle - 1] + sorted[middle]) / 2.0 else sorted[middle])
            }
        val correlation = lagOneCorrelation(values)
        val outliers = robustOutlierCount(values)
        return CrashonResearchReport(
            sampleCount = values.size,
            bands = bands,
            lagOneAutocorrelation = correlation,
            markovTransitions = transitions,
            currentBand = currentBand,
            mostCommonNextBand = topTransition?.key,
            mostCommonNextBandShare = topTransition?.value?.toDouble()?.div(transitionTotal),
            markovNextMultiplierEstimate = markovEstimate,
            outlierCount = outliers,
            outlierRule = "Robust median absolute deviation on log(multiplier), threshold 3.5 MAD units.",
            verifierAvailable = false,
            verifierNote = "Provably-fair verification needs the platform's documented server/client seeds and algorithm. They are not included in the current Crashon rounds API payload.",
            interpretation = "Distribution, lag correlation, Markov transitions and outliers describe historical data only. The Markov estimate is a historical conditional median, not a reliable guarantee of the next round."
        )
    }

    fun band(value: Double): String = when {
        value < 2.0 -> "<2x"
        value < 5.0 -> "2-5x"
        value < 10.0 -> "5-10x"
        else -> "10x+"
    }

    private fun lagOneCorrelation(values: List<Double>): Double? {
        if (values.size < 3) return null
        val logs = values.map { ln(it) }
        val left = logs.dropLast(1)
        val right = logs.drop(1)
        val meanLeft = left.average()
        val meanRight = right.average()
        val numerator = left.indices.sumOf { (left[it] - meanLeft) * (right[it] - meanRight) }
        val denomLeft = left.sumOf { (it - meanLeft) * (it - meanLeft) }
        val denomRight = right.sumOf { (it - meanRight) * (it - meanRight) }
        val denominator = sqrt(denomLeft * denomRight)
        return if (denominator <= 1e-12) null else (numerator / denominator).coerceIn(-1.0, 1.0)
    }

    private fun robustOutlierCount(values: List<Double>): Int {
        val logs = values.map { ln(it) }.sorted()
        val median = median(logs)
        val deviations = logs.map { abs(it - median) }.sorted()
        val mad = median(deviations)
        if (mad <= 1e-12) return 0
        return logs.count { abs(it - median) / (1.4826 * mad) > 3.5 }
    }

    private fun median(values: List<Double>): Double {
        if (values.isEmpty()) return 0.0
        val mid = values.size / 2
        return if (values.size % 2 == 0) (values[mid - 1] + values[mid]) / 2.0 else values[mid]
    }
}
