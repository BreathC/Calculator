package com.calc.pvt.core

import android.content.Context
import android.content.SharedPreferences

/**
 * Single typed wrapper around [SharedPreferences].
 * All mutations strictly use non-blocking [SharedPreferences.Editor.apply] and never call commit().
 */
class PreferencesStore internal constructor(private val prefs: SharedPreferences) {

    var hapticsEnabled: Boolean
        get() = prefs.getBoolean(KEY_HAPTICS_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_HAPTICS_ENABLED, value).apply()

    var indianGrouping: Boolean
        get() = prefs.getBoolean(KEY_INDIAN_GROUPING, false)
        set(value) = prefs.edit().putBoolean(KEY_INDIAN_GROUPING, value).apply()

    var decimalPrecision: Int
        get() = prefs.getInt(KEY_DECIMAL_PRECISION, DEFAULT_PRECISION)
            .coerceIn(MIN_PRECISION, MAX_PRECISION)
        set(value) = prefs.edit()
            .putInt(KEY_DECIMAL_PRECISION, value.coerceIn(MIN_PRECISION, MAX_PRECISION))
            .apply()

    var defaultAngleMode: String
        get() = when (prefs.getString(KEY_DEFAULT_ANGLE_MODE, ANGLE_DEG)) {
            ANGLE_RAD -> ANGLE_RAD
            else -> ANGLE_DEG
        }
        set(value) {
            val normalized = if (value == ANGLE_RAD) ANGLE_RAD else ANGLE_DEG
            prefs.edit().putString(KEY_DEFAULT_ANGLE_MODE, normalized).apply()
        }

    var keepScreenOn: Boolean
        get() = prefs.getBoolean(KEY_KEEP_SCREEN_ON, false)
        set(value) = prefs.edit().putBoolean(KEY_KEEP_SCREEN_ON, value).apply()

    var floatingOpacity: Float
        get() = prefs.getFloat(KEY_FLOATING_OPACITY, DEFAULT_FLOATING_OPACITY)
            .coerceIn(MIN_FLOATING_OPACITY, MAX_FLOATING_OPACITY)
        set(value) = prefs.edit()
            .putFloat(KEY_FLOATING_OPACITY, value.coerceIn(MIN_FLOATING_OPACITY, MAX_FLOATING_OPACITY))
            .apply()

    var memoryValue: String
        get() = prefs.getString(KEY_MEMORY_VALUE, "0") ?: "0"
        set(value) = prefs.edit().putString(KEY_MEMORY_VALUE, value).apply()

    var hasMemoryValue: Boolean
        get() = prefs.getBoolean(KEY_HAS_MEMORY_VALUE, false)
        set(value) = prefs.edit().putBoolean(KEY_HAS_MEMORY_VALUE, value).apply()

    /**
     * Upgrade/migration guard: if `KEY_HAS_MEMORY_VALUE` is absent on launch, reset legacy
     * memory value to `"0"` and `hasMemoryValue = false` so MC/MR start cleanly disabled.
     */
    fun normalizeLegacyMemoryState() {
        if (!prefs.contains(KEY_HAS_MEMORY_VALUE)) {
            prefs.edit()
                .putBoolean(KEY_HAS_MEMORY_VALUE, false)
                .putString(KEY_MEMORY_VALUE, "0")
                .apply()
        }
    }

    var lastCalcResult: String
        get() = prefs.getString(KEY_LAST_CALC_RESULT, "") ?: ""
        set(value) = prefs.edit().putString(KEY_LAST_CALC_RESULT, value).apply()

    fun registerChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    companion object {
        private const val PREFS_NAME = "calculator_prefs"

        const val KEY_HAPTICS_ENABLED = "haptics_enabled"
        const val KEY_INDIAN_GROUPING = "indian_grouping"
        const val KEY_DECIMAL_PRECISION = "decimal_precision"
        const val KEY_DEFAULT_ANGLE_MODE = "default_angle_mode"
        const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
        const val KEY_FLOATING_OPACITY = "floating_opacity"
        const val KEY_MEMORY_VALUE = "memory_value"
        const val KEY_HAS_MEMORY_VALUE = "has_memory_value"
        const val KEY_LAST_CALC_RESULT = "last_calc_result"

        const val ANGLE_DEG = "DEG"
        const val ANGLE_RAD = "RAD"

        const val MIN_PRECISION = 1
        const val MAX_PRECISION = 15
        const val DEFAULT_PRECISION = 10

        const val MIN_FLOATING_OPACITY = 0.25f
        const val MAX_FLOATING_OPACITY = 1.0f
        const val DEFAULT_FLOATING_OPACITY = 0.95f

        @Volatile
        private var instance: PreferencesStore? = null

        fun init(context: Context): PreferencesStore = getInstance(context)

        fun getInstance(context: Context): PreferencesStore {
            return instance ?: synchronized(this) {
                instance ?: PreferencesStore(
                    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                ).also { instance = it }
            }
        }
    }
}
