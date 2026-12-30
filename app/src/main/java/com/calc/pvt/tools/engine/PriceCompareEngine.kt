package com.calc.pvt.tools.engine

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * Pure-Kotlin BigDecimal unit-price comparator supporting Weight, Volume, Count, and Length
 * across 2 or 3 items with cross-unit normalization and zero-blank/overflow safety.
 */
object PriceCompareEngine {

    private val MC = MathContext.DECIMAL128
    private val ONE_HUNDRED = BigDecimal("100")
    private val EQUAL_TOLERANCE_PERCENT = BigDecimal("0.01")

    enum class UnitFamily(val label: String) {
        WEIGHT("Weight"),
        VOLUME("Volume"),
        COUNT("Count"),
        LENGTH("Length");

        fun units(): List<CompareUnit> = CompareUnit.entries.filter { it.family == this }
        fun defaultUnit(): CompareUnit = when (this) {
            WEIGHT -> CompareUnit.GRAM
            VOLUME -> CompareUnit.MILLILITER
            COUNT -> CompareUnit.PIECE
            LENGTH -> CompareUnit.METER
        }
    }

    enum class CompareUnit(
        val family: UnitFamily,
        val shortLabel: String,
        val toBaseFactor: BigDecimal
    ) {
        GRAM(UnitFamily.WEIGHT, "g", BigDecimal.ONE),
        KILOGRAM(UnitFamily.WEIGHT, "kg", BigDecimal("1000")),

        MILLILITER(UnitFamily.VOLUME, "mL", BigDecimal.ONE),
        LITER(UnitFamily.VOLUME, "L", BigDecimal("1000")),

        PIECE(UnitFamily.COUNT, "pcs", BigDecimal.ONE),
        DOZEN(UnitFamily.COUNT, "doz", BigDecimal("12")),

        CENTIMETER(UnitFamily.LENGTH, "cm", BigDecimal("0.01")),
        METER(UnitFamily.LENGTH, "m", BigDecimal.ONE),
        FOOT(UnitFamily.LENGTH, "ft", BigDecimal("0.3048"))
    }

    data class ItemInput(
        val id: String,
        val label: String,
        val price: BigDecimal?,
        val quantity: BigDecimal?,
        val unit: CompareUnit
    )

    data class EvaluatedItem(
        val id: String,
        val label: String,
        val price: BigDecimal,
        val quantity: BigDecimal,
        val unit: CompareUnit,
        val pricePerDisplayUnit: BigDecimal,
        internal val exactPricePerBaseUnit: BigDecimal,
        val isCheapest: Boolean
    )

    sealed class CompareResult {
        data class Incomplete(
            val validItems: List<EvaluatedItem>,
            val displayUnitLabel: String
        ) : CompareResult()

        data class Compared(
            val family: UnitFamily,
            val displayUnitLabel: String,
            val evaluatedItems: List<EvaluatedItem>,
            val winnerLabel: String,
            val isEqualValue: Boolean,
            val savingsPercent: BigDecimal,
            val savingsPerDisplayUnit: BigDecimal,
            val savingsVsHighestPercent: BigDecimal,
            val savingsVsHighestPerDisplayUnit: BigDecimal
        ) : CompareResult()
    }

