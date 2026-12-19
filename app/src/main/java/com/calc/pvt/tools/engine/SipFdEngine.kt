package com.calc.pvt.tools.engine

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import kotlin.math.pow

/**
 * Pure-Kotlin BigDecimal Step-Up SIP & Fixed Deposit (FD) calculation engine.
 */
object SipFdEngine {

    private val MC = MathContext.DECIMAL128
    private val ONE_HUNDRED = BigDecimal("100")
    private val TWELVE_HUNDRED = BigDecimal("1200")
    private const val MAX_YEARS = 60

    enum class FdCompounding(val periodsPerYear: Int, val label: String) {
        QUARTERLY(4, "Quarterly"),
        HALF_YEARLY(2, "Half-Yearly"),
        YEARLY(1, "Yearly")
    }

    data class SipFdResult(
        val investedAmount: BigDecimal,
        val estimatedReturns: BigDecimal,
        val maturityValue: BigDecimal,
        val effectiveApyPercent: BigDecimal? = null
    )

    fun calculateStepUpSip(
        monthlyInvestment: BigDecimal,
        annualStepUpPercent: BigDecimal,
        annualReturnPercent: BigDecimal,
        years: Int
    ): SipFdResult {
        val safeMonthly = if (monthlyInvestment.signum() < 0) BigDecimal.ZERO else monthlyInvestment
        val safeStepUp = if (annualStepUpPercent.signum() < 0) {
            BigDecimal.ZERO
        } else {
            annualStepUpPercent.min(BigDecimal("10000"))
        }
        val safeReturn = if (annualReturnPercent.signum() < 0) {
            BigDecimal.ZERO
        } else {
            annualReturnPercent.min(BigDecimal("10000"))
        }
        val safeYears = years.coerceIn(1, MAX_YEARS)

        val monthlyRate = safeReturn.divide(TWELVE_HUNDRED, MC)
        val stepMultiplier = BigDecimal.ONE.add(safeStepUp.divide(ONE_HUNDRED, MC), MC)

        var currentMonthly = safeMonthly
        var totalInvested = BigDecimal.ZERO
        var corpus = BigDecimal.ZERO

        for (year in 0 until safeYears) {
            if (year > 0 && stepMultiplier.compareTo(BigDecimal.ONE) != 0) {
                currentMonthly = currentMonthly.multiply(stepMultiplier, MC)
            }
            for (month in 0 until 12) {
                totalInvested = totalInvested.add(currentMonthly, MC)
                corpus = corpus.add(currentMonthly, MC).multiply(BigDecimal.ONE.add(monthlyRate, MC), MC)
            }
        }

        val returns = corpus.subtract(totalInvested, MC).coerceAtLeast(BigDecimal.ZERO)
        return SipFdResult(
            investedAmount = roundClean(totalInvested),
            estimatedReturns = roundClean(returns),
            maturityValue = roundClean(corpus),
            effectiveApyPercent = null
        )
    }

    fun calculateFixedDeposit(
        depositAmount: BigDecimal,
        annualRatePercent: BigDecimal,
        years: BigDecimal,
        compounding: FdCompounding = FdCompounding.QUARTERLY
    ): SipFdResult {
        val safeDeposit = if (depositAmount.signum() < 0) BigDecimal.ZERO else depositAmount
        val safeRate = if (annualRatePercent.signum() < 0) {
            BigDecimal.ZERO
        } else {
            annualRatePercent.min(BigDecimal("10000"))
        }
        val safeYears = if (years.signum() <= 0) BigDecimal.ZERO else years.min(BigDecimal("100"))

        val n = compounding.periodsPerYear
        val nBd = BigDecimal.valueOf(n.toLong())
        val rateDecimal = safeRate.divide(ONE_HUNDRED, MC)
        val periodicRate = rateDecimal.divide(nBd, MC)
        val onePlusPeriodic = BigDecimal.ONE.add(periodicRate, MC)

        // Effective APY = ((1 + r/n)^n - 1) * 100
        val apy = onePlusPeriodic.pow(n, MC).subtract(BigDecimal.ONE, MC).multiply(ONE_HUNDRED, MC)

        val totalPeriods = nBd.multiply(safeYears, MC).stripTrailingZeros()
        val maturity = if (safeDeposit.compareTo(BigDecimal.ZERO) == 0 || safeYears.compareTo(BigDecimal.ZERO) == 0) {
            safeDeposit
        } else if (totalPeriods.scale() <= 0) {
            val intPeriods = totalPeriods.intValueExact()
            safeDeposit.multiply(onePlusPeriodic.pow(intPeriods, MC), MC)
        } else {
            val wholePeriods = totalPeriods.toInt().coerceAtLeast(0)
            val fracPeriods = totalPeriods.subtract(BigDecimal.valueOf(wholePeriods.toLong()), MC)
                .toDouble()
                .coerceIn(0.0, 1.0)
            val intPow = if (wholePeriods > 0) onePlusPeriodic.pow(wholePeriods, MC) else BigDecimal.ONE
            val fracFactor = onePlusPeriodic.toDouble().pow(fracPeriods)
            val fracPow = if (fracFactor.isFinite() && fracFactor > 0.0) {
                BigDecimal.valueOf(fracFactor)
            } else {
                BigDecimal.ONE
            }
            safeDeposit.multiply(intPow, MC).multiply(fracPow, MC)
        }

        val returns = maturity.subtract(safeDeposit, MC).coerceAtLeast(BigDecimal.ZERO)
        return SipFdResult(
            investedAmount = roundClean(safeDeposit),
            estimatedReturns = roundClean(returns),
            maturityValue = roundClean(maturity),
            effectiveApyPercent = roundPercent(apy)
        )
    }

    private fun roundClean(value: BigDecimal): BigDecimal {
        if (value.compareTo(BigDecimal.ZERO) == 0) return BigDecimal.ZERO
        val stripped = value.setScale(2, RoundingMode.HALF_UP).stripTrailingZeros()
        return if (stripped.compareTo(BigDecimal.ZERO) == 0) BigDecimal.ZERO else stripped
    }

    private fun roundPercent(value: BigDecimal): BigDecimal {
        if (value.compareTo(BigDecimal.ZERO) == 0) return BigDecimal.ZERO
        val stripped = value.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros()
        return if (stripped.compareTo(BigDecimal.ZERO) == 0) BigDecimal.ZERO else stripped
    }
}
