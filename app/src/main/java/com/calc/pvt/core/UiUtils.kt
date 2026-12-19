package com.calc.pvt.core

import android.app.Activity
import android.content.Context
import android.os.Build
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlin.math.roundToInt

/**
 * Shared UI helpers for haptics, safe IME dismissal, dp conversions, and WindowInsets handling.
 */
object UiUtils {

    fun dpToPx(context: Context, dp: Float): Int = dpToPxF(context, dp).roundToInt()

    fun dpToPxF(context: Context, dp: Float): Float {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            dp,
            context.resources.displayMetrics
        )
    }

    fun performHaptic(
        view: View,
        feedbackConstant: Int = HapticFeedbackConstants.KEYBOARD_TAP
    ) {
        if (PreferencesStore.getInstance(view.context).hapticsEnabled) {
            view.performHapticFeedback(feedbackConstant)
        }
    }

    fun performConfirmHaptic(view: View) {
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.KEYBOARD_TAP
        }
        performHaptic(view, constant)
    }

    fun hideIme(view: View) {
        val imm = view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        view.windowToken?.let { token ->
            imm?.hideSoftInputFromWindow(token, 0)
        }
        view.clearFocus()
    }

    fun hideIme(activity: Activity) {
        val targetView = activity.currentFocus ?: activity.window?.decorView ?: return
        val window = activity.window
        if (window != null) {
            WindowCompat.getInsetsController(window, targetView)
                .hide(WindowInsetsCompat.Type.ime())
        }
        hideIme(targetView)
    }

    fun hideImeAndFinish(activity: Activity) {
        hideIme(activity)
        activity.finish()
    }

    fun configureObsidianSystemBars(activity: Activity) {
        val window = activity.window ?: return
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller: WindowInsetsControllerCompat =
            WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = false
    }

    fun applyKeepScreenOn(activity: Activity, enabled: Boolean) {
        val window = activity.window ?: return
        if (enabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    /**
     * Applies system bar + display cutout insets onto [target] padding without cumulative growth
     * across repeated inset dispatches.
     */
    fun applySystemBarInsets(
        target: View,
        applyLeft: Boolean = true,
        applyTop: Boolean = true,
        applyRight: Boolean = true,
        applyBottom: Boolean = true,
        includeIme: Boolean = false,
        onInsetsApplied: ((left: Int, top: Int, right: Int, bottom: Int) -> Unit)? = null
    ) {
        val initialLeft = target.paddingLeft
        val initialTop = target.paddingTop
        val initialRight = target.paddingRight
        val initialBottom = target.paddingBottom

        val typeMask = if (includeIme) {
            WindowInsetsCompat.Type.systemBars() or
                WindowInsetsCompat.Type.displayCutout() or
                WindowInsetsCompat.Type.ime()
        } else {
            WindowInsetsCompat.Type.systemBars() or
                WindowInsetsCompat.Type.displayCutout()
        }

        ViewCompat.setOnApplyWindowInsetsListener(target) { view, windowInsets ->
            val bars = windowInsets.getInsets(typeMask)
            view.setPadding(
                initialLeft + if (applyLeft) bars.left else 0,
                initialTop + if (applyTop) bars.top else 0,
                initialRight + if (applyRight) bars.right else 0,
                initialBottom + if (applyBottom) bars.bottom else 0
            )
            onInsetsApplied?.invoke(bars.left, bars.top, bars.right, bars.bottom)
            windowInsets
        }

        if (target.isAttachedToWindow) {
            ViewCompat.requestApplyInsets(target)
        } else {
            target.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    v.removeOnAttachStateChangeListener(this)
                    ViewCompat.requestApplyInsets(v)
                }

                override fun onViewDetachedFromWindow(v: View) = Unit
            })
        }
    }
}
