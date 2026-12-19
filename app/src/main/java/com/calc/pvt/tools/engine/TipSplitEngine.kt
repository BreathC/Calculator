package com.calc.pvt.tools.engine

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * Pure-Kotlin BigDecimal Tip & Bill Split engine with optional tax, people count,
 * and per-person ceiling round-up.
 */
object TipSplitEngine {

    private val MC = MathContext.DECIMAL128
    private val ONE_HUNDRED = BigDecimal("100")

    data class TipSplitResult(
        val billAmount: BigDecimal,
        val taxAmount: BigDecimal,
        val tipAmount: BigDecimal,
        val grandTotal: BigDecimal,
        val perPersonTotal: BigDecimal
    )

    fun calculate(
        billAmount: BigDecimal,
        taxPercent: BigDecimal,
        tipPercent: BigDecimal,
        peopleCount: Int,
        roundUpPerPerson: Boolean
    ): TipSplitResult {
        val safeBill = if (billAmount.signum() < 0) BigDecimal.ZERO else billAmount
        val safeTax = if (taxPercent.signum() < 0) BigDecimal.ZERO else taxPercent
        val safeTip = if (tipPercent.signum() < 0) BigDecimal.ZERO else tipPercent
        val safePeople = peopleCount.coerceIn(1, 500)
        val peopleBd = BigDecimal.valueOf(safePeople.toLong())

        val taxAmt = safeBill.multiply(safeTax.divide(ONE_HUNDRED, MC), MC)
        val tipAmt = safeBill.multiply(safeTip.divide(ONE_HUNDRED, MC), MC)
        val rawTotal = safeBill.add(taxAmt, MC).add(tipAmt, MC)
        val rawPerPerson = rawTotal.divide(peopleBd, MC)

        val perPerson: BigDecimal
        val effectiveGrand: BigDecimal
        if (roundUpPerPerson) {
            perPerson = rawPerPerson.setScale(0, RoundingMode.CEILING)
            effectiveGrand = perPerson.multiply(peopleBd, MC)
        } else {
            perPerson = rawPerPerson.setScale(2, RoundingMode.HALF_UP)
            effectiveGrand = rawTotal
        }

        return TipSplitResult(
            billAmount = roundClean(safeBill),
            taxAmount = roundClean(taxAmt),
            tipAmount = roundClean(tipAmt),
            grandTotal = roundClean(effectiveGrand),
            perPersonTotal = roundClean(perPerson)
        )
    }

    private fun roundClean(value: BigDecimal): BigDecimal {
        if (value.compareTo(BigDecimal.ZERO) == 0) return BigDecimal.ZERO
        val stripped = value.setScale(2, RoundingMode.HALF_UP).stripTrailingZeros()
        return if (stripped.compareTo(BigDecimal.ZERO) == 0) BigDecimal.ZERO else stripped
    }
}
