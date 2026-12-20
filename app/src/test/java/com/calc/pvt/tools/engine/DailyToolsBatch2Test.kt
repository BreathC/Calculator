package com.calc.pvt.tools.engine

import android.content.SharedPreferences
import com.calc.pvt.tools.MetalRatesRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicBoolean

class DailyToolsBatch2Test {

    // ------------------------------------------------------------------------
    // 1. DateDiffEngine (leap-year Feb 29, reversed dates, working days, age)
    // ------------------------------------------------------------------------

    @Test
    fun dateDiff_leapYearFeb29GuardAndDifference() {
        assertNull(DateDiffEngine.safeLocalDate(2023, 2, 29))
        val leapDate = DateDiffEngine.safeLocalDate(2024, 2, 29)!!

        val res = DateDiffEngine.calculateDateDiff(leapDate, LocalDate.of(2025, 3, 1))
        assertEquals(366L, res.totalDays)
        assertEquals(52L, res.totalWeeks)
        assertEquals(2, res.remainderDays)
        assertFalse(res.isReversedOrder)
    }

    @Test
    fun dateDiff_reversedRangeAndWorkingDays() {
        val monday = LocalDate.of(2024, 1, 1) // Monday
        val nextMonday = LocalDate.of(2024, 1, 8) // Monday

        val forward = DateDiffEngine.calculateDateDiff(monday, nextMonday)
        assertEquals(7L, forward.totalDays)
        assertEquals(5L, forward.workingDays)
        assertFalse(forward.isReversedOrder)

        val reversed = DateDiffEngine.calculateDateDiff(nextMonday, monday)
        assertEquals(7L, reversed.totalDays)
        assertEquals(5L, reversed.workingDays)
        assertTrue(reversed.isReversedOrder)
    }

    @Test
    fun ageCalculator_leapBirthdayAndFutureError() {
        val leapBirth = LocalDate.of(2000, 2, 29)
        val res = DateDiffEngine.calculateAge(leapBirth, LocalDate.of(2025, 2, 27))
        assertTrue(res is DateDiffEngine.AgeResult.Success)
        val ok = res as DateDiffEngine.AgeResult.Success
        assertEquals(24, ok.years)
        assertEquals(DayOfWeek.TUESDAY, ok.bornWeekday)
        assertEquals(1L, ok.nextBirthdayDays) // Feb 28 in non-leap 2025

        val futureErr = DateDiffEngine.calculateAge(
            LocalDate.of(2030, 1, 1),
            LocalDate.of(2025, 1, 1)
        )
        assertTrue(futureErr is DateDiffEngine.AgeResult.Error)
    }

    // ------------------------------------------------------------------------
    // 2. BmiEngine (4 zone boundaries, Metric vs Imperial, healthy weight)
    // ------------------------------------------------------------------------

    @Test
    fun bmi_zoneBoundaries() {
        assertEquals(BmiEngine.BmiZone.UNDERWEIGHT, BmiEngine.classifyZone(BigDecimal("18.4")))
        assertEquals(BmiEngine.BmiZone.NORMAL, BmiEngine.classifyZone(BigDecimal("18.5")))
        assertEquals(BmiEngine.BmiZone.NORMAL, BmiEngine.classifyZone(BigDecimal("24.9")))
        assertEquals(BmiEngine.BmiZone.OVERWEIGHT, BmiEngine.classifyZone(BigDecimal("25.0")))
        assertEquals(BmiEngine.BmiZone.OVERWEIGHT, BmiEngine.classifyZone(BigDecimal("29.9")))
        assertEquals(BmiEngine.BmiZone.OBESE, BmiEngine.classifyZone(BigDecimal("30.0")))
    }

