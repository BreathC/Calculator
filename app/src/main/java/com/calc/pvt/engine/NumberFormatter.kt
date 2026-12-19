package com.calc.pvt.engine

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * Pure-Kotlin formatter supporting International (`1,000,000.5`) and Indian (`10,00,000.5`)
 * digit grouping, configurable decimal precision with trailing-zero stripping, and clean
 * scientific notation for `|x| >= 1e15` or `0 < |x| < 1e-9`.
 */
object NumberFormatter {

    private val SCIENTIFIC_HIGH = BigDecimal("1e15")
    private val SCIENTIFIC_LOW = BigDecimal("1e-9")

    private const val MIN_PRECISION = 1
    private const val MAX_PRECISION = 15
    private const val DEFAULT_PRECISION = 10

    fun format(
        value: BigDecimal,
        indianGrouping: Boolean = false,
        decimalPrecision: Int = DEFAULT_PRECISION
    ): String {
        val precision = decimalPrecision.coerceIn(MIN_PRECISION, MAX_PRECISION)
        if (value.compareTo(BigDecimal.ZERO) == 0) return "0"

        val absVal = value.abs()
        val useScientific = absVal >= SCIENTIFIC_HIGH || absVal < SCIENTIFIC_LOW

        return if (useScientific) {
            formatScientific(value, precision)
        } else {
            formatStandard(value, indianGrouping, precision)
        }
    }

    private fun formatStandard(
        value: BigDecimal,
        indianGrouping: Boolean,
        decimalPrecision: Int
    ): String {
        val rounded = value.setScale(decimalPrecision, RoundingMode.HALF_UP).stripTrailingZeros()
        if (rounded.compareTo(BigDecimal.ZERO) == 0) return "0"

        val negative = rounded.signum() < 0
        val plain = rounded.abs().toPlainString()
        val dotIndex = plain.indexOf('.')
        val intPart = if (dotIndex >= 0) plain.substring(0, dotIndex) else plain
        val fracPart = if (dotIndex >= 0) plain.substring(dotIndex + 1) else ""

        val groupedInt = groupIntegerDigits(intPart, indianGrouping)
        val signPrefix = if (negative) "-" else ""
        return if (fracPart.isEmpty()) {
            "$signPrefix$groupedInt"
        } else {
            "$signPrefix$groupedInt.$fracPart"
        }
    }

    private fun formatScientific(value: BigDecimal, decimalPrecision: Int): String {
        val significantDigits = (decimalPrecision + 1).coerceIn(2, MAX_PRECISION + 1)
        val rounded = value.round(MathContext(significantDigits, RoundingMode.HALF_UP))
        if (rounded.compareTo(BigDecimal.ZERO) == 0) return "0"

        val negative = rounded.signum() < 0
        val absRounded = rounded.abs()
        val digits = absRounded.unscaledValue().toString()
        val exponent = digits.length - 1 - absRounded.scale()

        val firstDigit = digits[0]
        val fracDigits = digits.substring(1).trimEnd('0')
        val mantissa = if (fracDigits.isEmpty()) {
            firstDigit.toString()
        } else {
            "$firstDigit.$fracDigits"
        }

        val signPrefix = if (negative) "-" else ""
        return "${signPrefix}${mantissa}E$exponent"
    }

    fun groupIntegerDigits(digits: String, indianGrouping: Boolean): String {
        if (digits.length <= 3) return digits

        val sb = StringBuilder(digits.length + digits.length / 2)
        val lastThreeStart = digits.length - 3
        val head = digits.substring(0, lastThreeStart)
        val tail = digits.substring(lastThreeStart)

        if (indianGrouping) {
            var i = 0
            val rem = head.length % 2
            if (rem == 1) {
                sb.append(head[0])
                i = 1
                if (i < head.length) sb.append(',')
            }
            while (i < head.length) {
                sb.append(head[i])
                sb.append(head[i + 1])
                i += 2
                if (i < head.length) sb.append(',')
            }
        } else {
            var i = 0
            val rem = head.length % 3
            if (rem > 0) {
                sb.append(head, 0, rem)
                i = rem
                if (i < head.length) sb.append(',')
            }
            while (i < head.length) {
                sb.append(head, i, i + 3)
                i += 3
                if (i < head.length) sb.append(',')
            }
        }

        sb.append(',').append(tail)
        return sb.toString()
    }

    /**
     * Applies Indian or International digit grouping to standalone integer parts inside an
     * expression string (leaving decimal fractions and `E` scientific exponents untouched).
     */
    fun formatExpressionNumbers(expression: String, indianGrouping: Boolean): String {
        if (expression.isEmpty()) return ""
        val out = StringBuilder(expression.length + 8)
        var i = 0
        while (i < expression.length) {
            val ch = expression[i]
            if (ch in '0'..'9') {
                val start = i
                while (i < expression.length && expression[i] in '0'..'9') {
                    i++
                }
                val intDigits = expression.substring(start, i)
                val precededByDotOrExp = start > 0 && (expression[start - 1] == '.' ||
                    expression[start - 1] == 'E' ||
                    (start > 1 && expression[start - 2] == 'E' &&
                        (expression[start - 1] == '+' || expression[start - 1] == '-' || expression[start - 1] == '−')))
                if (precededByDotOrExp) {
                    out.append(intDigits)
                } else {
                    out.append(groupIntegerDigits(intDigits, indianGrouping))
                }
            } else {
                out.append(ch)
                i++
            }
        }
        return out.toString()
    }
}
