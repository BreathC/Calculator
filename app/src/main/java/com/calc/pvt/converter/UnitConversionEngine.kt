package com.calc.pvt.converter

import com.calc.pvt.engine.NumberFormatter
import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
import java.math.RoundingMode

enum class ConversionCategory(val title: String) {
    CURRENCY("Currency"),
    LENGTH("Length"),
    AREA("Area"),
    VOLUME("Volume"),
    WEIGHT("Weight / Mass"),
    TEMPERATURE("Temperature"),
    SPEED("Speed"),
    TIME("Time"),
    DATA("Data / Storage"),
    POWER("Power"),
    PRESSURE("Pressure"),
    ENERGY("Energy"),
    ANGLE("Angle"),
    FUEL_EFFICIENCY("Fuel Efficiency"),
    FORCE("Force"),
    NUMERAL("Numeral Systems"),
    FREQUENCY("Frequency")
}

data class UnitDef(
    val code: String,
    val name: String,
    val symbol: String,
    val factorToBase: BigDecimal = BigDecimal.ONE
)

sealed class ConversionResult {
    data class Success(
        val rawValue: String,
        val formattedValue: String
    ) : ConversionResult()

    data class Error(val message: String) : ConversionResult()
}

/**
 * Pure-Kotlin 16+ category unit conversion engine using [BigDecimal] (`DECIMAL128`)
 * and [BigInteger] for numeral systems, eliminating floating-point drift.
 */
object UnitConversionEngine {

    private val MC = MathContext.DECIMAL128
    private val ZERO = BigDecimal.ZERO
    private val FIVE = BigDecimal("5")
    private val NINE = BigDecimal("9")
    private val THIRTY_TWO = BigDecimal("32")
    private val KELVIN_OFFSET = BigDecimal("273.15")
    private val ONE_HUNDRED = BigDecimal("100")
    private val KM_PER_MILE = BigDecimal("1.609344")
    private val LITERS_PER_US_GAL = BigDecimal("3.785411784")
    private val LITERS_PER_UK_GAL = BigDecimal("4.54609")
    private val MPG_US_TO_KML = KM_PER_MILE.divide(LITERS_PER_US_GAL, MC)
    private val MPG_UK_TO_KML = KM_PER_MILE.divide(LITERS_PER_UK_GAL, MC)

    val DEFAULT_CURRENCY_RATES_USD: Map<String, BigDecimal> = linkedMapOf(
        "USD" to BigDecimal("1.0"),
        "INR" to BigDecimal("85.40"),
        "EUR" to BigDecimal("0.92"),
        "GBP" to BigDecimal("0.79"),
        "JPY" to BigDecimal("153.50"),
        "AED" to BigDecimal("3.6725"),
        "SGD" to BigDecimal("1.34"),
        "AUD" to BigDecimal("1.54"),
        "CAD" to BigDecimal("1.41"),
        "CNY" to BigDecimal("7.24"),
        "BDT" to BigDecimal("119.50"),
        "CHF" to BigDecimal("0.88"),
        "SAR" to BigDecimal("3.75"),
        "QAR" to BigDecimal("3.64"),
        "KWD" to BigDecimal("0.307"),
        "OMR" to BigDecimal("0.3845"),
        "MYR" to BigDecimal("4.45"),
        "THB" to BigDecimal("34.30"),
        "IDR" to BigDecimal("15850.0"),
        "PHP" to BigDecimal("58.60"),
        "VND" to BigDecimal("25400.0"),
        "KRW" to BigDecimal("1395.0"),
        "HKD" to BigDecimal("7.78"),
        "TWD" to BigDecimal("32.50"),
        "NZD" to BigDecimal("1.68"),
        "SEK" to BigDecimal("10.90"),
        "NOK" to BigDecimal("11.05"),
        "DKK" to BigDecimal("6.86"),
        "PLN" to BigDecimal("4.06"),
        "TRY" to BigDecimal("34.50"),
        "ZAR" to BigDecimal("18.10"),
        "BRL" to BigDecimal("5.80"),
        "MXN" to BigDecimal("20.20"),
        "RUB" to BigDecimal("99.50"),
        "PKR" to BigDecimal("278.0"),
        "LKR" to BigDecimal("291.0"),
        "NPR" to BigDecimal("136.64")
    )

