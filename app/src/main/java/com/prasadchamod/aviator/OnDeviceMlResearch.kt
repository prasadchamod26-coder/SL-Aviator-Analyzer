package com.prasadchamod.aviator

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

data class OnDeviceMlReport(
    val sampleCount: Int, val prediction: Double, val baselinePrediction: Double,
    val modelLogMae: Double, val baselineLogMae: Double, val holdoutCount: Int,
    val accepted: Boolean, val message: String
)

/**
 * Offline, on-device model research using only the app's chronological Auto Sync archive.
 *
 * The first 60% is the initial training window, the next 20% selects a candidate,
 * and the final 20% is an untouched chronological holdout used for the acceptance gate.
 * No model is accepted unless it beats the trailing-median baseline by MIN_GAIN on that
 * final holdout. This is a diagnostic benchmark, not a guarantee about future rounds.
 */
object OnDeviceMlResearch {
    private const val MIN_ROUNDS = 100
    private const val WINDOW = 20
    private const val MIN_TESTS_PER_STAGE = 20
    private const val RIDGE_LAMBDA = 1.0
    private const val MIN_GAIN = 0.03

    private enum class Candidate(val label: String) {
        RIDGE("Standardized ridge"),
        EWMA_20("EWMA 0.20"),
        EWMA_50("EWMA 0.50")
    }

    fun analyze(newestFirst: List<Double>): OnDeviceMlReport? {
        val values = newestFirst.asReversed().filter { it.isFinite() && it >= 1.0 }
        if (values.size < MIN_ROUNDS) return null

        val calibrationStart = (values.size * 0.60).toInt()
        val holdoutStart = (values.size * 0.80).toInt()
        if (calibrationStart < WINDOW + 20 ||
            holdoutStart - calibrationStart < MIN_TESTS_PER_STAGE ||
            values.size - holdoutStart < MIN_TESTS_PER_STAGE
        ) return null

        val calibrationErrors = Candidate.values().associateWith { mutableListOf<Double>() }
        for (i in calibrationStart until holdoutStart) {
            val prior = values.subList(0, i)
            val actualLog = ln(values[i])
            for (candidate in Candidate.values()) {
                val predicted = predict(candidate, prior) ?: continue
                calibrationErrors.getValue(candidate).add(abs(ln(predicted) - actualLog))
            }
        }

        val eligible = calibrationErrors.filterValues { it.size >= MIN_TESTS_PER_STAGE }
        if (eligible.isEmpty()) return null
        val selectedCandidate = eligible.minByOrNull { (_, errors) -> errors.average() }!!.key

        val selectedErrors = mutableListOf<Double>()
        val baselineErrors = mutableListOf<Double>()
        for (i in holdoutStart until values.size) {
            val prior = values.subList(0, i)
            val predicted = predict(selectedCandidate, prior) ?: continue
            val baseline = median(prior.takeLast(30))
            selectedErrors += abs(ln(predicted) - ln(values[i]))
            baselineErrors += abs(ln(baseline) - ln(values[i]))
        }
        if (selectedErrors.size < MIN_TESTS_PER_STAGE) return null

        val modelMae = selectedErrors.average()
        val baselineMae = baselineErrors.average()
        val baselinePrediction = median(values.takeLast(30))
        val modelPrediction = predict(selectedCandidate, values) ?: baselinePrediction
        val accepted = baselineMae > 1e-12 && modelMae < baselineMae * (1.0 - MIN_GAIN)

        return OnDeviceMlReport(
            sampleCount = values.size,
            prediction = if (accepted) modelPrediction else baselinePrediction,
            baselinePrediction = baselinePrediction,
            modelLogMae = modelMae,
            baselineLogMae = baselineMae,
            holdoutCount = selectedErrors.size,
            accepted = accepted,
            message = if (accepted) {
                "${selectedCandidate.label} beat baseline by at least 3% on untouched chronological holdout."
            } else {
                "${selectedCandidate.label} did not beat baseline by at least 3% on untouched holdout; baseline retained."
            }
        )
    }

