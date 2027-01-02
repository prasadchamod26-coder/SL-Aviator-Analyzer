package com.prasadchamod.aviator

import kotlin.math.exp
import kotlin.math.ln

/**
 * The five researched tools are the only forecasting path:
 * Markov/statistical analysis + Random Forest + LSTM + GRU + boosted trees.
 * Four learned-model estimates and the statistical conditional median are
 * combined geometrically. No legacy model or median-baseline fallback is used.
 */
data class FiveToolForecastResult(
    val researchSuite: CrashonResearchReport?,
    val randomForest: RandomForestResearchReport?,
    val recurrentModels: List<AdvancedModelReport>,
    val boostedTrees: AdvancedModelReport?,
    val prediction: Double?,
    val modelNames: List<String>,
    val message: String
) {
    val modelCount: Int get() = modelNames.size
}

object FiveToolForecastEngine {
    private const val MIN_PREDICTIVE_ROUNDS = 120
    private val lock = Any()
    @Volatile private var cachedHash: Int? = null
    @Volatile private var cachedResult: FiveToolForecastResult? = null

    fun analyze(newestFirst: List<Double>): FiveToolForecastResult {
        val key = 31 * newestFirst.size + newestFirst.hashCode()
        synchronized(lock) {
            if (cachedHash == key) cachedResult?.let { return it }
            val valid = newestFirst.filter { it.isFinite() && it >= 1.0 }
            val suite = CrashonResearchSuite.analyze(newestFirst)
            val forest = RandomForestResearch.analyze(newestFirst)
            val recurrent = GatedRecurrentResearch.analyze(newestFirst)
            val boosted = GradientBoostedTreeResearch.analyze(newestFirst)
            val predictions = buildList {
                suite?.markovNextMultiplierEstimate?.takeIf { it.isFinite() && it >= 1.0 }
                    ?.let { add("Markov Statistical" to it) }
                forest?.prediction?.takeIf { it.isFinite() && it >= 1.0 }?.let { add("Random Forest" to it) }
                recurrent.filter { it.prediction.isFinite() && it.prediction >= 1.0 }
                    .forEach { add(it.model to it.prediction) }
                boosted?.prediction?.takeIf { it.isFinite() && it >= 1.0 }?.let { add("Gradient Boosted Trees" to it) }
            }
            val prediction = if (valid.size >= MIN_PREDICTIVE_ROUNDS && predictions.isNotEmpty()) {
                exp(predictions.map { ln(it.second) }.average()).takeIf { it.isFinite() && it >= 1.0 }
            } else null
            val result = FiveToolForecastResult(
                researchSuite = suite,
                randomForest = forest,
                recurrentModels = recurrent,
                boostedTrees = boosted,
                prediction = prediction,
                modelNames = predictions.map { it.first },
                message = when {
                    prediction == null -> "නව predictive tools සඳහා rounds 120–140ක් සහ ප්‍රමාණවත් chronological holdout දත්ත අවශ්‍යයි."
                    predictions.size == 5 -> "Markov Statistics, Random Forest, LSTM, GRU සහ Gradient Boosted Trees අනුමානවල geometric ensemble එක."
                    else -> "ලබාගත හැකි නව tools ${predictions.size}ක අනුමානවල geometric ensemble එක. තවත් rounds ලැබෙන විට අනෙක් models ද එක්වේ."
                }
            )
            cachedHash = key
            cachedResult = result
            return result
        }
    }
}
