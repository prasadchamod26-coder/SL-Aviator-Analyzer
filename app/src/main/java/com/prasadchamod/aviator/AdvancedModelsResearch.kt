package com.prasadchamod.aviator

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.random.Random

data class AdvancedModelReport(
    val model: String,
    val sampleCount: Int,
    val prediction: Double,
    val baselinePrediction: Double,
    val holdoutLogMae: Double,
    val baselineHoldoutLogMae: Double,
    val holdoutCount: Int,
    val accepted: Boolean,
    val details: String
)

/**
 * Compact on-device gated recurrent research models.
 * LSTM and GRU gates encode chronological log-multiplier sequences; a ridge
 * readout is fitted on the resulting hidden states. This is an independent
 * Kotlin implementation, not copied third-party source or a full XGBoost/
 * TensorFlow port. It uses no network service or external data.
 */
object GatedRecurrentResearch {
    private const val WINDOW = 12
    private const val HIDDEN = 6
    private const val MIN_ROUNDS = 140
    private const val MIN_HOLDOUT = 24
    private const val MAX_HOLDOUT_EVALUATIONS = 24
    private const val MAX_TRAINING_ROWS = 120

    private data class Example(val state: DoubleArray, val target: Double)

    fun analyze(newestFirst: List<Double>): List<AdvancedModelReport> {
        val values = newestFirst.asReversed().filter { it.isFinite() && it >= 1.0 }
        if (values.size < MIN_ROUNDS) return emptyList()
        return listOfNotNull(run(values, "LSTM"), run(values, "GRU"))
    }

    private fun run(values: List<Double>, kind: String): AdvancedModelReport? {
        val holdoutStart = (values.size * 0.80).toInt()
        if (holdoutStart < WINDOW + 40 || values.size - holdoutStart < MIN_HOLDOUT) return null
        val evaluationStart = max(holdoutStart, values.size - MAX_HOLDOUT_EVALUATIONS)
        val errors = mutableListOf<Double>()
        val baselineErrors = mutableListOf<Double>()
        for (i in evaluationStart until values.size) {
            val prior = values.subList(0, i)
            val prefixStart = max(WINDOW, prior.size - MAX_TRAINING_ROWS)
            val prefix = examples(prior, prefixStart, prior.size, kind)
            val fitted = fitReadout(prefix) ?: continue
            val state = encode(prior.takeLast(WINDOW), kind)
            val predicted = dot(fitted, state)
            errors += abs(predicted - ln(values[i]))
            baselineErrors += abs(ln(median(prior.takeLast(30))) - ln(values[i]))
        }
        if (errors.size < MIN_HOLDOUT) return null
        val modelMae = errors.average()
        val baselineMae = baselineErrors.average()
        val accepted = baselineMae > 1e-12 && modelMae <= baselineMae * 0.97
        val latestStart = max(WINDOW, values.size - MAX_TRAINING_ROWS)
        val latestWeights = fitReadout(examples(values, latestStart, values.size, kind)) ?: return null
        val latest = exp(dot(latestWeights, encode(values.takeLast(WINDOW), kind))).coerceAtLeast(1.0)
        val baseline = median(values.takeLast(30))
        return AdvancedModelReport(
            model = kind, sampleCount = values.size,
            prediction = latest,
            baselinePrediction = baseline,
            holdoutLogMae = modelMae, baselineHoldoutLogMae = baselineMae,
            holdoutCount = errors.size, accepted = accepted,
            details = if (accepted) "$kind gated recurrent model beat the trailing-median baseline on the chronological holdout."
                else "$kind did not beat the baseline; baseline retained."
        )
    }

    private fun examples(values: List<Double>, start: Int, end: Int, kind: String): List<Example> =
        (start until end).map { i ->
            Example(encode(values.subList(i - WINDOW, i), kind), ln(values[i]))
        }

