package com.calc.pvt.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class ExpressionEditorTest {

    @Test
    fun appendDigitAndDecimal_guardsDoubleDotAndLeadingZeros() {
        var expr = ""
        expr = ExpressionEditor.appendDigit(expr, "00", justCommittedResult = false)
        assertEquals("0", expr)

        expr = ExpressionEditor.appendDigit(expr, "5", justCommittedResult = false)
        assertEquals("5", expr)

        expr = ExpressionEditor.appendDecimal(expr, justCommittedResult = false)
        assertEquals("5.", expr)

        expr = ExpressionEditor.appendDecimal(expr, justCommittedResult = false)
        assertEquals("5.", expr)

        expr = ExpressionEditor.appendDigit(expr, "25", justCommittedResult = false)
        assertEquals("5.25", expr)

        // Fresh digit after committed result starts new expression
        expr = ExpressionEditor.appendDigit("125", "7", justCommittedResult = true)
        assertEquals("7", expr)

        // Fresh decimal after committed result starts with "0."
        expr = ExpressionEditor.appendDecimal("125", justCommittedResult = true)
        assertEquals("0.", expr)
    }

    @Test
    fun appendOperatorAndPercent_replacesDanglingOperators() {
        var expr = "12"
        expr = ExpressionEditor.appendOperator(expr, "+")
        assertEquals("12+", expr)

        expr = ExpressionEditor.appendOperator(expr, "×")
        assertEquals("12×", expr)

        expr = ExpressionEditor.appendOperator(expr, "−")
        assertEquals("12×−", expr)

        expr = ExpressionEditor.appendOperator(expr, "+")
        assertEquals("12+", expr)

        expr = ExpressionEditor.appendDigit(expr, "5", justCommittedResult = false)
        expr = ExpressionEditor.appendPercent(expr)
        assertEquals("12+5%", expr)
    }

    @Test
    fun backspace_deletesFunctionTokensAtomically() {
        assertEquals("2+", ExpressionEditor.backspace("2+sin("))
        assertEquals("2+", ExpressionEditor.backspace("2+e^("))
        assertEquals("2+", ExpressionEditor.backspace("2+10^("))
        assertEquals("2+", ExpressionEditor.backspace("2+√("))
        assertEquals("2+", ExpressionEditor.backspace("2+∛("))
        assertEquals("", ExpressionEditor.backspace("sqrt("))
        assertEquals("12", ExpressionEditor.backspace("123"))
        assertEquals("", ExpressionEditor.backspace(""))
    }

    @Test
    fun scientificEditingAndAntiSquishGuard() {
        var expr = ""
        expr = ExpressionEditor.appendFunction(expr, "sin(", justCommittedResult = false)
        expr = ExpressionEditor.appendDigit(expr, "30", justCommittedResult = false)
        expr = ExpressionEditor.appendCloseParen(expr)
        assertEquals("sin(30)", expr)
        // Extra closing paren is ignored when already balanced
        assertEquals("sin(30)", ExpressionEditor.appendCloseParen(expr))

        expr = ExpressionEditor.appendPostfix(expr, "²")
        assertEquals("sin(30)²", expr)

        expr = ExpressionEditor.appendPowerY(expr)
        assertEquals("sin(30)²^", expr)

        expr = ExpressionEditor.appendConstant(expr, "π", justCommittedResult = false)
        assertEquals("sin(30)²^π", expr)

        // Anti-squish guard: reject split-screen (412x380), freeform (300x290), portrait (412x915), square (600x600)
        org.junit.Assert.assertFalse(com.calc.pvt.MainActivity.isWideLandscapePermitted(412f, 380f))
        org.junit.Assert.assertFalse(com.calc.pvt.MainActivity.isWideLandscapePermitted(300f, 290f))
        org.junit.Assert.assertFalse(com.calc.pvt.MainActivity.isWideLandscapePermitted(412f, 915f))
        org.junit.Assert.assertFalse(com.calc.pvt.MainActivity.isWideLandscapePermitted(600f, 600f))
        org.junit.Assert.assertFalse(com.calc.pvt.MainActivity.isWideLandscapePermitted(579f, 400f))
        org.junit.Assert.assertTrue(com.calc.pvt.MainActivity.isWideLandscapePermitted(580f, 360f))
        org.junit.Assert.assertTrue(com.calc.pvt.MainActivity.isWideLandscapePermitted(800f, 412f))
    }

    @Test
    fun formatExpressionNumbers_groupsIntegersOnly() {
        assertEquals("10,00,000+2,500.50", NumberFormatter.formatExpressionNumbers("1000000+2500.50", indianGrouping = true))
        assertEquals("1,000,000+2,500.50", NumberFormatter.formatExpressionNumbers("1000000+2500.50", indianGrouping = false))
        assertEquals("1E15+1,000", NumberFormatter.formatExpressionNumbers("1E15+1000", indianGrouping = false))
    }
}
