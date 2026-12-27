package com.prasadchamod.aviator

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.exp

data class OnDeviceMlReport(
    val sampleCount: Int, val prediction: Double, val baselinePrediction: Double,
    val modelLogMae: Double, val baselineLogMae: Double, val holdoutCount: Int,
    val accepted: Boolean, val message: String
)

/** Local research model trained directly from the app's Auto Sync archive. */
object OnDeviceMlResearch {
    private const val MIN_ROUNDS = 100
    private const val WINDOW = 20
    private const val RIDGE = 0.5
    private const val MIN_GAIN = 0.03

    fun analyze(newestFirst: List<Double>): OnDeviceMlReport? {
        val values = newestFirst.asReversed().filter { it.isFinite() && it >= 1.0 }
        if (values.size < MIN_ROUNDS) return null
        val split = (values.size * 0.8).toInt().coerceAtLeast(WINDOW + 20)
        if (values.size - split < 20) return null
        val modelErrors = mutableListOf<Double>()
        val baseErrors = mutableListOf<Double>()
        for (i in split until values.size) {
            val prior = values.subList(0, i)
            val estimate = fitAndPredict(prior) ?: continue
            val baseline = median(prior.takeLast(30))
            modelErrors += abs(ln(estimate / values[i]))
            baseErrors += abs(ln(baseline / values[i]))
        }
        if (modelErrors.size < 20) return null
        val modelMae = modelErrors.average()
        val baseMae = baseErrors.average()
        val modelPrediction = fitAndPredict(values) ?: return null
        val baselinePrediction = median(values.takeLast(30))
        val accepted = modelMae <= baseMae * (1.0 - MIN_GAIN)
        return OnDeviceMlReport(values.size,
            if (accepted) modelPrediction else baselinePrediction,
            baselinePrediction, modelMae, baseMae, modelErrors.size, accepted,
            if (accepted) "ML model beat baseline on chronological holdout."
            else "ML model did not beat baseline; baseline retained.")
    }

    private fun fitAndPredict(values: List<Double>): Double? {
        if (values.size < WINDOW + 10) return null
        val rows = (WINDOW until values.size).map { i -> features(values.subList(i-WINDOW, i)) }
        val targets = (WINDOW until values.size).map { ln(values[it]) }
        val n = rows.first().size
        val a = Array(n) { DoubleArray(n + 1) }
        for (r in rows.indices) for (i in 0 until n) {
            a[i][n] += rows[r][i] * targets[r]
            for (j in 0 until n) a[i][j] += rows[r][i] * rows[r][j]
        }
        for (i in 1 until n) a[i][i] += RIDGE
        val beta = solve(a) ?: return null
        val f = features(values.takeLast(WINDOW))
        val result = exp(beta.indices.sumOf { beta[it] * f[it] })
        return result.takeIf { it.isFinite() }?.coerceAtLeast(1.0)
    }

    private fun features(v: List<Double>): DoubleArray {
        val x = v.map { ln(it.coerceAtLeast(1.0)) }
        val avg = x.average()
        val variance = x.sumOf { (it-avg)*(it-avg) } / x.size
        return doubleArrayOf(1.0, x.last(), x.takeLast(5).average(),
            x.takeLast(10).average(), avg, variance,
            v.count { it < 2.0 }.toDouble() / v.size)
    }

    private fun solve(a: Array<DoubleArray>): DoubleArray? {
        val n = a.size
        for (col in 0 until n) {
            var pivot = col
            for (r in col+1 until n) if (abs(a[r][col]) > abs(a[pivot][col])) pivot = r
            if (abs(a[pivot][col]) < 1e-10) return null
            val tmp = a[col]; a[col] = a[pivot]; a[pivot] = tmp
            val div = a[col][col]
            for (j in col..n) a[col][j] /= div
            for (r in 0 until n) if (r != col) {
                val factor = a[r][col]
                for (j in col..n) a[r][j] -= factor * a[col][j]
            }
        }
        return DoubleArray(n) { a[it][n] }
    }

    private fun median(v: List<Double>): Double {
        val s = v.sorted(); val m = s.size/2
        return (if (s.size%2==0) (s[m-1]+s[m])/2.0 else s[m]).coerceAtLeast(1.0)
    }
}
