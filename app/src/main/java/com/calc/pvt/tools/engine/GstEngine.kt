package com.calc.pvt.tools.engine

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * Pure-Kotlin BigDecimal GST / Tax calculation engine supporting Inclusive & Exclusive modes,
 * Intra-state (CGST + SGST) vs Inter-state (IGST), and quantity multiplication.
 */
object GstEngine {

    private val MC = MathContext.DECIMAL128
    private val ONE_HUNDRED = BigDecimal("100")
    private val TWO = BigDecimal("2")

    data class GstResult(
        val netAmount: BigDecimal,
        val totalTax: BigDecimal,
        val cgst: BigDecimal,
        val sgst: BigDecimal,
        val igst: BigDecimal,
        val grandTotal: BigDecimal
    )

    fun calculate(
        unitAmount: BigDecimal,
        gstRatePercent: BigDecimal,
        quantity: BigDecimal = BigDecimal.ONE,
        isInclusive: Boolean = false,
        isInterState: Boolean = false
    ): GstResult {
        val safeAmount = if (unitAmount.signum() < 0) BigDecimal.ZERO else unitAmount
        val safeQty = if (quantity.signum() < 0) BigDecimal.ZERO else quantity
        val safeRate = if (gstRatePercent.signum() < 0) BigDecimal.ZERO else gstRatePercent

        val baseTotal = safeAmount.multiply(safeQty, MC)
        val rateFraction = safeRate.divide(ONE_HUNDRED, MC)

        val net: BigDecimal
        val tax: BigDecimal
        val grand: BigDecimal

        if (isInclusive) {
            grand = baseTotal
            val divisor = BigDecimal.ONE.add(rateFraction, MC)
            net = if (divisor.compareTo(BigDecimal.ZERO) == 0) BigDecimal.ZERO else grand.divide(divisor, MC)
            tax = grand.subtract(net, MC)
        } else {
            net = baseTotal
            tax = net.multiply(rateFraction, MC)
            grand = net.add(tax, MC)
        }

        val cgst: BigDecimal
        val sgst: BigDecimal
        val igst: BigDecimal
        if (isInterState) {
            igst = tax
            cgst = BigDecimal.ZERO
            sgst = BigDecimal.ZERO
        } else {
            val half = tax.divide(TWO, MC)
            cgst = half
            sgst = half
            igst = BigDecimal.ZERO
        }

        return GstResult(
            netAmount = roundMoney(net),
            totalTax = roundMoney(tax),
            cgst = roundMoney(cgst),
            sgst = roundMoney(sgst),
            igst = roundMoney(igst),
            grandTotal = roundMoney(grand)
        )
    }

    private fun roundMoney(value: BigDecimal): BigDecimal {
        if (value.compareTo(BigDecimal.ZERO) == 0) return BigDecimal.ZERO
        val stripped = value.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros()
        return if (stripped.compareTo(BigDecimal.ZERO) == 0) BigDecimal.ZERO else stripped
    }
}
