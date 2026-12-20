package com.calc.pvt.hub

import android.content.Context
import android.content.Intent
import com.calc.pvt.converter.UnitConversionEngine
import com.calc.pvt.converter.UnitConverterActivity
import com.calc.pvt.tools.AgeDateActivity
import com.calc.pvt.tools.BmiActivity
import com.calc.pvt.tools.DiscountActivity
import com.calc.pvt.tools.EmiActivity
import com.calc.pvt.tools.FuelCostActivity
import com.calc.pvt.tools.GstActivity
import com.calc.pvt.tools.MetalRatesActivity
import com.calc.pvt.tools.PercentageActivity
import com.calc.pvt.tools.PriceCompareActivity
import com.calc.pvt.tools.ProfitMarginActivity
import com.calc.pvt.tools.SipFdActivity
import com.calc.pvt.tools.TextCounterActivity
import com.calc.pvt.tools.TipSplitActivity

/**
 * Explicit router dispatching all 14 Daily Tools and 16 Unit Converters while recording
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
        val resolvedId = if (toolId == ToolRegistry.LEGACY_TOOL_AGE) {
            ToolRegistry.TOOL_DATE_DIFF
        } else {
            toolId
        }
        val tool = ToolRegistry.findById(resolvedId) ?: return null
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
            ToolRegistry.TOOL_PROFIT_MARGIN -> {
                context.startActivity(Intent(context, ProfitMarginActivity::class.java))
                return DispatchResult.Ready(tool, "tool:profit_margin")
            }
            ToolRegistry.TOOL_BMI -> {
                context.startActivity(Intent(context, BmiActivity::class.java))
                return DispatchResult.Ready(tool, "tool:bmi")
            }
            ToolRegistry.TOOL_DATE_DIFF -> {
                val intent = Intent(context, AgeDateActivity::class.java).apply {
                    putExtra(AgeDateActivity.EXTRA_INITIAL_TAB, AgeDateActivity.TAB_DATE_DIFF)
                }
                context.startActivity(intent)
                return DispatchResult.Ready(tool, "tool:date_diff")
            }
            ToolRegistry.TOOL_TIP -> {
                context.startActivity(Intent(context, TipSplitActivity::class.java))
                return DispatchResult.Ready(tool, "tool:tip")
            }
            ToolRegistry.TOOL_FUEL -> {
                context.startActivity(Intent(context, FuelCostActivity::class.java))
                return DispatchResult.Ready(tool, "tool:fuel")
            }
            ToolRegistry.TOOL_TEXT_COUNTER -> {
                context.startActivity(Intent(context, TextCounterActivity::class.java))
                return DispatchResult.Ready(tool, "tool:text_counter")
            }
            ToolRegistry.TOOL_METAL_RATES -> {
                context.startActivity(Intent(context, MetalRatesActivity::class.java))
                return DispatchResult.Ready(tool, "tool:metal_rates")
            }
            ToolRegistry.TOOL_PRICE_COMPARE -> {
                context.startActivity(Intent(context, PriceCompareActivity::class.java))
                return DispatchResult.Ready(tool, "tool:price_compare")
            }
        }
        val routeKey = when (tool.id) {
            ToolRegistry.TOOL_CURRENCY -> "tool:currency"
            ToolRegistry.TOOL_METAL_RATES -> "tool:metal_rates"
            ToolRegistry.TOOL_PRICE_COMPARE -> "tool:price_compare"
            ToolRegistry.TOOL_PROFIT_MARGIN -> "tool:profit_margin"
            ToolRegistry.TOOL_BMI -> "tool:bmi"
            ToolRegistry.TOOL_DATE_DIFF -> "tool:date_diff"
            ToolRegistry.TOOL_DISCOUNT -> "tool:discount"
            ToolRegistry.TOOL_GST -> "tool:gst"
            ToolRegistry.TOOL_EMI -> "tool:emi"
            ToolRegistry.TOOL_TIP -> "tool:tip"
            ToolRegistry.TOOL_INTEREST -> "tool:interest"
            ToolRegistry.TOOL_PERCENTAGE -> "tool:percentage"
            ToolRegistry.TOOL_FUEL -> "tool:fuel"
            ToolRegistry.TOOL_TEXT_COUNTER -> "tool:text_counter"
            else -> "tool:unknown"
        }
        return DispatchResult.PendingModule(tool, routeKey)
    }
}