    private val CURRENCY_UNITS: List<UnitDef> = listOf(
        UnitDef("USD", "US Dollar", "$"),
        UnitDef("INR", "Indian Rupee", "₹"),
        UnitDef("EUR", "Euro", "€"),
        UnitDef("GBP", "British Pound", "£"),
        UnitDef("JPY", "Japanese Yen", "¥"),
        UnitDef("AED", "UAE Dirham", "د.إ"),
        UnitDef("SGD", "Singapore Dollar", "S$"),
        UnitDef("AUD", "Australian Dollar", "A$"),
        UnitDef("CAD", "Canadian Dollar", "C$"),
        UnitDef("CNY", "Chinese Yuan", "¥"),
        UnitDef("BDT", "Bangladeshi Taka", "৳"),
        UnitDef("CHF", "Swiss Franc", "Fr"),
        UnitDef("SAR", "Saudi Riyal", "﷼"),
        UnitDef("QAR", "Qatari Riyal", "﷼"),
        UnitDef("KWD", "Kuwaiti Dinar", "د.ك"),
        UnitDef("OMR", "Omani Rial", "﷼"),
        UnitDef("MYR", "Malaysian Ringgit", "RM"),
        UnitDef("THB", "Thai Baht", "฿"),
        UnitDef("IDR", "Indonesian Rupiah", "Rp"),
        UnitDef("PHP", "Philippine Peso", "₱"),
        UnitDef("VND", "Vietnamese Dong", "₫"),
        UnitDef("KRW", "South Korean Won", "₩"),
        UnitDef("HKD", "Hong Kong Dollar", "HK$"),
        UnitDef("TWD", "Taiwan Dollar", "NT$"),
        UnitDef("NZD", "New Zealand Dollar", "NZ$"),
        UnitDef("SEK", "Swedish Krona", "kr"),
        UnitDef("NOK", "Norwegian Krone", "kr"),
        UnitDef("DKK", "Danish Krone", "kr"),
        UnitDef("PLN", "Polish Zloty", "zł"),
        UnitDef("TRY", "Turkish Lira", "₺"),
        UnitDef("ZAR", "South African Rand", "R"),
        UnitDef("BRL", "Brazilian Real", "R$"),
        UnitDef("MXN", "Mexican Peso", "MX$"),
        UnitDef("RUB", "Russian Ruble", "₽"),
        UnitDef("PKR", "Pakistani Rupee", "₨"),
        UnitDef("LKR", "Sri Lankan Rupee", "Rs"),
        UnitDef("NPR", "Nepalese Rupee", "Rs")
    )

    private val LENGTH_UNITS = listOf(
        UnitDef("mm", "Millimeter", "mm", BigDecimal("0.001")),
        UnitDef("cm", "Centimeter", "cm", BigDecimal("0.01")),
        UnitDef("m", "Meter", "m", BigDecimal.ONE),
        UnitDef("km", "Kilometer", "km", BigDecimal("1000")),
        UnitDef("in", "Inch", "in", BigDecimal("0.0254")),
        UnitDef("ft", "Foot", "ft", BigDecimal("0.3048")),
        UnitDef("yd", "Yard", "yd", BigDecimal("0.9144")),
        UnitDef("mi", "Mile", "mi", BigDecimal("1609.344")),
        UnitDef("nmi", "Nautical Mile", "nmi", BigDecimal("1852"))
    )

    private val AREA_UNITS = listOf(
        UnitDef("mm²", "Square Millimeter", "mm²", BigDecimal("0.000001")),
        UnitDef("cm²", "Square Centimeter", "cm²", BigDecimal("0.0001")),
        UnitDef("m²", "Square Meter", "m²", BigDecimal.ONE),
        UnitDef("km²", "Square Kilometer", "km²", BigDecimal("1000000")),
        UnitDef("ha", "Hectare", "ha", BigDecimal("10000")),
        UnitDef("acre", "Acre", "ac", BigDecimal("4046.8564224")),
        UnitDef("ft²", "Square Foot", "ft²", BigDecimal("0.09290304")),
        UnitDef("yd²", "Square Yard", "yd²", BigDecimal("0.83612736")),
        UnitDef("sq mi", "Square Mile", "mi²", BigDecimal("2589988.110336")),
        UnitDef("bigha", "Bigha", "bigha", BigDecimal("2529.285264")),
        UnitDef("katha", "Katha", "katha", BigDecimal("126.4642632"))
    )

