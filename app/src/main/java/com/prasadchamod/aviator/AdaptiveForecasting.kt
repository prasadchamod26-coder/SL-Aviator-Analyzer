package com.prasadchamod.aviator

import kotlin.math.abs

data class AdaptiveCandidateResult(
    val method: String,
    val relativeError: Double,
    val observations: Int
)

data class AdaptiveLearningResult(
    val selectedMethod: String,
    val predicted: Double,
    val baselineRelativeError: Double,
    val selectedRelativeError: Double,
    val observations: Int,
    val improvementPercent: Double,
    val candidateResults: List<AdaptiveCandidateResult>
)

/**
 * Walk-forward selector. It only uses rounds that occurred before each evaluated round.
 * It changes away from the expanding-median baseline only after >=8 tests and >=3% improvement.
 */
object AdaptiveForecasting {
    private const val MIN_TRAINING = 10
    private const val MIN_TESTS = 8
    private const val MIN_IMPROVEMENT = 0.03

    private data class Candidate(val method: String, val window: Int)

    private val candidates = listOf(
        Candidate("Median 5", 5),
        Candidate("Median 10", 10),
        Candidate("Median 15", 15),
        Candidate("Median 25", 25),
        Candidate("EWMA 0.25", -1),
        Candidate("Expanding median (baseline)", 0)
    )

    fun analyze(newestFirst: List<Double>): AdaptiveLearningResult? {
        val chronological = newestFirst.asReversed().filter { it.isFinite() && it >= 1.0 }
        if (chronological.size < 18) return null

        val evaluated = candidates.mapNotNull { candidate ->
            val errors = mutableListOf<Double>()
            val firstTest = if (candidate.window < 0) MIN_TRAINING else maxOf(MIN_TRAINING, candidate.window)
            for (index in firstTest until chronological.size) {
                val start = if (candidate.window <= 0) 0 else maxOf(0, index - candidate.window)
                val training = chronological.subList(start, index)
                val predicted = forecast(training, candidate)
                val actual = chronological[index]
                errors.add(abs(predicted - actual) / actual)
            }
            if (errors.size < MIN_TESTS) null
            else AdaptiveCandidateResult(candidate.method, errors.average(), errors.size)
        }
        val baseline = evaluated.firstOrNull { it.method == "Expanding median (baseline)" } ?: return null
        val best = evaluated.minByOrNull { it.relativeError } ?: return null
        val selected = if (best.method != baseline.method &&
            best.relativeError <= baseline.relativeError * (1.0 - MIN_IMPROVEMENT)
        ) best else baseline
        val selectedCandidate = candidates.first { it.method == selected.method }
        val predictionWindow = selectedCandidate.window
        val predictionValues = if (predictionWindow <= 0) chronological
            else chronological.takeLast(predictionWindow)
        val improvement = if (baseline.relativeError <= 0.0) 0.0
            else (baseline.relativeError - selected.relativeError) / baseline.relativeError * 100.0

        return AdaptiveLearningResult(
            selectedMethod = selected.method,
            predicted = forecast(predictionValues, selectedCandidate),
            baselineRelativeError = baseline.relativeError,
            selectedRelativeError = selected.relativeError,
            observations = selected.observations,
            improvementPercent = improvement,
            candidateResults = evaluated
        )
    }

    private fun forecast(values: List<Double>, candidate: Candidate): Double {
        if (candidate.window != -1) return median(values)
        var estimate = values.first()
        for (value in values.drop(1)) estimate = 0.25 * value + 0.75 * estimate
        return estimate
    }

    private fun median(values: List<Double>): Double {
        require(values.isNotEmpty())
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 0) (sorted[middle - 1] + sorted[middle]) / 2.0
        else sorted[middle]
    }
}
