package com.calc.pvt.hub

import android.content.Context
import android.content.Intent
import com.calc.pvt.converter.UnitConversionEngine
import com.calc.pvt.converter.UnitConverterActivity
import com.calc.pvt.tools.DiscountActivity
import com.calc.pvt.tools.EmiActivity
import com.calc.pvt.tools.GstActivity
import com.calc.pvt.tools.PercentageActivity
import com.calc.pvt.tools.ProfitMarginActivity
import com.calc.pvt.tools.SipFdActivity

/**
 * Explicit router dispatching all 12 Daily Tools and 16 Unit Converters while recording
 * launch usage in [ToolUsageTracker].
 */
object ToolRouter {

    sealed class DispatchResult {
        data class Ready(val tool: ToolItem, val routeKey: String) : DispatchResult()
        data class PendingModule(val tool: ToolItem, val routeKey: String) : DispatchResult()
    }

    fun openTool(
        context: Context,
        tool: ToolItem,
        tracker: ToolUsageTracker = ToolUsageTracker.getInstance(context)
    ): DispatchResult {
        tracker.recordOpen(tool.id)
        return when (tool.category) {
            ToolCategory.UNIT_CONVERTER -> routeUnitConverter(context, tool)
            ToolCategory.DAILY_TOOL -> routeDailyTool(context, tool)
        }
    }

    fun openToolById(
        context: Context,
        toolId: String,
        tracker: ToolUsageTracker = ToolUsageTracker.getInstance(context)
    ): DispatchResult? {
        val tool = ToolRegistry.findById(toolId) ?: return null
        return openTool(context, tool, tracker)
    }

    private fun routeUnitConverter(context: Context, tool: ToolItem): DispatchResult {
        val category = UnitConversionEngine.categoryFromToolId(tool.id)
        if (category != null) {
            val intent = Intent(context, UnitConverterActivity::class.java).apply {
                putExtra(UnitConverterActivity.EXTRA_CATEGORY, category.name)
            }
            context.startActivity(intent)
            return DispatchResult.Ready(tool, "converter:${category.name.lowercase()}")
        }
        return DispatchResult.PendingModule(tool, "converter:unknown")
    }

    private fun routeDailyTool(context: Context, tool: ToolItem): DispatchResult {
        when (tool.id) {
            ToolRegistry.TOOL_CURRENCY -> {
                val category = UnitConversionEngine.categoryFromToolId(tool.id)
                if (category != null) {
                    val intent = Intent(context, UnitConverterActivity::class.java).apply {
                        putExtra(UnitConverterActivity.EXTRA_CATEGORY, category.name)
                    }
                    context.startActivity(intent)
                    return DispatchResult.Ready(tool, "tool:currency")
                }
            }
            ToolRegistry.TOOL_GST -> {
                context.startActivity(Intent(context, GstActivity::class.java))
                return DispatchResult.Ready(tool, "tool:gst")
            }
            ToolRegistry.TOOL_DISCOUNT -> {
                context.startActivity(Intent(context, DiscountActivity::class.java))
                return DispatchResult.Ready(tool, "tool:discount")
            }
            ToolRegistry.TOOL_EMI -> {
                context.startActivity(Intent(context, EmiActivity::class.java))
                return DispatchResult.Ready(tool, "tool:emi")
            }
            ToolRegistry.TOOL_INTEREST -> {
                context.startActivity(Intent(context, SipFdActivity::class.java))
                return DispatchResult.Ready(tool, "tool:interest")
            }
            ToolRegistry.TOOL_PERCENTAGE -> {
                context.startActivity(Intent(context, PercentageActivity::class.java))
                return DispatchResult.Ready(tool, "tool:percentage")
            }
            "tool_profit_margin" -> {
                context.startActivity(Intent(context, ProfitMarginActivity::class.java))
                return DispatchResult.Ready(tool, "tool:profit_margin")
            }
        }
        val routeKey = when (tool.id) {
            ToolRegistry.TOOL_CURRENCY -> "tool:currency"
            ToolRegistry.TOOL_BMI -> "tool:bmi"
            ToolRegistry.TOOL_AGE -> "tool:age"
            ToolRegistry.TOOL_DATE_DIFF -> "tool:date_diff"
            ToolRegistry.TOOL_DISCOUNT -> "tool:discount"
            ToolRegistry.TOOL_GST -> "tool:gst"
            ToolRegistry.TOOL_EMI -> "tool:emi"
            ToolRegistry.TOOL_TIP -> "tool:tip"
            ToolRegistry.TOOL_INTEREST -> "tool:interest"
            ToolRegistry.TOOL_PERCENTAGE -> "tool:percentage"
            ToolRegistry.TOOL_FUEL -> "tool:fuel"
            ToolRegistry.TOOL_BASE_N -> "tool:programmer"
            else -> "tool:unknown"
        }
        return DispatchResult.PendingModule(tool, routeKey)
    }
}
