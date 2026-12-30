package com.calc.pvt.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class NumberFormatterAndHelpersTest {

    @Test
    fun numberFormatter_indianAndInternationalGrouping() {
        val sample = BigDecimal("1000000.5000")
        assertEquals("10,00,000.5", NumberFormatter.format(sample, indianGrouping = true))
        assertEquals("1,000,000.5", NumberFormatter.format(sample, indianGrouping = false))

        val large = BigDecimal("123456789")
        assertEquals("12,34,56,789", NumberFormatter.format(large, indianGrouping = true))
        assertEquals("123,456,789", NumberFormatter.format(large, indianGrouping = false))

        val negative = BigDecimal("-1000000.5")
        assertEquals("-10,00,000.5", NumberFormatter.format(negative, indianGrouping = true))
        assertEquals("-1,000,000.5", NumberFormatter.format(negative, indianGrouping = false))
    }

    @Test
    fun numberFormatter_precisionAndScientificNotation() {
        assertEquals("0", NumberFormatter.format(BigDecimal.ZERO))
        assertEquals("0", NumberFormatter.format(BigDecimal("-0.001"), decimalPrecision = 2))
        assertEquals("-1E-13", NumberFormatter.format(BigDecimal("-0.0000000000001"), decimalPrecision = 10))
        assertEquals("3.14", NumberFormatter.format(BigDecimal("3.14159"), decimalPrecision = 2))
        assertEquals("5", NumberFormatter.format(BigDecimal("5.00000000"), decimalPrecision = 10))

        assertEquals("1E15", NumberFormatter.format(BigDecimal("1000000000000000")))
        assertEquals("1.23E16", NumberFormatter.format(BigDecimal("12300000000000000")))
        assertEquals("5E-10", NumberFormatter.format(BigDecimal("0.0000000005")))
        assertEquals("-2.5E-12", NumberFormatter.format(BigDecimal("-0.0000000000025")))
    }

    @Test
    fun brandSignatureHelper_exactMatchOnlyAndNeverSavedToHistory() {
        val match = BrandSignatureHelper.checkOnEquals("2732842", isCleanInput = true)
        assertTrue(match is BrandSignatureHelper.CheckResult.SignatureMatch)
        val sig = match as BrandSignatureHelper.CheckResult.SignatureMatch
        assertEquals("Powered by BreathC", sig.message)
        assertFalse(sig.saveToHistory)

        assertEquals(BrandSignatureHelper.CheckResult.NoMatch, BrandSignatureHelper.checkOnEquals("2732842+1", true))
        assertEquals(BrandSignatureHelper.CheckResult.NoMatch, BrandSignatureHelper.checkOnEquals("02732842", true))
        assertEquals(BrandSignatureHelper.CheckResult.NoMatch, BrandSignatureHelper.checkOnEquals("2732842.0", true))
        assertEquals(BrandSignatureHelper.CheckResult.NoMatch, BrandSignatureHelper.checkOnEquals(" 2732842 ", true))
        assertEquals(BrandSignatureHelper.CheckResult.NoMatch, BrandSignatureHelper.checkOnEquals("2732842", isCleanInput = false))
    }

    @Test
    fun expressionInputSanitizer_normalizesAndStripsUnsafeText() {
        assertEquals("1250.50×3", ExpressionInputSanitizer.sanitize("$1,250.50 * 3"))
        assertEquals("1000000÷4", ExpressionInputSanitizer.sanitize("₹10,00,000 / 4"))
        assertEquals("500−125", ExpressionInputSanitizer.sanitize("€ 500 - 125"))
        assertEquals("2500×18%", ExpressionInputSanitizer.sanitize("Price: Rs. 2,500 * 18% ="))
        assertEquals("sin(90)+sqrt(16)", ExpressionInputSanitizer.sanitize("sin(90) + sqrt(16)"))
        assertEquals("π×2^3", ExpressionInputSanitizer.sanitize("pi * 2^3"))
        assertEquals("1.5E-3+2", ExpressionInputSanitizer.sanitize("1.5E-3 + 2 USD"))
        assertEquals("45÷5", ExpressionInputSanitizer.sanitize("hello; DROP TABLE users; 45 / 5"))
        assertEquals(".5×2", ExpressionInputSanitizer.sanitize(".5 * 2"))
        assertEquals("12.3456", ExpressionInputSanitizer.sanitize("12.34.56"))
        assertEquals("12.5+2.50", ExpressionInputSanitizer.sanitize("12,5 + 2,50"))
        assertEquals("1250", ExpressionInputSanitizer.normalizeDecimalText("1,250"))
        assertEquals("100000", ExpressionInputSanitizer.normalizeDecimalText("1,00,000"))
        assertEquals("12.5", ExpressionInputSanitizer.normalizeDecimalText("12,5"))
        assertEquals("12.50", ExpressionInputSanitizer.normalizeDecimalText("12,50"))
        assertEquals("1250.50", ExpressionInputSanitizer.normalizeDecimalText("1,250.50"))
    }
}