    private val VOLUME_UNITS = listOf(
        UnitDef("mL", "Milliliter", "mL", BigDecimal("0.001")),
        UnitDef("L", "Liter", "L", BigDecimal.ONE),
        UnitDef("m³", "Cubic Meter", "m³", BigDecimal("1000")),
        UnitDef("tsp", "Teaspoon (US)", "tsp", BigDecimal("0.00492892159375")),
        UnitDef("tbsp", "Tablespoon (US)", "tbsp", BigDecimal("0.01478676478125")),
        UnitDef("fl oz", "Fluid Ounce (US)", "fl oz", BigDecimal("0.0295735295625")),
        UnitDef("cup", "Cup (US)", "cup", BigDecimal("0.2365882365")),
        UnitDef("pt", "Pint (US)", "pt", BigDecimal("0.473176473")),
        UnitDef("qt", "Quart (US)", "qt", BigDecimal("0.946352946")),
        UnitDef("gal", "Gallon (US)", "gal", BigDecimal("3.785411784"))
    )

    private val WEIGHT_UNITS = listOf(
        UnitDef("mg", "Milligram", "mg", BigDecimal("0.000001")),
        UnitDef("g", "Gram", "g", BigDecimal("0.001")),
        UnitDef("kg", "Kilogram", "kg", BigDecimal.ONE),
        UnitDef("t", "Metric Ton", "t", BigDecimal("1000")),
        UnitDef("oz", "Ounce", "oz", BigDecimal("0.028349523125")),
        UnitDef("lb", "Pound", "lb", BigDecimal("0.45359237")),
        UnitDef("st", "Stone", "st", BigDecimal("6.35029318"))
    )

    private val TEMPERATURE_UNITS = listOf(
        UnitDef("C", "Celsius", "°C"),
        UnitDef("F", "Fahrenheit", "°F"),
        UnitDef("K", "Kelvin", "K")
    )

    private val SPEED_UNITS = listOf(
        UnitDef("m/s", "Meters per Second", "m/s", BigDecimal.ONE),
        UnitDef("km/h", "Kilometers per Hour", "km/h", BigDecimal("1000").divide(BigDecimal("3600"), MC)),
        UnitDef("mph", "Miles per Hour", "mph", BigDecimal("0.44704")),
        UnitDef("knot", "Knot", "kn", BigDecimal("1852").divide(BigDecimal("3600"), MC)),
        UnitDef("Mach", "Mach (Std Atm)", "Ma", BigDecimal("340.29"))
    )

    private val TIME_UNITS = listOf(
        UnitDef("ms", "Millisecond", "ms", BigDecimal("0.001")),
        UnitDef("s", "Second", "s", BigDecimal.ONE),
        UnitDef("min", "Minute", "min", BigDecimal("60")),
        UnitDef("hr", "Hour", "hr", BigDecimal("3600")),
        UnitDef("day", "Day", "d", BigDecimal("86400")),
        UnitDef("week", "Week", "wk", BigDecimal("604800")),
        UnitDef("month", "Month (Avg)", "mo", BigDecimal("2629800")),
        UnitDef("year", "Year (365.25d)", "yr", BigDecimal("31557600"))
    )

    private val DATA_UNITS = listOf(
        UnitDef("bit", "Bit", "b", BigDecimal("0.125")),
        UnitDef("B", "Byte", "B", BigDecimal.ONE),
        UnitDef("KB", "Kilobyte (10³)", "KB", BigDecimal("1000")),
        UnitDef("MB", "Megabyte (10⁶)", "MB", BigDecimal("1000000")),
        UnitDef("GB", "Gigabyte (10⁹)", "GB", BigDecimal("1000000000")),
        UnitDef("TB", "Terabyte (10¹²)", "TB", BigDecimal("1000000000000")),
        UnitDef("KiB", "Kibibyte (2¹⁰)", "KiB", BigDecimal("1024")),
        UnitDef("MiB", "Mebibyte (2²⁰)", "MiB", BigDecimal("1048576")),
        UnitDef("GiB", "Gibibyte (2³⁰)", "GiB", BigDecimal("1073741824"))
    )

