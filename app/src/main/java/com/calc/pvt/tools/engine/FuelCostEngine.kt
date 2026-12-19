package com.calc.pvt.tools.engine

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * Pure-Kotlin BigDecimal Fuel Cost & Trip Estimator engine supporting
 * Petrol, Diesel, CNG, and EV modes as well as One-Way / Round-Trip trips.
 */
object FuelCostEngine {

    private val MC = MathContext.DECIMAL128
    private val TWO = BigDecimal("2")

    enum class FuelMode(
        val label: String,
        val efficiencyUnit: String,
        val quantityUnit: String
    ) {
        PETROL("Petrol", "km/L", "L"),
        DIESEL("Diesel", "km/L", "L"),
        CNG("CNG", "km/kg", "kg"),
        EV("EV", "km/kWh", "kWh")
    }

    sealed class FuelResult {
        data class Success(
            val totalDistanceKm: BigDecimal,
            val fuelRequired: BigDecimal,
            val totalTripCost: BigDecimal,
            val costPerKm: BigDecimal
        ) : FuelResult()

        data class Error(val message: String) : FuelResult()
    }

    fun calculate(
        distanceKm: BigDecimal,
        efficiency: BigDecimal,
        pricePerUnit: BigDecimal,
        isRoundTrip: Boolean
    ): FuelResult {
        val safeDist = if (distanceKm.signum() < 0) BigDecimal.ZERO else distanceKm
        val safePrice = if (pricePerUnit.signum() < 0) BigDecimal.ZERO else pricePerUnit

        if (efficiency.signum() <= 0) {
            return FuelResult.Error("Efficiency must be > 0")
        }

        val totalDist = if (isRoundTrip) safeDist.multiply(TWO, MC) else safeDist
        val fuelReq = totalDist.divide(efficiency, MC)
        val totalCost = fuelReq.multiply(safePrice, MC)
        val costPerKm = if (totalDist.compareTo(BigDecimal.ZERO) > 0) {
            totalCost.divide(totalDist, MC)
        } else {
            BigDecimal.ZERO
        }

        return FuelResult.Success(
            totalDistanceKm = roundClean(totalDist),
            fuelRequired = roundClean(fuelReq),
            totalTripCost = roundClean(totalCost),
            costPerKm = roundClean(costPerKm)
        )
    }

    private fun roundClean(value: BigDecimal): BigDecimal {
        if (value.compareTo(BigDecimal.ZERO) == 0) return BigDecimal.ZERO
        val stripped = value.setScale(2, RoundingMode.HALF_UP).stripTrailingZeros()
        return if (stripped.compareTo(BigDecimal.ZERO) == 0) BigDecimal.ZERO else stripped
    }
}
