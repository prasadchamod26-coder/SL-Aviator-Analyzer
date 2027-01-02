package com.prasadchamod.aviator

data class ColoronRound(
    val period: String,
    val price: Long,
    val number: Int,
    val resultColor: String,
    val recordedAt: Long
)

data class ColoronAnalysis(
    val sampleCount: Int,
    val mostCommonColor: String,
    val mostCommonNumber: Int,
    val colorShare: Double,
    val numberShare: Double,
    val note: String
)

/**
 * Descriptive, on-device Coloron statistics. This deliberately does not claim
 * to predict an independent/random next result. A frequency leader is shown
 * only as a historical observation, never as a betting signal.
 */
object ColoronResearch {
    const val MIN_ROUNDS = 100

    fun colorFor(number: Int): String? = when (number) {
        0 -> "Violet/Red"
        5 -> "Violet/Green"
        1, 3, 7, 9 -> "Green"
        2, 4, 6, 8 -> "Red"
        else -> null
    }

    fun validate(period: String, price: String, number: String): ColoronRound? {
        val cleanPeriod = period.trim()
        val parsedPrice = price.trim().toLongOrNull()
        val parsedNumber = number.trim().toIntOrNull()
        if (cleanPeriod.isEmpty() || cleanPeriod.length !in 6..32) return null
        if (parsedPrice == null || parsedPrice <= 0L) return null
        if (parsedNumber == null || parsedNumber !in 0..9) return null
        val color = colorFor(parsedNumber!!) ?: return null
        return ColoronRound(cleanPeriod, parsedPrice, parsedNumber, color, System.currentTimeMillis())
    }

    fun analyze(roundsNewestFirst: List<ColoronRound>): ColoronAnalysis? {
        if (roundsNewestFirst.size < MIN_ROUNDS) return null
        val valid = roundsNewestFirst.filter {
            it.period.isNotBlank() && it.price > 0L && it.number in 0..9 &&
                colorFor(it.number) == it.resultColor
        }.distinctBy { it.period }
        if (valid.size < MIN_ROUNDS) return null

        val colorCounts = valid.groupingBy { it.resultColor }.eachCount()
        val numberCounts = valid.groupingBy { it.number }.eachCount()
        val topColor = colorCounts.maxByOrNull { it.value } ?: return null
        val topNumber = numberCounts.maxByOrNull { it.value } ?: return null
        return ColoronAnalysis(
            sampleCount = valid.size,
            mostCommonColor = topColor.key,
            mostCommonNumber = topNumber.key,
            colorShare = topColor.value.toDouble() / valid.size,
            numberShare = topNumber.value.toDouble() / valid.size,
            note = "Historical frequency only. It is not a validated next-round forecast."
        )
    }
}
