package com.calc.pvt.engine

/**
 * Pure helper detecting the exact creator signature trigger without interfering with
 * normal arithmetic or saving signature triggers to history.
 */
object BrandSignatureHelper {

    const val TRIGGER_CODE = "2732842"
    const val SIGNATURE_TEXT = "Powered by BreathC"

    sealed class CheckResult {
        data class SignatureMatch(
            val message: String = SIGNATURE_TEXT,
            val saveToHistory: Boolean = false
        ) : CheckResult()

        data object NoMatch : CheckResult()
    }

    fun checkOnEquals(rawExpression: String, isCleanInput: Boolean = true): CheckResult {
        return if (isCleanInput && rawExpression == TRIGGER_CODE) {
            CheckResult.SignatureMatch(
                message = SIGNATURE_TEXT,
                saveToHistory = false
            )
        } else {
            CheckResult.NoMatch
        }
    }
}
