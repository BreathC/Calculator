package com.calc.pvt.history

import android.content.Context
import android.content.SharedPreferences
import com.calc.pvt.core.AppExecutors
import com.calc.pvt.security.InternalVaultCodec
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Thread-safe calculation history repository backed by [SharedPreferences] JSON storage
 * using non-blocking [SharedPreferences.Editor.apply] only.
 * Supports both committed `=` entries and session-scoped debounced draft upserts.
 */
class HistoryRepository internal constructor(
    private val prefs: SharedPreferences,
    private val codec: HistoryJsonCodec = OrgJsonHistoryCodec,
    private val persistExecutor: (Runnable) -> Unit = { it.run() }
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

    fun isValidForHistory(
        expression: String,
        formattedResult: String,
        rawResult: String,
        isSignature: Boolean = false,
        isError: Boolean = false
    ): Boolean {
        if (expression.isBlank() || formattedResult.isBlank() || rawResult.isBlank()) return false
        if (isError || isSignature) return false
        if (InternalVaultCodec.matchesSignatureTrigger(expression)) return false
        if (InternalVaultCodec.matchesSignatureText(formattedResult)) return false
        if (formattedResult.equals("Error", ignoreCase = true) ||
            rawResult.equals("Error", ignoreCase = true) ||
            formattedResult.equals("NaN", ignoreCase = true) ||
            rawResult.equals("NaN", ignoreCase = true) ||
            formattedResult.contains("Infinity", ignoreCase = true) ||
            rawResult.contains("Infinity", ignoreCase = true)
        ) {
            return false
        }
        return true
    }

    fun saveCalculation(
        expression: String,
        formattedResult: String,
        rawResult: String,
        isSignature: Boolean = false,
        isError: Boolean = false,
        timestamp: Long = System.currentTimeMillis()
    ): HistoryEntry? {
        if (!isValidForHistory(expression, formattedResult, rawResult, isSignature, isError)) {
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
            entries.add(entry)
            sortLocked()
            pruneToCapLocked()
            persistLocked()
        }
        return entry
    }

    /**
     * Upserts a real-time calculation draft in place so typing `120+5`, `120+50`, `120+500`
     * updates one single draft row instead of spamming duplicate rows.
     */
    fun upsertDraft(
        draftId: String?,
        expression: String,
        formattedResult: String,
        rawResult: String,
        timestamp: Long = System.currentTimeMillis()
    ): HistoryEntry? {
        if (!isValidForHistory(expression, formattedResult, rawResult, isSignature = false, isError = false)) {
            return null
        }

        synchronized(lock) {
            ensureLoadedLocked()
            if (draftId != null) {
                val existingIdx = entries.indexOfFirst { it.id == draftId }
                if (existingIdx >= 0) {
                    val existing = entries[existingIdx]
                    if (existing.expression == expression &&
                        existing.formattedResult == formattedResult &&
                        existing.rawResult == rawResult
                    ) {
                        return existing
                    }
                    val updated = existing.copy(
                        expression = expression,
                        formattedResult = formattedResult,
                        rawResult = rawResult,
                        timestamp = timestamp
                    )
                    entries[existingIdx] = updated
                    sortLocked()
                    persistLocked()
                    return updated
                }
            }

            // Deduplication guard against identical back-to-back latest unpinned entry
            val latestUnpinnedIdx = entries.indexOfFirst { !it.isPinned }
            if (latestUnpinnedIdx >= 0) {
                val latestUnpinned = entries[latestUnpinnedIdx]
                if (latestUnpinned.expression == expression && latestUnpinned.rawResult == rawResult) {
                    val updatedTop = latestUnpinned.copy(
                        formattedResult = formattedResult,
                        timestamp = timestamp
                    )
                    entries[latestUnpinnedIdx] = updatedTop
                    sortLocked()
                    persistLocked()
                    return updatedTop
                }
            }

            val newId = draftId ?: UUID.randomUUID().toString()
            val entry = HistoryEntry(
                id = newId,
                expression = expression,
                formattedResult = formattedResult,
                rawResult = rawResult,
                timestamp = timestamp
            )
            entries.add(entry)
            sortLocked()
            pruneToCapLocked()
            persistLocked()
            return entry
        }
    }

    /**
     * Finalizes the current draft (if any) or deduplicates against index 0 when `=` is pressed.
     */
    fun finalizeCalculation(
        draftId: String?,
        expression: String,
        formattedResult: String,
        rawResult: String,
        isSignature: Boolean = false,
        isError: Boolean = false,
        timestamp: Long = System.currentTimeMillis()
    ): HistoryEntry? {
        if (!isValidForHistory(expression, formattedResult, rawResult, isSignature, isError)) {
            return null
        }
        return upsertDraft(
            draftId = draftId,
            expression = expression,
            formattedResult = formattedResult,
            rawResult = rawResult,
            timestamp = timestamp
        )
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

    fun togglePin(id: String, pinTimeMillis: Long = System.currentTimeMillis()): HistoryEntry? {
        return synchronized(lock) {
            ensureLoadedLocked()
            val idx = entries.indexOfFirst { it.id == id }
            if (idx < 0) return@synchronized null
            val existing = entries[idx]
            val newPinned = !existing.isPinned
            val updated = existing.copy(
                isPinned = newPinned,
                pinnedAt = if (newPinned) pinTimeMillis else 0L
            )
            entries[idx] = updated
            sortLocked()
            persistLocked()
            updated
        }
    }

    fun hasPinnedEntries(): Boolean = synchronized(lock) {
        ensureLoadedLocked()
        entries.any { it.isPinned }
    }

    fun clearUnpinned() {
        synchronized(lock) {
            ensureLoadedLocked()
            if (entries.none { !it.isPinned }) return
            entries.removeAll { !it.isPinned }
            persistLocked()
        }
    }

    fun restore(entry: HistoryEntry, originalIndex: Int) {
        synchronized(lock) {
            ensureLoadedLocked()
            if (entries.any { it.id == entry.id }) return
            val safeIndex = originalIndex.coerceIn(0, entries.size)
            entries.add(safeIndex, entry)
            sortLocked()
            pruneToCapLocked()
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

    private fun sortLocked() {
        if (entries.size > 1) {
            entries.sortWith(ENTRY_COMPARATOR)
        }
    }

    private fun pruneToCapLocked() {
        while (entries.size > MAX_ENTRIES) {
            val oldestUnpinnedIdx = entries.indexOfLast { !it.isPinned }
            if (oldestUnpinnedIdx >= 0) {
                entries.removeAt(oldestUnpinnedIdx)
            } else {
                break
            }
        }
    }

    private fun ensureLoadedLocked() {
        if (loadedFromStorage) return
        loadedFromStorage = true
        val json = prefs.getString(KEY_HISTORY_JSON, null) ?: return
        val decoded = codec.decode(json)
        entries.clear()
        entries.addAll(decoded)
        sortLocked()
        pruneToCapLocked()
    }

    private fun persistLocked() {
        val snapshot = entries.toList()
        persistExecutor.invoke(Runnable {
            val encoded = codec.encode(snapshot)
            prefs.edit().putString(KEY_HISTORY_JSON, encoded).apply()
        })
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
                    put("isPinned", item.isPinned)
                    put("pinnedAt", item.pinnedAt)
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
                    val isPinned = obj.optBoolean("isPinned", false)
                    val pinnedAt = if (isPinned) obj.optLong("pinnedAt", 0L) else 0L
                    if (id.isNotEmpty() && expr.isNotEmpty() && formatted.isNotEmpty() && rawRes.isNotEmpty()) {
                        list.add(HistoryEntry(id, expr, formatted, rawRes, ts, isPinned, pinnedAt))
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

        private val ENTRY_COMPARATOR = Comparator<HistoryEntry> { a, b ->
            if (a.isPinned != b.isPinned) {
                if (a.isPinned) -1 else 1
            } else if (a.isPinned) {
                val pinCmp = b.pinnedAt.compareTo(a.pinnedAt)
                if (pinCmp != 0) pinCmp else b.timestamp.compareTo(a.timestamp)
            } else {
                b.timestamp.compareTo(a.timestamp)
            }
        }

        @Volatile
        private var instance: HistoryRepository? = null

        private val historyWriterExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "calc-history-writer").apply { isDaemon = true }
        }

        fun getInstance(context: Context): HistoryRepository {
            return instance ?: synchronized(this) {
                instance ?: HistoryRepository(
                    prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
                    persistExecutor = { task -> historyWriterExecutor.execute(task) }
                ).also { repo ->
                    instance = repo
                    AppExecutors.runIo { repo.prewarm() }
                }
            }
        }
    }
}
