package com.calc.pvt.tools.engine

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * Pure-Kotlin BigDecimal India Gold (24K, 22K, 18K) & Silver jewelry estimator engine
 * with percentage or per-gram making charges and 3% India bullion/jewelry GST.
 */
object MetalRatesEngine {

    private val MC = MathContext.DECIMAL128
    private val ONE_HUNDRED = BigDecimal("100")
    private val GST_3_PERCENT = BigDecimal("0.03")
    private val TWENTY_FOUR = BigDecimal("24")
    private val TWENTY_TWO = BigDecimal("22")
    private val EIGHTEEN = BigDecimal("18")
    private val TEN = BigDecimal("10")
    private val THOUSAND = BigDecimal("1000")

    val DEFAULT_GOLD_24K_PER_GRAM_INR = BigDecimal("7950")
    val DEFAULT_SILVER_PER_GRAM_INR = BigDecimal("98")

    enum class MetalPurity(val label: String) {
        GOLD_24K("24K Gold"),
        GOLD_22K("22K Gold"),
        GOLD_18K("18K Gold"),
        SILVER("Silver")
    }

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
        return when (purity) {
            MetalPurity.GOLD_24K -> safeGold
            MetalPurity.GOLD_22K -> safeGold.multiply(TWENTY_TWO, MC).divide(TWENTY_FOUR, MC)
            MetalPurity.GOLD_18K -> safeGold.multiply(EIGHTEEN, MC).divide(TWENTY_FOUR, MC)
            MetalPurity.SILVER -> safeSilver
        }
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
