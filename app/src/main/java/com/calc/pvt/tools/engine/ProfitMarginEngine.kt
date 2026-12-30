package com.calc.pvt.tools.engine

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * Pure-Kotlin BigDecimal Profit / Margin / Markup engine supporting both
 * Standard mode and Reverse Target-Margin mode.
 */
object ProfitMarginEngine {

    private val MC = MathContext.DECIMAL128
    private val ONE_HUNDRED = BigDecimal("100")

    sealed class ProfitResult {
        data class Standard(
            val totalCost: BigDecimal,
            val totalRevenue: BigDecimal,
            val profit: BigDecimal,
            val marginPercent: BigDecimal,
            val markupPercent: BigDecimal,
            val roiPercent: BigDecimal
        ) : ProfitResult()

        data class Reverse(
            val totalCost: BigDecimal,
            val requiredUnitSellingPrice: BigDecimal,
            val requiredTotalRevenue: BigDecimal,
            val expectedProfit: BigDecimal
        ) : ProfitResult()

        data class Error(val message: String) : ProfitResult()
    }

    fun calculateStandard(
        costPrice: BigDecimal,
        sellingPrice: BigDecimal,
        quantity: BigDecimal = BigDecimal.ONE,
        overhead: BigDecimal = BigDecimal.ZERO
    ): ProfitResult.Standard {
        val safeCost = if (costPrice.signum() < 0) BigDecimal.ZERO else costPrice
        val safeSell = if (sellingPrice.signum() < 0) BigDecimal.ZERO else sellingPrice
        val safeQty = if (quantity.signum() < 0) BigDecimal.ZERO else quantity
        val safeOverhead = if (overhead.signum() < 0) BigDecimal.ZERO else overhead

        val totalCost = safeCost.multiply(safeQty, MC).add(safeOverhead, MC)
        val totalRevenue = safeSell.multiply(safeQty, MC)
        val profit = totalRevenue.subtract(totalCost, MC)

        val marginPct = if (totalRevenue.compareTo(BigDecimal.ZERO) > 0) {
            profit.multiply(ONE_HUNDRED, MC).divide(totalRevenue, MC)
        } else {
            BigDecimal.ZERO
        }

        val markupPct = if (totalCost.compareTo(BigDecimal.ZERO) > 0) {
            profit.multiply(ONE_HUNDRED, MC).divide(totalCost, MC)
        } else {
            BigDecimal.ZERO
        }

        return ProfitResult.Standard(
            totalCost = roundClean(totalCost),
            totalRevenue = roundClean(totalRevenue),
            profit = roundClean(profit),
            marginPercent = roundClean(marginPct),
            markupPercent = roundClean(markupPct),
            roiPercent = roundClean(markupPct)
        )
    }

    fun calculateReverse(
        costPrice: BigDecimal,
        targetMarginPercent: BigDecimal,
        quantity: BigDecimal = BigDecimal.ONE,
        overhead: BigDecimal = BigDecimal.ZERO
    ): ProfitResult {
        if (targetMarginPercent.signum() < 0 || targetMarginPercent >= ONE_HUNDRED) {
            return ProfitResult.Error("Target margin must be 0% to < 100%")
        }
        val safeCost = if (costPrice.signum() < 0) BigDecimal.ZERO else costPrice
        val safeQty = if (quantity.signum() < 0) BigDecimal.ZERO else quantity
        val safeOverhead = if (overhead.signum() < 0) BigDecimal.ZERO else overhead

        val totalCost = safeCost.multiply(safeQty, MC).add(safeOverhead, MC)
        val marginFactor = BigDecimal.ONE.subtract(targetMarginPercent.divide(ONE_HUNDRED, MC), MC)
        val requiredRevenue = totalCost.divide(marginFactor, MC)
        val requiredUnitPrice = if (safeQty.compareTo(BigDecimal.ZERO) > 0) {
            requiredRevenue.divide(safeQty, MC)
        } else {
            BigDecimal.ZERO
        }
        val expectedProfit = requiredRevenue.subtract(totalCost, MC)

        return ProfitResult.Reverse(
            totalCost = roundClean(totalCost),
            requiredUnitSellingPrice = roundClean(requiredUnitPrice),
            requiredTotalRevenue = roundClean(requiredRevenue),
            expectedProfit = roundClean(expectedProfit)
        )
    }

    private fun roundClean(value: BigDecimal): BigDecimal {
        if (value.compareTo(BigDecimal.ZERO) == 0) return BigDecimal.ZERO
        val stripped = value.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros()
        return if (stripped.compareTo(BigDecimal.ZERO) == 0) BigDecimal.ZERO else stripped
    }
}
