package com.calc.pvt.tools.engine

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * Pure-Kotlin BigDecimal Percentage engine supporting all 5 percentage modes.
 */
object PercentageEngine {

    private val MC = MathContext.DECIMAL128
    private val ONE_HUNDRED = BigDecimal("100")

    enum class PercentageMode(val label: String) {
        X_PERCENT_OF_Y("X% of Y"),
        X_WHAT_PERCENT_OF_Y("X is ?% of Y"),
        PERCENT_CHANGE("% Change"),
        ADD_SUB_PERCENT("+X% / −X%"),
        REVERSE_PERCENT("Reverse %")
    }

    sealed class PercentageResult {
        data class Success(
            val primaryValue: BigDecimal,
            val primaryIsPercent: Boolean,
            val secondaryValue: BigDecimal? = null,
            val deltaValue: BigDecimal? = null
        ) : PercentageResult()

        data class Error(val message: String) : PercentageResult()
    }

    fun calculate(
        mode: PercentageMode,
        x: BigDecimal,
        y: BigDecimal,
        isDecrease: Boolean = false
    ): PercentageResult {
        return when (mode) {
            PercentageMode.X_PERCENT_OF_Y -> {
                val res = x.divide(ONE_HUNDRED, MC).multiply(y, MC)
                PercentageResult.Success(primaryValue = roundClean(res), primaryIsPercent = false)
            }
            PercentageMode.X_WHAT_PERCENT_OF_Y -> {
                if (y.compareTo(BigDecimal.ZERO) == 0) {
                    return PercentageResult.Error("Base value cannot be 0")
                }
                val pct = x.multiply(ONE_HUNDRED, MC).divide(y, MC)
                PercentageResult.Success(primaryValue = roundClean(pct), primaryIsPercent = true)
            }
            PercentageMode.PERCENT_CHANGE -> {
                if (x.compareTo(BigDecimal.ZERO) == 0) {
                    return PercentageResult.Error("Original value cannot be 0")
                }
                val diff = y.subtract(x, MC)
                val pct = diff.multiply(ONE_HUNDRED, MC).divide(x, MC)
                PercentageResult.Success(
                    primaryValue = roundClean(pct),
                    primaryIsPercent = true,
                    deltaValue = roundClean(diff)
                )
            }
            PercentageMode.ADD_SUB_PERCENT -> {
                val delta = y.multiply(x.divide(ONE_HUNDRED, MC), MC)
                val increased = y.add(delta, MC)
                val decreased = y.subtract(delta, MC)
                PercentageResult.Success(
                    primaryValue = roundClean(if (isDecrease) decreased else increased),
                    primaryIsPercent = false,
                    secondaryValue = roundClean(if (isDecrease) increased else decreased),
                    deltaValue = roundClean(delta)
                )
            }
            PercentageMode.REVERSE_PERCENT -> {
                // y is the final value, x is the % that was added or subtracted
                val frac = x.divide(ONE_HUNDRED, MC)
                val divisor = if (isDecrease) BigDecimal.ONE.subtract(frac, MC) else BigDecimal.ONE.add(frac, MC)
                if (divisor.compareTo(BigDecimal.ZERO) == 0) {
                    return PercentageResult.Error("Cannot reverse 100% decrease")
                }
                val original = y.divide(divisor, MC)
                val diff = y.subtract(original, MC)
                PercentageResult.Success(
                    primaryValue = roundClean(original),
                    primaryIsPercent = false,
                    deltaValue = roundClean(diff)
                )
            }
        }
    }

    private fun roundClean(value: BigDecimal): BigDecimal {
        if (value.compareTo(BigDecimal.ZERO) == 0) return BigDecimal.ZERO
        val stripped = value.setScale(6, RoundingMode.HALF_UP).stripTrailingZeros()
        return if (stripped.compareTo(BigDecimal.ZERO) == 0) BigDecimal.ZERO else stripped
    }
}
