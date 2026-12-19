package com.calc.pvt.engine

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

enum class AngleMode {
    DEG,
    RAD
}

enum class ErrorReason {
    SYNTAX,
    DIVISION_BY_ZERO,
    DOMAIN_ERROR,
    OVERFLOW
}

sealed class EvalResult {
    data class Success(
        val value: BigDecimal,
        val angleMode: AngleMode,
        val isPreview: Boolean = false
    ) : EvalResult()

    data object Empty : EvalResult()

    data class Error(
        val reason: ErrorReason,
        val message: String
    ) : EvalResult()
}

/**
 * Pure-Kotlin recursive-descent expression parser and high-precision [BigDecimal] evaluator.
 * Stateless by design so switching [AngleMode] never serves stale cached values.
 */
object CalculatorEngine {

    private val MC = MathContext.DECIMAL128 // 34 significant digits
    private val TRANSCENDENTAL_MC = MathContext(15, RoundingMode.HALF_UP)

    private val ONE_HUNDRED = BigDecimal("100")
    private val TWO = BigDecimal("2")
    private val THREE = BigDecimal("3")
    private val ANGLE_360 = BigDecimal("360")
    private val PI_BD = BigDecimal("3.141592653589793238462643383279503")
    private val E_BD = BigDecimal("2.718281828459045235360287471352662")

    private const val TRIG_SNAP_EPSILON = 1e-12
    private const val MAX_FACTORIAL = 170
    private const val MAX_INT_EXPONENT = 10_000
    private val SQRT_EPSILON = BigDecimal("1e-31")

    fun evaluate(
        expression: String,
        angleMode: AngleMode = AngleMode.DEG,
        isLivePreview: Boolean = false
    ): EvalResult {
        if (expression.isBlank()) return EvalResult.Empty

        return try {
            val rawTokens = tokenize(expression, isLivePreview)
                ?: return if (isLivePreview) EvalResult.Empty else EvalResult.Error(
                    ErrorReason.SYNTAX,
                    "Syntax error"
                )

            val tokens = if (isLivePreview) {
                prepareLivePreviewTokens(rawTokens)
            } else {
                rawTokens
            }

            if (tokens.isEmpty()) return EvalResult.Empty

            val withImplicitMul = insertImplicitMultiplication(tokens)
            val parser = Parser(withImplicitMul, angleMode)
            val value = parser.parseExpression()

            if (!parser.isAtEnd()) {
                return EvalResult.Error(ErrorReason.SYNTAX, "Unexpected token")
            }

            val normalized = normalizeResult(value)
            EvalResult.Success(
                value = normalized,
                angleMode = angleMode,
                isPreview = isLivePreview
            )
        } catch (e: EvalException) {
            EvalResult.Error(e.reason, e.message ?: "Error")
        } catch (_: ArithmeticException) {
            EvalResult.Error(ErrorReason.OVERFLOW, "Math overflow")
        } catch (_: NumberFormatException) {
            EvalResult.Error(ErrorReason.SYNTAX, "Invalid number")
        }
    }

    private fun normalizeResult(value: BigDecimal): BigDecimal {
        if (value.compareTo(BigDecimal.ZERO) == 0) return BigDecimal.ZERO
        val stripped = value.stripTrailingZeros()
        return if (stripped.compareTo(BigDecimal.ZERO) == 0) BigDecimal.ZERO else stripped
    }

    private sealed class Token {
        data class Number(val value: BigDecimal) : Token()
        data class Constant(val symbol: String, val value: BigDecimal) : Token()
        data class Function(val name: String, val requiresParen: Boolean) : Token()
        data object Plus : Token()
        data object Minus : Token()
        data object Mul : Token()
        data object Div : Token()
        data object Pow : Token()
        data object Percent : Token()
        data object Factorial : Token()
        data object Square : Token()
        data object Cube : Token()
        data object LParen : Token()
        data object RParen : Token()
        data object OpenAbs : Token()
        data object CloseAbs : Token()
    }

