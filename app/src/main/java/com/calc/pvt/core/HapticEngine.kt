package com.calc.pvt.core

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View

/**
 * Centralized linear-motor haptic feedback engine.
 * Reads [PreferencesStore.hapticsEnabled] live on every call (never stale cached)
 * and uses [HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING] with zero extra permissions.
 */
object HapticEngine {

    enum class HapticAction {
        DIGIT,
        OPERATOR,
        CONFIRM,
        CLEAR_DELETE,
        REJECT,
        TICK
    }

    fun click(view: View) = dispatch(view, HapticAction.DIGIT)

    fun action(view: View) = dispatch(view, HapticAction.OPERATOR)

    fun confirm(view: View) = dispatch(view, HapticAction.CONFIRM)

    fun clearDelete(view: View) = dispatch(view, HapticAction.CLEAR_DELETE)

    fun reject(view: View) = dispatch(view, HapticAction.REJECT)

    fun tick(view: View) = dispatch(view, HapticAction.TICK)

    fun dispatch(view: View, action: HapticAction) {
        val prefs = PreferencesStore.getInstance(view.context)
        if (!shouldFire(prefs)) return
        view.isHapticFeedbackEnabled = true
        val constant = resolveFeedbackConstant(action, Build.VERSION.SDK_INT)
        view.performHapticFeedback(constant, HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING)
    }

    internal fun shouldFire(prefs: PreferencesStore): Boolean = prefs.hapticsEnabled

    internal fun resolveFeedbackConstant(action: HapticAction, sdkInt: Int): Int {
        return when (action) {
            HapticAction.DIGIT -> HapticFeedbackConstants.CONTEXT_CLICK
            HapticAction.OPERATOR -> HapticFeedbackConstants.VIRTUAL_KEY
            HapticAction.CONFIRM -> {
                if (sdkInt >= Build.VERSION_CODES.R) {
                    HapticFeedbackConstants.CONFIRM
                } else {
                    HapticFeedbackConstants.CONTEXT_CLICK
                }
            }
            HapticAction.CLEAR_DELETE -> {
                if (sdkInt >= Build.VERSION_CODES.R) {
                    HapticFeedbackConstants.GESTURE_END
                } else {
                    HapticFeedbackConstants.LONG_PRESS
                }
            }
            HapticAction.REJECT -> {
                if (sdkInt >= Build.VERSION_CODES.R) {
                    HapticFeedbackConstants.REJECT
                } else {
                    HapticFeedbackConstants.LONG_PRESS
                }
            }
            HapticAction.TICK -> HapticFeedbackConstants.CLOCK_TICK
        }
    }
}
