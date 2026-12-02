package com.example.util

import kotlin.random.Random

/**
 * Allocates numeric shop join codes using auto-expanding digit tiers:
 * - Tier 1 (4 digits): 1000..9999 (9,000 codes)
 * - Tier 2 (5 digits): 10000..99999 (90,000 codes)
 * - Tier 3 (6 digits): 100000..999999 (900,000 codes)
 */
object ShopCodeAllocator {

    const val MIN_DIGITS = 4
    const val MAX_DIGITS = 6

    data class Tier(
        val digits: Int,
        val range: IntRange,
        val capacity: Int = range.last - range.first + 1
    )

    val TIERS: List<Tier> = listOf(
        Tier(digits = 4, range = 1000..9999),
        Tier(digits = 5, range = 10000..99999),
        Tier(digits = 6, range = 100000..999999)
    )

    private val CODE_REGEX = Regex("^[0-9]{4,6}$")

    fun normalizeDigits(raw: String): String = raw.trim().filter { it.isDigit() }

    fun isValidCode(code: String): Boolean = CODE_REGEX.matches(code.trim())

    /**
     * Returns true when [excludedCodes] fills at least [saturationRatio] of [tier],
     * allowing allocation to step up automatically to the next digit length.
     */
    fun isTierSaturated(
        tier: Tier,
        excludedCodes: Set<String>,
        saturationRatio: Double = 0.98
    ): Boolean {
        if (excludedCodes.isEmpty()) return false
        val usedInTier = excludedCodes.count { code ->
            code.length == tier.digits &&
                code.toIntOrNull()?.let { it in tier.range } == true
        }
        return usedInTier >= (tier.capacity * saturationRatio).toInt()
    }

    /**
     * Generates a candidate code starting from the lowest non-saturated tier (4 -> 5 -> 6 digits)
     * that is not present in [excludedCodes].
     */
    fun nextCandidate(
        excludedCodes: Set<String>,
        minDigits: Int = MIN_DIGITS,
        attemptsPerTier: Int = 25,
        random: Random = Random.Default
    ): String? {
        for (tier in TIERS) {
            if (tier.digits < minDigits) continue
            if (isTierSaturated(tier, excludedCodes)) continue

            repeat(attemptsPerTier) {
                val candidate = random.nextInt(tier.range.first, tier.range.last + 1).toString()
                if (candidate !in excludedCodes) {
                    return candidate
                }
            }
        }

        val fallbackTier = TIERS.lastOrNull { it.digits >= minDigits } ?: TIERS.last()
        for (value in fallbackTier.range) {
            val candidate = value.toString()
            if (candidate !in excludedCodes) return candidate
        }
        return null
    }
}
