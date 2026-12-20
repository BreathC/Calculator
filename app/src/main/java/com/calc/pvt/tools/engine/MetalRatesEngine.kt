package com.calc.pvt.tools.engine

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * Pure-Kotlin BigDecimal India Gold (24K, 22K, 18K) & Silver (999, 970, 925, 900, 835, 800)
 * jewelry estimator engine with percentage or per-gram making charges and 3% India GST.
 */
object MetalRatesEngine {

    private val MC = MathContext.DECIMAL128
    private val ONE_HUNDRED = BigDecimal("100")
    private val GST_3_PERCENT = BigDecimal("0.03")
    private val TEN = BigDecimal("10")
    private val THOUSAND = BigDecimal("1000")

    val DEFAULT_GOLD_24K_PER_GRAM_INR = BigDecimal("7950")
    val DEFAULT_SILVER_PER_GRAM_INR = BigDecimal("98")

    enum class MetalCategory {
        GOLD,
        SILVER
    }

    enum class MetalPurity(
        val category: MetalCategory,
        val code: String,
        val finenessLabel: String,
        val label: String,
        private val finenessNum: BigDecimal,
        private val finenessDen: BigDecimal
    ) {
        GOLD_24K(MetalCategory.GOLD, "24K", "99.9%", "24K Gold", BigDecimal("24"), BigDecimal("24")),
        GOLD_22K(MetalCategory.GOLD, "22K", "91.6%", "22K Gold", BigDecimal("22"), BigDecimal("24")),
        GOLD_18K(MetalCategory.GOLD, "18K", "75.0%", "18K Gold", BigDecimal("18"), BigDecimal("24")),
        SILVER_999(MetalCategory.SILVER, "999", "99.9% Pure", "999 Silver", BigDecimal("999"), BigDecimal("999")),
        SILVER_970(MetalCategory.SILVER, "970", "97.0%", "970 Silver", BigDecimal("970"), BigDecimal("999")),
        SILVER_925(MetalCategory.SILVER, "925", "Sterling", "925 Silver", BigDecimal("925"), BigDecimal("999")),
        SILVER_900(MetalCategory.SILVER, "900", "Coin", "900 Silver", BigDecimal("900"), BigDecimal("999")),
        SILVER_835(MetalCategory.SILVER, "835", "83.5%", "835 Silver", BigDecimal("835"), BigDecimal("999")),
        SILVER_800(MetalCategory.SILVER, "800", "80.0%", "800 Silver", BigDecimal("800"), BigDecimal("999"));

        fun scaleRate(baseFinePerGram: BigDecimal): BigDecimal {
            return if (finenessNum.compareTo(finenessDen) == 0) {
                baseFinePerGram
            } else {
                baseFinePerGram.multiply(finenessNum, MC).divide(finenessDen, MC)
            }
        }
    }

    val goldPurities: List<MetalPurity> = listOf(
        MetalPurity.GOLD_24K,
        MetalPurity.GOLD_22K,
        MetalPurity.GOLD_18K
    )

    val silverPurities: List<MetalPurity> = listOf(
        MetalPurity.SILVER_999,
        MetalPurity.SILVER_970,
        MetalPurity.SILVER_925,
        MetalPurity.SILVER_900,
        MetalPurity.SILVER_835,
        MetalPurity.SILVER_800
    )

    data class JewelryEstimate(
        val ratePerGramInr: BigDecimal,
        val ratePer10gInr: BigDecimal,
        val ratePer1KgInr: BigDecimal,
        val metalValue: BigDecimal,
        val makingCharge: BigDecimal,
        val subTotal: BigDecimal,
        val gst3Percent: BigDecimal,
        val grandTotal: BigDecimal
    )

    fun ratePerGram(
        purity: MetalPurity,
        gold24kPerGramInr: BigDecimal,
        silverPerGramInr: BigDecimal
    ): BigDecimal {
        val safeGold = if (gold24kPerGramInr.signum() < 0) BigDecimal.ZERO else gold24kPerGramInr
        val safeSilver = if (silverPerGramInr.signum() < 0) BigDecimal.ZERO else silverPerGramInr
        val baseRate = when (purity.category) {
            MetalCategory.GOLD -> safeGold
            MetalCategory.SILVER -> safeSilver
        }
        return purity.scaleRate(baseRate)
    }

    fun estimateJewelry(
        weightGrams: BigDecimal,
        purity: MetalPurity,
        makingChargeValue: BigDecimal,
        makingChargeIsPercent: Boolean,
        gold24kPerGramInr: BigDecimal = DEFAULT_GOLD_24K_PER_GRAM_INR,
        silverPerGramInr: BigDecimal = DEFAULT_SILVER_PER_GRAM_INR
    ): JewelryEstimate {
        val safeWeight = if (weightGrams.signum() < 0) BigDecimal.ZERO else weightGrams
        val safeMaking = if (makingChargeValue.signum() < 0) BigDecimal.ZERO else makingChargeValue

        val perGram = ratePerGram(purity, gold24kPerGramInr, silverPerGramInr)
        val per10g = perGram.multiply(TEN, MC)
        val per1Kg = perGram.multiply(THOUSAND, MC)

        val metalVal = safeWeight.multiply(perGram, MC)
        val making = if (makingChargeIsPercent) {
            metalVal.multiply(safeMaking.divide(ONE_HUNDRED, MC), MC)
        } else {
            safeWeight.multiply(safeMaking, MC)
        }

        val subTotal = metalVal.add(making, MC)
        val gst = subTotal.multiply(GST_3_PERCENT, MC)
        val grand = subTotal.add(gst, MC)

        return JewelryEstimate(
            ratePerGramInr = roundMoney(perGram),
            ratePer10gInr = roundMoney(per10g),
            ratePer1KgInr = roundMoney(per1Kg),
            metalValue = roundMoney(metalVal),
            makingCharge = roundMoney(making),
            subTotal = roundMoney(subTotal),
            gst3Percent = roundMoney(gst),
            grandTotal = roundMoney(grand)
        )
    }

    private fun roundMoney(value: BigDecimal): BigDecimal {
        if (value.compareTo(BigDecimal.ZERO) == 0) return BigDecimal.ZERO
        val stripped = value.setScale(2, RoundingMode.HALF_UP).stripTrailingZeros()
        return if (stripped.compareTo(BigDecimal.ZERO) == 0) BigDecimal.ZERO else stripped
    }
}
