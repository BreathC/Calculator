package com.calc.pvt.engine

import com.calc.pvt.security.InternalVaultCodec

/**
 * Pure helper detecting the exact creator signature trigger without interfering with
 * normal arithmetic or saving signature triggers to history.
 */
object BrandSignatureHelper {

    val TRIGGER_CODE: String
        get() = InternalVaultCodec.signatureTrigger()

    val SIGNATURE_TEXT: String
        get() = InternalVaultCodec.signatureText()

    sealed class CheckResult {
        data class SignatureMatch(
            val message: String = InternalVaultCodec.signatureText(),
            val saveToHistory: Boolean = false
        ) : CheckResult()

        data object NoMatch : CheckResult()
    }

    fun checkOnEquals(rawExpression: String, isCleanInput: Boolean = true): CheckResult {
        return if (isCleanInput && InternalVaultCodec.matchesSignatureTrigger(rawExpression)) {
            CheckResult.SignatureMatch(
                message = InternalVaultCodec.signatureText(),
                saveToHistory = false
            )
        } else {
            CheckResult.NoMatch
        }
    }
}
