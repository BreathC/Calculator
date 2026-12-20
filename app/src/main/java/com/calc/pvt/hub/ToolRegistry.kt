package com.calc.pvt.hub

import com.calc.pvt.R

/**
 * Authoritative catalog of 14 Daily Tools and 16 Unit Converters (30 tools total).
 */
object ToolRegistry {

    // 14 Daily Tool IDs
    const val TOOL_CURRENCY = "tool_currency"
    const val TOOL_METAL_RATES = "tool_metal_rates"
    const val TOOL_PROFIT_MARGIN = "tool_profit_margin"
    const val TOOL_BMI = "tool_bmi"
    const val TOOL_AGE = "tool_age"
    const val TOOL_DATE_DIFF = "tool_date_diff"
    const val TOOL_DISCOUNT = "tool_discount"
    const val TOOL_GST = "tool_gst"
    const val TOOL_EMI = "tool_emi"
    const val TOOL_TIP = "tool_tip"
    const val TOOL_INTEREST = "tool_interest"
    const val TOOL_PERCENTAGE = "tool_percentage"
    const val TOOL_FUEL = "tool_fuel"
    const val TOOL_TEXT_COUNTER = "tool_text_counter"

    // 16 Unit Converter IDs
    const val CONV_LENGTH = "conv_length"
    const val CONV_WEIGHT = "conv_weight"
    const val CONV_TEMP = "conv_temp"
    const val CONV_AREA = "conv_area"
    const val CONV_VOLUME = "conv_volume"
    const val CONV_SPEED = "conv_speed"
    const val CONV_TIME = "conv_time"
    const val CONV_DATA = "conv_data"
    const val CONV_ENERGY = "conv_energy"
    const val CONV_POWER = "conv_power"
    const val CONV_PRESSURE = "conv_pressure"
    const val CONV_ANGLE = "conv_angle"
    const val CONV_FREQUENCY = "conv_frequency"
    const val CONV_MILEAGE = "conv_mileage"
    const val CONV_FORCE = "conv_force"
    const val CONV_NUMERAL = "conv_numeral"

    val dailyTools: List<ToolItem> = listOf(
        ToolItem(TOOL_CURRENCY, "Currency", "Live & offline FX rates", ToolCategory.DAILY_TOOL, 0, R.drawable.ic_tool_currency, "fx exchange money dollar rupee euro"),
        ToolItem(TOOL_METAL_RATES, "Gold & Silver", "Live INR rates & jewelry GST", ToolCategory.DAILY_TOOL, 1, R.drawable.ic_tool_metal_rates, "gold silver bullion 24k 22k 18k jewelry inr metal rates"),
        ToolItem(TOOL_PROFIT_MARGIN, "Profit & Margin", "Margin, markup, ROI & reverse", ToolCategory.DAILY_TOOL, 2, R.drawable.ic_tool_profit_margin, "profit margin markup roi cost selling price reverse"),
        ToolItem(TOOL_BMI, "BMI", "Body mass & health range", ToolCategory.DAILY_TOOL, 3, R.drawable.ic_tool_bmi, "body mass index weight height health"),
        ToolItem(TOOL_AGE, "Age", "Exact years, months & days", ToolCategory.DAILY_TOOL, 4, R.drawable.ic_tool_age, "birthday dob years months days"),
        ToolItem(TOOL_DATE_DIFF, "Date Diff", "Days between two dates", ToolCategory.DAILY_TOOL, 5, R.drawable.ic_tool_date_diff, "calendar duration days weeks months"),
        ToolItem(TOOL_DISCOUNT, "Discount", "Sale price & final savings", ToolCategory.DAILY_TOOL, 6, R.drawable.ic_tool_discount, "sale off price savings coupon"),
        ToolItem(TOOL_GST, "GST / Tax", "Add or extract tax rates", ToolCategory.DAILY_TOOL, 7, R.drawable.ic_tool_gst, "vat tax invoice gst cgst sgst"),
        ToolItem(TOOL_EMI, "Loan / EMI", "Monthly payment & interest", ToolCategory.DAILY_TOOL, 8, R.drawable.ic_tool_emi, "loan emi mortgage bank installment"),
        ToolItem(TOOL_TIP, "Tip Split", "Bill split & tip per person", ToolCategory.DAILY_TOOL, 9, R.drawable.ic_tool_tip, "restaurant bill split gratuity"),
        ToolItem(TOOL_INTEREST, "Interest", "Simple & compound growth", ToolCategory.DAILY_TOOL, 10, R.drawable.ic_tool_interest, "compound simple savings sip"),
        ToolItem(TOOL_PERCENTAGE, "Percentage", "Change, ratio & share", ToolCategory.DAILY_TOOL, 11, R.drawable.ic_tool_percentage, "percent ratio increase decrease"),
        ToolItem(TOOL_FUEL, "Fuel Cost", "Trip distance & mileage", ToolCategory.DAILY_TOOL, 12, R.drawable.ic_tool_fuel, "gas petrol diesel trip cost"),
        ToolItem(TOOL_TEXT_COUNTER, "Text Counter", "Words, chars & reading time", ToolCategory.DAILY_TOOL, 13, R.drawable.ic_tool_text_counter, "text counter word character unicode reading speaking bytes paragraph line url email")
    )

