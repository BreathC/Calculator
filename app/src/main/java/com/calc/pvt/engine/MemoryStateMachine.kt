package com.calc.pvt.engine

import com.calc.pvt.core.PreferencesStore
import java.math.BigDecimal

/**
 * Pure-Kotlin state machine governing smart MC / MR / M+ / M- behavior:
 * - Requires explicit stored memory (`hasMemoryValue == true`) before MC or MR can activate
 * - Ignores blank, incomplete, or error display expressions on M+ / M-
 * - Prevents accidental consecutive MR chaining (`0×0×0` / `val×val`)
 */
object MemoryStateMachine {

    sealed class RecallResult {
        data object Ignored : RecallResult()
        data class Applied(
            val newExpression: String,
            val justCommittedResult: Boolean = false,
            val lastActionWasMemoryRecall: Boolean = true
        ) : RecallResult()
    }

    fun evaluateOperandForMemory(
        rawExpression: String,
        angleMode: AngleMode,
        isSignatureShown: Boolean
    ): BigDecimal? {
        if (rawExpression.isBlank() || isSignatureShown) return null
        return when (val eval = CalculatorEngine.evaluate(rawExpression, angleMode, isLivePreview = false)) {
            is EvalResult.Success -> eval.value
            EvalResult.Empty, is EvalResult.Error -> null
        }
    }

    fun applyMemoryAdd(prefs: PreferencesStore, operand: BigDecimal?): Boolean {
        if (operand == null) return false
        val updated = if (prefs.hasMemoryValue) {
            parseMemoryDecimal(prefs.memoryValue).add(operand)
        } else {
            operand
        }
        prefs.memoryValue = normalizeMemoryString(updated)
        prefs.hasMemoryValue = true
        return true
    }

    fun applyMemorySubtract(prefs: PreferencesStore, operand: BigDecimal?): Boolean {
        if (operand == null) return false
        val updated = if (prefs.hasMemoryValue) {
            parseMemoryDecimal(prefs.memoryValue).subtract(operand)
        } else {
            operand.negate()
        }
        prefs.memoryValue = normalizeMemoryString(updated)
        prefs.hasMemoryValue = true
        return true
    }

    fun applyMemoryClear(prefs: PreferencesStore): Boolean {
        if (!prefs.hasMemoryValue) return false
        prefs.memoryValue = "0"
        prefs.hasMemoryValue = false
        return true
    }

    fun recallMemory(
        prefs: PreferencesStore,
        rawExpression: String,
        isErrorState: Boolean,
        justCommittedResult: Boolean,
        lastActionWasMemoryRecall: Boolean
    ): RecallResult {
        if (!prefs.hasMemoryValue) return RecallResult.Ignored
        if (lastActionWasMemoryRecall) return RecallResult.Ignored

        val memDecimal = parseMemoryDecimal(prefs.memoryValue)
        val memToken = normalizeMemoryString(memDecimal).replace('-', '−')

        // Case 1: Empty, "0", error state, or post-'=' result -> Replace cleanly
        if (rawExpression.isEmpty() || rawExpression == "0" || isErrorState || justCommittedResult) {
            return RecallResult.Applied(memToken)
        }

        // Case 2: Ends with binary operator or '(' / '|' -> Append cleanly
        val last = rawExpression.last()
        if (last == '+' || last == '−' || last == '×' || last == '÷' || last == '^' || last == '(' || last == '|') {
            val appendToken = if (memDecimal.signum() < 0 && last != '(' && last != '|') {
                "($memToken)"
            } else {
                memToken
            }
            return RecallResult.Applied(rawExpression + appendToken)
        }

        // Case 3: Already ends with a digit/value/postfix token -> Ignore duplicate/chained MR tap
        return RecallResult.Ignored
    }

    fun parseMemoryDecimal(raw: String?): BigDecimal {
        val cleaned = raw?.trim()?.replace('−', '-') ?: return BigDecimal.ZERO
        if (cleaned.isEmpty()) return BigDecimal.ZERO
        return try {
            cleaned.toBigDecimal()
        } catch (_: NumberFormatException) {
            BigDecimal.ZERO
        }
    }

    private fun normalizeMemoryString(value: BigDecimal): String {
        if (value.compareTo(BigDecimal.ZERO) == 0) return "0"
        val stripped = value.stripTrailingZeros()
        return if (stripped.compareTo(BigDecimal.ZERO) == 0) "0" else stripped.toPlainString()
    }
}
