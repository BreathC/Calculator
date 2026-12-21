package com.calc.pvt.core

import android.app.Activity
import android.view.Window
import android.view.WindowManager

/**
 * Applies or clears [WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON] consistently across
 * Activities and [com.calc.pvt.overlay.FloatingOverlayService] based on [PreferencesStore.keepScreenOn].
 */
object ScreenWakeHelper {

    fun apply(activity: Activity) {
        val window = activity.window ?: return
        val enabled = isEnabled(PreferencesStore.getInstance(activity))
        applyToWindow(window, enabled)
    }

    fun isEnabled(prefs: PreferencesStore): Boolean = prefs.keepScreenOn

    fun applyToWindow(window: Window, enabled: Boolean) {
        if (enabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    fun applyToOverlayParams(
        params: WindowManager.LayoutParams,
        keepScreenOn: Boolean
    ): Boolean {
        val before = params.flags
        if (keepScreenOn) {
            params.flags = params.flags or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        } else {
            params.flags = params.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON.inv()
        }
        return params.flags != before
    }
}
