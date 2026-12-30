package com.calc.pvt.engine

/**
 * Sanitizes pasted, shared, or Select-to-Calculate external text into safe calculator syntax.
 */
object ExpressionInputSanitizer {

    private const val MAX_INPUT_LENGTH = 512

    private val ALLOWED_FUNCTIONS = setOf(
        "asin", "acos", "atan",
        "arcsin", "arccos", "arctan",
        "sin", "cos", "tan",
        "sqrt", "cbrt",
        "log", "ln",
        "abs", "inv"
    )

    fun sanitize(raw: String?): String {
        if (raw.isNullOrEmpty()) return ""

        val bounded = if (raw.length > MAX_INPUT_LENGTH) raw.substring(0, MAX_INPUT_LENGTH) else raw
        val out = StringBuilder(bounded.length)
        var i = 0
        var inNumberWithDot = false
        var inNumberHasComma = false

        while (i < bounded.length) {
            val ch = bounded[i]
            when {
                ch in '0'..'9' -> {
                    out.append(ch)
                    i++
                }
                ch in '\uFF10'..'\uFF19' -> {
                    out.append(('0'.code + (ch.code - '\uFF10'.code)).toChar())
                    i++
                }
                ch == '.' -> {
                    val prevIsDigit = i > 0 && isAsciiOrFullWidthDigit(bounded[i - 1])
                    val nextIsDigit = i + 1 < bounded.length && isAsciiOrFullWidthDigit(bounded[i + 1])
                    if ((prevIsDigit || nextIsDigit) && !inNumberWithDot) {
                        out.append('.')
                        inNumberWithDot = true
                    }
                    i++
                }
                ch == '+' -> {
                    inNumberWithDot = false
                    inNumberHasComma = false
                    out.append('+')
                    i++
                }
                ch == '-' || ch == '−' || ch == '–' || ch == '—' -> {
                    inNumberWithDot = false
                    inNumberHasComma = false
                    out.append('−')
                    i++
                }
                ch == '*' || ch == '×' || ch == '·' -> {
                    inNumberWithDot = false
                    inNumberHasComma = false
                    out.append('×')
                    i++
                }
                ch == '/' || ch == '÷' || ch == '∕' -> {
                    inNumberWithDot = false
                    inNumberHasComma = false
                    out.append('÷')
                    i++
                }
                ch == '%' || ch == '^' || ch == '(' || ch == ')' ||
                    ch == '|' || ch == '!' || ch == '²' || ch == '³' ||
                    ch == 'π' || ch == '√' || ch == '∛' -> {
                    inNumberWithDot = false
                    inNumberHasComma = false
                    out.append(ch)
                    i++
                }
                ch == '[' || ch == '{' -> {
                    inNumberWithDot = false
                    inNumberHasComma = false
                    out.append('(')
                    i++
                }
                ch == ']' || ch == '}' -> {
                    inNumberWithDot = false
                    inNumberHasComma = false
                    out.append(')')
                    i++
                }
                ch == 'E' && isScientificExponentStart(bounded, i, out) -> {
                    inNumberWithDot = false
                    inNumberHasComma = false
                    out.append('E')
                    i++
                    if (i < bounded.length && (bounded[i] == '+' || bounded[i] == '-' || bounded[i] == '−')) {
                        out.append(if (bounded[i] == '−') '-' else bounded[i])
                        i++
                    }
                }
                ch.isLetter() -> {
                    inNumberWithDot = false
                    inNumberHasComma = false
                    val start = i
                    while (i < bounded.length && bounded[i].isLetter()) {
                        i++
                    }
                    val word = bounded.substring(start, i).lowercase()
                    when {
                        word == "pi" -> out.append('π')
                        word == "e" -> out.append('e')
                        word in ALLOWED_FUNCTIONS -> out.append(word)
                        else -> Unit // Strip currency codes (USD, INR, Rs) and unsafe text
                    }
                }
                ch == ',' -> {
                    // Treat single comma not followed by 3 digits (and with no dot/prior comma) as decimal separator
                    if (!inNumberWithDot && !inNumberHasComma && isDecimalComma(bounded, i)) {
                        out.append('.')
                        inNumberWithDot = true
                    } else {
                        inNumberHasComma = true
                    }
                    i++
                }
                // Strip spaces, currency symbols, '=' and any unsafe characters
                else -> {
                    inNumberWithDot = false
                    inNumberHasComma = false
                    i++
                }
            }
        }

        return out.toString()
    }

    /**
     * Normalizes a single numeric field string: preserves Indian/International thousand commas
     * while converting a lone comma-decimal (e.g., "12,5" or "12,50") into "12.5" / "12.50".
     */
    fun normalizeDecimalText(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || !trimmed.contains(',')) return trimmed
        if (trimmed.contains('.')) return trimmed.replace(",", "")
        val firstComma = trimmed.indexOf(',')
        val lastComma = trimmed.lastIndexOf(',')
        if (firstComma != lastComma) return trimmed.replace(",", "")
        val before = trimmed.substring(0, firstComma).removePrefix("-").removePrefix("+")
        val after = trimmed.substring(firstComma + 1)
        val digitsOnly = before.isNotEmpty() && before.all { it in '0'..'9' } &&
            after.isNotEmpty() && after.all { it in '0'..'9' }
        return if (digitsOnly && after.length != 3) {
            trimmed.replace(',', '.')
        } else {
            trimmed.replace(",", "")
        }
    }

    private fun isDecimalComma(input: String, commaIndex: Int): Boolean {
        if (commaIndex == 0 || !isAsciiOrFullWidthDigit(input[commaIndex - 1])) return false
        var j = commaIndex + 1
        var digitRun = 0
        while (j < input.length && isAsciiOrFullWidthDigit(input[j])) {
            digitRun++
            j++
        }
        if (digitRun == 0 || digitRun == 3) return false
        if (j < input.length && (input[j] == '.' || input[j] == ',')) return false
        return true
    }

    private fun isAsciiOrFullWidthDigit(ch: Char): Boolean {
        return ch in '0'..'9' || ch in '\uFF10'..'\uFF19'
    }

    private fun isScientificExponentStart(input: String, index: Int, out: StringBuilder): Boolean {
        if (out.isEmpty() || out.last() !in '0'..'9') return false
        var j = index + 1
        if (j < input.length && (input[j] == '+' || input[j] == '-' || input[j] == '−')) {
            j++
        }
        return j < input.length && input[j] in '0'..'9'
    }
}