    private fun predict(candidate: Candidate, values: List<Double>): Double? {
        if (values.size < WINDOW + 20) return null
        return when (candidate) {
            Candidate.RIDGE -> ridgePredict(values)
            Candidate.EWMA_20 -> ewmaPredict(values, 0.20)
            Candidate.EWMA_50 -> ewmaPredict(values, 0.50)
        }?.takeIf { it.isFinite() && it >= 1.0 }
    }

    private fun ewmaPredict(values: List<Double>, alpha: Double): Double {
        var estimate = ln(values.first())
        for (value in values.drop(1)) {
            estimate = alpha * ln(value) + (1.0 - alpha) * estimate
        }
        return exp(estimate)
    }

    private fun ridgePredict(values: List<Double>): Double? {
        val rows = (WINDOW until values.size).map { features(values.subList(it - WINDOW, it)) }
        val targets = (WINDOW until values.size).map { ln(values[it]) }
        if (rows.size < 20) return null
        val featureCount = rows.first().size
        val means = DoubleArray(featureCount) { col -> rows.map { it[col] }.average() }
        val scales = DoubleArray(featureCount) { col ->
            sqrt(rows.sumOf { (it[col] - means[col]) * (it[col] - means[col]) } / rows.size)
                .takeIf { it > 1e-9 } ?: 1.0
        }
        val design = rows.map { row ->
            DoubleArray(featureCount + 1).apply {
                this[0] = 1.0
                for (col in 0 until featureCount) this[col + 1] = (row[col] - means[col]) / scales[col]
            }
        }
        val n = featureCount + 1
        val matrix = Array(n) { DoubleArray(n + 1) }
        for (r in design.indices) {
            for (i in 0 until n) {
                matrix[i][n] += design[r][i] * targets[r]
                for (j in 0 until n) matrix[i][j] += design[r][i] * design[r][j]
            }
        }
        for (i in 1 until n) matrix[i][i] += RIDGE_LAMBDA
        val beta = solve(matrix) ?: return null
        val latest = features(values.takeLast(WINDOW))
        var logPrediction = beta[0]
        for (col in 0 until featureCount) {
            logPrediction += beta[col + 1] * (latest[col] - means[col]) / scales[col]
        }
        return exp(logPrediction).takeIf { it.isFinite() }?.coerceAtLeast(1.0)
    }

    private fun features(values: List<Double>): DoubleArray {
        val logs = values.map { ln(it.coerceAtLeast(1.0)) }
        val mean = logs.average()
        val variance = logs.sumOf { (it - mean) * (it - mean) } / logs.size
        return doubleArrayOf(
            logs.last(),
            logs.takeLast(3).average(),
            logs.takeLast(5).average(),
            logs.takeLast(10).average(),
            mean,
            variance,
            values.count { it < 2.0 }.toDouble() / values.size
        )
    }

    private fun solve(matrix: Array<DoubleArray>): DoubleArray? {
        val n = matrix.size
        for (col in 0 until n) {
            var pivot = col
            for (row in col + 1 until n) {
                if (abs(matrix[row][col]) > abs(matrix[pivot][col])) pivot = row
            }
            if (abs(matrix[pivot][col]) < 1e-10) return null
            val swap = matrix[col]
            matrix[col] = matrix[pivot]
            matrix[pivot] = swap
            val divisor = matrix[col][col]
            for (j in col..n) matrix[col][j] /= divisor
            for (row in 0 until n) {
                if (row == col) continue
                val factor = matrix[row][col]
                for (j in col..n) matrix[row][j] -= factor * matrix[col][j]
            }
        }
        return DoubleArray(n) { matrix[it][n] }
    }

    private fun median(values: List<Double>): Double {
        val sorted = values.sorted()
        val middle = sorted.size / 2
        val result = if (sorted.size % 2 == 0) {
            (sorted[middle - 1] + sorted[middle]) / 2.0
        } else sorted[middle]
        return result.coerceAtLeast(1.0)
    }
}