    private fun tokenize(input: String, isLivePreview: Boolean): List<Token>? {
        val tokens = ArrayList<Token>(input.length)
        var i = 0
        var openAbsDepth = 0

        while (i < input.length) {
            val ch = input[i]
            when {
                ch.isWhitespace() -> i++

                ch in '0'..'9' || ch == '.' -> {
                    val start = i
                    var hasDigit = false
                    var hasDot = false
                    while (i < input.length) {
                        val c = input[i]
                        if (c in '0'..'9') {
                            hasDigit = true
                            i++
                        } else if (c == '.' && !hasDot) {
                            hasDot = true
                            i++
                        } else {
                            break
                        }
                    }

                    // Support scientific literals with uppercase 'E' (e.g., 1.5E-3, 1E15).
                    // Lowercase 'e' remains Euler's constant so expressions like 2e+1 work cleanly.
                    if (hasDigit && i < input.length && input[i] == 'E') {
                        val expStart = i
                        var j = i + 1
                        if (j < input.length && (input[j] == '+' || input[j] == '-' || input[j] == '−')) {
                            j++
                        }
                        val digitStart = j
                        while (j < input.length && input[j] in '0'..'9') {
                            j++
                        }
                        if (j > digitStart) {
                            i = j
                        } else {
                            i = expStart
                        }
                    }

                    if (i < input.length && input[i] == '.') {
                        return null
                    }
                    val rawNum = input.substring(start, i).replace('−', '-')
                    if (!hasDigit) {
                        if (isLivePreview && i == input.length) {
                            // Trailing lone '.' in live preview is ignored
                            break
                        }
                        return null
                    }
                    val bd = try {
                        BigDecimal(rawNum)
                    } catch (_: NumberFormatException) {
                        return null
                    }
                    tokens.add(Token.Number(bd))
                }

                ch == '+' -> {
                    tokens.add(Token.Plus)
                    i++
                }

                ch == '−' || ch == '-' || ch == '–' || ch == '—' -> {
                    tokens.add(Token.Minus)
                    i++
                }

                ch == '×' || ch == '*' || ch == '·' -> {
                    tokens.add(Token.Mul)
                    i++
                }

                ch == '÷' || ch == '/' -> {
                    tokens.add(Token.Div)
                    i++
                }

                ch == '^' -> {
                    tokens.add(Token.Pow)
                    i++
                }

                ch == '%' -> {
                    tokens.add(Token.Percent)
                    i++
                }

                ch == '!' -> {
                    tokens.add(Token.Factorial)
                    i++
                }

                ch == '²' -> {
                    tokens.add(Token.Square)
                    i++
                }

                ch == '³' -> {
                    tokens.add(Token.Cube)
                    i++
                }

                ch == '(' -> {
                    tokens.add(Token.LParen)
                    i++
                }

                ch == ')' -> {
                    tokens.add(Token.RParen)
                    i++
                }

                ch == '|' -> {
                    val prev = tokens.lastOrNull()
                    if (openAbsDepth > 0 && canEndPrimary(prev)) {
                        tokens.add(Token.CloseAbs)
                        openAbsDepth--
                    } else {
                        tokens.add(Token.OpenAbs)
                        openAbsDepth++
                    }
                    i++
                }

                ch == 'π' -> {
                    tokens.add(Token.Constant("π", PI_BD))
                    i++
                }

                ch == '√' -> {
                    tokens.add(Token.Function("sqrt", requiresParen = false))
                    i++
                }

                ch == '∛' -> {
                    tokens.add(Token.Function("cbrt", requiresParen = false))
                    i++
                }

                ch.isLetter() -> {
                    val start = i
                    while (i < input.length && input[i].isLetter()) {
                        i++
                    }
                    val word = input.substring(start, i)
                    when (word.lowercase()) {
                        "pi" -> tokens.add(Token.Constant("π", PI_BD))
                        "e" -> tokens.add(Token.Constant("e", E_BD))
                        "sin", "cos", "tan", "asin", "acos", "atan",
                        "arcsin", "arccos", "arctan", "ln", "log",
                        "sqrt", "cbrt", "abs", "inv" -> {
                            val canonical = when (word.lowercase()) {
                                "arcsin" -> "asin"
                                "arccos" -> "acos"
                                "arctan" -> "atan"
                                else -> word.lowercase()
                            }
                            tokens.add(Token.Function(canonical, requiresParen = canonical != "sqrt" && canonical != "cbrt"))
                        }
                        else -> return null
                    }
                }

                else -> return null
            }
        }

        return tokens
    }

