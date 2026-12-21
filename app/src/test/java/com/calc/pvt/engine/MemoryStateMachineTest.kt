package com.calc.pvt.engine

import android.content.SharedPreferences
import com.calc.pvt.core.PreferencesStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class MemoryStateMachineTest {

    @Test
    fun emptyAndMigratedState_keepsMcMrDisabledAndNoOps() {
        val fakePrefs = FakeSharedPreferences()
        // Simulate legacy stored string without KEY_HAS_MEMORY_VALUE
        fakePrefs.edit().putString(PreferencesStore.KEY_MEMORY_VALUE, "99").apply()

        val store = PreferencesStore(fakePrefs)
        store.normalizeLegacyMemoryState()

        assertFalse(store.hasMemoryValue)
        assertEquals("0", store.memoryValue)

        // MC on empty memory is a strict no-op
        assertFalse(MemoryStateMachine.applyMemoryClear(store))
        assertFalse(store.hasMemoryValue)

        // MR on empty memory never inserts "0" or "0×0×0"
        val r1 = MemoryStateMachine.recallMemory(
            prefs = store,
            rawExpression = "",
            isErrorState = false,
            justCommittedResult = false,
            lastActionWasMemoryRecall = false
        )
        assertEquals(MemoryStateMachine.RecallResult.Ignored, r1)

        val r2 = MemoryStateMachine.recallMemory(
            prefs = store,
            rawExpression = "12+",
            isErrorState = false,
            justCommittedResult = false,
            lastActionWasMemoryRecall = false
        )
        assertEquals(MemoryStateMachine.RecallResult.Ignored, r2)
    }

    @Test
    fun memoryAddAndSubtract_ignoreBlankIncompleteErrorAndAccumulateValid() {
        val store = PreferencesStore(FakeSharedPreferences())
        store.normalizeLegacyMemoryState()

        // Blank, incomplete, syntax/div-zero, and BreathC signature ignored cleanly
        assertNull(MemoryStateMachine.evaluateOperandForMemory("", AngleMode.DEG, isSignatureShown = false))
        assertNull(MemoryStateMachine.evaluateOperandForMemory("12+", AngleMode.DEG, isSignatureShown = false))
        assertNull(MemoryStateMachine.evaluateOperandForMemory("sin(", AngleMode.DEG, isSignatureShown = false))
        assertNull(MemoryStateMachine.evaluateOperandForMemory("10÷0", AngleMode.DEG, isSignatureShown = false))
        assertNull(MemoryStateMachine.evaluateOperandForMemory("2732842", AngleMode.DEG, isSignatureShown = true))

        assertFalse(MemoryStateMachine.applyMemoryAdd(store, null))
        assertFalse(MemoryStateMachine.applyMemorySubtract(store, null))
        assertFalse(store.hasMemoryValue)

        // M+ with valid expression stores 25
        val op1 = MemoryStateMachine.evaluateOperandForMemory("20+5", AngleMode.DEG, isSignatureShown = false)
        assertEquals(0, op1!!.compareTo(BigDecimal("25")))
        assertTrue(MemoryStateMachine.applyMemoryAdd(store, op1))
        assertTrue(store.hasMemoryValue)
        assertEquals("25", store.memoryValue)

        // M- subtracts 10 -> 15
        val op2 = MemoryStateMachine.evaluateOperandForMemory("10", AngleMode.DEG, isSignatureShown = false)
        assertTrue(MemoryStateMachine.applyMemorySubtract(store, op2))
        assertTrue(store.hasMemoryValue)
        assertEquals("15", store.memoryValue)

        // MC clears back to 0 and hasMemoryValue = false
        assertTrue(MemoryStateMachine.applyMemoryClear(store))
        assertFalse(store.hasMemoryValue)
        assertEquals("0", store.memoryValue)

        // M- from empty memory initializes to negative value (-8)
        assertTrue(MemoryStateMachine.applyMemorySubtract(store, BigDecimal("8")))
        assertTrue(store.hasMemoryValue)
        assertEquals("-8", store.memoryValue)
    }

    @Test
    fun memoryRecall_replacesAppendsAndBlocksConsecutiveOrPostfixChaining() {
        val store = PreferencesStore(FakeSharedPreferences())
        store.normalizeLegacyMemoryState()
        assertTrue(MemoryStateMachine.applyMemoryAdd(store, BigDecimal("50")))

        // Case 1a: Replace empty expression
        val emptyRecall = MemoryStateMachine.recallMemory(
            prefs = store,
            rawExpression = "",
            isErrorState = false,
            justCommittedResult = false,
            lastActionWasMemoryRecall = false
        ) as MemoryStateMachine.RecallResult.Applied
        assertEquals("50", emptyRecall.newExpression)
        assertTrue(emptyRecall.lastActionWasMemoryRecall)

        // Case 3a: Consecutive duplicate MR tap is blocked cleanly (no 50×50)
        val dupTap = MemoryStateMachine.recallMemory(
            prefs = store,
            rawExpression = emptyRecall.newExpression,
            isErrorState = false,
            justCommittedResult = emptyRecall.justCommittedResult,
            lastActionWasMemoryRecall = emptyRecall.lastActionWasMemoryRecall
        )
        assertEquals(MemoryStateMachine.RecallResult.Ignored, dupTap)

        // Case 1b: Replace "0", error state, and post-'=' result
        val zeroReplace = MemoryStateMachine.recallMemory(store, "0", isErrorState = false, justCommittedResult = false, lastActionWasMemoryRecall = false)
        assertEquals("50", (zeroReplace as MemoryStateMachine.RecallResult.Applied).newExpression)

        val errReplace = MemoryStateMachine.recallMemory(store, "1÷0", isErrorState = true, justCommittedResult = false, lastActionWasMemoryRecall = false)
        assertEquals("50", (errReplace as MemoryStateMachine.RecallResult.Applied).newExpression)

        val committedReplace = MemoryStateMachine.recallMemory(store, "99", isErrorState = false, justCommittedResult = true, lastActionWasMemoryRecall = false)
        assertEquals("50", (committedReplace as MemoryStateMachine.RecallResult.Applied).newExpression)

        // Case 2: Append after binary operators and '('
        val afterMul = MemoryStateMachine.recallMemory(store, "2×", isErrorState = false, justCommittedResult = false, lastActionWasMemoryRecall = false)
        assertEquals("2×50", (afterMul as MemoryStateMachine.RecallResult.Applied).newExpression)

        val afterParen = MemoryStateMachine.recallMemory(store, "sin(", isErrorState = false, justCommittedResult = false, lastActionWasMemoryRecall = false)
        assertEquals("sin(50", (afterParen as MemoryStateMachine.RecallResult.Applied).newExpression)

        // Case 3b: Ignore when expression already ends with digits, decimal, ')', '%', π, e, '!'
        for (endedExpr in listOf("12", "12.", "(5+5)", "10%", "2π", "e", "5!")) {
            val blocked = MemoryStateMachine.recallMemory(
                prefs = store,
                rawExpression = endedExpr,
                isErrorState = false,
                justCommittedResult = false,
                lastActionWasMemoryRecall = false
            )
            assertEquals("Expected Ignored for '$endedExpr'", MemoryStateMachine.RecallResult.Ignored, blocked)
        }

        // Negative memory appended after binary operator wraps cleanly in (-val)
        MemoryStateMachine.applyMemoryClear(store)
        MemoryStateMachine.applyMemorySubtract(store, BigDecimal("5"))
        val negAfterMinus = MemoryStateMachine.recallMemory(
            prefs = store,
            rawExpression = "10−",
            isErrorState = false,
            justCommittedResult = false,
            lastActionWasMemoryRecall = false
        ) as MemoryStateMachine.RecallResult.Applied
        assertEquals("10−(−5)", negAfterMinus.newExpression)
    }

    private class FakeSharedPreferences : SharedPreferences {
        private val map = HashMap<String, Any?>()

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
            override fun commit(): Boolean { flush(); return true }
            override fun apply() { flush() }

            private fun flush() {
                if (clearAll) map.clear()
                for ((k, v) in pending) {
                    if (v == null) map.remove(k) else map[k] = v
                }
            }
        }
    }
}
