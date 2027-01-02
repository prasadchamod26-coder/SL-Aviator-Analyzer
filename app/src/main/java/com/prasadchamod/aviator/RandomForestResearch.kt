package com.prasadchamod.aviator

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

data class RandomForestResearchReport(
    val sampleCount: Int, val treeCount: Int, val prediction: Double,
    val baselinePrediction: Double, val calibrationLogMae: Double,
    val baselineCalibrationLogMae: Double, val holdoutLogMae: Double,
    val baselineHoldoutLogMae: Double, val holdoutCount: Int,
    val accepted: Boolean, val message: String
)

/** Native Kotlin random-forest research; chronological archive only, never a betting signal. */
object RandomForestResearch {
    private const val MIN_ROUNDS = 120
    private const val WINDOW = 10
    private const val TREE_COUNT = 8
    private const val MAX_DEPTH = 3
    private const val BOOTSTRAP_SIZE = 48
    private const val MAX_TRAINING_ROWS = 120
    private const val MAX_EVALUATION_POINTS = 24
    private const val MIN_STAGE_TESTS = 20
    private const val MIN_GAIN = 0.03

    private data class Row(val x: DoubleArray, val y: Double)
    private data class Node(
        val value: Double, val feature: Int = -1, val threshold: Double = 0.0,
        val left: Node? = null, val right: Node? = null
    ) {
        fun predict(x: DoubleArray): Double = when {
            feature < 0 -> value
            x[feature] <= threshold -> left!!.predict(x)
            else -> right!!.predict(x)
        }
    }

    fun analyze(newestFirst: List<Double>): RandomForestResearchReport? {
        val values = newestFirst.asReversed().filter { it.isFinite() && it >= 1.0 }
        if (values.size < MIN_ROUNDS) return null
        val calibrationStart = (values.size * 0.60).toInt()
        val holdoutStart = (values.size * 0.80).toInt()
        if (calibrationStart < WINDOW + MIN_STAGE_TESTS ||
            holdoutStart - calibrationStart < MIN_STAGE_TESTS ||
            values.size - holdoutStart < MIN_STAGE_TESTS
        ) return null

        // Build each historical feature row once. The same rows are reused by
        // every chronological refit, avoiding repeated logarithms and allocations.
        val preparedRows = trainingRows(values, values.size, values.size)
        val calibration = evaluate(values, preparedRows, calibrationStart, holdoutStart)
        val holdout = evaluate(values, preparedRows, holdoutStart, values.size)
        if (calibration.first.size < MIN_STAGE_TESTS || holdout.first.size < MIN_STAGE_TESTS) return null
        val calibrationMae = calibration.first.average()
        val calibrationBaseline = calibration.second.average()
        val holdoutMae = holdout.first.average()
        val holdoutBaseline = holdout.second.average()
        val accepted = calibrationBaseline > 1e-12 && holdoutBaseline > 1e-12 &&
            calibrationMae <= calibrationBaseline * (1.0 - MIN_GAIN) &&
            holdoutMae <= holdoutBaseline * (1.0 - MIN_GAIN)

        val forest = trainForest(preparedRows.takeLast(MAX_TRAINING_ROWS), values.size)
        val latestFeatures = features(values.takeLast(WINDOW))
        val modelPrediction = exp(forest.map { it.predict(latestFeatures) }.average()).coerceAtLeast(1.0)
        val baselinePrediction = median(values.takeLast(30))
        return RandomForestResearchReport(
            sampleCount = values.size, treeCount = TREE_COUNT,
            prediction = modelPrediction,
            baselinePrediction = baselinePrediction,
            calibrationLogMae = calibrationMae, baselineCalibrationLogMae = calibrationBaseline,
            holdoutLogMae = holdoutMae, baselineHoldoutLogMae = holdoutBaseline,
            holdoutCount = holdout.first.size, accepted = accepted,
            message = if (accepted) "Random forest beat the trailing-median baseline by at least 3% on calibration and untouched holdout."
            else "Random forest did not beat the baseline on both chronological stages; forest prediction shown without baseline fallback."
        )
    }

