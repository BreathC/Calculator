package com.calc.pvt.engine

/**
 * Pure-Kotlin expression editing rules for digits, decimal guards, operators,
 * percentage, and smart multi-character token deletion on backspace.
 */
object ExpressionEditor {

    private val FUNCTION_TOKENS = listOf(
        "arcsin(", "arccos(", "arctan(",
        "asin(", "acos(", "atan(",
        "sqrt(", "cbrt(",
        "sin(", "cos(", "tan(",
        "log(", "ln(",
        "abs(", "inv("
    )

    fun appendDigit(expr: String, digit: String, justCommittedResult: Boolean): String {
        val base = if (justCommittedResult) "" else expr
        if (digit == "00") {
            return if (base.isEmpty() || endsWithOperatorOrOpen(base)) {
                "${base}0"
            } else if (currentNumericSegment(base) == "0") {
                base
            } else {
                "${base}00"
            }
        }

        val seg = currentNumericSegment(base)
        return if (seg == "0") {
            base.dropLast(1) + digit
        } else {
            base + digit
        }
    }

    fun appendDecimal(expr: String, justCommittedResult: Boolean): String {
        val base = if (justCommittedResult) "" else expr
        if (base.isEmpty() || endsWithOperatorOrOpen(base)) {
            return "${base}0."
        }
        val seg = currentNumericSegment(base)
        if (seg.contains('.')) {
            return base
        }
        val last = base.last()
        return if (last == ')' || last == '|' || last == '%' || last == '!' ||
            last == '²' || last == '³' || last == 'π' || last == 'e'
        ) {
            "${base}0."
        } else {
            "$base."
        }
    }

    fun appendOperator(expr: String, op: String): String {
        if (expr.isEmpty()) {
            return if (op == "−") "−" else ""
        }
        val last = expr.last()
        if (last == '(' || last == '|') {
            return if (op == "−") "$expr−" else expr
        }
        if (expr == "−") {
            return if (op == "−") expr else ""
        }

        if (last == '+' || last == '−' || last == '×' || last == '÷' || last == '^') {
            if (op == "−" && (last == '×' || last == '÷' || last == '^')) {
                return "$expr−"
            }
            // Replace chained trailing unary '−' + preceding binary op when tapping +, ×, ÷
            if (last == '−' && expr.length >= 2) {
                val prev = expr[expr.length - 2]
                if (prev == '×' || prev == '÷' || prev == '^' || prev == '(') {
                    if (prev == '(') return expr
                    return expr.dropLast(2) + op
                }
            }
            return expr.dropLast(1) + op
        }

        return expr + op
    }

    fun appendPercent(expr: String): String {
        if (expr.isEmpty()) return ""
        val last = expr.last()
        return if (last in '0'..'9' || last == ')' || last == '|' ||
            last == '%' || last == '!' || last == '²' || last == '³' ||
            last == 'π' || last == 'e'
        ) {
            "$expr%"
        } else {
            expr
        }
    }

    fun backspace(expr: String): String {
        if (expr.isEmpty()) return ""
        for (fn in FUNCTION_TOKENS) {
            if (expr.endsWith(fn)) {
                return expr.dropLast(fn.length)
            }
        }
        return expr.dropLast(1)
    }

    private fun currentNumericSegment(expr: String): String {
        if (expr.isEmpty()) return ""
        var i = expr.length - 1
        while (i >= 0 && (expr[i] in '0'..'9' || expr[i] == '.')) {
            i--
        }
        return expr.substring(i + 1)
    }

    private fun endsWithOperatorOrOpen(expr: String): Boolean {
        if (expr.isEmpty()) return true
        return when (expr.last()) {
            '+', '−', '×', '÷', '^', '(', '|' -> true
            else -> false
        }
    }
}
