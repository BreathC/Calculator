package com.calc.pvt.history

import android.content.SharedPreferences
import com.calc.pvt.engine.BrandSignatureHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryRepositoryTest {

    @Test
    fun saveAndReload_persistsUsingApplyOnly() {
        val prefs = FakeSharedPreferences()
        val repo = HistoryRepository(prefs, TestHistoryCodec)

        val saved = repo.saveCalculation("12+8", "20", "20", timestamp = 1000L)
        assertNotNull(saved)
        assertEquals(1, repo.size())
        assertEquals(0, prefs.commitCallCount)
        assertEquals(1, prefs.applyCallCount)

        // Reload in a fresh repository instance from the same SharedPreferences
        val reloaded = HistoryRepository(prefs, TestHistoryCodec)
        assertEquals(1, reloaded.size())
        assertEquals("12+8", reloaded.getAll()[0].expression)
        assertEquals("20", reloaded.getAll()[0].formattedResult)
        assertEquals("20", reloaded.getAll()[0].rawResult)
    }

    @Test
    fun save_capsAt200MostRecentAndPrunesOldest() {
        val prefs = FakeSharedPreferences()
        val repo = HistoryRepository(prefs, TestHistoryCodec)

        for (i in 1..225) {
            repo.saveCalculation("$i+1", "${i + 1}", "${i + 1}", timestamp = i.toLong())
        }

        val all = repo.getAll()
        assertEquals(HistoryRepository.MAX_ENTRIES, all.size)
        // Newest entry (225) is first; oldest retained entry is 26 (1..25 pruned)
        assertEquals("225+1", all.first().expression)
        assertEquals("26+1", all.last().expression)
    }

    @Test
    fun search_filtersByExpressionFormattedAndRawResult() {
        val prefs = FakeSharedPreferences()
        val repo = HistoryRepository(prefs, TestHistoryCodec)

        repo.saveCalculation("500+500", "1,000", "1000", timestamp = 1L)
        repo.saveCalculation("sin(30)", "0.5", "0.5", timestamp = 2L)
        repo.saveCalculation("25×4", "100", "100", timestamp = 3L)

        assertEquals(3, repo.search("").size)
        assertEquals(1, repo.search("sin").size)
        assertEquals("0.5", repo.search("0.5")[0].rawResult)
        // Comma-stripped search matches formatted "1,000"
        assertEquals(1, repo.search("1000").size)
        assertEquals("500+500", repo.search("1000")[0].expression)
        assertTrue(repo.search("nonexistent").isEmpty())
    }

    @Test
    fun deleteAndUndoRestore_restoresAtOriginalIndex() {
        val prefs = FakeSharedPreferences()
        val repo = HistoryRepository(prefs, TestHistoryCodec)

        val e1 = repo.saveCalculation("1+1", "2", "2", timestamp = 1L)!!
        val e2 = repo.saveCalculation("2+2", "4", "4", timestamp = 2L)!!
        val e3 = repo.saveCalculation("3+3", "6", "6", timestamp = 3L)!!

        // Order is [e3, e2, e1]
        val deleted = repo.deleteById(e2.id)
        assertNotNull(deleted)
        assertEquals(1, deleted!!.originalIndex)
        assertEquals(2, repo.size())
        assertEquals(listOf(e3.id, e1.id), repo.getAll().map { it.id })

        repo.restore(deleted.entry, deleted.originalIndex)
        assertEquals(3, repo.size())
        assertEquals(listOf(e3.id, e2.id, e1.id), repo.getAll().map { it.id })

        // Duplicate restore is a no-op
        repo.restore(deleted.entry, deleted.originalIndex)
        assertEquals(3, repo.size())

        repo.clearAll()
        assertEquals(0, repo.size())
    }

    @Test
    fun save_strictlyIgnoresErrorsAndBreathCSignature() {
        val prefs = FakeSharedPreferences()
        val repo = HistoryRepository(prefs, TestHistoryCodec)

        assertNull(repo.saveCalculation("10÷0", "Division by zero", "Error", isError = true))
        assertNull(repo.saveCalculation("10÷0", "Error", "Error", isError = false))
        assertNull(
            repo.saveCalculation(
                expression = BrandSignatureHelper.TRIGGER_CODE,
                formattedResult = BrandSignatureHelper.SIGNATURE_TEXT,
                rawResult = BrandSignatureHelper.TRIGGER_CODE,
                isSignature = true
            )
        )
        assertNull(
            repo.saveCalculation(
                expression = BrandSignatureHelper.TRIGGER_CODE,
                formattedResult = BrandSignatureHelper.TRIGGER_CODE,
                rawResult = BrandSignatureHelper.TRIGGER_CODE,
                isSignature = false
            )
        )
        assertEquals(0, repo.size())

        // Normal arithmetic using the digits is saved normally
        val normal = repo.saveCalculation("2732842+1", "2,732,843", "2732843")
        assertNotNull(normal)
        assertEquals(1, repo.size())
    }

    @Test
    fun realtimeDraftUpsert_updatesSingleRowWithoutSpammingAndFinalizesCleanly() {
        val prefs = FakeSharedPreferences()
        val repo = HistoryRepository(prefs, TestHistoryCodec)

        // Simulate typing 120+5 -> 120+50 -> 120+500 in one live draft session
        val d1 = repo.upsertDraft(null, "120+5", "125", "125", timestamp = 100L)
        assertNotNull(d1)
        assertEquals(1, repo.size())

        val d2 = repo.upsertDraft(d1!!.id, "120+50", "170", "170", timestamp = 200L)
        assertEquals(d1.id, d2!!.id)
        assertEquals(1, repo.size())
        assertEquals("170", repo.getAll()[0].formattedResult)

        val d3 = repo.upsertDraft(d1.id, "120+500", "620", "620", timestamp = 300L)
        assertEquals(d1.id, d3!!.id)
        assertEquals(1, repo.size())

        // Finalize on '=' updates the same row (does not duplicate)
        val finalized = repo.finalizeCalculation(d1.id, "120+500", "620", "620", timestamp = 400L)
        assertEquals(d1.id, finalized!!.id)
        assertEquals(1, repo.size())

        // Identical back-to-back finalization without draftId deduplicates against index 0
        val deduped = repo.finalizeCalculation(null, "120+500", "620", "620", timestamp = 500L)
        assertEquals(1, repo.size())
        assertEquals(500L, deduped!!.timestamp)

        // Next distinct calculation (draftId = null) creates a new row at index 0
        val next = repo.upsertDraft(null, "10×10", "100", "100", timestamp = 600L)
        assertNotNull(next)
        assertEquals(2, repo.size())
        assertEquals("10×10", repo.getAll()[0].expression)

        // Draft upsert also ignores Errors, NaN, Infinity, and BreathC trigger
        assertNull(repo.upsertDraft(null, "10÷0", "Error", "Error"))
        assertNull(repo.upsertDraft(null, "10÷0", "Infinity", "Infinity"))
        assertNull(repo.upsertDraft(null, "2732842", "Powered by BreathC", "2732842"))
        assertEquals(2, repo.size())
    }

    private object TestHistoryCodec : HistoryRepository.HistoryJsonCodec {
        override fun encode(entries: List<HistoryEntry>): String {
            return entries.joinToString("\n") {
                listOf(it.id, it.expression, it.formattedResult, it.rawResult, it.timestamp.toString())
                    .joinToString("\t")
            }
        }

        override fun decode(raw: String): List<HistoryEntry> {
            if (raw.isBlank()) return emptyList()
            return raw.split("\n").mapNotNull { line ->
                val parts = line.split("\t")
                if (parts.size != 5) null
                else HistoryEntry(parts[0], parts[1], parts[2], parts[3], parts[4].toLong())
            }
        }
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
