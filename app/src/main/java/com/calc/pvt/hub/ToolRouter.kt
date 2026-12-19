package com.calc.pvt.hub

import android.content.Context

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
            ToolCategory.UNIT_CONVERTER -> routeUnitConverter(tool)
            ToolCategory.DAILY_TOOL -> routeDailyTool(tool)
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

    private fun routeUnitConverter(tool: ToolItem): DispatchResult {
        val routeKey = when (tool.id) {
            ToolRegistry.CONV_LENGTH -> "converter:length"
            ToolRegistry.CONV_WEIGHT -> "converter:weight"
            ToolRegistry.CONV_TEMP -> "converter:temperature"
            ToolRegistry.CONV_AREA -> "converter:area"
            ToolRegistry.CONV_VOLUME -> "converter:volume"
            ToolRegistry.CONV_SPEED -> "converter:speed"
            ToolRegistry.CONV_TIME -> "converter:time"
            ToolRegistry.CONV_DATA -> "converter:data"
            ToolRegistry.CONV_ENERGY -> "converter:energy"
            ToolRegistry.CONV_POWER -> "converter:power"
            ToolRegistry.CONV_PRESSURE -> "converter:pressure"
            ToolRegistry.CONV_ANGLE -> "converter:angle"
            ToolRegistry.CONV_FREQUENCY -> "converter:frequency"
            ToolRegistry.CONV_MILEAGE -> "converter:mileage"
            ToolRegistry.CONV_FORCE -> "converter:force"
            ToolRegistry.CONV_NUMERAL -> "converter:numeral"
            else -> "converter:unknown"
        }
        return DispatchResult.PendingModule(tool, routeKey)
    }

    private fun routeDailyTool(tool: ToolItem): DispatchResult {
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
