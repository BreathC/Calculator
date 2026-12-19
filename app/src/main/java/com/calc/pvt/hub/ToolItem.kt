package com.calc.pvt.hub

import androidx.annotation.DrawableRes

enum class ToolCategory {
    DAILY_TOOL,
    UNIT_CONVERTER
}

/**
 * Metadata descriptor for a Daily Tool or Unit Converter item in [ToolRegistry].
 */
data class ToolItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val category: ToolCategory,
    val defaultOrder: Int,
    @param:DrawableRes val iconRes: Int,
    val searchKeywords: String
)
