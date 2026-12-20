package com.calc.pvt.hub

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolUsageTrackerTest {

    @Test
    fun registry_hasMergedDateDiff_14DailyTools_16Converters_andCleanShortSubtitles() {
        assertEquals(14, ToolRegistry.dailyTools.size)
        assertEquals(16, ToolRegistry.unitConverters.size)
        assertEquals(30, ToolRegistry.allTools.size)
        assertEquals(30, ToolRegistry.allTools.map { it.id }.toSet().size)

        // Merged Age & Date Diff -> single "Date Difference" card; no separate Age card
        assertEquals(null, ToolRegistry.findById(ToolRegistry.LEGACY_TOOL_AGE))
        val dateDiff = ToolRegistry.findById(ToolRegistry.TOOL_DATE_DIFF)
        assertEquals("Date Difference", dateDiff?.title)
        assertEquals("Age & date gap", dateDiff?.subtitle)

        // Daily Tool #14: Price Compare registered cleanly
        val priceCompare = ToolRegistry.findById(ToolRegistry.TOOL_PRICE_COMPARE)
        assertEquals("Price Compare", priceCompare?.title)
        assertEquals("Best value per unit", priceCompare?.subtitle)
        assertEquals(ToolCategory.DAILY_TOOL, priceCompare?.category)

        // Numeral subtitle fixed
        val numeral = ToolRegistry.findById(ToolRegistry.CONV_NUMERAL)
        assertEquals("Bin, Oct, Dec, Hex", numeral?.subtitle)

        // Standalone Gold & Silver and Profit & Margin remain registered
        val metal = ToolRegistry.findById(ToolRegistry.TOOL_METAL_RATES)
        val profit = ToolRegistry.findById(ToolRegistry.TOOL_PROFIT_MARGIN)
        assertEquals("Gold & Silver", metal?.title)
        assertEquals("Profit & Margin", profit?.title)
        assertEquals(ToolCategory.DAILY_TOOL, metal?.category)
        assertEquals(ToolCategory.DAILY_TOOL, profit?.category)

        // Zero subtitles > 22 characters (prevents awkward 2-line wrapping or '...' truncation)
        for (tool in ToolRegistry.allTools) {
            assertTrue(
                "Subtitle too long for ${tool.id}: '${tool.subtitle}' (${tool.subtitle.length})",
                tool.subtitle.length <= 22
            )
        }
    }

    @Test
    fun usageTracker_handlesLegacyAgeAndNewToolsSafely() {
        val prefs = FakeSharedPreferences()
        // Legacy prefs containing older tool counts + removed tool_age key
        prefs.edit()
            .putInt("usage_count_${ToolRegistry.TOOL_GST}", 3)
            .putInt("usage_count_${ToolRegistry.LEGACY_TOOL_AGE}", 99)
            .apply()
        val tracker = ToolUsageTracker(prefs)

        val initialSorted = tracker.sortByUsage(ToolRegistry.dailyTools)
        assertEquals(14, initialSorted.size)
        assertEquals(ToolRegistry.TOOL_GST, initialSorted[0].id)

        // Recording opens for standalone Gold & Silver, Profit & Margin, and Price Compare sorts them cleanly
        repeat(6) { tracker.recordOpen(ToolRegistry.TOOL_PRICE_COMPARE) }
        repeat(5) { tracker.recordOpen(ToolRegistry.TOOL_METAL_RATES) }
        repeat(4) { tracker.recordOpen(ToolRegistry.TOOL_PROFIT_MARGIN) }

        val updated = tracker.sortByUsage(ToolRegistry.dailyTools)
        assertEquals(ToolRegistry.TOOL_PRICE_COMPARE, updated[0].id)
        assertEquals(ToolRegistry.TOOL_METAL_RATES, updated[1].id)
        assertEquals(ToolRegistry.TOOL_PROFIT_MARGIN, updated[2].id)
        assertEquals(ToolRegistry.TOOL_GST, updated[3].id)

        // Search preserves usage frequency across daily tools (e.g. matching "rate")
        val rateMatches = tracker.filterAndSort(ToolRegistry.dailyTools, "rate")
        assertTrue(rateMatches.size >= 3)
        assertEquals(ToolRegistry.TOOL_METAL_RATES, rateMatches[0].id)
        assertEquals(ToolRegistry.TOOL_GST, rateMatches[1].id)
    }

    @Test
    fun usageTracker_sortsDescendingByUsageWithDefaultOrderTieBreak() {
        val prefs = FakeSharedPreferences()
        val tracker = ToolUsageTracker(prefs)

        // Record opens via Hub & Launcher Shortcut paths
        repeat(5) { tracker.recordOpen(ToolRegistry.TOOL_GST) }
        repeat(2) { tracker.recordOpen(ToolRegistry.TOOL_BMI) }
        repeat(2) { tracker.recordOpen(ToolRegistry.TOOL_DISCOUNT) }

        assertEquals(0, prefs.commitCallCount)
        assertEquals(9, prefs.applyCallCount)

        val sorted = tracker.sortByUsage(ToolRegistry.dailyTools)
        // Highest count first: GST (5)
        assertEquals(ToolRegistry.TOOL_GST, sorted[0].id)
        // Tie at 2 opens broken by defaultOrder: BMI (order 3) before Discount (order 5)
        assertEquals(ToolRegistry.TOOL_BMI, sorted[1].id)
        assertEquals(ToolRegistry.TOOL_DISCOUNT, sorted[2].id)
        // Remaining 0-count tools follow defaultOrder starting with Currency (order 0)
        assertEquals(ToolRegistry.TOOL_CURRENCY, sorted[3].id)
    }

    @Test
    fun usageTracker_preservesFrequencySortOrderInsideSearchResults() {
        val prefs = FakeSharedPreferences()
        val tracker = ToolUsageTracker(prefs)

        // Both TOOL_DISCOUNT and TOOL_PERCENTAGE match "price"/"percent"/etc., or "a" / "e" / "tax"/"rate":
        // Use keyword "interest" / "rate" / "e": let's match "e" across multiple tools, or "tax" / "discount"
        // Specifically: TOOL_CURRENCY ("fx exchange..."), TOOL_EMI ("...interest"), TOOL_INTEREST ("...interest"),
        // and unit converters matching "k" or "m".
        repeat(4) { tracker.recordOpen(ToolRegistry.TOOL_INTEREST) }
        repeat(1) { tracker.recordOpen(ToolRegistry.TOOL_EMI) }

        val searchResults = tracker.filterAndSort(ToolRegistry.dailyTools, "interest")
        assertTrue(searchResults.size >= 2)
        assertEquals(ToolRegistry.TOOL_INTEREST, searchResults[0].id)
        assertEquals(ToolRegistry.TOOL_EMI, searchResults[1].id)

        // Converter search also preserves frequency order
        repeat(3) { tracker.recordOpen(ToolRegistry.CONV_PRESSURE) }
        repeat(1) { tracker.recordOpen(ToolRegistry.CONV_ENERGY) }
        val convResults = tracker.filterAndSort(ToolRegistry.unitConverters, "e")
        assertEquals(ToolRegistry.CONV_PRESSURE, convResults[0].id)
        assertEquals(ToolRegistry.CONV_ENERGY, convResults[1].id)
    }

    @Test
    fun gridSpanCount_matchesResponsiveWidthBreakpoints() {
        assertEquals(2, ToolsHubActivity.computeGridSpanCount(320f))
        assertEquals(2, ToolsHubActivity.computeGridSpanCount(559.9f))
        assertEquals(3, ToolsHubActivity.computeGridSpanCount(560f))
        assertEquals(3, ToolsHubActivity.computeGridSpanCount(839.9f))
        assertEquals(4, ToolsHubActivity.computeGridSpanCount(840f))
        assertEquals(4, ToolsHubActivity.computeGridSpanCount(1200f))

        assertEquals(20f, ToolsHubActivity.computeHubIconDp(320f), 0.001f)
        assertEquals(22f, ToolsHubActivity.computeHubIconDp(412f), 0.001f)
        assertEquals(24f, ToolsHubActivity.computeHubIconDp(768f), 0.001f)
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
