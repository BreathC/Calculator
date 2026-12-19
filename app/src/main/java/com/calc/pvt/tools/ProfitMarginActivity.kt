package com.calc.pvt.tools

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.calc.pvt.core.UiUtils
import com.calc.pvt.databinding.LayoutToolProfitMarginBinding
import com.calc.pvt.tools.engine.ProfitMarginEngine
import java.math.BigDecimal

class ProfitMarginActivity : BaseDailyToolActivity() {

    private lateinit var contentBinding: LayoutToolProfitMarginBinding
    private var isReverseMode = false

    override fun getToolTitle(): String = "Profit & Margin"

    override fun onCreateToolContent(inflater: LayoutInflater, container: ViewGroup): View {
        contentBinding = LayoutToolProfitMarginBinding.inflate(inflater, container, false)
        return contentBinding.root
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            isReverseMode = savedInstanceState.getBoolean(STATE_REVERSE, false)
        }
        setupControls()
        recalculate()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_REVERSE, isReverseMode)
    }

    private fun setupControls() {
        contentBinding.tabProfitStandard.setOnClickListener {
            UiUtils.performHaptic(it)
            if (isReverseMode) {
                isReverseMode = false
                contentBinding.etSellingOrTargetMargin.setText("750")
                updateModeUi()
                recalculate()
            }
        }
        contentBinding.tabProfitReverse.setOnClickListener {
            UiUtils.performHaptic(it)
            if (!isReverseMode) {
                isReverseMode = true
                contentBinding.etSellingOrTargetMargin.setText("25")
                updateModeUi()
                recalculate()
            }
        }

        attachRecalcWatcher(
            contentBinding.etCostPrice,
            contentBinding.etSellingOrTargetMargin,
            contentBinding.etProfitQty,
            contentBinding.etProfitOverhead
        )
        updateModeUi()
    }

    private fun updateModeUi() {
        if (isReverseMode) {
            styleSegmentedToggle(contentBinding.tabProfitReverse, contentBinding.tabProfitStandard)
            contentBinding.tvSecondFieldLabel.text = "Target Margin (%)"
        } else {
            styleSegmentedToggle(contentBinding.tabProfitStandard, contentBinding.tabProfitReverse)
            contentBinding.tvSecondFieldLabel.text = "Selling Price"
        }
    }

    override fun recalculate() {
        if (!::contentBinding.isInitialized) return
        val cost = parseDecimal(contentBinding.etCostPrice)
        val secondVal = parseDecimal(contentBinding.etSellingOrTargetMargin)
        val qty = parseDecimal(contentBinding.etProfitQty, BigDecimal.ONE)
        val overhead = parseDecimal(contentBinding.etProfitOverhead)

        if (!isReverseMode) {
            val res = ProfitMarginEngine.calculateStandard(cost, secondVal, qty, overhead)
            setHeroResult(
                label = if (res.profit.signum() < 0) "Net Loss" else "Net Profit",
                valueText = formatNumber(res.profit),
                badgeText = "Margin ${formatNumber(res.marginPercent)}%"
            )
            setMetricRow(1, "Total Revenue", formatNumber(res.totalRevenue))
            setMetricRow(2, "Total Cost", formatNumber(res.totalCost))
            setMetricRow(3, "Margin / Markup", "${formatNumber(res.marginPercent)}% / ${formatNumber(res.markupPercent)}%")
            setMetricRow(4, "ROI", "${formatNumber(res.roiPercent)}%")
        } else {
            when (val res = ProfitMarginEngine.calculateReverse(cost, secondVal, qty, overhead)) {
                is ProfitMarginEngine.ProfitResult.Reverse -> {
                    setHeroResult(
                        label = "Required Selling Price (Unit)",
                        valueText = formatNumber(res.requiredUnitSellingPrice),
                        badgeText = "Target ${formatNumber(secondVal)}%"
                    )
                    setMetricRow(1, "Required Revenue", formatNumber(res.requiredTotalRevenue))
                    setMetricRow(2, "Total Cost", formatNumber(res.totalCost))
                    setMetricRow(3, "Expected Profit", formatNumber(res.expectedProfit))
                    setMetricRow(4, null, null)
                }
                is ProfitMarginEngine.ProfitResult.Error -> {
                    setHeroResult("Required Selling Price", res.message, isError = true)
                    setMetricRow(1, null, null)
                    setMetricRow(2, null, null)
                    setMetricRow(3, null, null)
                    setMetricRow(4, null, null)
                }
                else -> Unit
            }
        }
    }

    companion object {
        private const val STATE_REVERSE = "profit_reverse"
    }
}
