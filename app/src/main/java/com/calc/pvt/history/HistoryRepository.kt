package com.calc.pvt.history

import android.content.Context
import android.content.SharedPreferences
import com.calc.pvt.core.AppExecutors
import com.calc.pvt.engine.BrandSignatureHelper
import com.calc.pvt.security.InternalVaultCodec
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Thread-safe calculation history repository backed by [SharedPreferences] JSON storage
 * using non-blocking [SharedPreferences.Editor.apply] only.
 */
class HistoryRepository internal constructor(
    private val prefs: SharedPreferences,
    private val codec: HistoryJsonCodec = OrgJsonHistoryCodec
) {

    data class DeletedRecord(
        val entry: HistoryEntry,
        val originalIndex: Int
    )

    private val lock = Any()
    private val entries = ArrayList<HistoryEntry>()
    @Volatile
    private var loadedFromStorage = false

    fun prewarm() {
        synchronized(lock) {
            ensureLoadedLocked()
        }
    }

    fun getAll(): List<HistoryEntry> = synchronized(lock) {
        ensureLoadedLocked()
        entries.toList()
    }

    fun size(): Int = synchronized(lock) {
        ensureLoadedLocked()
        entries.size
    }

    fun saveCalculation(
        expression: String,
        formattedResult: String,
        rawResult: String,
        isSignature: Boolean = false,
        isError: Boolean = false,
        timestamp: Long = System.currentTimeMillis()
    ): HistoryEntry? {
        if (expression.isBlank() || formattedResult.isBlank() || rawResult.isBlank()) return null
        if (isError || isSignature) return null
        if (InternalVaultCodec.matchesSignatureTrigger(expression)) return null
        if (InternalVaultCodec.matchesSignatureText(formattedResult)) return null
        if (formattedResult.equals("Error", ignoreCase = true) ||
            rawResult.equals("Error", ignoreCase = true)
        ) {
            return null
        }

        val entry = HistoryEntry(
            id = UUID.randomUUID().toString(),
            expression = expression,
            formattedResult = formattedResult,
            rawResult = rawResult,
            timestamp = timestamp
        )

        synchronized(lock) {
            ensureLoadedLocked()
            entries.add(0, entry)
            while (entries.size > MAX_ENTRIES) {
                entries.removeAt(entries.lastIndex)
            }
            persistLocked()
        }
        return entry
    }

    fun search(query: String): List<HistoryEntry> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return getAll()
        val lower = trimmed.lowercase()
        val stripped = lower.replace(",", "")
        return synchronized(lock) {
            ensureLoadedLocked()
            entries.filter { item ->
                item.expression.lowercase().contains(lower) ||
                    item.formattedResult.lowercase().contains(lower) ||
                    item.formattedResult.lowercase().replace(",", "").contains(stripped) ||
                    item.rawResult.lowercase().contains(lower)
            }
        }
    }

    fun deleteById(id: String): DeletedRecord? {
        return synchronized(lock) {
            ensureLoadedLocked()
            val idx = entries.indexOfFirst { it.id == id }
            if (idx < 0) return@synchronized null
            val removed = entries.removeAt(idx)
            persistLocked()
            DeletedRecord(removed, idx)
        }
    }

    fun restore(entry: HistoryEntry, originalIndex: Int) {
        synchronized(lock) {
            ensureLoadedLocked()
            if (entries.any { it.id == entry.id }) return
            val safeIndex = originalIndex.coerceIn(0, entries.size)
            entries.add(safeIndex, entry)
            while (entries.size > MAX_ENTRIES) {
                entries.removeAt(entries.lastIndex)
            }
            persistLocked()
        }
    }

    fun clearAll() {
        synchronized(lock) {
            ensureLoadedLocked()
            if (entries.isEmpty()) return
            entries.clear()
            persistLocked()
        }
    }

    private fun ensureLoadedLocked() {
        if (loadedFromStorage) return
        loadedFromStorage = true
        val json = prefs.getString(KEY_HISTORY_JSON, null) ?: return
        val decoded = codec.decode(json)
        entries.clear()
        val limit = minOf(decoded.size, MAX_ENTRIES)
        for (i in 0 until limit) {
            entries.add(decoded[i])
        }
    }

    private fun persistLocked() {
        val encoded = codec.encode(entries)
        prefs.edit().putString(KEY_HISTORY_JSON, encoded).apply()
    }

    internal interface HistoryJsonCodec {
        fun encode(entries: List<HistoryEntry>): String
        fun decode(raw: String): List<HistoryEntry>
    }

    internal object OrgJsonHistoryCodec : HistoryJsonCodec {
        override fun encode(entries: List<HistoryEntry>): String {
            val array = JSONArray()
            for (item in entries) {
                val obj = JSONObject().apply {
                    put("id", item.id)
                    put("expression", item.expression)
                    put("formattedResult", item.formattedResult)
                    put("rawResult", item.rawResult)
                    put("timestamp", item.timestamp)
                }
                array.put(obj)
            }
            return array.toString()
        }

        override fun decode(raw: String): List<HistoryEntry> {
            return try {
                val array = JSONArray(raw)
                val list = ArrayList<HistoryEntry>(array.length())
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val id = obj.optString("id", "")
                    val expr = obj.optString("expression", "")
                    val formatted = obj.optString("formattedResult", "")
                    val rawRes = obj.optString("rawResult", "")
                    val ts = obj.optLong("timestamp", 0L)
                    if (id.isNotEmpty() && expr.isNotEmpty() && formatted.isNotEmpty() && rawRes.isNotEmpty()) {
                        list.add(HistoryEntry(id, expr, formatted, rawRes, ts))
                    }
                }
                list
            } catch (_: Exception) {
                emptyList()
            }
        }
    }

    companion object {
        private const val PREFS_NAME = "calculator_history_prefs"
        private const val KEY_HISTORY_JSON = "history_entries_json"
        const val MAX_ENTRIES = 200

        @Volatile
        private var instance: HistoryRepository? = null

        fun getInstance(context: Context): HistoryRepository {
            return instance ?: synchronized(this) {
                instance ?: HistoryRepository(
                    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                ).also { repo ->
                    instance = repo
                    AppExecutors.runIo { repo.prewarm() }
                }
            }
        }
    }
}