    @Test
    fun bmi_metricAndImperialAgreementAndErrors() {
        val metric = BmiEngine.calculateMetric(BigDecimal("68"), BigDecimal("172"))
        assertTrue(metric is BmiEngine.BmiResult.Success)
        val mOk = metric as BmiEngine.BmiResult.Success
        assertEquals(0, mOk.bmi.compareTo(BigDecimal("23.0")))
        assertEquals(BmiEngine.BmiZone.NORMAL, mOk.zone)
        assertEquals(0, mOk.healthyMinKg.compareTo(BigDecimal("54.7")))
        assertEquals(0, mOk.healthyMaxKg.compareTo(BigDecimal("73.7")))

        // 150 lb, 5 ft 8 in (~68.04 kg, 172.72 cm) -> BMI ~22.8 Normal
        val imperial = BmiEngine.calculateImperial(
            BigDecimal("150"),
            BigDecimal("5"),
            BigDecimal("8")
        )
        assertTrue(imperial is BmiEngine.BmiResult.Success)
        val iOk = imperial as BmiEngine.BmiResult.Success
        assertEquals(BmiEngine.BmiZone.NORMAL, iOk.zone)
        assertEquals(0, iOk.bmi.compareTo(BigDecimal("22.8")))

        assertTrue(BmiEngine.calculateMetric(BigDecimal.ZERO, BigDecimal("170")) is BmiEngine.BmiResult.Error)
        assertTrue(BmiEngine.calculateImperial(BigDecimal("150"), BigDecimal.ZERO, BigDecimal.ZERO) is BmiEngine.BmiResult.Error)
    }

    // ------------------------------------------------------------------------
    // 3. TipSplitEngine (tax, exact split vs ceiling round-up)
    // ------------------------------------------------------------------------

    @Test
    fun tipSplit_exactAndCeilingRoundUp() {
        val exact = TipSplitEngine.calculate(
            billAmount = BigDecimal("1000"),
            taxPercent = BigDecimal("5"),
            tipPercent = BigDecimal("10"),
            peopleCount = 3,
            roundUpPerPerson = false
        )
        assertEquals(0, exact.taxAmount.compareTo(BigDecimal("50")))
        assertEquals(0, exact.tipAmount.compareTo(BigDecimal("100")))
        assertEquals(0, exact.grandTotal.compareTo(BigDecimal("1150")))
        assertEquals(0, exact.perPersonTotal.compareTo(BigDecimal("383.33")))

        val rounded = TipSplitEngine.calculate(
            billAmount = BigDecimal("1000"),
            taxPercent = BigDecimal("5"),
            tipPercent = BigDecimal("10"),
            peopleCount = 3,
            roundUpPerPerson = true
        )
        assertEquals(0, rounded.perPersonTotal.compareTo(BigDecimal("384")))
        assertEquals(0, rounded.grandTotal.compareTo(BigDecimal("1152")))
    }

    // ------------------------------------------------------------------------
    // 4. FuelCostEngine (One-Way vs Round-Trip, EV, 0 efficiency guard)
    // ------------------------------------------------------------------------

    @Test
    fun fuelCost_oneWayRoundTripAndZeroEfficiencyError() {
        val oneWay = FuelCostEngine.calculate(
            distanceKm = BigDecimal("180"),
            efficiency = BigDecimal("18"),
            pricePerUnit = BigDecimal("105"),
            isRoundTrip = false
        ) as FuelCostEngine.FuelResult.Success
        assertEquals(0, oneWay.totalDistanceKm.compareTo(BigDecimal("180")))
        assertEquals(0, oneWay.fuelRequired.compareTo(BigDecimal("10")))
        assertEquals(0, oneWay.totalTripCost.compareTo(BigDecimal("1050")))
        assertEquals(0, oneWay.costPerKm.compareTo(BigDecimal("5.83")))

        val roundTrip = FuelCostEngine.calculate(
            distanceKm = BigDecimal("180"),
            efficiency = BigDecimal("18"),
            pricePerUnit = BigDecimal("105"),
            isRoundTrip = true
        ) as FuelCostEngine.FuelResult.Success
        assertEquals(0, roundTrip.totalDistanceKm.compareTo(BigDecimal("360")))
        assertEquals(0, roundTrip.fuelRequired.compareTo(BigDecimal("20")))
        assertEquals(0, roundTrip.totalTripCost.compareTo(BigDecimal("2100")))

        assertTrue(
            FuelCostEngine.calculate(
                BigDecimal("100"),
                BigDecimal.ZERO,
                BigDecimal("100"),
                false
            ) is FuelCostEngine.FuelResult.Error
        )
    }

    // ------------------------------------------------------------------------
    // 5. MetalRatesEngine & MetalRatesRepository (making %, ₹/g, 3% GST, offline)
    // ------------------------------------------------------------------------