    private fun evaluate(values: List<Double>, preparedRows: List<Row>, start: Int, end: Int): Pair<List<Double>, List<Double>> {
        val model = mutableListOf<Double>()
        val baseline = mutableListOf<Double>()
        // Keep a recent chronological slice from each stage; older points add
        // quadratic model-refit cost without materially improving the live estimate.
        val evaluationStart = max(start, end - MAX_EVALUATION_POINTS)
        for (index in evaluationStart until end) {
            val firstRow = max(0, index - WINDOW - MAX_TRAINING_ROWS)
            val lastRow = index - WINDOW
            val forest = trainForest(preparedRows.subList(firstRow, lastRow), index)
            val x = features(values.subList(index - WINDOW, index))
            val predictedLog = forest.map { it.predict(x) }.average()
            val actualLog = ln(values[index])
            val baselineLog = ln(median(values.subList(max(0, index - 30), index)))
            model += abs(predictedLog - actualLog)
            baseline += abs(baselineLog - actualLog)
        }
        return model to baseline
    }

    private fun trainingRows(values: List<Double>, beforeIndex: Int, maxRows: Int = MAX_TRAINING_ROWS): List<Row> {
        val first = max(WINDOW, beforeIndex - maxRows)
        return (first until beforeIndex).map { i ->
            Row(features(values.subList(i - WINDOW, i)), ln(values[i]))
        }
    }

    private fun trainForest(rows: List<Row>, seed: Int): List<Node> {
        if (rows.isEmpty()) return emptyList()
        return (0 until TREE_COUNT).map { tree ->
            val random = Random(seed * 31 + tree * 997 + 17)
            val sampleSize = min(BOOTSTRAP_SIZE, max(BOOTSTRAP_SIZE / 2, rows.size))
            val bootstrap = List(sampleSize) { rows[random.nextInt(rows.size)] }
            buildTree(bootstrap, random, 0)
        }
    }

    private fun buildTree(rows: List<Row>, random: Random, depth: Int): Node {
        val mean = rows.map { it.y }.average()
        if (depth >= MAX_DEPTH || rows.size < 12) return Node(mean)
        var bestFeature = -1
        var bestThreshold = 0.0
        var bestLoss = rows.sumOf { (it.y - mean) * (it.y - mean) }
        var bestLeft: List<Row>? = null
        var bestRight: List<Row>? = null
        for (feature in (0 until rows.first().x.size).shuffled(random).take(2)) {
            val sorted = rows.map { it.x[feature] }.distinct().sorted()
            if (sorted.size < 2) continue
            for (position in listOf(sorted.size / 4, sorted.size / 2, sorted.size * 3 / 4).distinct()) {
                if (position !in 1 until sorted.size) continue
                val threshold = (sorted[position - 1] + sorted[position]) / 2.0
                val left = rows.filter { it.x[feature] <= threshold }
                val right = rows.filter { it.x[feature] > threshold }
                if (left.size < 4 || right.size < 4) continue
                val lm = left.map { it.y }.average()
                val rm = right.map { it.y }.average()
                val loss = left.sumOf { (it.y - lm) * (it.y - lm) } +
                    right.sumOf { (it.y - rm) * (it.y - rm) }
                if (loss < bestLoss) {
                    bestLoss = loss; bestFeature = feature; bestThreshold = threshold
                    bestLeft = left; bestRight = right
                }
            }
        }
        if (bestFeature < 0 || bestLeft == null || bestRight == null) return Node(mean)
        return Node(mean, bestFeature, bestThreshold,
            buildTree(bestLeft, random, depth + 1), buildTree(bestRight, random, depth + 1))
    }

    private fun features(values: List<Double>): DoubleArray {
        val logs = values.map { ln(it.coerceAtLeast(1.0)) }
        val mean = logs.average()
        val variance = logs.sumOf { (it - mean) * (it - mean) } / logs.size
        return doubleArrayOf(logs.last(), logs.takeLast(3).average(), logs.takeLast(5).average(),
            logs.average(), variance, values.count { it < 2.0 }.toDouble() / values.size)
    }

    private fun median(values: List<Double>): Double {
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return (if (sorted.size % 2 == 0) (sorted[mid - 1] + sorted[mid]) / 2.0
            else sorted[mid]).coerceAtLeast(1.0)
    }
}
