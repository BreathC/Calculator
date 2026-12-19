package com.calc.pvt.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class CalculatorEngineTest {

    private fun assertSuccess(
        expected: String,
        expr: String,
        mode: AngleMode = AngleMode.DEG,
        livePreview: Boolean = false
    ) {
        val result = CalculatorEngine.evaluate(expr, mode, livePreview)
        assertTrue("Expected Success for '$expr', got $result", result is EvalResult.Success)
        val actual = (result as EvalResult.Success).value
        assertEquals(
            "Mismatch for '$expr' ($mode): expected $expected, got ${actual.toPlainString()}",
            0,
            BigDecimal(expected).compareTo(actual)
        )
    }

    private fun assertSuccessApprox(
        expected: Double,
        expr: String,
        mode: AngleMode = AngleMode.DEG,
        tolerance: Double = 1e-9
    ) {
        val result = CalculatorEngine.evaluate(expr, mode, isLivePreview = false)
        assertTrue("Expected Success for '$expr', got $result", result is EvalResult.Success)
        val actual = (result as EvalResult.Success).value.toDouble()
        assertEquals("Mismatch for '$expr'", expected, actual, tolerance)
    }

    private fun assertError(
        expectedReason: ErrorReason,
        expr: String,
        mode: AngleMode = AngleMode.DEG,
        livePreview: Boolean = false
    ) {
        val result = CalculatorEngine.evaluate(expr, mode, livePreview)
        assertTrue("Expected Error for '$expr', got $result", result is EvalResult.Error)
        assertEquals(expectedReason, (result as EvalResult.Error).reason)
    }

    @Test
    fun basicArithmeticAndPrecision() {
        assertSuccess("5", "2+3")
        assertSuccess("0.3", "0.1+0.2")
        assertSuccess("-7", "5−12")
        assertSuccess("42", "6×7")
        assertSuccess("2.5", "10÷4")
        assertSuccess("15", "−5×−3")
    }

    @Test
    fun operatorPrecedenceAndPowers() {
        assertSuccess("14", "2+3×4")
        assertSuccess("20", "(2+3)×4")
        assertSuccess("-4", "-2^2")
        assertSuccess("4", "(-2)^2")
        assertSuccess("512", "2^3^2")
        assertSuccess("0.125", "2^-3")
        assertSuccess("2", "4^0.5")
    }

    @Test
    fun implicitMultiplication() {
        assertSuccess("14", "2(3+4)")
        assertSuccess("45", "(2+3)(4+5)")
        assertSuccess("20", "(2+3)4")
        assertSuccessApprox(2.0 * Math.PI, "2π")
        assertSuccess("1.5", "3sin(30)", AngleMode.DEG)
        assertSuccess("6", "2√9")
        assertSuccess("10", "2|-5|")
    }

    @Test
    fun contextualPercentage() {
        assertSuccess("220", "200+10%")
        assertSuccess("180", "200−10%")
        assertSuccess("20", "200×10%")
        assertSuccess("2000", "200÷10%")
        assertSuccess("0.5", "50%")
        assertSuccess("165", "100+50+10%")
        assertSuccess("200.2", "200+10%×2")
    }

    @Test
    fun trailingOperatorLivePreview() {
        assertSuccess("125", "125+", livePreview = true)
        assertSuccess("45", "45×", livePreview = true)
        assertSuccess("100", "100÷", livePreview = true)
        assertSuccess("5", "2+3×", livePreview = true)
        assertSuccess("2", "2×−", livePreview = true)
        assertSuccess("2", "2+sin(", livePreview = true)
        assertSuccess("0.5", "sin(30", livePreview = true)
        assertSuccess("14", "2(3+4", livePreview = true)
        assertEquals(EvalResult.Empty, CalculatorEngine.evaluate("sin(", AngleMode.DEG, isLivePreview = true))

        // In final '=' evaluation, dangling trailing binary operators are syntax errors
        assertError(ErrorReason.SYNTAX, "125+", livePreview = false)
        assertError(ErrorReason.SYNTAX, "45×", livePreview = false)
    }

    @Test
    fun trigonometryDegRadAndAsymptotes() {
        assertSuccess("0", "cos(90)", AngleMode.DEG)
        assertSuccess("0", "cos(450)", AngleMode.DEG)
        assertSuccess("0", "sin(180)", AngleMode.DEG)
        assertSuccess("0.5", "sin(30)", AngleMode.DEG)
        assertSuccess("1", "tan(45)", AngleMode.DEG)

        assertError(ErrorReason.DOMAIN_ERROR, "tan(90)", AngleMode.DEG)
        assertError(ErrorReason.DOMAIN_ERROR, "tan(270)", AngleMode.DEG)
        assertError(ErrorReason.DOMAIN_ERROR, "tan(π÷2)", AngleMode.RAD)

        assertSuccess("0", "sin(π)", AngleMode.RAD)
        assertSuccess("0", "cos(π÷2)", AngleMode.RAD)

        // Switching DEG <-> RAD re-evaluates immediately with zero stale cache
        assertSuccess("1", "sin(90)", AngleMode.DEG)
        assertSuccessApprox(kotlin.math.sin(90.0), "sin(90)", AngleMode.RAD)
        assertSuccess("1", "sin(90)", AngleMode.DEG)

        // Inverse trig
        assertSuccess("30", "asin(0.5)", AngleMode.DEG)
        assertSuccess("90", "acos(0)", AngleMode.DEG)
        assertSuccess("45", "atan(1)", AngleMode.DEG)
    }

    @Test
    fun scientificFunctionsAndPostfix() {
        assertSuccess("-2", "cbrt(-8)")
        assertSuccess("-2", "∛(-8)")
        assertSuccess("-2", "∛-8")
        assertSuccess("3", "sqrt(9)")
        assertSuccess("4", "√16")
        assertSuccess("5", "abs(-5)")
        assertSuccess("5", "|-5|")
        assertSuccess("0.25", "1÷4")
        assertSuccess("0.25", "inv(4)")
        assertSuccess("25", "5²")
        assertSuccess("27", "3³")
        assertSuccess("9", "(-3)²")
        assertSuccess("-9", "-3²")
        assertSuccessApprox(1.0, "ln(e)")
        assertSuccessApprox(3.0, "log(1000)")
    }

    @Test
    fun factorialAndErrorGuards() {
        assertSuccess("1", "0!")
        assertSuccess("120", "5!")
        assertSuccess("2432902008176640000", "20!")

        assertError(ErrorReason.DOMAIN_ERROR, "(-3)!")
        assertError(ErrorReason.DOMAIN_ERROR, "2.5!")
        assertError(ErrorReason.OVERFLOW, "171!")
        assertError(ErrorReason.OVERFLOW, "10000!")

        assertError(ErrorReason.DIVISION_BY_ZERO, "10÷0")
        assertError(ErrorReason.DIVISION_BY_ZERO, "inv(0)")
        assertError(ErrorReason.DOMAIN_ERROR, "sqrt(-4)")
        assertError(ErrorReason.DOMAIN_ERROR, "ln(0)")
        assertError(ErrorReason.DOMAIN_ERROR, "asin(2)")
        assertError(ErrorReason.DOMAIN_ERROR, "(-4)^0.5")
        assertError(ErrorReason.OVERFLOW, "9^9999999")
    }

    @Test
    fun malformedMultiDotAndDeepNesting_returnCleanSyntaxErrors() {
        assertError(ErrorReason.SYNTAX, "1.2.3")
        assertError(ErrorReason.SYNTAX, "1..2")
        val deepExpr = "(".repeat(250) + "1" + ")".repeat(250)
        assertError(ErrorReason.SYNTAX, deepExpr)
    }
}
