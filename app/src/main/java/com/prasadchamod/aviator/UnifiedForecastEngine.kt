package com.prasadchamod.aviator

/**
 * Coordinates the existing forecasting research modules without allowing an
 * unvalidated candidate to replace the expanding-median baseline.
 *
 * Each module supplies its own chronological holdout result. A module can be
 * selected only when it independently beats its own baseline holdout error by
 * at least 3%. The holdout windows are not identical, so the improvement
 * percentages are used only as a conservative module-selection heuristic;
 * they are not a claim of a common head-to-head benchmark.
 */
data class UnifiedForecastCandidate(
    val module: String,
    val method: String,
    val prediction: Double,
    val holdoutError: Double,
    val baselineHoldoutError: Double,
    val holdoutTests: Int,
    val improvementPercent: Double,
    val passed: Boolean
)

data class UnifiedForecastResult(
    val prediction: Double,
    val baselinePrediction: Double,
    val selectedModule: String,
    val selectedMethod: String,
    val accepted: Boolean,
    val sampleCount: Int,
    val confidenceScore: Int,
    val confidenceLabel: String,
    val shouldAbstain: Boolean,
    val candidates: List<UnifiedForecastCandidate>,
    val message: String
)

object UnifiedForecastEngine {
    private const val MIN_IMPROVEMENT = 3.0

    fun analyze(newestFirst: List<Double>): UnifiedForecastResult? {
        val validCount = newestFirst.count { it.isFinite() && it >= 1.0 }
        if (validCount < 100) return null

        val adaptive = AdaptiveForecasting.analyze(newestFirst)
        val intelligence = ForecastIntelligence.analyze(newestFirst)
        val ml = OnDeviceMlResearch.analyze(newestFirst)
        val randomForest = RandomForestResearch.analyze(newestFirst)
        val recurrentModels = GatedRecurrentResearch.analyze(newestFirst)
        val boostedTrees = GradientBoostedTreeResearch.analyze(newestFirst)

        val baselinePrediction = intelligence?.baselinePrediction
            ?: ml?.baselinePrediction
            ?: randomForest?.baselinePrediction
            ?: adaptive?.predicted
            ?: return null

        fun candidate(
            module: String,
            method: String,
            prediction: Double,
            holdoutError: Double,
            baselineError: Double,
            tests: Int,
            passed: Boolean
        ): UnifiedForecastCandidate? {
            if (!prediction.isFinite() || prediction < 1.0 ||
                !holdoutError.isFinite() || holdoutError < 0.0 ||
                !baselineError.isFinite() || baselineError < 0.0 || tests <= 0
            ) return null
            val improvement = if (baselineError <= 1e-12) 0.0
                else (baselineError - holdoutError) / baselineError * 100.0
            return UnifiedForecastCandidate(
                module = module,
                method = method,
                prediction = prediction,
                holdoutError = holdoutError,
                baselineHoldoutError = baselineError,
                holdoutTests = tests,
                improvementPercent = improvement,
                passed = passed && improvement >= MIN_IMPROVEMENT
            )
        }

        val candidates = listOfNotNull(
            adaptive?.let {
                candidate(
                    "Adaptive Learning", it.selectedMethod, it.predicted,
                    it.validationSelectedError, it.validationBaselineError,
                    it.validationObservations, it.validationPassed
                )
            },
            intelligence?.let {
                candidate(
                    "Forecast Intelligence", it.selectedMethod, it.prediction,
                    it.holdoutLogError, it.baselineHoldoutLogError,
                    it.holdoutTests, it.ensembleAccepted
                )
            },
            ml?.let {
                candidate(
                    "On-device ML", "Ridge / EWMA research", it.prediction,
                    it.modelLogMae, it.baselineLogMae,
                    it.holdoutCount, it.accepted
                )
            },
            randomForest?.let {
                candidate(
                    "Random Forest", "Native Kotlin forest (" + it.treeCount + " trees)", it.prediction,
                    it.holdoutLogMae, it.baselineHoldoutLogMae,
                    it.holdoutCount, it.accepted
                )
            },
            *recurrentModels.mapNotNull { report ->
                candidate(
                    report.model, "Gated recurrent sequence model", report.prediction,
                    report.holdoutLogMae, report.baselineHoldoutLogMae,
                    report.holdoutCount, report.accepted
                )
            }.toTypedArray(),
            boostedTrees?.let {
                candidate(
                    "Gradient Boosted Trees", "Native residual-boosted regression stumps",
                    it.prediction, it.holdoutLogMae, it.baselineHoldoutLogMae,
                    it.holdoutCount, it.accepted
                )
            }
        )

        val winner = candidates.filter { it.passed }
            .maxByOrNull { it.improvementPercent }
        val accepted = winner != null
        val confidenceScore = intelligence?.confidenceScore ?: 0
        val confidenceLabel = intelligence?.confidenceLabel ?: "Unavailable"
        val shouldAbstain = intelligence?.shouldAbstain ?: true
        val selectedModule = winner?.module ?: "Baseline fallback"
        val selectedMethod = winner?.method ?: "Expanding median baseline"
        val prediction = winner?.prediction ?: baselinePrediction
        val message = when {
            shouldAbstain -> "Insufficient diagnostic confidence; no forecast is issued."
            accepted -> "$selectedModule passed its independent holdout gate; other modules remain diagnostics."
            else -> "No module beat its own baseline holdout by at least 3%; baseline retained."
        }

        return UnifiedForecastResult(
            prediction = prediction,
            baselinePrediction = baselinePrediction,
            selectedModule = selectedModule,
            selectedMethod = selectedMethod,
            accepted = accepted,
            sampleCount = validCount,
            confidenceScore = confidenceScore,
            confidenceLabel = confidenceLabel,
            shouldAbstain = shouldAbstain,
            candidates = candidates,
            message = message
        )
    }
}