    private val POWER_UNITS = listOf(
        UnitDef("W", "Watt", "W", BigDecimal.ONE),
        UnitDef("kW", "Kilowatt", "kW", BigDecimal("1000")),
        UnitDef("MW", "Megawatt", "MW", BigDecimal("1000000")),
        UnitDef("hp", "Horsepower (Mech)", "hp", BigDecimal("745.69987158227022")),
        UnitDef("BTU/h", "BTU per Hour", "BTU/h", BigDecimal("0.2930710701722222"))
    )

    private val PRESSURE_UNITS = listOf(
        UnitDef("Pa", "Pascal", "Pa", BigDecimal.ONE),
        UnitDef("kPa", "Kilopascal", "kPa", BigDecimal("1000")),
        UnitDef("bar", "Bar", "bar", BigDecimal("100000")),
        UnitDef("atm", "Atmosphere", "atm", BigDecimal("101325")),
        UnitDef("psi", "Pounds / Sq Inch", "psi", BigDecimal("6894.757293168361")),
        UnitDef("mmHg", "Millimeter of Mercury", "mmHg", BigDecimal("133.322387415"))
    )

    private val ENERGY_UNITS = listOf(
        UnitDef("J", "Joule", "J", BigDecimal.ONE),
        UnitDef("kJ", "Kilojoule", "kJ", BigDecimal("1000")),
        UnitDef("cal", "Calorie", "cal", BigDecimal("4.184")),
        UnitDef("kcal", "Kilocalorie", "kcal", BigDecimal("4184")),
        UnitDef("Wh", "Watt-Hour", "Wh", BigDecimal("3600")),
        UnitDef("kWh", "Kilowatt-Hour", "kWh", BigDecimal("3600000")),
        UnitDef("BTU", "British Thermal Unit", "BTU", BigDecimal("1055.05585262"))
    )

    private val ANGLE_UNITS = listOf(
        UnitDef("deg", "Degree", "°", BigDecimal.ONE),
        UnitDef("rad", "Radian", "rad", BigDecimal("57.29577951308232087679815481410517")),
        UnitDef("grad", "Gradian", "grad", BigDecimal("0.9")),
        UnitDef("arcmin", "Arcminute", "′", BigDecimal.ONE.divide(BigDecimal("60"), MC)),
        UnitDef("arcsec", "Arcsecond", "″", BigDecimal.ONE.divide(BigDecimal("3600"), MC))
    )

    private val FUEL_UNITS = listOf(
        UnitDef("km/L", "Kilometers per Liter", "km/L"),
        UnitDef("L/100km", "Liters per 100 km", "L/100km"),
        UnitDef("MPG_US", "Miles per Gallon (US)", "mpg US"),
        UnitDef("MPG_UK", "Miles per Gallon (UK)", "mpg UK")
    )

    private val FORCE_UNITS = listOf(
        UnitDef("N", "Newton", "N", BigDecimal.ONE),
        UnitDef("kN", "Kilonewton", "kN", BigDecimal("1000")),
        UnitDef("lbf", "Pound-Force", "lbf", BigDecimal("4.4482216152605")),
        UnitDef("kgf", "Kilogram-Force", "kgf", BigDecimal("9.80665")),
        UnitDef("dyn", "Dyne", "dyn", BigDecimal("0.00001"))
    )

    private val NUMERAL_UNITS = listOf(
        UnitDef("DEC", "Decimal (Base 10)", "DEC"),
        UnitDef("HEX", "Hexadecimal (Base 16)", "HEX"),
        UnitDef("BIN", "Binary (Base 2)", "BIN"),
        UnitDef("OCT", "Octal (Base 8)", "OCT")
    )

    private val FREQUENCY_UNITS = listOf(
        UnitDef("Hz", "Hertz", "Hz", BigDecimal.ONE),
        UnitDef("kHz", "Kilohertz", "kHz", BigDecimal("1000")),
        UnitDef("MHz", "Megahertz", "MHz", BigDecimal("1000000")),
        UnitDef("GHz", "Gigahertz", "GHz", BigDecimal("1000000000"))
    )

