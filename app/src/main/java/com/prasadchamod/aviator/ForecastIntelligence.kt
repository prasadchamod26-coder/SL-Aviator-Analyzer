package com.prasadchamod.aviator

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

data class EnsembleWeight(val method: String, val weight: Double, val calibrationLogError: Double)
data class DriftReport(
    val detected: Boolean,
    val recentBelow2Rate: Double,
    val priorBelow2Rate: Double,
    val zScore: Double,
    val message: String
)
data class ForecastIntelligenceResult(
    val prediction: Double,
    val baselinePrediction: Double,
    val selectedMethod: String,
    val ensembleAccepted: Boolean,
    val calibrationLogError: Double,
    val holdoutLogError: Double,
    val baselineCalibrationLogError: Double,
    val baselineHoldoutLogError: Double,
    val calibrationTests: Int,
    val holdoutTests: Int,
    val weights: List<EnsembleWeight>,
    val ensembleDispersion: Double,
    val drift: DriftReport,
    val confidenceScore: Int,
    val confidenceLabel: String,
    val shouldAbstain: Boolean,
    val historicalProbabilities: AccuracyAnalyticsResult
)

/**
 * Research-only ensemble. Weights are fitted on the calibration segment and frozen
 * before evaluating the later holdout segment. No future observations enter a forecast.
 */
object ForecastIntelligence {
    private const val MIN_TRAINING = 25
    private const val MIN_CALIBRATION = 8
    private const val MIN_HOLDOUT = 8
    private const val MIN_IMPROVEMENT = 0.03

    private data class Candidate(val name: String, val window: Int)
    private val candidates = listOf(
        Candidate("Median 5", 5),
        Candidate("Median 10", 10),
        Candidate("Median 15", 15),
        Candidate("Median 25", 25),
        Candidate("EWMA 0.25", -1),
        Candidate("Expanding median", 0)
    )