    val unitConverters: List<ToolItem> = listOf(
        ToolItem(CONV_LENGTH, "Length", "m, km, ft, in, mi", ToolCategory.UNIT_CONVERTER, 0, R.drawable.ic_conv_length, "meter kilometer foot inch mile yard"),
        ToolItem(CONV_WEIGHT, "Weight", "kg, g, lb, oz, ton", ToolCategory.UNIT_CONVERTER, 1, R.drawable.ic_conv_weight, "mass kilogram gram pound ounce"),
        ToolItem(CONV_TEMP, "Temperature", "°C, °F, K", ToolCategory.UNIT_CONVERTER, 2, R.drawable.ic_conv_temp, "celsius fahrenheit kelvin heat"),
        ToolItem(CONV_AREA, "Area", "m², km², ft², acre, ha", ToolCategory.UNIT_CONVERTER, 3, R.drawable.ic_conv_area, "square meter acre hectare sqft"),
        ToolItem(CONV_VOLUME, "Volume", "L, mL, gal, m³, cup", ToolCategory.UNIT_CONVERTER, 4, R.drawable.ic_conv_volume, "liter milliliter gallon cubic"),
        ToolItem(CONV_SPEED, "Speed", "km/h, m/s, mph, knot", ToolCategory.UNIT_CONVERTER, 5, R.drawable.ic_conv_speed, "velocity mph kmh knot mach"),
        ToolItem(CONV_TIME, "Time", "s, min, hr, day, wk", ToolCategory.UNIT_CONVERTER, 6, R.drawable.ic_conv_time, "second minute hour day week year"),
        ToolItem(CONV_DATA, "Data", "B, KB, MB, GB, TB", ToolCategory.UNIT_CONVERTER, 7, R.drawable.ic_conv_data, "byte kilobyte megabyte gigabyte storage"),
        ToolItem(CONV_ENERGY, "Energy", "J, kJ, cal, kcal, kWh", ToolCategory.UNIT_CONVERTER, 8, R.drawable.ic_conv_energy, "joule calorie kwh btu work"),
        ToolItem(CONV_POWER, "Power", "W, kW, MW, hp, BTU/h", ToolCategory.UNIT_CONVERTER, 9, R.drawable.ic_conv_power, "watt kilowatt horsepower"),
        ToolItem(CONV_PRESSURE, "Pressure", "Pa, kPa, bar, psi, atm", ToolCategory.UNIT_CONVERTER, 10, R.drawable.ic_conv_pressure, "pascal bar psi atmosphere"),
        ToolItem(CONV_ANGLE, "Angle", "deg, rad, grad, rev", ToolCategory.UNIT_CONVERTER, 11, R.drawable.ic_conv_angle, "degree radian gradian turn"),
        ToolItem(CONV_FREQUENCY, "Frequency", "Hz, kHz, MHz, GHz", ToolCategory.UNIT_CONVERTER, 12, R.drawable.ic_conv_frequency, "hertz wave cycle"),
        ToolItem(CONV_MILEAGE, "Mileage", "km/L, mpg, L/100km", ToolCategory.UNIT_CONVERTER, 13, R.drawable.ic_conv_mileage, "fuel efficiency economy mpg"),
        ToolItem(CONV_FORCE, "Force", "N, kN, lbf, dyn", ToolCategory.UNIT_CONVERTER, 14, R.drawable.ic_conv_force, "newton pound force dyne"),
        ToolItem(CONV_NUMERAL, "Numeral", "Decimal, Roman, %", ToolCategory.UNIT_CONVERTER, 15, R.drawable.ic_conv_numeral, "roman numerals fraction percent")
    )

    val allTools: List<ToolItem> = dailyTools + unitConverters

    fun forCategory(category: ToolCategory): List<ToolItem> {
        return when (category) {
            ToolCategory.DAILY_TOOL -> dailyTools
            ToolCategory.UNIT_CONVERTER -> unitConverters
        }
    }

    fun findById(id: String): ToolItem? = allTools.firstOrNull { it.id == id }
}
