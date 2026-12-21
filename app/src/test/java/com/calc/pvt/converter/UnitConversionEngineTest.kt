package com.calc.pvt.converter

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.util.concurrent.atomic.AtomicBoolean

class UnitConversionEngineTest {

    private fun unit(category: ConversionCategory, code: String): UnitDef {
        return UnitConversionEngine.unitsFor(category).first { it.code == code }
    }

    private fun assertConverted(
        category: ConversionCategory,
        input: String,
        fromCode: String,
        toCode: String,
        expectedRaw: String
    ) {
        val result = UnitConversionEngine.convert(
            category = category,
            rawInput = input,
            fromUnit = unit(category, fromCode),
            toUnit = unit(category, toCode)
        )
        assertTrue("Expected Success for $category $input $fromCode->$toCode, got $result", result is ConversionResult.Success)
        val actual = (result as ConversionResult.Success).rawValue
        assertEquals(
            "Mismatch for $category $input $fromCode->$toCode: expected $expectedRaw, got $actual",
            0,
            BigDecimal(expectedRaw).compareTo(BigDecimal(actual))
        )
    }

    @Test
    fun currency_has30PlusMajorCurrenciesAndConvertsPrecisely() {
        val currencies = UnitConversionEngine.unitsFor(ConversionCategory.CURRENCY)
        assertTrue(currencies.size >= 30)
        val codes = currencies.map { it.code }.toSet()
        listOf("INR", "USD", "EUR", "GBP", "JPY", "AED", "SGD", "AUD", "CAD", "CNY", "BDT")
            .forEach { assertTrue("Missing currency $it", codes.contains(it)) }

        assertConverted(ConversionCategory.CURRENCY, "10", "USD", "INR", "854")
        assertConverted(ConversionCategory.CURRENCY, "85.4", "INR", "USD", "1")
    }

    @Test
    fun lengthAreaVolumeWeight_convertWithBigDecimalPrecision() {
        assertConverted(ConversionCategory.LENGTH, "1", "km", "m", "1000")
        assertConverted(ConversionCategory.LENGTH, "1", "ft", "in", "12")
        assertConverted(ConversionCategory.LENGTH, "1", "mi", "km", "1.609344")

        assertConverted(ConversionCategory.AREA, "1", "ha", "m²", "10000")
        assertConverted(ConversionCategory.AREA, "1", "acre", "ft²", "43560")

        assertConverted(ConversionCategory.VOLUME, "1", "L", "mL", "1000")
        assertConverted(ConversionCategory.VOLUME, "1", "gal", "L", "3.785411784")

        assertConverted(ConversionCategory.WEIGHT, "1", "kg", "g", "1000")
        assertConverted(ConversionCategory.WEIGHT, "1", "lb", "oz", "16")
    }

    @Test
    fun temperature_exactNegativeAndOffsetFormulas() {
        assertConverted(ConversionCategory.TEMPERATURE, "-40", "C", "F", "-40")
        assertConverted(ConversionCategory.TEMPERATURE, "-40", "F", "C", "-40")
        assertConverted(ConversionCategory.TEMPERATURE, "0", "C", "F", "32")
        assertConverted(ConversionCategory.TEMPERATURE, "100", "C", "K", "373.15")
        assertConverted(ConversionCategory.TEMPERATURE, "273.15", "K", "C", "0")
    }

    @Test
    fun speedTimeDataPowerPressureEnergyAngleForceFrequency_allConvertAccurately() {
        assertConverted(ConversionCategory.SPEED, "36", "km/h", "m/s", "10")
        assertConverted(ConversionCategory.TIME, "1", "day", "hr", "24")
        assertConverted(ConversionCategory.TIME, "1", "year", "month", "12")
        assertConverted(ConversionCategory.DATA, "1", "KiB", "B", "1024")
        assertConverted(ConversionCategory.DATA, "1", "KB", "B", "1000")
        assertConverted(ConversionCategory.DATA, "8", "bit", "B", "1")
        assertConverted(ConversionCategory.POWER, "2.5", "kW", "W", "2500")
        assertConverted(ConversionCategory.PRESSURE, "1", "atm", "kPa", "101.325")
        assertConverted(ConversionCategory.ENERGY, "1", "kWh", "J", "3600000")
        assertConverted(ConversionCategory.ENERGY, "1", "kcal", "cal", "1000")
        assertConverted(ConversionCategory.ANGLE, "90", "deg", "grad", "100")
        assertConverted(ConversionCategory.ANGLE, "1", "deg", "arcmin", "60")
        assertConverted(ConversionCategory.FORCE, "1", "kN", "N", "1000")
        assertConverted(ConversionCategory.FORCE, "1", "kgf", "N", "9.80665")
        assertConverted(ConversionCategory.FREQUENCY, "2.4", "GHz", "MHz", "2400")
    }

