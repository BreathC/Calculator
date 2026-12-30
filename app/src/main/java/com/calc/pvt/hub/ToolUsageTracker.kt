package com.calc.pvt.hub

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/**
 * Tracks per-tool launch counts across Hub taps and Launcher Shortcuts using non-blocking
 * [SharedPreferences.Editor.apply], and sorts tools by descending usage frequency.
 */
class ToolUsageTracker internal constructor(private val prefs: SharedPreferences) {

    fun recordOpen(toolId: String) {
        if (toolId.isBlank()) return
        val key = KEY_PREFIX + toolId
        val next = prefs.getInt(key, 0) + 1
        prefs.edit { putInt(key, next) }
    }

    fun getUsageCount(toolId: String): Int {
        if (toolId.isBlank()) return 0
        return prefs.getInt(KEY_PREFIX + toolId, 0).coerceAtLeast(0)
    }

    fun sortByUsage(tools: List<ToolItem>): List<ToolItem> {
        return tools.sortedWith { a, b ->
            val countDiff = getUsageCount(b.id) - getUsageCount(a.id)
            if (countDiff != 0) countDiff else a.defaultOrder - b.defaultOrder
        }
    }

    fun filterAndSort(tools: List<ToolItem>, query: String): List<ToolItem> {
        val trimmed = query.trim()
        val sorted = sortByUsage(tools)
        if (trimmed.isEmpty()) return sorted

        val q = trimmed.lowercase()
        return sorted.filter { item ->
            item.title.lowercase().contains(q) ||
                item.subtitle.lowercase().contains(q) ||
                item.searchKeywords.lowercase().contains(q)
        }
    }

    fun resetAll() {
        prefs.edit { clear() }
    }

    companion object {
        private const val PREFS_NAME = "calculator_tool_usage_prefs"
        private const val KEY_PREFIX = "usage_count_"

        @Volatile
        private var instance: ToolUsageTracker? = null

        fun getInstance(context: Context): ToolUsageTracker {
            return instance ?: synchronized(this) {
                instance ?: ToolUsageTracker(
                    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                ).also { instance = it }
            }
        }
    }
}