    fun unitsFor(category: ConversionCategory): List<UnitDef> {
        return when (category) {
            ConversionCategory.CURRENCY -> CURRENCY_UNITS
            ConversionCategory.LENGTH -> LENGTH_UNITS
            ConversionCategory.AREA -> AREA_UNITS
            ConversionCategory.VOLUME -> VOLUME_UNITS
            ConversionCategory.WEIGHT -> WEIGHT_UNITS
            ConversionCategory.TEMPERATURE -> TEMPERATURE_UNITS
            ConversionCategory.SPEED -> SPEED_UNITS
            ConversionCategory.TIME -> TIME_UNITS
            ConversionCategory.DATA -> DATA_UNITS
            ConversionCategory.POWER -> POWER_UNITS
            ConversionCategory.PRESSURE -> PRESSURE_UNITS
            ConversionCategory.ENERGY -> ENERGY_UNITS
            ConversionCategory.ANGLE -> ANGLE_UNITS
            ConversionCategory.FUEL_EFFICIENCY -> FUEL_UNITS
            ConversionCategory.FORCE -> FORCE_UNITS
            ConversionCategory.NUMERAL -> NUMERAL_UNITS
            ConversionCategory.FREQUENCY -> FREQUENCY_UNITS
        }
    }

    fun defaultPair(category: ConversionCategory): Pair<UnitDef, UnitDef> {
        val list = unitsFor(category)
        return when (category) {
            ConversionCategory.CURRENCY -> list[0] to list[1] // USD -> INR
            ConversionCategory.LENGTH -> list[3] to list[2] // km -> m
            ConversionCategory.WEIGHT -> list[2] to list[5] // kg -> lb
            ConversionCategory.TEMPERATURE -> list[0] to list[1] // °C -> °F
            ConversionCategory.NUMERAL -> list[0] to list[1] // DEC -> HEX
            ConversionCategory.FUEL_EFFICIENCY -> list[0] to list[1] // km/L -> L/100km
            else -> list[0] to list[1]
        }
    }

    fun convert(
        category: ConversionCategory,
        rawInput: String,
        fromUnit: UnitDef,
        toUnit: UnitDef,
        indianGrouping: Boolean = false,
        decimalPrecision: Int = 10,
        currencyRatesUsd: Map<String, BigDecimal> = DEFAULT_CURRENCY_RATES_USD
    ): ConversionResult {
        val trimmed = rawInput.trim().replace('−', '-')
        if (trimmed.isEmpty() || trimmed == "-" || trimmed == ".") {
            return ConversionResult.Success("0", "0")
        }

        if (category == ConversionCategory.NUMERAL) {
            return convertNumeral(trimmed, fromUnit.code, toUnit.code)
        }

        val inputVal = try {
            BigDecimal(trimmed)
        } catch (_: NumberFormatException) {
            return ConversionResult.Error("Invalid number")
        }

        val resultVal = try {
            when (category) {
                ConversionCategory.TEMPERATURE -> convertTemperature(inputVal, fromUnit.code, toUnit.code)
                ConversionCategory.FUEL_EFFICIENCY -> convertFuelEfficiency(inputVal, fromUnit.code, toUnit.code)
                ConversionCategory.CURRENCY -> convertCurrency(inputVal, fromUnit.code, toUnit.code, currencyRatesUsd)
                else -> convertLinear(inputVal, fromUnit, toUnit)
            }
        } catch (e: IllegalArgumentException) {
            return ConversionResult.Error(e.message ?: "Error")
        } catch (_: ArithmeticException) {
            return ConversionResult.Error("Overflow")
        }

        val cleaned = if (resultVal.compareTo(BigDecimal.ZERO) == 0) {
            ZERO
        } else {
            resultVal.setScale(decimalPrecision.coerceIn(1, 12), RoundingMode.HALF_UP).stripTrailingZeros()
        }
        val finalBd = if (cleaned.compareTo(ZERO) == 0) ZERO else cleaned
        val rawStr = finalBd.toPlainString()
        val formatted = NumberFormatter.format(finalBd, indianGrouping, decimalPrecision)
        return ConversionResult.Success(rawStr, formatted)
    }

    private fun convertLinear(value: BigDecimal, from: UnitDef, to: UnitDef): BigDecimal {
        if (from.code == to.code) return value
        val baseVal = value.multiply(from.factorToBase, MC)
        return baseVal.divide(to.factorToBase, MC)
    }

    private fun convertCurrency(
        value: BigDecimal,
        fromCode: String,
        toCode: String,
        ratesUsd: Map<String, BigDecimal>
    ): BigDecimal {
        if (fromCode == toCode) return value
        val fromRate = ratesUsd[fromCode] ?: DEFAULT_CURRENCY_RATES_USD[fromCode]
            ?: throw IllegalArgumentException("Unknown currency $fromCode")
        val toRate = ratesUsd[toCode] ?: DEFAULT_CURRENCY_RATES_USD[toCode]
            ?: throw IllegalArgumentException("Unknown currency $toCode")
        if (fromRate.compareTo(ZERO) <= 0) {
            throw IllegalArgumentException("Invalid rate")
        }
        return value.multiply(toRate, MC).divide(fromRate, MC)
    }

