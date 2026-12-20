package com.calc.pvt.tools

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.calc.pvt.core.UiUtils
import com.calc.pvt.databinding.LayoutToolFuelCostBinding
import com.calc.pvt.tools.engine.FuelCostEngine
import com.calc.pvt.tools.engine.FuelCostEngine.FuelMode

/**
 * Fuel Cost Calculator supporting Petrol, Diesel, CNG, and EV modes
 * as well as One-Way / Round-Trip toggles.
 */
class FuelCostActivity : BaseDailyToolActivity() {

    private lateinit var contentBinding: LayoutToolFuelCostBinding
    private var selectedMode = FuelMode.PETROL
    private var isRoundTrip = false

    override fun getToolTitle(): String = "Fuel Cost"

    override fun onCreateToolContent(inflater: LayoutInflater, container: ViewGroup): View {
        contentBinding = LayoutToolFuelCostBinding.inflate(inflater, container, false)
        return contentBinding.root
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            selectedMode = try {
                FuelMode.valueOf(savedInstanceState.getString(STATE_MODE, FuelMode.PETROL.name))
            } catch (_: IllegalArgumentException) {
                FuelMode.PETROL
            }
            isRoundTrip = savedInstanceState.getBoolean(STATE_ROUND_TRIP, false)
        }
        setupControls()
        recalculate()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_MODE, selectedMode.name)
        outState.putBoolean(STATE_ROUND_TRIP, isRoundTrip)
    }

    private fun setupControls() {
        rebuildModeChips()

        contentBinding.tabFuelOneWay.setOnClickListener {
            UiUtils.performHaptic(it)
            isRoundTrip = false
            updateTripToggleUi()
            recalculate()
        }

        contentBinding.tabFuelRoundTrip.setOnClickListener {
            UiUtils.performHaptic(it)
            isRoundTrip = true
            updateTripToggleUi()
            recalculate()
        }

        attachRecalcWatcher(
            contentBinding.etFuelDistance,
            contentBinding.etFuelEfficiency,
            contentBinding.etFuelPrice
        )
        updateModeLabels()
        updateTripToggleUi()
    }

    private fun rebuildModeChips() {
        val modes = FuelMode.entries
        populateChipRow(
            container = contentBinding.fuelModeChipRow,
            labels = modes.map { it.label },
            selectedIndex = modes.indexOf(selectedMode)
        ) { idx ->
            selectedMode = modes[idx]
            rebuildModeChips()
            updateModeLabels()
            recalculate()
        }
    }

    private fun updateModeLabels() {
        contentBinding.tvFuelEfficiencyLabel.text = "Efficiency (${selectedMode.efficiencyUnit})"
        contentBinding.tvFuelPriceLabel.text = "Price / ${selectedMode.quantityUnit}"
    }

    private fun updateTripToggleUi() {
        if (isRoundTrip) {
            styleSegmentedToggle(contentBinding.tabFuelRoundTrip, contentBinding.tabFuelOneWay)
        } else {
            styleSegmentedToggle(contentBinding.tabFuelOneWay, contentBinding.tabFuelRoundTrip)
        }
    }

    override fun recalculate() {
        if (!::contentBinding.isInitialized) return
        setSplitBar(visible = false)

        if (contentBinding.etFuelDistance.text.isNullOrBlank() ||
            contentBinding.etFuelEfficiency.text.isNullOrBlank()
        ) {
            setHeroResult(label = "Total Trip Cost", valueText = "—")
            setMetricRow(1, null, null)
            setMetricRow(2, null, null)
            setMetricRow(3, null, null)
            setMetricRow(4, null, null)
            return
        }

        val distance = parseDecimal(contentBinding.etFuelDistance)
        val efficiency = parseDecimal(contentBinding.etFuelEfficiency)
        val price = parseDecimal(contentBinding.etFuelPrice)

        when (val res = FuelCostEngine.calculate(distance, efficiency, price, isRoundTrip)) {
            is FuelCostEngine.FuelResult.Error -> {
                setHeroResult("Total Trip Cost", res.message, isError = true)
                setMetricRow(1, null, null)
                setMetricRow(2, null, null)
                setMetricRow(3, null, null)
                setMetricRow(4, null, null)
            }
            is FuelCostEngine.FuelResult.Success -> {
                val tripLabel = if (isRoundTrip) "Round-Trip" else "One-Way"
                setHeroResult(
                    label = "Total Trip Cost",
                    valueText = formatNumber(res.totalTripCost, 2),
                    badgeText = "${selectedMode.label} • $tripLabel"
                )
                setMetricRow(
                    1,
                    "${if (selectedMode == FuelMode.EV) "Energy" else "Fuel"} Required",
                    "${formatNumber(res.fuelRequired, 2)} ${selectedMode.quantityUnit}"
                )
                setMetricRow(2, "Total Distance", "${formatNumber(res.totalDistanceKm, 2)} km")
                setMetricRow(3, "Cost per km", formatNumber(res.costPerKm, 2))
                setMetricRow(4, null, null)
            }
        }
    }

    companion object {
        private const val STATE_MODE = "state_fuel_mode"
        private const val STATE_ROUND_TRIP = "state_fuel_round_trip"
    }
}
