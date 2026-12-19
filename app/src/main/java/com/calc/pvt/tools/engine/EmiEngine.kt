package com.calc.pvt.tools.engine

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * Pure-Kotlin BigDecimal Loan & EMI engine supporting optional monthly extra or lump-sum
 * prepayments with exact amortization-based interest saved and tenure reduction.
 */
object EmiEngine {

    private val MC = MathContext.DECIMAL128
    private val TWELVE_HUNDRED = BigDecimal("1200")
    private const val MAX_TENURE_MONTHS = 600

    enum class PrepaymentType {
        NONE,
        MONTHLY_EXTRA,
        LUMP_SUM
    }

    data class EmiResult(
        val monthlyEmi: BigDecimal,
        val totalInterest: BigDecimal,
        val totalPayment: BigDecimal,
        val actualInterestWithPrepay: BigDecimal,
        val actualPaymentWithPrepay: BigDecimal,
        val interestSaved: BigDecimal,
        val monthsSaved: Int,
        val effectiveTenureMonths: Int
    )

    fun calculate(
        principal: BigDecimal,
        annualRatePercent: BigDecimal,
        tenureMonths: Int,
        extraPrepayment: BigDecimal = BigDecimal.ZERO,
        prepaymentType: PrepaymentType = PrepaymentType.NONE
    ): EmiResult {
        val safeP = if (principal.signum() < 0) BigDecimal.ZERO else principal
        val safeRate = if (annualRatePercent.signum() < 0) {
            BigDecimal.ZERO
        } else {
            annualRatePercent.min(BigDecimal("100000"))
        }
        val safeMonths = tenureMonths.coerceIn(1, MAX_TENURE_MONTHS)
        val safePrepay = if (extraPrepayment.signum() < 0) BigDecimal.ZERO else extraPrepayment

        if (safeP.compareTo(BigDecimal.ZERO) == 0) {
            return EmiResult(
                monthlyEmi = BigDecimal.ZERO,
                totalInterest = BigDecimal.ZERO,
                totalPayment = BigDecimal.ZERO,
                actualInterestWithPrepay = BigDecimal.ZERO,
                actualPaymentWithPrepay = BigDecimal.ZERO,
                interestSaved = BigDecimal.ZERO,
                monthsSaved = 0,
                effectiveTenureMonths = 0
            )
        }

        val monthlyRate = safeRate.divide(TWELVE_HUNDRED, MC)
        val emi = if (monthlyRate.compareTo(BigDecimal.ZERO) == 0) {
            safeP.divide(BigDecimal.valueOf(safeMonths.toLong()), MC)
        } else {
            val onePlusR = BigDecimal.ONE.add(monthlyRate, MC)
            val powN = onePlusR.pow(safeMonths, MC)
            val num = safeP.multiply(monthlyRate, MC).multiply(powN, MC)
            val den = powN.subtract(BigDecimal.ONE, MC)
            num.divide(den, MC)
        }

        val standardTotalPayment = emi.multiply(BigDecimal.valueOf(safeMonths.toLong()), MC)
        val standardTotalInterest = standardTotalPayment.subtract(safeP, MC).coerceAtLeast(BigDecimal.ZERO)

        if (prepaymentType == PrepaymentType.NONE || safePrepay.compareTo(BigDecimal.ZERO) == 0) {
            return EmiResult(
                monthlyEmi = roundClean(emi),
                totalInterest = roundClean(standardTotalInterest),
                totalPayment = roundClean(standardTotalPayment),
                actualInterestWithPrepay = roundClean(standardTotalInterest),
                actualPaymentWithPrepay = roundClean(standardTotalPayment),
                interestSaved = BigDecimal.ZERO,
                monthsSaved = 0,
                effectiveTenureMonths = safeMonths
            )
        }

        // Simulate exact month-by-month amortization with prepayment
        var balance = safeP
        var totalInterestPaid = BigDecimal.ZERO
        var totalPrincipalPaid = BigDecimal.ZERO
        var monthsUsed = 0

        if (prepaymentType == PrepaymentType.LUMP_SUM) {
            val appliedLump = safePrepay.min(balance)
            balance = balance.subtract(appliedLump, MC)
            totalPrincipalPaid = totalPrincipalPaid.add(appliedLump, MC)
        }

        val monthlyExtra = if (prepaymentType == PrepaymentType.MONTHLY_EXTRA) safePrepay else BigDecimal.ZERO
        val paymentPerMonth = emi.add(monthlyExtra, MC)
        val epsilon = BigDecimal("0.0001")

        while (balance > epsilon && monthsUsed < safeMonths) {
            monthsUsed++
            val interestForMonth = balance.multiply(monthlyRate, MC)
            val totalDue = balance.add(interestForMonth, MC)
            totalInterestPaid = totalInterestPaid.add(interestForMonth, MC)

            if (totalDue <= paymentPerMonth) {
                totalPrincipalPaid = totalPrincipalPaid.add(balance, MC)
                balance = BigDecimal.ZERO
                break
            } else {
                val principalComponent = paymentPerMonth.subtract(interestForMonth, MC)
                balance = balance.subtract(principalComponent, MC)
                totalPrincipalPaid = totalPrincipalPaid.add(principalComponent, MC)
            }
        }

        val actualTotalPayment = totalPrincipalPaid.add(totalInterestPaid, MC)
        val interestSaved = standardTotalInterest.subtract(totalInterestPaid, MC).coerceAtLeast(BigDecimal.ZERO)
        val monthsSaved = (safeMonths - monthsUsed).coerceAtLeast(0)

        return EmiResult(
            monthlyEmi = roundClean(emi),
            totalInterest = roundClean(standardTotalInterest),
            totalPayment = roundClean(standardTotalPayment),
            actualInterestWithPrepay = roundClean(totalInterestPaid),
            actualPaymentWithPrepay = roundClean(actualTotalPayment),
            interestSaved = roundClean(interestSaved),
            monthsSaved = monthsSaved,
            effectiveTenureMonths = monthsUsed
        )
    }

    private fun roundClean(value: BigDecimal): BigDecimal {
        if (value.compareTo(BigDecimal.ZERO) == 0) return BigDecimal.ZERO
        val stripped = value.setScale(2, RoundingMode.HALF_UP).stripTrailingZeros()
        return if (stripped.compareTo(BigDecimal.ZERO) == 0) BigDecimal.ZERO else stripped
    }
}