    private fun convertTemperature(value: BigDecimal, fromCode: String, toCode: String): BigDecimal {
        if (fromCode == toCode) return value
        val celsius = when (fromCode) {
            "C" -> value
            "F" -> value.subtract(THIRTY_TWO, MC).multiply(FIVE, MC).divide(NINE, MC)
            "K" -> value.subtract(KELVIN_OFFSET, MC)
            else -> throw IllegalArgumentException("Unknown temperature unit")
        }
        return when (toCode) {
            "C" -> celsius
            "F" -> celsius.multiply(NINE, MC).divide(FIVE, MC).add(THIRTY_TWO, MC)
            "K" -> celsius.add(KELVIN_OFFSET, MC)
            else -> throw IllegalArgumentException("Unknown temperature unit")
        }
    }

    private fun convertFuelEfficiency(value: BigDecimal, fromCode: String, toCode: String): BigDecimal {
        if (fromCode == toCode) return value
        if (value.compareTo(ZERO) == 0) return ZERO
        if (value.signum() < 0) throw IllegalArgumentException("Must be non-negative")

        val kmPerLiter = when (fromCode) {
            "km/L" -> value
            "L/100km" -> ONE_HUNDRED.divide(value, MC)
            "MPG_US" -> value.multiply(MPG_US_TO_KML, MC)
            "MPG_UK" -> value.multiply(MPG_UK_TO_KML, MC)
            else -> throw IllegalArgumentException("Unknown fuel unit")
        }

        return when (toCode) {
            "km/L" -> kmPerLiter
            "L/100km" -> ONE_HUNDRED.divide(kmPerLiter, MC)
            "MPG_US" -> kmPerLiter.divide(MPG_US_TO_KML, MC)
            "MPG_UK" -> kmPerLiter.divide(MPG_UK_TO_KML, MC)
            else -> throw IllegalArgumentException("Unknown fuel unit")
        }
    }

    private fun convertNumeral(raw: String, fromCode: String, toCode: String): ConversionResult {
        val fromRadix = radixForCode(fromCode)
        val toRadix = radixForCode(toCode)
        val parsed = try {
            BigInteger(raw.uppercase(), fromRadix)
        } catch (_: NumberFormatException) {
            return ConversionResult.Error("Invalid $fromCode digit")
        }
        val out = parsed.toString(toRadix).uppercase()
        return ConversionResult.Success(rawValue = out, formattedValue = out)
    }

    fun formatUnitPillLabel(category: ConversionCategory, unit: UnitDef): String {
        if (category == ConversionCategory.CURRENCY) {
            return "${unit.code} (${unit.symbol})"
        }
        return unit.symbol
    }

    fun radixForCode(code: String): Int {
        return when (code) {
            "BIN" -> 2
            "OCT" -> 8
            "HEX" -> 16
            else -> 10
        }
    }

    fun categoryFromToolId(toolId: String): ConversionCategory? {
        return when (toolId) {
            "tool_currency" -> ConversionCategory.CURRENCY
            "conv_length" -> ConversionCategory.LENGTH
            "conv_weight" -> ConversionCategory.WEIGHT
            "conv_temp" -> ConversionCategory.TEMPERATURE
            "conv_area" -> ConversionCategory.AREA
            "conv_volume" -> ConversionCategory.VOLUME
            "conv_speed" -> ConversionCategory.SPEED
            "conv_time" -> ConversionCategory.TIME
            "conv_data" -> ConversionCategory.DATA
            "conv_energy" -> ConversionCategory.ENERGY
            "conv_power" -> ConversionCategory.POWER
            "conv_pressure" -> ConversionCategory.PRESSURE
            "conv_angle" -> ConversionCategory.ANGLE
            "conv_frequency" -> ConversionCategory.FREQUENCY
            "conv_mileage" -> ConversionCategory.FUEL_EFFICIENCY
            "conv_force" -> ConversionCategory.FORCE
            "conv_numeral" -> ConversionCategory.NUMERAL
            else -> null
        }
    }
}
