package com.calc.pvt.tools.engine

import com.calc.pvt.tools.engine.PriceCompareEngine.CompareResult
import com.calc.pvt.tools.engine.PriceCompareEngine.CompareUnit
import com.calc.pvt.tools.engine.PriceCompareEngine.ItemInput
import com.calc.pvt.tools.engine.PriceCompareEngine.UnitFamily
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class PriceCompareEngineTest {

    @Test
    fun weight_crossUnitComparison_500gVs1kg() {
        val result = PriceCompareEngine.compare(
            family = UnitFamily.WEIGHT,
            itemA = ItemInput("A", "Item A", BigDecimal("120"), BigDecimal("500"), CompareUnit.GRAM),
            itemB = ItemInput("B", "Item B", BigDecimal("225"), BigDecimal("1"), CompareUnit.KILOGRAM)
        )

        assertTrue(result is CompareResult.Compared)
        val ok = result as CompareResult.Compared
        assertEquals("100g", ok.displayUnitLabel)
        assertFalse(ok.isEqualValue)
        assertEquals("Item B", ok.winnerLabel)
        assertEquals(0, ok.savingsPercent.compareTo(BigDecimal("6.25")))
        assertEquals(0, ok.savingsPerDisplayUnit.compareTo(BigDecimal("1.5")))
        assertEquals(0, ok.evaluatedItems[0].pricePerDisplayUnit.compareTo(BigDecimal("24")))
        assertEquals(0, ok.evaluatedItems[1].pricePerDisplayUnit.compareTo(BigDecimal("22.5")))
        assertFalse(ok.evaluatedItems[0].isCheapest)
        assertTrue(ok.evaluatedItems[1].isCheapest)
    }

    @Test
    fun weight_sameUnitKg_normalizesTo1Kg() {
        val result = PriceCompareEngine.compare(
            family = UnitFamily.WEIGHT,
            itemA = ItemInput("A", "Item A", BigDecimal("400"), BigDecimal("2"), CompareUnit.KILOGRAM),
            itemB = ItemInput("B", "Item B", BigDecimal("950"), BigDecimal("5"), CompareUnit.KILOGRAM)
        ) as CompareResult.Compared

        assertEquals("1kg", result.displayUnitLabel)
        assertEquals("Item B", result.winnerLabel)
        assertEquals(0, result.evaluatedItems[0].pricePerDisplayUnit.compareTo(BigDecimal("200")))
        assertEquals(0, result.evaluatedItems[1].pricePerDisplayUnit.compareTo(BigDecimal("190")))
        assertEquals(0, result.savingsPercent.compareTo(BigDecimal("5")))
        assertEquals(0, result.savingsPerDisplayUnit.compareTo(BigDecimal("10")))
    }

    @Test
    fun volume_crossUnit_750mLVs1L() {
        val result = PriceCompareEngine.compare(
            family = UnitFamily.VOLUME,
            itemA = ItemInput("A", "Item A", BigDecimal("180"), BigDecimal("750"), CompareUnit.MILLILITER),
            itemB = ItemInput("B", "Item B", BigDecimal("230"), BigDecimal("1"), CompareUnit.LITER)
        ) as CompareResult.Compared

        assertEquals("100mL", result.displayUnitLabel)
        assertEquals("Item B", result.winnerLabel)
        assertEquals(0, result.evaluatedItems[0].pricePerDisplayUnit.compareTo(BigDecimal("24")))
        assertEquals(0, result.evaluatedItems[1].pricePerDisplayUnit.compareTo(BigDecimal("23")))
        assertEquals(0, result.savingsPercent.compareTo(BigDecimal("4.17")))
    }

    @Test
    fun count_piecesVsDozen_andLength_cmVsFtVsM() {
        val countRes = PriceCompareEngine.compare(
            family = UnitFamily.COUNT,
            itemA = ItemInput("A", "Item A", BigDecimal("90"), BigDecimal("12"), CompareUnit.PIECE),
            itemB = ItemInput("B", "Item B", BigDecimal("84"), BigDecimal("1"), CompareUnit.DOZEN)
        ) as CompareResult.Compared

        assertEquals("1 pc", countRes.displayUnitLabel)
        assertEquals("Item B", countRes.winnerLabel)
        assertEquals(0, countRes.evaluatedItems[0].pricePerDisplayUnit.compareTo(BigDecimal("7.5")))
        assertEquals(0, countRes.evaluatedItems[1].pricePerDisplayUnit.compareTo(BigDecimal("7")))

        val lengthRes = PriceCompareEngine.compare(
            family = UnitFamily.LENGTH,
            itemA = ItemInput("A", "Item A", BigDecimal("150"), BigDecimal("300"), CompareUnit.CENTIMETER), // 50/m
            itemB = ItemInput("B", "Item B", BigDecimal("140"), BigDecimal("10"), CompareUnit.FOOT), // ~45.93/m
            itemC = ItemInput("C", "Item C", BigDecimal("110"), BigDecimal("2"), CompareUnit.METER) // 55/m
        ) as CompareResult.Compared

        assertEquals("1 m", lengthRes.displayUnitLabel)
        assertEquals("Item B", lengthRes.winnerLabel)
        assertEquals(3, lengthRes.evaluatedItems.size)
        assertTrue(lengthRes.evaluatedItems[1].isCheapest)
    }

    @Test
    fun threeItems_tracksSavingsVsNextBestAndHighest() {
        val result = PriceCompareEngine.compare(
            family = UnitFamily.WEIGHT,
            itemA = ItemInput("A", "Item A", BigDecimal("100"), BigDecimal("1"), CompareUnit.KILOGRAM),
            itemB = ItemInput("B", "Item B", BigDecimal("80"), BigDecimal("1"), CompareUnit.KILOGRAM),
            itemC = ItemInput("C", "Item C", BigDecimal("120"), BigDecimal("1"), CompareUnit.KILOGRAM)
        ) as CompareResult.Compared

        assertEquals("Item B", result.winnerLabel)
        // vs Item A (100): (100-80)/100 = 20%
        assertEquals(0, result.savingsPercent.compareTo(BigDecimal("20")))
        assertEquals(0, result.savingsPerDisplayUnit.compareTo(BigDecimal("20")))
        // vs Item C (120): (120-80)/120 = 33.33%
        assertEquals(0, result.savingsVsHighestPercent.compareTo(BigDecimal("33.33")))
        assertEquals(0, result.savingsVsHighestPerDisplayUnit.compareTo(BigDecimal("40")))
    }

    @Test
    fun equalValue_withinPointZeroOnePercent_andBlankZeroHugeSafety() {
        val equalRes = PriceCompareEngine.compare(
            family = UnitFamily.WEIGHT,
            itemA = ItemInput("A", "Item A", BigDecimal("1000"), BigDecimal("1"), CompareUnit.KILOGRAM),
            itemB = ItemInput("B", "Item B", BigDecimal("1000.05"), BigDecimal("1000"), CompareUnit.GRAM)
        ) as CompareResult.Compared

        assertTrue(equalRes.isEqualValue)
        assertEquals("Equal Value", equalRes.winnerLabel)
        assertEquals(0, equalRes.savingsPercent.compareTo(BigDecimal.ZERO))

        // Blank / zero / negative / partial null inputs never throw
        val incomplete = PriceCompareEngine.compare(
            family = UnitFamily.WEIGHT,
            itemA = ItemInput("A", "Item A", null, null, CompareUnit.GRAM),
            itemB = ItemInput("B", "Item B", BigDecimal.ZERO, BigDecimal("-5"), CompareUnit.KILOGRAM)
        )
        assertTrue(incomplete is CompareResult.Incomplete)
        assertTrue((incomplete as CompareResult.Incomplete).validItems.isEmpty())

        val partialNull = PriceCompareEngine.compare(
            family = UnitFamily.WEIGHT,
            itemA = ItemInput("A", "Item A", BigDecimal("100"), null, CompareUnit.GRAM),
            itemB = ItemInput("B", "Item B", null, BigDecimal("500"), CompareUnit.GRAM),
            itemC = ItemInput("C", "Item C", BigDecimal("200"), BigDecimal("500"), CompareUnit.GRAM)
        )
        assertTrue(partialNull is CompareResult.Incomplete)
        assertEquals(1, (partialNull as CompareResult.Incomplete).validItems.size)

        // Huge numbers remain overflow-safe
        val hugeRes = PriceCompareEngine.compare(
            family = UnitFamily.COUNT,
            itemA = ItemInput("A", "Item A", BigDecimal("1000000000"), BigDecimal("500"), CompareUnit.PIECE),
            itemB = ItemInput("B", "Item B", BigDecimal("2000000000"), BigDecimal("1200"), CompareUnit.PIECE)
        ) as CompareResult.Compared
        assertEquals("Item B", hugeRes.winnerLabel)
        assertTrue(hugeRes.savingsPercent > BigDecimal.ZERO)
    }

    @Test
    fun compactUnitLabels_matchAll4CategoriesAndCrossUnitSavings() {
        assertEquals(listOf("g", "kg"), UnitFamily.WEIGHT.units().map { it.shortLabel })
        assertEquals(listOf("mL", "L"), UnitFamily.VOLUME.units().map { it.shortLabel })
        assertEquals(listOf("pcs", "doz"), UnitFamily.COUNT.units().map { it.shortLabel })
        assertEquals(listOf("cm", "m", "ft"), UnitFamily.LENGTH.units().map { it.shortLabel })

        // Verify 3g @ 100 vs 5kg @ 650 -> Item A: 3333.33/100g, Item B: 13/100g, Save 99.61%, Savings 3320.33/100g
        val res = PriceCompareEngine.compare(
            family = UnitFamily.WEIGHT,
            itemA = ItemInput("A", "Item A", BigDecimal("100"), BigDecimal("3"), CompareUnit.GRAM),
            itemB = ItemInput("B", "Item B", BigDecimal("650"), BigDecimal("5"), CompareUnit.KILOGRAM)
        ) as CompareResult.Compared

        assertEquals("Item B", res.winnerLabel)
        assertEquals("100g", res.displayUnitLabel)
        assertEquals(0, res.evaluatedItems[0].pricePerDisplayUnit.compareTo(BigDecimal("3333.33")))
        assertEquals(0, res.evaluatedItems[1].pricePerDisplayUnit.compareTo(BigDecimal("13")))
        assertEquals(0, res.savingsPercent.compareTo(BigDecimal("99.61")))
        assertEquals(0, res.savingsPerDisplayUnit.compareTo(BigDecimal("3320.33")))
    }
}
