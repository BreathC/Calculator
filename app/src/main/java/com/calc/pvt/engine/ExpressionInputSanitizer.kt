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
                    out.append('+')
                    i++
                }
                ch == '-' || ch == '−' || ch == '–' || ch == '—' -> {
                    inNumberWithDot = false
                    out.append('−')
                    i++
                }
                ch == '*' || ch == '×' || ch == '·' -> {
                    inNumberWithDot = false
                    out.append('×')
                    i++
                }
                ch == '/' || ch == '÷' || ch == '∕' -> {
                    inNumberWithDot = false
                    out.append('÷')
                    i++
                }
                ch == '%' || ch == '^' || ch == '(' || ch == ')' ||
                    ch == '|' || ch == '!' || ch == '²' || ch == '³' ||
                    ch == 'π' || ch == '√' || ch == '∛' -> {
                    inNumberWithDot = false
                    out.append(ch)
                    i++
                }
                ch == '[' || ch == '{' -> {
                    inNumberWithDot = false
                    out.append('(')
                    i++
                }
                ch == ']' || ch == '}' -> {
                    inNumberWithDot = false
                    out.append(')')
                    i++
                }
                ch == 'E' && isScientificExponentStart(bounded, i, out) -> {
                    inNumberWithDot = false
                    out.append('E')
                    i++
                    if (i < bounded.length && (bounded[i] == '+' || bounded[i] == '-' || bounded[i] == '−')) {
                        out.append(if (bounded[i] == '−') '-' else bounded[i])
                        i++
                    }
                }
                ch.isLetter() -> {
                    inNumberWithDot = false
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
                    // Preserve number continuity across thousand separators like 1,250.50
                    i++
                }
                // Strip spaces, currency symbols, '=' and any unsafe characters
                else -> {
                    inNumberWithDot = false
                    i++
                }
            }
        }

        return out.toString()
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
