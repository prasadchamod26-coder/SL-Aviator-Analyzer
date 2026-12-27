package com.prasadchamod26.aviator

import kotlin.math.abs
import kotlin.math.ln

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
    val candidateResults: List<AdaptiveCandidateResult>,
    val validationBaselineError: Double,
    val validationSelectedError: Double,
    val validationObservations: Int,
    val validationPassed: Boolean
)

/**
 * Leakage-aware walk-forward model selection.
 *
 * All candidates are evaluated on identical chronological test rounds.
 * The earlier part of the walk-forward errors selects a candidate; the later,
 * untouched holdout checks whether it also beats the baseline. If it does not,
 * the expanding-median baseline is retained.
 *
 * Error is mean absolute log-ratio error: abs(ln(predicted / actual)).
 * This treats a 2x overestimate and a 2x underestimate symmetrically.
 * It is a descriptive historical metric, not a probability of winning.
 */
object AdaptiveForecasting {
    private const val MIN_TRAINING = 25
    private const val MIN_CALIBRATION_TESTS = 8
    private const val MIN_VALIDATION_TESTS = 8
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
        if (chronological.size < MIN_TRAINING + MIN_CALIBRATION_TESTS + MIN_VALIDATION_TESTS) return null

        // Start every model at the same round so the comparison uses identical samples.
        val evaluatedErrors = candidates.associate { candidate ->
            val errors = mutableListOf<Double>()
            for (index in MIN_TRAINING until chronological.size) {
                val start = if (candidate.window <= 0) 0 else maxOf(0, index - candidate.window)
                val training = chronological.subList(start, index)
                val predicted = forecast(training, candidate)
                val actual = chronological[index]
                errors.add(abs(ln(predicted / actual)))
            }
            candidate.method to errors
        }

        val baselineErrors = evaluatedErrors["Expanding median (baseline)"] ?: return null
        val splitIndex = (baselineErrors.size * 0.60).toInt()
        val calibrationCount = splitIndex
        val validationCount = baselineErrors.size - splitIndex
        if (calibrationCount < MIN_CALIBRATION_TESTS || validationCount < MIN_VALIDATION_TESTS) return null

        val calibrationScores = candidates.mapNotNull { candidate ->
            val errors = evaluatedErrors[candidate.method] ?: return@mapNotNull null
            AdaptiveCandidateResult(
                method = candidate.method,
                relativeError = errors.take(splitIndex).average(),
                observations = calibrationCount
            )
        }
        val baselineCalibration = calibrationScores.firstOrNull {
            it.method == "Expanding median (baseline)"
        } ?: return null
        val bestCalibration = calibrationScores.minByOrNull { it.relativeError } ?: return null
        val proposed = if (bestCalibration.method != baselineCalibration.method &&
            bestCalibration.relativeError <= baselineCalibration.relativeError * (1.0 - MIN_IMPROVEMENT)
        ) bestCalibration else baselineCalibration

        val baselineValidation = baselineErrors.drop(splitIndex).average()
        val proposedValidation = (evaluatedErrors[proposed.method] ?: baselineErrors)
            .drop(splitIndex).average()

        // Require independent holdout improvement too; otherwise use the baseline.
        val validationPassed = proposed.method == baselineCalibration.method ||
            proposedValidation <= baselineValidation * (1.0 - MIN_IMPROVEMENT)
        val selectedMethod = if (validationPassed) proposed.method else baselineCalibration.method
        val selectedCandidate = candidates.first { it.method == selectedMethod }
        val selectedErrors = evaluatedErrors[selectedMethod] ?: baselineErrors
        val selectedCalibrationError = selectedErrors.take(splitIndex).average()
        val selectedValidationError = if (validationPassed) proposedValidation else baselineValidation
        val predictionValues = if (selectedCandidate.window <= 0) chronological
            else chronological.takeLast(selectedCandidate.window)
        val improvement = if (baselineCalibration.relativeError <= 0.0) 0.0
            else (baselineCalibration.relativeError - selectedCalibrationError) /
                baselineCalibration.relativeError * 100.0

        return AdaptiveLearningResult(
            selectedMethod = selectedMethod,
            predicted = forecast(predictionValues, selectedCandidate),
            baselineRelativeError = baselineCalibration.relativeError,
            selectedRelativeError = selectedCalibrationError,
            observations = calibrationCount,
            improvementPercent = improvement,
            candidateResults = calibrationScores,
            validationBaselineError = baselineValidation,
            validationSelectedError = selectedValidationError,
            validationObservations = validationCount,
            validationPassed = validationPassed
        )
    }

    private fun forecast(values: List<Double>, candidate: Candidate): Double {
        if (candidate.window != -1) return median(values)
        var estimate = values.first()
        for (value in values.drop(1)) estimate = 0.25 * value + 0.75 * estimate
        return estimate.coerceAtLeast(1.0)
    }

    private fun median(values: List<Double>): Double {
        require(values.isNotEmpty())
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return (if (sorted.size % 2 == 0) (sorted[middle - 1] + sorted[middle]) / 2.0
            else sorted[middle]).coerceAtLeast(1.0)
    }
}