    private fun encode(sequence: List<Double>, kind: String): DoubleArray {
        val xs = sequence.map { ln(it.coerceAtLeast(1.0)).coerceIn(0.0, 8.0) / 4.0 }
        val random = Random(if (kind == "LSTM") 7319 else 9413)
        val input = Array(HIDDEN) { random.nextDouble(-0.7, 0.7) }
        val recurrent = Array(HIDDEN) { random.nextDouble(-0.35, 0.35) }
        val gate = Array(HIDDEN) { random.nextDouble(-0.5, 0.5) }
        var h = DoubleArray(HIDDEN)
        var cell = DoubleArray(HIDDEN)
        for (x in xs) {
            val next = DoubleArray(HIDDEN)
            for (j in 0 until HIDDEN) {
                val z = x * input[j] + h[j] * recurrent[j]
                if (kind == "LSTM") {
                    val forget = sigmoid(z + gate[j])
                    val remember = sigmoid(z - gate[j])
                    val output = sigmoid(z + gate[j] * 0.5)
                    cell[j] = forget * cell[j] + remember * kotlin.math.tanh(z)
                    next[j] = output * kotlin.math.tanh(cell[j])
                } else {
                    val update = sigmoid(z + gate[j])
                    val reset = sigmoid(z - gate[j])
                    val candidate = kotlin.math.tanh(x * input[j] + reset * h[j] * recurrent[j])
                    next[j] = (1.0 - update) * h[j] + update * candidate
                }
            }
            h = next
        }
        return doubleArrayOf(1.0, *h)
    }

    private fun fitReadout(rows: List<Example>): DoubleArray? {
        if (rows.size < 24) return null
        val n = HIDDEN + 1
        val a = Array(n) { DoubleArray(n + 1) }
        for (row in rows) for (i in 0 until n) {
            a[i][n] += row.state[i] * row.target
            for (j in 0 until n) a[i][j] += row.state[i] * row.state[j]
        }
        for (i in 1 until n) a[i][i] += 0.8
        for (col in 0 until n) {
            var pivot = col
            for (r in col + 1 until n) if (abs(a[r][col]) > abs(a[pivot][col])) pivot = r
            if (abs(a[pivot][col]) < 1e-10) return null
            val temp = a[col]; a[col] = a[pivot]; a[pivot] = temp
            val divisor = a[col][col]
            for (j in col..n) a[col][j] /= divisor
            for (r in 0 until n) if (r != col) {
                val factor = a[r][col]
                for (j in col..n) a[r][j] -= factor * a[col][j]
            }
        }
        return DoubleArray(n) { a[it][n] }
    }

    private fun sigmoid(x: Double) = 1.0 / (1.0 + exp(-x.coerceIn(-20.0, 20.0)))
    private fun dot(a: DoubleArray, b: DoubleArray) = a.indices.sumOf { a[it] * b[it] }
    private fun median(v: List<Double>): Double {
        val s = v.sorted(); val m = s.size / 2
        return (if (s.size % 2 == 0) (s[m - 1] + s[m]) / 2.0 else s[m]).coerceAtLeast(1.0)
    }
}

/** Small native gradient-boosted regression-tree model, inspired by XGBoost's residual boosting. */
object GradientBoostedTreeResearch {
    private const val WINDOW = 10
    private const val MIN_ROUNDS = 120
    private const val TREES = 18
    private const val MAX_HOLDOUT_EVALUATIONS = 24
    private const val MAX_TRAINING_ROWS = 120
    private const val LEARNING_RATE = 0.06
    private data class Row(val x: DoubleArray, val y: Double)
    private data class Stump(val feature: Int, val threshold: Double, val left: Double, val right: Double) {
        fun predict(x: DoubleArray) = if (x[feature] <= threshold) left else right
    }
    private data class BoostedModel(val intercept: Double, val trees: List<Stump>)