    @Test
    fun metalRates_jewelryPercentAndPerGramWithGst3Percent() {
        val gold24k = BigDecimal("8000")
        val silver = BigDecimal("100")

        // 22K rate = 8000 * 22 / 24 = 7333.3333...
        // 10g 24K + 10% making = 80,000 + 8,000 = 88,000 -> 3% GST = 2,640 -> Grand = 90,640
        val goldPct = MetalRatesEngine.estimateJewelry(
            weightGrams = BigDecimal("10"),
            purity = MetalRatesEngine.MetalPurity.GOLD_24K,
            makingChargeValue = BigDecimal("10"),
            makingChargeIsPercent = true,
            gold24kPerGramInr = gold24k,
            silverPerGramInr = silver
        )
        assertEquals(0, goldPct.ratePerGramInr.compareTo(BigDecimal("8000")))
        assertEquals(0, goldPct.ratePer10gInr.compareTo(BigDecimal("80000")))
        assertEquals(0, goldPct.metalValue.compareTo(BigDecimal("80000")))
        assertEquals(0, goldPct.makingCharge.compareTo(BigDecimal("8000")))
        assertEquals(0, goldPct.subTotal.compareTo(BigDecimal("88000")))
        assertEquals(0, goldPct.gst3Percent.compareTo(BigDecimal("2640")))
        assertEquals(0, goldPct.grandTotal.compareTo(BigDecimal("90640")))

        // Silver 999: 100g @ 100/g = 10,000 + making 15/g (1,500) = 11,500 -> 3% GST = 345 -> Grand = 11,845
        val silverPerG = MetalRatesEngine.estimateJewelry(
            weightGrams = BigDecimal("100"),
            purity = MetalRatesEngine.MetalPurity.SILVER_999,
            makingChargeValue = BigDecimal("15"),
            makingChargeIsPercent = false,
            gold24kPerGramInr = gold24k,
            silverPerGramInr = silver
        )
        assertEquals(0, silverPerG.ratePer1KgInr.compareTo(BigDecimal("100000")))
        assertEquals(0, silverPerG.metalValue.compareTo(BigDecimal("10000")))
        assertEquals(0, silverPerG.makingCharge.compareTo(BigDecimal("1500")))
        assertEquals(0, silverPerG.gst3Percent.compareTo(BigDecimal("345")))
        assertEquals(0, silverPerG.grandTotal.compareTo(BigDecimal("11845")))
    }

    @Test
    fun metalRates_all3GoldAndAll6SilverGradesExactFineness() {
        val gold24k = BigDecimal("12000")
        val silver999 = BigDecimal("999")

        assertEquals(3, MetalRatesEngine.goldPurities.size)
        assertEquals(6, MetalRatesEngine.silverPurities.size)

        // Gold 24K, 22K, 18K
        assertEquals(0, MetalRatesEngine.ratePerGram(MetalRatesEngine.MetalPurity.GOLD_24K, gold24k, silver999).compareTo(BigDecimal("12000")))
        assertEquals(0, MetalRatesEngine.ratePerGram(MetalRatesEngine.MetalPurity.GOLD_22K, gold24k, silver999).compareTo(BigDecimal("11000")))
        assertEquals(0, MetalRatesEngine.ratePerGram(MetalRatesEngine.MetalPurity.GOLD_18K, gold24k, silver999).compareTo(BigDecimal("9000")))

        // Silver 999, 970, 925, 900, 835, 800 scaled by gradeFineness / 999
        val expectedRates = mapOf(
            MetalRatesEngine.MetalPurity.SILVER_999 to BigDecimal("999"),
            MetalRatesEngine.MetalPurity.SILVER_970 to BigDecimal("970"),
            MetalRatesEngine.MetalPurity.SILVER_925 to BigDecimal("925"),
            MetalRatesEngine.MetalPurity.SILVER_900 to BigDecimal("900"),
            MetalRatesEngine.MetalPurity.SILVER_835 to BigDecimal("835"),
            MetalRatesEngine.MetalPurity.SILVER_800 to BigDecimal("800")
        )
        for ((purity, expectedPerGram) in expectedRates) {
            val est = MetalRatesEngine.estimateJewelry(
                weightGrams = BigDecimal("10"),
                purity = purity,
                makingChargeValue = BigDecimal("10"),
                makingChargeIsPercent = true,
                gold24kPerGramInr = gold24k,
                silverPerGramInr = silver999
            )
            assertEquals(0, est.ratePerGramInr.compareTo(expectedPerGram))
            // 10g * expected + 10% making + 3% GST
            val metal = expectedPerGram.multiply(BigDecimal("10"))
            val making = expectedPerGram // 10% of 10*expected = expected
            val sub = metal.add(making)
            val gst = sub.multiply(BigDecimal("0.03"))
            val grand = sub.add(gst)
            assertEquals(0, est.grandTotal.compareTo(grand))
        }

        // Blank / zero weight on Sterling 925 returns 0 total safely while retaining per-gram rate
        val blankEst = MetalRatesEngine.estimateJewelry(
            weightGrams = BigDecimal.ZERO,
            purity = MetalRatesEngine.MetalPurity.SILVER_925,
            makingChargeValue = BigDecimal.ZERO,
            makingChargeIsPercent = false,
            gold24kPerGramInr = gold24k,
            silverPerGramInr = silver999
        )
        assertEquals(0, blankEst.ratePerGramInr.compareTo(BigDecimal("925")))
        assertEquals(0, blankEst.grandTotal.compareTo(BigDecimal.ZERO))
    }