    private fun prepareLivePreviewTokens(rawTokens: List<Token>): List<Token> {
        val list = rawTokens.toMutableList()
        while (list.isNotEmpty()) {
            when (list.last()) {
                is Token.Plus,
                is Token.Minus,
                is Token.Mul,
                is Token.Div,
                is Token.Pow,
                is Token.LParen,
                is Token.OpenAbs,
                is Token.Function -> list.removeAt(list.lastIndex)
                else -> break
            }
        }
        if (list.isEmpty()) return emptyList()

        val openStack = ArrayList<Token>()
        for (token in list) {
            when (token) {
                is Token.LParen -> openStack.add(token)
                is Token.RParen -> if (openStack.lastOrNull() is Token.LParen) {
                    openStack.removeAt(openStack.lastIndex)
                }
                is Token.OpenAbs -> openStack.add(token)
                is Token.CloseAbs -> if (openStack.lastOrNull() is Token.OpenAbs) {
                    openStack.removeAt(openStack.lastIndex)
                }
                else -> Unit
            }
        }

        for (idx in openStack.lastIndex downTo 0) {
            when (openStack[idx]) {
                is Token.LParen -> list.add(Token.RParen)
                is Token.OpenAbs -> list.add(Token.CloseAbs)
                else -> Unit
            }
        }

        return list
    }

    private fun canEndPrimary(token: Token?): Boolean {
        return when (token) {
            is Token.Number,
            is Token.Constant,
            is Token.RParen,
            is Token.CloseAbs,
            is Token.Percent,
            is Token.Factorial,
            is Token.Square,
            is Token.Cube -> true
            else -> false
        }
    }

    private fun canStartPrimary(token: Token?): Boolean {
        return when (token) {
            is Token.Number,
            is Token.Constant,
            is Token.LParen,
            is Token.OpenAbs,
            is Token.Function -> true
            else -> false
        }
    }

    private fun insertImplicitMultiplication(tokens: List<Token>): List<Token> {
        if (tokens.size < 2) return tokens
        val out = ArrayList<Token>(tokens.size + 4)
        for (i in tokens.indices) {
            val curr = tokens[i]
            if (i > 0 && canEndPrimary(tokens[i - 1]) && canStartPrimary(curr)) {
                out.add(Token.Mul)
            }
            out.add(curr)
        }
        return out
    }

    private data class TermValue(
        val value: BigDecimal,
        val isDirectPercent: Boolean = false
    )

