package com.calc.pvt.tools.engine

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * Pure-Kotlin BigDecimal Discount & Stacked Coupon calculation engine.
 */
object DiscountEngine {

    private val MC = MathContext.DECIMAL128
    private val ONE_HUNDRED = BigDecimal("100")

    data class DiscountResult(
        val originalPrice: BigDecimal,
        val finalPrice: BigDecimal,
        val totalSavings: BigDecimal,
        val effectiveDiscountPercent: BigDecimal
    )

    fun calculate(
        originalPrice: BigDecimal,
        discountPercent: BigDecimal,
        couponPercent: BigDecimal = BigDecimal.ZERO
    ): DiscountResult {
        val safePrice = if (originalPrice.signum() < 0) BigDecimal.ZERO else originalPrice
        val d1 = discountPercent.coerceIn(BigDecimal.ZERO, ONE_HUNDRED)
        val d2 = couponPercent.coerceIn(BigDecimal.ZERO, ONE_HUNDRED)

        val factor1 = BigDecimal.ONE.subtract(d1.divide(ONE_HUNDRED, MC), MC)
        val factor2 = BigDecimal.ONE.subtract(d2.divide(ONE_HUNDRED, MC), MC)

        val afterFirst = safePrice.multiply(factor1, MC)
        val finalRaw = afterFirst.multiply(factor2, MC)
        val savingsRaw = safePrice.subtract(finalRaw, MC)

        val effectivePct = if (safePrice.compareTo(BigDecimal.ZERO) > 0) {
            savingsRaw.multiply(ONE_HUNDRED, MC).divide(safePrice, MC)
        } else {
            BigDecimal.ZERO
        }

        return DiscountResult(
            originalPrice = roundClean(safePrice),
            finalPrice = roundClean(finalRaw),
            totalSavings = roundClean(savingsRaw),
            effectiveDiscountPercent = roundClean(effectivePct)
        )
    }

    private fun roundClean(value: BigDecimal): BigDecimal {
        if (value.compareTo(BigDecimal.ZERO) == 0) return BigDecimal.ZERO
        val stripped = value.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros()
        return if (stripped.compareTo(BigDecimal.ZERO) == 0) BigDecimal.ZERO else stripped
    }
}