    @Test
    fun fuelEfficiency_exactInverseL100KmAndKmPerLiter() {
        assertConverted(ConversionCategory.FUEL_EFFICIENCY, "10", "km/L", "L/100km", "10")
        assertConverted(ConversionCategory.FUEL_EFFICIENCY, "20", "km/L", "L/100km", "5")
        assertConverted(ConversionCategory.FUEL_EFFICIENCY, "5", "L/100km", "km/L", "20")
        assertConverted(ConversionCategory.FUEL_EFFICIENCY, "0", "km/L", "L/100km", "0")
    }

    @Test
    fun numeralSystems_bigIntegerAllBasesAndErrorGuard() {
        val dec = unit(ConversionCategory.NUMERAL, "DEC")
        val hex = unit(ConversionCategory.NUMERAL, "HEX")
        val bin = unit(ConversionCategory.NUMERAL, "BIN")
        val oct = unit(ConversionCategory.NUMERAL, "OCT")

        val toHex = UnitConversionEngine.convert(ConversionCategory.NUMERAL, "255", dec, hex) as ConversionResult.Success
        assertEquals("FF", toHex.rawValue)

        val toBin = UnitConversionEngine.convert(ConversionCategory.NUMERAL, "FF", hex, bin) as ConversionResult.Success
        assertEquals("11111111", toBin.rawValue)

        val toOct = UnitConversionEngine.convert(ConversionCategory.NUMERAL, "11111111", bin, oct) as ConversionResult.Success
        assertEquals("377", toOct.rawValue)

        // Required explicit verification cases
        val hexFfToDec = UnitConversionEngine.convert(ConversionCategory.NUMERAL, "FF", hex, dec) as ConversionResult.Success
        assertEquals("255", hexFfToDec.rawValue)

        val bin1010ToHex = UnitConversionEngine.convert(ConversionCategory.NUMERAL, "1010", bin, hex) as ConversionResult.Success
        assertEquals("A", bin1010ToHex.rawValue)

        val oct77ToDec = UnitConversionEngine.convert(ConversionCategory.NUMERAL, "77", oct, dec) as ConversionResult.Success
        assertEquals("63", oct77ToDec.rawValue)

        val negHex = UnitConversionEngine.convert(ConversionCategory.NUMERAL, "-255", dec, hex) as ConversionResult.Success
        assertEquals("-FF", negHex.rawValue)

        val invalidBin = UnitConversionEngine.convert(ConversionCategory.NUMERAL, "2", bin, dec)
        assertTrue(invalidBin is ConversionResult.Error)
    }

    @Test
    fun unitPillLabelFormatter_removesRedundantDuplicatesButPreservesCurrency() {
        // Currency keeps CODE (Symbol)
        assertEquals(
            "USD ($)",
            UnitConversionEngine.formatUnitPillLabel(ConversionCategory.CURRENCY, unit(ConversionCategory.CURRENCY, "USD"))
        )
        assertEquals(
            "INR (₹)",
            UnitConversionEngine.formatUnitPillLabel(ConversionCategory.CURRENCY, unit(ConversionCategory.CURRENCY, "INR"))
        )

        // Non-currency categories return clean symbol only (zero kg (kg) / DEC (DEC) / C (°C))
        assertEquals("kg", UnitConversionEngine.formatUnitPillLabel(ConversionCategory.WEIGHT, unit(ConversionCategory.WEIGHT, "kg")))
        assertEquals("lb", UnitConversionEngine.formatUnitPillLabel(ConversionCategory.WEIGHT, unit(ConversionCategory.WEIGHT, "lb")))
        assertEquals("km", UnitConversionEngine.formatUnitPillLabel(ConversionCategory.LENGTH, unit(ConversionCategory.LENGTH, "km")))
        assertEquals("°C", UnitConversionEngine.formatUnitPillLabel(ConversionCategory.TEMPERATURE, unit(ConversionCategory.TEMPERATURE, "C")))
        assertEquals("°F", UnitConversionEngine.formatUnitPillLabel(ConversionCategory.TEMPERATURE, unit(ConversionCategory.TEMPERATURE, "F")))
        assertEquals("°", UnitConversionEngine.formatUnitPillLabel(ConversionCategory.ANGLE, unit(ConversionCategory.ANGLE, "deg")))
        assertEquals("W", UnitConversionEngine.formatUnitPillLabel(ConversionCategory.POWER, unit(ConversionCategory.POWER, "W")))
        assertEquals("ms", UnitConversionEngine.formatUnitPillLabel(ConversionCategory.TIME, unit(ConversionCategory.TIME, "ms")))
        assertEquals("N", UnitConversionEngine.formatUnitPillLabel(ConversionCategory.FORCE, unit(ConversionCategory.FORCE, "N")))
        assertEquals("km/L", UnitConversionEngine.formatUnitPillLabel(ConversionCategory.FUEL_EFFICIENCY, unit(ConversionCategory.FUEL_EFFICIENCY, "km/L")))
        assertEquals("L/100km", UnitConversionEngine.formatUnitPillLabel(ConversionCategory.FUEL_EFFICIENCY, unit(ConversionCategory.FUEL_EFFICIENCY, "L/100km")))
        assertEquals("DEC", UnitConversionEngine.formatUnitPillLabel(ConversionCategory.NUMERAL, unit(ConversionCategory.NUMERAL, "DEC")))
        assertEquals("HEX", UnitConversionEngine.formatUnitPillLabel(ConversionCategory.NUMERAL, unit(ConversionCategory.NUMERAL, "HEX")))
        assertEquals("BIN", UnitConversionEngine.formatUnitPillLabel(ConversionCategory.NUMERAL, unit(ConversionCategory.NUMERAL, "BIN")))
        assertEquals("OCT", UnitConversionEngine.formatUnitPillLabel(ConversionCategory.NUMERAL, unit(ConversionCategory.NUMERAL, "OCT")))

        // Exhaustive check: ZERO non-currency unit pill contains parentheses like "X (X)"
        for (cat in ConversionCategory.entries) {
            if (cat == ConversionCategory.CURRENCY) continue
            for (u in UnitConversionEngine.unitsFor(cat)) {
                val pill = UnitConversionEngine.formatUnitPillLabel(cat, u)
                assertFalse("Unexpected redundant parentheses in $cat pill: $pill", pill.contains("("))
            }
        }
    }