    private class Parser(
        private val tokens: List<Token>,
        private val angleMode: AngleMode
    ) {
        private var pos = 0
        private var depth = 0

        fun isAtEnd(): Boolean = pos >= tokens.size

        private fun peek(): Token? = tokens.getOrNull(pos)

        private fun consume(): Token = tokens[pos++]

        private inline fun <T> withDepth(block: () -> T): T {
            if (++depth > 200) {
                throw EvalException(ErrorReason.SYNTAX, "Expression too nested")
            }
            return try {
                block()
            } finally {
                depth--
            }
        }

        fun parseExpression(): BigDecimal = withDepth { parseAdditive() }

        private fun parseAdditive(): BigDecimal {
            var left = parseMultiplicative().value
            while (true) {
                val op = peek()
                if (op !is Token.Plus && op !is Token.Minus) break
                consume()
                val rhs = parseMultiplicative()
                left = if (rhs.isDirectPercent) {
                    val delta = left.multiply(rhs.value, MC)
                    if (op is Token.Plus) left.add(delta, MC) else left.subtract(delta, MC)
                } else {
                    if (op is Token.Plus) left.add(rhs.value, MC) else left.subtract(rhs.value, MC)
                }
            }
            return left
        }

        private fun parseMultiplicative(): TermValue {
            var term = parseUnary()
            while (true) {
                val op = peek()
                if (op !is Token.Mul && op !is Token.Div) break
                consume()
                val rhs = parseUnary()
                val combined = if (op is Token.Mul) {
                    term.value.multiply(rhs.value, MC)
                } else {
                    if (rhs.value.compareTo(BigDecimal.ZERO) == 0) {
                        throw EvalException(ErrorReason.DIVISION_BY_ZERO, "Division by zero")
                    }
                    term.value.divide(rhs.value, MC)
                }
                term = TermValue(combined, isDirectPercent = false)
            }
            return term
        }

        private fun parseUnary(): TermValue {
            return when (peek()) {
                is Token.Plus -> {
                    consume()
                    parseUnary()
                }
                is Token.Minus -> {
                    consume()
                    val inner = parseUnary()
                    TermValue(inner.value.negate(), isDirectPercent = inner.isDirectPercent)
                }
                else -> parsePower()
            }
        }

        private fun parsePower(): TermValue {
            val baseTerm = parsePostfix()
            if (peek() is Token.Pow) {
                consume()
                val expTerm = parseUnary()
                return TermValue(computePower(baseTerm.value, expTerm.value), isDirectPercent = false)
            }
            return baseTerm
        }

        private fun parsePostfix(): TermValue {
            var value = parsePrimary()
            var directPercent = false
            while (true) {
                when (peek()) {
                    is Token.Percent -> {
                        consume()
                        value = value.divide(ONE_HUNDRED, MC)
                        directPercent = true
                    }
                    is Token.Factorial -> {
                        consume()
                        value = computeFactorial(value)
                        directPercent = false
                    }
                    is Token.Square -> {
                        consume()
                        value = value.multiply(value, MC)
                        directPercent = false
                    }
                    is Token.Cube -> {
                        consume()
                        value = value.multiply(value, MC).multiply(value, MC)
                        directPercent = false
                    }
                    else -> break
                }
            }
            return TermValue(value, isDirectPercent = directPercent)
        }

        private fun parsePrimary(): BigDecimal {
            return when (val token = peek()) {
                is Token.Number -> {
                    consume()
                    token.value
                }
                is Token.Constant -> {
                    consume()
                    token.value
                }
                is Token.LParen -> {
                    consume()
                    val inner = parseExpression()
                    if (peek() !is Token.RParen) {
                        throw EvalException(ErrorReason.SYNTAX, "Missing closing parenthesis")
                    }
                    consume()
                    inner
                }
                is Token.OpenAbs -> {
                    consume()
                    val inner = parseExpression()
                    if (peek() !is Token.CloseAbs) {
                        throw EvalException(ErrorReason.SYNTAX, "Missing closing |")
                    }
                    consume()
                    inner.abs()
                }
                is Token.Function -> {
                    consume()
                    val arg = if (peek() is Token.LParen) {
                        consume()
                        val inner = parseExpression()
                        if (peek() !is Token.RParen) {
                            throw EvalException(ErrorReason.SYNTAX, "Missing closing parenthesis")
                        }
                        consume()
                        inner
                    } else if (!token.requiresParen) {
                        parseUnary().value
                    } else {
                        throw EvalException(ErrorReason.SYNTAX, "Expected '(' after ${token.name}")
                    }
                    evaluateFunction(token.name, arg)
                }
                else -> throw EvalException(ErrorReason.SYNTAX, "Syntax error")
            }
        }

        private fun evaluateFunction(name: String, arg: BigDecimal): BigDecimal {
            return when (name) {
                "abs" -> arg.abs()
                "inv" -> {
                    if (arg.compareTo(BigDecimal.ZERO) == 0) {
                        throw EvalException(ErrorReason.DIVISION_BY_ZERO, "Division by zero")
                    }
                    BigDecimal.ONE.divide(arg, MC)
                }
                "sqrt" -> {
                    if (arg.signum() < 0) {
                        throw EvalException(ErrorReason.DOMAIN_ERROR, "Square root of negative number")
                    }
                    bigDecimalSqrt(arg, MC)
                }
                "cbrt" -> bigDecimalCbrt(arg, MC)
                "ln" -> {
                    if (arg.signum() <= 0) {
                        throw EvalException(ErrorReason.DOMAIN_ERROR, "Logarithm domain error")
                    }
                    val d = arg.toDouble()
                    if (!d.isFinite() || d <= 0.0) {
                        throw EvalException(ErrorReason.OVERFLOW, "Logarithm overflow")
                    }
                    doubleToBigDecimal(ln(d))
                }
                "log" -> {
                    if (arg.signum() <= 0) {
                        throw EvalException(ErrorReason.DOMAIN_ERROR, "Logarithm domain error")
                    }
                    val d = arg.toDouble()
                    if (!d.isFinite() || d <= 0.0) {
                        throw EvalException(ErrorReason.OVERFLOW, "Logarithm overflow")
                    }
                    doubleToBigDecimal(log10(d))
                }
                "sin" -> evalSin(arg)
                "cos" -> evalCos(arg)
                "tan" -> evalTan(arg)
                "asin" -> {
                    if (arg < BigDecimal("-1") || arg > BigDecimal.ONE) {
                        throw EvalException(ErrorReason.DOMAIN_ERROR, "asin domain error")
                    }
                    val r = asin(arg.toDouble().coerceIn(-1.0, 1.0))
                    val out = if (angleMode == AngleMode.DEG) Math.toDegrees(r) else r
                    doubleToBigDecimal(snapTrigOutput(out, snapIntegers = angleMode == AngleMode.DEG))
                }
                "acos" -> {
                    if (arg < BigDecimal("-1") || arg > BigDecimal.ONE) {
                        throw EvalException(ErrorReason.DOMAIN_ERROR, "acos domain error")
                    }
                    val r = acos(arg.toDouble().coerceIn(-1.0, 1.0))
                    val out = if (angleMode == AngleMode.DEG) Math.toDegrees(r) else r
                    doubleToBigDecimal(snapTrigOutput(out, snapIntegers = angleMode == AngleMode.DEG))
                }
                "atan" -> {
                    val d = arg.toDouble()
                    if (d.isNaN()) {
                        throw EvalException(ErrorReason.DOMAIN_ERROR, "atan domain error")
                    }
                    val r = atan(d)
                    val out = if (angleMode == AngleMode.DEG) Math.toDegrees(r) else r
                    doubleToBigDecimal(snapTrigOutput(out, snapIntegers = angleMode == AngleMode.DEG))
                }
                else -> throw EvalException(ErrorReason.SYNTAX, "Unknown function: $name")
            }
        }

        private fun normalizeDegrees(angle: BigDecimal): Double {
            var rem = angle.remainder(ANGLE_360, MC).toDouble()
            if (!rem.isFinite()) {
                throw EvalException(ErrorReason.OVERFLOW, "Angle overflow")
            }
            if (rem < 0.0) rem += 360.0
            if (abs(rem - 360.0) < TRIG_SNAP_EPSILON) rem = 0.0
            return rem
        }

        private fun evalSin(angle: BigDecimal): BigDecimal {
            return if (angleMode == AngleMode.DEG) {
                val deg = normalizeDegrees(angle)
                when {
                    abs(deg) < TRIG_SNAP_EPSILON ||
                        abs(deg - 180.0) < TRIG_SNAP_EPSILON -> BigDecimal.ZERO
                    abs(deg - 90.0) < TRIG_SNAP_EPSILON -> BigDecimal.ONE
                    abs(deg - 270.0) < TRIG_SNAP_EPSILON -> BigDecimal("-1")
                    abs(deg - 30.0) < TRIG_SNAP_EPSILON ||
                        abs(deg - 150.0) < TRIG_SNAP_EPSILON -> BigDecimal("0.5")
                    abs(deg - 210.0) < TRIG_SNAP_EPSILON ||
                        abs(deg - 330.0) < TRIG_SNAP_EPSILON -> BigDecimal("-0.5")
                    else -> doubleToBigDecimal(snapTrigOutput(sin(Math.toRadians(deg)), snapIntegers = false))
                }
            } else {
                val rad = angle.toDouble()
                if (!rad.isFinite()) throw EvalException(ErrorReason.OVERFLOW, "Angle overflow")
                doubleToBigDecimal(snapTrigOutput(sin(rad), snapIntegers = false))
            }
        }

        private fun evalCos(angle: BigDecimal): BigDecimal {
            return if (angleMode == AngleMode.DEG) {
                val deg = normalizeDegrees(angle)
                when {
                    abs(deg - 90.0) < TRIG_SNAP_EPSILON ||
                        abs(deg - 270.0) < TRIG_SNAP_EPSILON -> BigDecimal.ZERO
                    abs(deg) < TRIG_SNAP_EPSILON -> BigDecimal.ONE
                    abs(deg - 180.0) < TRIG_SNAP_EPSILON -> BigDecimal("-1")
                    abs(deg - 60.0) < TRIG_SNAP_EPSILON ||
                        abs(deg - 300.0) < TRIG_SNAP_EPSILON -> BigDecimal("0.5")
                    abs(deg - 120.0) < TRIG_SNAP_EPSILON ||
                        abs(deg - 240.0) < TRIG_SNAP_EPSILON -> BigDecimal("-0.5")
                    else -> doubleToBigDecimal(snapTrigOutput(cos(Math.toRadians(deg)), snapIntegers = false))
                }
            } else {
                val rad = angle.toDouble()
                if (!rad.isFinite()) throw EvalException(ErrorReason.OVERFLOW, "Angle overflow")
                doubleToBigDecimal(snapTrigOutput(cos(rad), snapIntegers = false))
            }
        }

        private fun evalTan(angle: BigDecimal): BigDecimal {
            return if (angleMode == AngleMode.DEG) {
                val deg = normalizeDegrees(angle)
                when {
                    abs(deg - 90.0) < TRIG_SNAP_EPSILON ||
                        abs(deg - 270.0) < TRIG_SNAP_EPSILON -> {
                        throw EvalException(ErrorReason.DOMAIN_ERROR, "tan undefined at $deg°")
                    }
                    abs(deg) < TRIG_SNAP_EPSILON ||
                        abs(deg - 180.0) < TRIG_SNAP_EPSILON -> BigDecimal.ZERO
                    abs(deg - 45.0) < TRIG_SNAP_EPSILON ||
                        abs(deg - 225.0) < TRIG_SNAP_EPSILON -> BigDecimal.ONE
                    abs(deg - 135.0) < TRIG_SNAP_EPSILON ||
                        abs(deg - 315.0) < TRIG_SNAP_EPSILON -> BigDecimal("-1")
                    else -> doubleToBigDecimal(snapTrigOutput(tan(Math.toRadians(deg)), snapIntegers = false))
                }
            } else {
                val rad = angle.toDouble()
                if (!rad.isFinite()) throw EvalException(ErrorReason.OVERFLOW, "Angle overflow")
                if (abs(cos(rad)) < TRIG_SNAP_EPSILON) {
                    throw EvalException(ErrorReason.DOMAIN_ERROR, "tan asymptote")
                }
                doubleToBigDecimal(snapTrigOutput(tan(rad), snapIntegers = false))
            }
        }

        private fun snapTrigOutput(value: Double, snapIntegers: Boolean): Double {
            if (!value.isFinite()) {
                throw EvalException(ErrorReason.OVERFLOW, "Math overflow")
            }
            if (abs(value) < TRIG_SNAP_EPSILON) return 0.0
            if (abs(value - 1.0) < TRIG_SNAP_EPSILON) return 1.0
            if (abs(value + 1.0) < TRIG_SNAP_EPSILON) return -1.0
            if (snapIntegers) {
                val rounded = kotlin.math.round(value)
                if (abs(value - rounded) < TRIG_SNAP_EPSILON) return rounded
            }
            return value
        }

        private fun doubleToBigDecimal(value: Double): BigDecimal {
            if (value.isNaN()) throw EvalException(ErrorReason.DOMAIN_ERROR, "Undefined")
            if (value.isInfinite()) throw EvalException(ErrorReason.OVERFLOW, "Overflow")
            if (value == 0.0) return BigDecimal.ZERO
            return BigDecimal.valueOf(value).round(TRANSCENDENTAL_MC).stripTrailingZeros()
        }

        private fun computePower(base: BigDecimal, exp: BigDecimal): BigDecimal {
            if (exp.compareTo(BigDecimal.ZERO) == 0) return BigDecimal.ONE

            if (base.compareTo(BigDecimal.ZERO) == 0) {
                return if (exp.signum() < 0) {
                    throw EvalException(ErrorReason.DIVISION_BY_ZERO, "0 to negative power")
                } else {
                    BigDecimal.ZERO
                }
            }

            if (base.compareTo(BigDecimal.ONE) == 0) return BigDecimal.ONE

            val cleanExp = exp.stripTrailingZeros()
            if (cleanExp.scale() <= 0) {
                val intExp = try {
                    cleanExp.intValueExact()
                } catch (_: ArithmeticException) {
                    throw EvalException(ErrorReason.OVERFLOW, "Exponent too large")
                }

                if (abs(intExp) > MAX_INT_EXPONENT) {
                    throw EvalException(ErrorReason.OVERFLOW, "Exponent overflow")
                }

                return if (intExp >= 0) {
                    base.pow(intExp, MC)
                } else {
                    val positivePow = base.pow(-intExp, MC)
                    if (positivePow.compareTo(BigDecimal.ZERO) == 0) {
                        throw EvalException(ErrorReason.OVERFLOW, "Power underflow")
                    }
                    BigDecimal.ONE.divide(positivePow, MC)
                }
            }

            if (base.signum() < 0) {
                throw EvalException(ErrorReason.DOMAIN_ERROR, "Negative base with fractional exponent")
            }

            val b = base.toDouble()
            val e = exp.toDouble()
            if (!b.isFinite() || !e.isFinite()) {
                throw EvalException(ErrorReason.OVERFLOW, "Exponent overflow")
            }
            val result = b.pow(e)
            return doubleToBigDecimal(result)
        }

        private fun computeFactorial(value: BigDecimal): BigDecimal {
            val clean = value.stripTrailingZeros()
            if (clean.signum() < 0 || clean.scale() > 0) {
                throw EvalException(ErrorReason.DOMAIN_ERROR, "Factorial requires non-negative integer")
            }
            val n = try {
                clean.intValueExact()
            } catch (_: ArithmeticException) {
                throw EvalException(ErrorReason.OVERFLOW, "Factorial overflow")
            }
            if (n > MAX_FACTORIAL) {
                throw EvalException(ErrorReason.OVERFLOW, "Factorial overflow (max $MAX_FACTORIAL)")
            }
            var acc = BigDecimal.ONE
            for (k in 2..n) {
                acc = acc.multiply(BigDecimal.valueOf(k.toLong()), MC)
            }
            return acc
        }

        private fun bigDecimalSqrt(x: BigDecimal, mc: MathContext): BigDecimal {
            if (x.compareTo(BigDecimal.ZERO) == 0) return BigDecimal.ZERO
            val d = x.toDouble()
            var y = if (d.isFinite() && d > 0.0) {
                BigDecimal.valueOf(sqrt(d))
            } else {
                val intDigits = x.precision() - x.scale()
                BigDecimal.ONE.movePointRight(intDigits / 2)
            }
            if (y.compareTo(BigDecimal.ZERO) == 0) y = BigDecimal.ONE

            repeat(40) {
                val next = y.add(x.divide(y, mc), mc).divide(TWO, mc)
                if (next.subtract(y, mc).abs() <= SQRT_EPSILON) {
                    return next.stripTrailingZeros()
                }
                y = next
            }
            return y.stripTrailingZeros()
        }

        private fun bigDecimalCbrt(x: BigDecimal, mc: MathContext): BigDecimal {
            if (x.compareTo(BigDecimal.ZERO) == 0) return BigDecimal.ZERO
            val negative = x.signum() < 0
            val absX = x.abs()
            val d = absX.toDouble()
            var y = if (d.isFinite() && d > 0.0) {
                BigDecimal.valueOf(cbrt(d))
            } else {
                val intDigits = absX.precision() - absX.scale()
                BigDecimal.ONE.movePointRight(intDigits / 3)
            }
            if (y.compareTo(BigDecimal.ZERO) == 0) y = BigDecimal.ONE

            repeat(40) {
                val ySq = y.multiply(y, mc)
                val next = y.multiply(TWO, mc).add(absX.divide(ySq, mc), mc).divide(THREE, mc)
                if (next.subtract(y, mc).abs() <= SQRT_EPSILON) {
                    val signed = if (negative) next.negate() else next
                    return snapNearInteger(signed)
                }
                y = next
            }
            val signed = if (negative) y.negate() else y
            return snapNearInteger(signed)
        }

        private fun snapNearInteger(value: BigDecimal): BigDecimal {
            val rounded = value.setScale(0, RoundingMode.HALF_UP)
            return if (value.subtract(rounded, MC).abs() <= SQRT_EPSILON) {
                rounded
            } else {
                value.stripTrailingZeros()
            }
        }
    }

    private class EvalException(
        val reason: ErrorReason,
        message: String
    ) : RuntimeException(message)
}