    fun analyze(newestFirst: List<Double>): ForecastIntelligenceResult? {
        val values = newestFirst.asReversed().filter { it.isFinite() && it >= 1.0 }
        if (values.size < MIN_TRAINING + MIN_CALIBRATION + MIN_HOLDOUT) return null

        val errors = candidates.associate { candidate ->
            candidate.name to (MIN_TRAINING until values.size).map { index ->
                val actual = values[index]
                val estimate = predict(values.subList(0, index), candidate)
                abs(ln(estimate / actual))
            }
        }
        val baselineErrors = errors["Expanding median"] ?: return null
        val split = (baselineErrors.size * 0.60).toInt()
        val calibrationCount = split
        val holdoutCount = baselineErrors.size - split
        if (calibrationCount < MIN_CALIBRATION || holdoutCount < MIN_HOLDOUT) return null

        val rawWeights = candidates.map { candidate ->
            val calibrationError = errors.getValue(candidate.name).take(split).average()
            candidate to (1.0 / (calibrationError + 0.05))
        }
        val weightTotal = rawWeights.sumOf { it.second }
        val weights = rawWeights.map { (candidate, raw) ->
            EnsembleWeight(candidate.name, raw / weightTotal, errors.getValue(candidate.name).take(split).average())
        }

        fun ensembleErrorAt(index: Int): Double {
            val prior = values.subList(0, MIN_TRAINING + index)
            val logPrediction = weights.sumOf { item ->
                val candidate = candidates.first { it.name == item.method }
                item.weight * ln(predict(prior, candidate))
            }
            return abs(logPrediction - ln(values[MIN_TRAINING + index]))
        }

        val ensembleCalibration = (0 until split).map { ensembleErrorAt(it) }.average()
        val ensembleHoldout = (split until baselineErrors.size).map { ensembleErrorAt(it) }.average()
        val baselineCalibration = baselineErrors.take(split).average()
        val baselineHoldout = baselineErrors.drop(split).average()
        val accepted = ensembleCalibration <= baselineCalibration * (1.0 - MIN_IMPROVEMENT) &&
            ensembleHoldout <= baselineHoldout * (1.0 - MIN_IMPROVEMENT)

        val latestPredictions = candidates.map { predict(values, it) }
        val ensemblePrediction = exp(weights.sumOf { item ->
            val candidate = candidates.first { it.name == item.method }
            item.weight * ln(predict(values, candidate))
        }).coerceAtLeast(1.0)
        val baselinePrediction = predict(values, candidates.last())
        val chosenPrediction = if (accepted) ensemblePrediction else baselinePrediction
        val dispersion = sqrt(weights.sumOf { item ->
            val candidate = candidates.first { it.name == item.method }
            item.weight * (ln(predict(values, candidate)) - ln(ensemblePrediction)).let { it * it }
        })
        val drift = detectDrift(values)
        val sampleFactor = (values.size / 200.0).coerceIn(0.0, 1.0)
        val validationFactor = if (accepted) 1.0 else 0.45
        val agreementFactor = (1.0 - (dispersion / 1.5)).coerceIn(0.0, 1.0)
        val driftFactor = if (drift.detected) 0.55 else 1.0
        val confidence = (100.0 * sampleFactor * validationFactor * agreementFactor * driftFactor)
            .toInt().coerceIn(0, 100)
        val label = when {
            confidence >= 70 -> "High diagnostics"
            confidence >= 40 -> "Moderate diagnostics"
            else -> "Low diagnostics"
        }

        return ForecastIntelligenceResult(
            prediction = chosenPrediction,
            baselinePrediction = baselinePrediction,
            selectedMethod = if (accepted) "Weighted ensemble" else "Expanding median (baseline)",
            ensembleAccepted = accepted,
            calibrationLogError = if (accepted) ensembleCalibration else baselineCalibration,
            holdoutLogError = if (accepted) ensembleHoldout else baselineHoldout,
            baselineCalibrationLogError = baselineCalibration,
            baselineHoldoutLogError = baselineHoldout,
            calibrationTests = calibrationCount,
            holdoutTests = holdoutCount,
            weights = weights.sortedByDescending { it.weight },
            ensembleDispersion = dispersion,
            drift = drift,
            confidenceScore = confidence,
            confidenceLabel = label,
            shouldAbstain = confidence < 25,
            historicalProbabilities = AccuracyAnalytics.analyze(values) ?: return null
        )
    }

    private fun detectDrift(values: List<Double>): DriftReport {
        if (values.size < 40) return DriftReport(false, 0.0, 0.0, 0.0, "Insufficient data for drift check")
        val recent = values.takeLast(20)
        val prior = values.dropLast(20).takeLast(20)
        val pRecent = recent.count { it < 2.0 }.toDouble() / recent.size
        val pPrior = prior.count { it < 2.0 }.toDouble() / prior.size
        val pooled = (recent.count { it < 2.0 } + prior.count { it < 2.0 }).toDouble() / 40.0
        val standardError = sqrt((pooled * (1.0 - pooled) * (1.0 / 20.0 + 1.0 / 20.0)).coerceAtLeast(1e-12))
        val z = (pRecent - pPrior) / standardError
        val detected = abs(z) >= 1.96 && abs(pRecent - pPrior) >= 0.15
        val message = if (detected) "Recent <2x frequency differs from the preceding window; this is descriptive, not predictive."
            else "No statistically notable <2x frequency shift detected in these windows."
        return DriftReport(detected, pRecent, pPrior, z, message)
    }

    private fun predict(values: List<Double>, candidate: Candidate): Double {
        require(values.isNotEmpty())
        if (candidate.window == -1) {
            var estimate = values.first()
            values.drop(1).forEach { estimate = 0.25 * it + 0.75 * estimate }
            return estimate.coerceAtLeast(1.0)
        }
        val selected = if (candidate.window == 0) values else values.takeLast(candidate.window)
        val sorted = selected.sorted()
        val mid = sorted.size / 2
        return (if (sorted.size % 2 == 0) (sorted[mid - 1] + sorted[mid]) / 2.0 else sorted[mid])
            .coerceAtLeast(1.0)
    }
}