    fun analyze(newestFirst: List<Double>): AdvancedModelReport? {
        val values = newestFirst.asReversed().filter { it.isFinite() && it >= 1.0 }
        if (values.size < MIN_ROUNDS) return null
        val split = (values.size * 0.80).toInt()
        if (split < WINDOW + 30 || values.size - split < 24) return null
        val evaluationStart = max(split, values.size - MAX_HOLDOUT_EVALUATIONS)
        // Precompute rolling feature rows once and reuse them for every refit.
        val preparedRows = rows(values, WINDOW, values.size)
        val errors = mutableListOf<Double>()
        val baselineErrors = mutableListOf<Double>()
        for (i in evaluationStart until values.size) {
            val prior = values.subList(0, i)
            val prefixStart = max(WINDOW, i - MAX_TRAINING_ROWS)
            val localRows = preparedRows.subList(prefixStart - WINDOW, i - WINDOW)
            val localModel = fit(localRows) ?: continue
            val x = features(prior.takeLast(WINDOW))
            errors += abs(predict(localModel, x) - ln(values[i]))
            baselineErrors += abs(ln(median(prior.takeLast(30))) - ln(values[i]))
        }
        if (errors.size < 24) return null
        val mae = errors.average()
        val baselineMae = baselineErrors.average()
        val accepted = baselineMae > 1e-12 && mae <= baselineMae * 0.97
        val latestStart = max(WINDOW, values.size - MAX_TRAINING_ROWS)
        val latestModel = fit(preparedRows.subList(latestStart - WINDOW, values.size - WINDOW)) ?: return null
        val baseline = median(values.takeLast(30))
        val prediction = exp(predict(latestModel, features(values.takeLast(WINDOW)))).coerceAtLeast(1.0)
        return AdvancedModelReport(
            model = "Gradient Boosted Trees", sampleCount = values.size,
            prediction = prediction,
            baselinePrediction = baseline, holdoutLogMae = mae,
            baselineHoldoutLogMae = baselineMae, holdoutCount = errors.size,
            accepted = accepted,
            details = if (accepted) "Gradient-boosted trees beat the baseline on the chronological holdout."
                else "Gradient-boosted trees did not beat the baseline; baseline retained."
        )
    }

    private fun rows(v: List<Double>, start: Int, end: Int) = (start until end).map { i ->
        Row(features(v.subList(i - WINDOW, i)), ln(v[i]))
    }

    private fun fit(rows: List<Row>): BoostedModel? {
        if (rows.size < 30) return null
        var base = rows.map { it.y }.average()
        val residuals = rows.map { it.y - base }.toMutableList()
        val trees = mutableListOf<Stump>()
        repeat(TREES) {
            var best: Stump? = null
            var bestLoss = Double.POSITIVE_INFINITY
            val featureCount = rows.first().x.size
            for (f in 0 until featureCount) {
                val sorted = rows.map { it.x[f] }.distinct().sorted()
                for (p in listOf(sorted.size / 3, sorted.size / 2, sorted.size * 2 / 3).distinct()) {
                    if (p !in 1 until sorted.size) continue
                    val threshold = (sorted[p - 1] + sorted[p]) / 2.0
                    val left = rows.indices.filter { rows[it].x[f] <= threshold }
                    val right = rows.indices.filter { rows[it].x[f] > threshold }
                    if (left.size < 6 || right.size < 6) continue
                    val lv = left.map { residuals[it] }.average()
                    val rv = right.map { residuals[it] }.average()
                    val loss = left.sumOf { (residuals[it] - lv) * (residuals[it] - lv) } +
                        right.sumOf { (residuals[it] - rv) * (residuals[it] - rv) }
                    if (loss < bestLoss) { bestLoss = loss; best = Stump(f, threshold, lv, rv) }
                }
            }
            val stump = best ?: return@repeat
            trees += stump
            for (i in rows.indices) residuals[i] -= LEARNING_RATE * stump.predict(rows[i].x)
        }
        return if (trees.isEmpty()) null else BoostedModel(base, trees)
    }

    private fun predict(model: BoostedModel, x: DoubleArray): Double =
        model.intercept + model.trees.sumOf { LEARNING_RATE * it.predict(x) }

    private fun features(v: List<Double>): DoubleArray {
        val l = v.map { ln(it.coerceAtLeast(1.0)) }
        return doubleArrayOf(l.last(), l.takeLast(3).average(), l.takeLast(5).average(),
            l.average(), l.maxOrNull() ?: 0.0, l.minOrNull() ?: 0.0,
            v.count { it < 2.0 }.toDouble() / v.size)
    }
    private fun median(v: List<Double>): Double {
        val s = v.sorted(); val m = s.size / 2
        return (if (s.size % 2 == 0) (s[m - 1] + s[m]) / 2.0 else s[m]).coerceAtLeast(1.0)
    }
}
