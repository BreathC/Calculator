package com.calc.pvt

import android.content.SharedPreferences
import com.calc.pvt.core.PreferencesStore
import com.calc.pvt.ui.NeuDrawable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreInfrastructureTest {

    @Test
    fun preferencesStore_usesApplyOnlyAndClampsRanges() {
        val fakePrefs = FakeSharedPreferences()
        val store = PreferencesStore(fakePrefs)

        assertTrue(store.hapticsEnabled)
        assertFalse(store.indianGrouping)
        assertEquals(10, store.decimalPrecision)
        assertEquals(PreferencesStore.ANGLE_DEG, store.defaultAngleMode)
        assertFalse(store.keepScreenOn)
        assertEquals(0.95f, store.floatingOpacity, 0.0001f)
        assertEquals("0", store.memoryValue)
        assertEquals("", store.lastCalcResult)

        store.hapticsEnabled = false
        store.indianGrouping = true
        store.decimalPrecision = 99
        store.defaultAngleMode = "RAD"
        store.keepScreenOn = true
        store.floatingOpacity = 0.05f
        store.memoryValue = "42.5"
        store.lastCalcResult = "84"

        assertFalse(store.hapticsEnabled)
        assertTrue(store.indianGrouping)
        assertEquals(PreferencesStore.MAX_PRECISION, store.decimalPrecision)
        assertEquals(PreferencesStore.ANGLE_RAD, store.defaultAngleMode)
        assertTrue(store.keepScreenOn)
        assertEquals(PreferencesStore.MIN_FLOATING_OPACITY, store.floatingOpacity, 0.0001f)
        assertEquals("42.5", store.memoryValue)
        assertEquals("84", store.lastCalcResult)
        assertEquals(0, fakePrefs.commitCallCount)
        assertEquals(8, fakePrefs.applyCallCount)
    }

    @Test
    fun neuDrawable_cacheKeysDifferentiatePressedAndDimensions() {
        val normalKey = NeuDrawable.buildCacheKey(
            width = 120,
            height = 120,
            pressed = false,
            fillColor = 0xFF18191C.toInt(),
            cornerRadiusBits = 18f.toBits(),
            elevationBits = 4f.toBits(),
            highlightColor = 0xFF272930.toInt(),
            shadowColor = 0xFF050607.toInt(),
            strokeColor = 0,
            strokeWidthBits = 0f.toBits()
        )
        val pressedKey = NeuDrawable.buildCacheKey(
            width = 120,
            height = 120,
            pressed = true,
            fillColor = 0xFF18191C.toInt(),
            cornerRadiusBits = 18f.toBits(),
            elevationBits = 4f.toBits(),
            highlightColor = 0xFF272930.toInt(),
            shadowColor = 0xFF050607.toInt(),
            strokeColor = 0,
            strokeWidthBits = 0f.toBits()
        )
        val resizedKey = NeuDrawable.buildCacheKey(
            width = 140,
            height = 120,
            pressed = false,
            fillColor = 0xFF18191C.toInt(),
            cornerRadiusBits = 18f.toBits(),
            elevationBits = 4f.toBits(),
            highlightColor = 0xFF272930.toInt(),
            shadowColor = 0xFF050607.toInt(),
            strokeColor = 0,
            strokeWidthBits = 0f.toBits()
        )

        assertNotEquals(normalKey, pressedKey)
        assertNotEquals(normalKey, resizedKey)
    }

    private class FakeSharedPreferences : SharedPreferences {
        private val map = HashMap<String, Any?>()
        var applyCallCount = 0
        var commitCallCount = 0

        override fun getAll(): MutableMap<String, *> = HashMap(map)
        override fun getString(key: String?, defValue: String?): String? = (map[key] as? String) ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = defValues
        override fun getInt(key: String?, defValue: Int): Int = (map[key] as? Int) ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = (map[key] as? Long) ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = (map[key] as? Float) ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = (map[key] as? Boolean) ?: defValue
        override fun contains(key: String?): Boolean = map.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = HashMap<String, Any?>()
            private var clearAll = false

            override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = apply { if (key != null) pending[key] = values }
            override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
            override fun remove(key: String?) = apply { if (key != null) pending[key] = null }
            override fun clear() = apply { clearAll = true }

            override fun commit(): Boolean {
                commitCallCount++
                flush()
                return true
            }

            override fun apply() {
                applyCallCount++
                flush()
            }

            private fun flush() {
                if (clearAll) map.clear()
                for ((k, v) in pending) {
                    if (v == null) map.remove(k) else map[k] = v
                }
            }
        }
    }
}