    @Test
    fun blankInput_returnsZeroCalmlyAcrossAll16Categories() {
        for (cat in ConversionCategory.entries) {
            val pair = UnitConversionEngine.defaultPair(cat)
            val blank = UnitConversionEngine.convert(cat, "", pair.first, pair.second)
            assertTrue("Expected Success for blank $cat", blank is ConversionResult.Success)
            assertEquals("0", (blank as ConversionResult.Success).formattedValue)
        }
    }

    @Test
    fun currencyRateRepository_offlineFallbackLiveUpdateAndCancel() {
        val prefs = FakeSharedPreferences()
        val repo = CurrencyRateRepository(prefs, TestRatesCodec)

        // Baseline available offline immediately
        val initial = repo.getSnapshot()
        assertFalse(initial.isLiveCached)
        assertEquals(BigDecimal("85.40"), initial.ratesUsd["INR"])

        // Offline network failure preserves bundled snapshot
        val offlineOutcome = repo.fetchLatestRatesBlocking(AtomicBoolean(false)) { null }
        assertTrue(offlineOutcome is CurrencyRateRepository.FetchOutcome.Offline)
        assertFalse(offlineOutcome.let { (it as CurrencyRateRepository.FetchOutcome.Offline).snapshot.isLiveCached })

        // Cancelled fetch does not save or update
        val cancelled = repo.fetchLatestRatesBlocking(AtomicBoolean(true)) { "INR=90.0" }
        assertTrue(cancelled is CurrencyRateRepository.FetchOutcome.Offline)
        assertEquals(0, prefs.applyCallCount)

        // Live fetch updates cache via apply() and reloads in new instance
        val updated = repo.fetchLatestRatesBlocking(AtomicBoolean(false)) { "INR=86.25\nEUR=0.95" }
        assertTrue(updated is CurrencyRateRepository.FetchOutcome.Updated)
        assertEquals(0, prefs.commitCallCount)
        assertEquals(1, prefs.applyCallCount)

        val reloaded = CurrencyRateRepository(prefs, TestRatesCodec)
        assertTrue(reloaded.getSnapshot().isLiveCached)
        assertEquals(BigDecimal("86.25"), reloaded.getSnapshot().ratesUsd["INR"])
        assertEquals(BigDecimal("0.95"), reloaded.getSnapshot().ratesUsd["EUR"])
    }

    private object TestRatesCodec : CurrencyRateRepository.RatesCodec {
        override fun encodeRates(rates: Map<String, BigDecimal>): String {
            return rates.entries.joinToString("\n") { "${it.key}=${it.value.toPlainString()}" }
        }

        override fun decodeRates(rawJson: String): Map<String, BigDecimal> {
            val out = LinkedHashMap<String, BigDecimal>()
            rawJson.split("\n").forEach { line ->
                val parts = line.split("=")
                if (parts.size == 2) {
                    val bd = parts[1].toBigDecimalOrNull()
                    if (bd != null && bd.signum() > 0) out[parts[0]] = bd
                }
            }
            return out
        }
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