    fun compare(
        family: UnitFamily,
        itemA: ItemInput,
        itemB: ItemInput,
        itemC: ItemInput? = null
    ): CompareResult {
        val candidates = buildList {
            add(itemA)
            add(itemB)
            if (itemC != null) add(itemC)
        }

        data class ValidatedInput(
            val input: ItemInput,
            val price: BigDecimal,
            val quantity: BigDecimal
        )

        val validInputs = candidates.mapNotNull { item ->
            val p = item.price
            val q = item.quantity
            if (item.unit.family == family && p != null && p.signum() > 0 && q != null && q.signum() > 0) {
                ValidatedInput(item, p, q)
            } else {
                null
            }
        }

        val (displayMultiplier, displayUnitLabel) = resolveDisplayBase(family, validInputs.map { it.input })

        if (validInputs.size < 2) {
            val evaluated = validInputs.map { v ->
                val exactBase = computeExactBaseUnitPrice(v.price, v.quantity, v.input.unit)
                val perDisplay = roundDisplayPrice(exactBase.multiply(displayMultiplier, MC))
                EvaluatedItem(
                    id = v.input.id,
                    label = v.input.label,
                    price = v.price,
                    quantity = v.quantity,
                    unit = v.input.unit,
                    pricePerDisplayUnit = perDisplay,
                    exactPricePerBaseUnit = exactBase,
                    isCheapest = false
                )
            }
            return CompareResult.Incomplete(evaluated, displayUnitLabel)
        }

        val basePriced = validInputs.map { v ->
            v to computeExactBaseUnitPrice(v.price, v.quantity, v.input.unit)
        }
        val sortedByCost = basePriced.sortedBy { it.second }
        val cheapestExact = sortedByCost.first().second
        val highestExact = sortedByCost.last().second

        val spreadPercent = if (highestExact.signum() > 0) {
            highestExact.subtract(cheapestExact, MC)
                .divide(highestExact, MC)
                .multiply(ONE_HUNDRED, MC)
        } else {
            BigDecimal.ZERO
        }

        val isAllEqual = spreadPercent <= EQUAL_TOLERANCE_PERCENT

        if (isAllEqual) {
            val items = basePriced.map { (v, exactBase) ->
                EvaluatedItem(
                    id = v.input.id,
                    label = v.input.label,
                    price = v.price,
                    quantity = v.quantity,
                    unit = v.input.unit,
                    pricePerDisplayUnit = roundDisplayPrice(exactBase.multiply(displayMultiplier, MC)),
                    exactPricePerBaseUnit = exactBase,
                    isCheapest = false
                )
            }
            return CompareResult.Compared(
                family = family,
                displayUnitLabel = displayUnitLabel,
                evaluatedItems = items,
                winnerLabel = "Equal Value",
                isEqualValue = true,
                savingsPercent = BigDecimal.ZERO,
                savingsPerDisplayUnit = BigDecimal.ZERO,
                savingsVsHighestPercent = BigDecimal.ZERO,
                savingsVsHighestPerDisplayUnit = BigDecimal.ZERO
            )
        }

        // Identify single winner or tied top winners vs next strictly costlier item
        val cheapestIds = sortedByCost.filter { (_, exact) ->
            if (exact.signum() <= 0) true
            else exact.subtract(cheapestExact, MC)
                .divide(exact, MC)
                .multiply(ONE_HUNDRED, MC) <= EQUAL_TOLERANCE_PERCENT
        }.map { it.first.input.id }.toSet()

        val nextHigherExact = sortedByCost.firstOrNull { (v, _) ->
            v.input.id !in cheapestIds
        }?.second ?: highestExact

        val savingsPctRaw = if (nextHigherExact.signum() > 0) {
            nextHigherExact.subtract(cheapestExact, MC)
                .divide(nextHigherExact, MC)
                .multiply(ONE_HUNDRED, MC)
        } else {
            BigDecimal.ZERO
        }

        val savingsPerUnitRaw = nextHigherExact.subtract(cheapestExact, MC)
            .multiply(displayMultiplier, MC)

        val savingsHighestPctRaw = if (highestExact.signum() > 0) {
            highestExact.subtract(cheapestExact, MC)
                .divide(highestExact, MC)
                .multiply(ONE_HUNDRED, MC)
        } else {
            BigDecimal.ZERO
        }

        val savingsHighestPerUnitRaw = highestExact.subtract(cheapestExact, MC)
            .multiply(displayMultiplier, MC)

        val items = basePriced.map { (v, exactBase) ->
            EvaluatedItem(
                id = v.input.id,
                label = v.input.label,
                price = v.price,
                quantity = v.quantity,
                unit = v.input.unit,
                pricePerDisplayUnit = roundDisplayPrice(exactBase.multiply(displayMultiplier, MC)),
                exactPricePerBaseUnit = exactBase,
                isCheapest = v.input.id in cheapestIds
            )
        }

        val winnerLabels = items.filter { it.isCheapest }.map { it.label }
        val winnerLabel = when {
            winnerLabels.size == 1 -> winnerLabels[0]
            else -> winnerLabels.joinToString(" & ")
        }

        return CompareResult.Compared(
            family = family,
            displayUnitLabel = displayUnitLabel,
            evaluatedItems = items,
            winnerLabel = winnerLabel,
            isEqualValue = false,
            savingsPercent = roundPercent(savingsPctRaw),
            savingsPerDisplayUnit = roundDisplayPrice(savingsPerUnitRaw),
            savingsVsHighestPercent = roundPercent(savingsHighestPctRaw),
            savingsVsHighestPerDisplayUnit = roundDisplayPrice(savingsHighestPerUnitRaw)
        )
    }

    private fun resolveDisplayBase(
        family: UnitFamily,
        validInputs: List<ItemInput>
    ): Pair<BigDecimal, String> {
        return when (family) {
            UnitFamily.WEIGHT -> {
                val allKg = validInputs.isNotEmpty() && validInputs.all { it.unit == CompareUnit.KILOGRAM }
                if (allKg) BigDecimal("1000") to "1kg" else BigDecimal("100") to "100g"
            }
            UnitFamily.VOLUME -> {
                val allLiters = validInputs.isNotEmpty() && validInputs.all { it.unit == CompareUnit.LITER }
                if (allLiters) BigDecimal("1000") to "1L" else BigDecimal("100") to "100mL"
            }
            UnitFamily.COUNT -> BigDecimal.ONE to "1 pc"
            UnitFamily.LENGTH -> BigDecimal.ONE to "1 m"
        }
    }

    private fun computeExactBaseUnitPrice(
        price: BigDecimal,
        quantity: BigDecimal,
        unit: CompareUnit
    ): BigDecimal {
        val baseQuantity = quantity.multiply(unit.toBaseFactor, MC)
        return if (baseQuantity.signum() <= 0) {
            BigDecimal.ZERO
        } else {
            price.divide(baseQuantity, MC)
        }
    }

    private fun roundPercent(value: BigDecimal): BigDecimal {
        if (value.compareTo(BigDecimal.ZERO) == 0) return BigDecimal.ZERO
        val scaled = value.setScale(2, RoundingMode.HALF_UP).stripTrailingZeros()
        return if (scaled.compareTo(BigDecimal.ZERO) == 0) BigDecimal.ZERO else scaled
    }

    private fun roundDisplayPrice(value: BigDecimal): BigDecimal {
        if (value.compareTo(BigDecimal.ZERO) == 0) return BigDecimal.ZERO
        val scale = if (value.abs() < BigDecimal("0.01")) 6 else 2
        val scaled = value.setScale(scale, RoundingMode.HALF_UP).stripTrailingZeros()
        return if (scaled.compareTo(BigDecimal.ZERO) == 0) BigDecimal.ZERO else scaled
    }
}