    @Test
    fun metalRatesRepository_offlineFallbackCancelAndUpdate() {
        val prefs = FakeSharedPreferences()
        val repo = MetalRatesRepository(prefs, currencyRepo = null)

        val initial = repo.getSnapshot()
        assertEquals(0, initial.gold24kPerGramInr.compareTo(MetalRatesEngine.DEFAULT_GOLD_24K_PER_GRAM_INR))
        assertFalse(initial.isLiveCached)

        // Cancelled fetch stays offline and does not mutate
        val cancelledFlag = AtomicBoolean(true)
        val cancelledOutcome = repo.fetchLatestRatesBlocking(cancelledFlag) {
            BigDecimal("9100") to BigDecimal("112")
        }
        assertTrue(cancelledOutcome is MetalRatesRepository.FetchOutcome.Offline)

        // Failed network returns offline fallback
        val failedOutcome = repo.fetchLatestRatesBlocking(AtomicBoolean(false)) { null }
        assertTrue(failedOutcome is MetalRatesRepository.FetchOutcome.Offline)

        // Successful fetch updates cached values via non-blocking apply()
        val okOutcome = repo.fetchLatestRatesBlocking(AtomicBoolean(false)) {
            BigDecimal("9100") to BigDecimal("112")
        }
        assertTrue(okOutcome is MetalRatesRepository.FetchOutcome.Updated)
        val updated = (okOutcome as MetalRatesRepository.FetchOutcome.Updated).snapshot
        assertTrue(updated.isLiveCached)
        assertEquals(0, updated.gold24kPerGramInr.compareTo(BigDecimal("9100")))
        assertEquals(0, updated.silverPerGramInr.compareTo(BigDecimal("112")))
        assertEquals(0, prefs.commitCallCount)
        assertTrue(prefs.applyCallCount > 0)
    }

    @Test
    fun blankAndZeroInputs_neverThrowExceptionsAcrossBatch2Engines() {
        val metal = MetalRatesEngine.estimateJewelry(
            weightGrams = BigDecimal.ZERO,
            purity = MetalRatesEngine.MetalPurity.GOLD_22K,
            makingChargeValue = BigDecimal.ZERO,
            makingChargeIsPercent = true,
            gold24kPerGramInr = MetalRatesEngine.DEFAULT_GOLD_24K_PER_GRAM_INR,
            silverPerGramInr = MetalRatesEngine.DEFAULT_SILVER_PER_GRAM_INR
        )
        assertEquals(0, metal.grandTotal.compareTo(BigDecimal.ZERO))

        val today = LocalDate.of(2026, 12, 20)
        val sameDayDiff = DateDiffEngine.calculateDateDiff(today, today)
        assertEquals(0L, sameDayDiff.totalDays)
        assertTrue(DateDiffEngine.calculateAge(today, today) is DateDiffEngine.AgeResult.Success)

        val bmiZero = BmiEngine.calculateMetric(BigDecimal.ZERO, BigDecimal.ZERO)
        assertTrue(bmiZero is BmiEngine.BmiResult.Error)

        val tipZero = TipSplitEngine.calculate(
            billAmount = BigDecimal.ZERO,
            taxPercent = BigDecimal.ZERO,
            tipPercent = BigDecimal("10"),
            peopleCount = 1,
            roundUpPerPerson = false
        )
        assertEquals(0, tipZero.perPersonTotal.compareTo(BigDecimal.ZERO))

        val fuelZero = FuelCostEngine.calculate(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, isRoundTrip = false)
        assertTrue(fuelZero is FuelCostEngine.FuelResult.Error)

        val textEmpty = TextCounterEngine.analyze("")
        assertEquals(0, textEmpty.charsWithSpaces)
        assertEquals(0, textEmpty.words)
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
