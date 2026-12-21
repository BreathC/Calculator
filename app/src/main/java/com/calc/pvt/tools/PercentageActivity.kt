package com.calc.pvt.tools

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.calc.pvt.core.UiUtils
import com.calc.pvt.databinding.LayoutToolPercentageBinding
import com.calc.pvt.tools.engine.PercentageEngine

class PercentageActivity : BaseDailyToolActivity() {

    private lateinit var contentBinding: LayoutToolPercentageBinding
    private var activeMode = PercentageEngine.PercentageMode.X_PERCENT_OF_Y
    private var isDecrease = false

    override fun getToolTitle(): String = "Percentage"

    override fun onCreateToolContent(inflater: LayoutInflater, container: ViewGroup): View {
        contentBinding = LayoutToolPercentageBinding.inflate(inflater, container, false)
        return contentBinding.root
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            activeMode = try {
                PercentageEngine.PercentageMode.valueOf(
                    savedInstanceState.getString(STATE_MODE, PercentageEngine.PercentageMode.X_PERCENT_OF_Y.name)
                )
            } catch (_: IllegalArgumentException) {
                PercentageEngine.PercentageMode.X_PERCENT_OF_Y
            }
            isDecrease = savedInstanceState.getBoolean(STATE_DECREASE, false)
        }
        setupControls()
        recalculate()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_MODE, activeMode.name)
        outState.putBoolean(STATE_DECREASE, isDecrease)
    }

    private fun setupControls() {
        rebuildModeChips()
        contentBinding.tabPctIncrease.setOnClickListener {
            UiUtils.performHaptic(it)
            isDecrease = false
            updateDirectionUi()
            recalculate()
        }
        contentBinding.tabPctDecrease.setOnClickListener {
            UiUtils.performHaptic(it)
            isDecrease = true
            updateDirectionUi()
            recalculate()
        }

        attachRecalcWatcher(contentBinding.etPctX, contentBinding.etPctY)
        updateModeLabelsAndDirection()
    }

    private fun rebuildModeChips() {
        val modes = PercentageEngine.PercentageMode.entries
        populateChipRow(
            container = contentBinding.percentageModeChipRow,
            labels = modes.map { it.label },
            selectedIndex = modes.indexOf(activeMode),
            padHDp = 12f,
            gapDp = 6f
        ) { idx ->
            activeMode = modes[idx]
            rebuildModeChips()
            updateModeLabelsAndDirection()
            recalculate()
        }
    }

    private fun updateModeLabelsAndDirection() {
        val showDir = activeMode == PercentageEngine.PercentageMode.ADD_SUB_PERCENT ||
            activeMode == PercentageEngine.PercentageMode.REVERSE_PERCENT
        contentBinding.pctDirectionToggle.visibility = if (showDir) View.VISIBLE else View.GONE
        updateDirectionUi()

        when (activeMode) {
            PercentageEngine.PercentageMode.X_PERCENT_OF_Y -> {
                contentBinding.tvPctXLabel.text = "Percentage (X%)"
                contentBinding.tvPctYLabel.text = "Of Value (Y)"
            }
            PercentageEngine.PercentageMode.X_WHAT_PERCENT_OF_Y -> {
                contentBinding.tvPctXLabel.text = "Part (X)"
                contentBinding.tvPctYLabel.text = "Whole (Y)"
            }
            PercentageEngine.PercentageMode.PERCENT_CHANGE -> {
                contentBinding.tvPctXLabel.text = "From Value (X)"
                contentBinding.tvPctYLabel.text = "To Value (Y)"
            }
            PercentageEngine.PercentageMode.ADD_SUB_PERCENT -> {
                contentBinding.tvPctXLabel.text = "Change (%)"
                contentBinding.tvPctYLabel.text = "Base Value (Y)"
            }
            PercentageEngine.PercentageMode.REVERSE_PERCENT -> {
                contentBinding.tvPctXLabel.text = "Applied %"
                contentBinding.tvPctYLabel.text = "Final Value"
            }
        }
    }

    private fun updateDirectionUi() {
        if (isDecrease) {
            styleSegmentedToggle(contentBinding.tabPctDecrease, contentBinding.tabPctIncrease)
        } else {
            styleSegmentedToggle(contentBinding.tabPctIncrease, contentBinding.tabPctDecrease)
        }
    }

    override fun recalculate() {
        if (!::contentBinding.isInitialized) return
        if (contentBinding.etPctX.text.isNullOrBlank() || contentBinding.etPctY.text.isNullOrBlank()) {
            setHeroResult(label = activeMode.label, valueText = "—")
            setMetricRow(1, null, null)
            setMetricRow(2, null, null)
            setMetricRow(3, null, null)
            setMetricRow(4, null, null)
            return
        }
        val x = parseDecimal(contentBinding.etPctX)
        val y = parseDecimal(contentBinding.etPctY)

        when (val res = PercentageEngine.calculate(activeMode, x, y, isDecrease)) {
            is PercentageEngine.PercentageResult.Success -> {
                val formattedPrimary = if (res.primaryIsPercent) {
                    "${formatNumber(res.primaryValue)}%"
                } else {
                    formatNumber(res.primaryValue)
                }
                setHeroResult(
                    label = activeMode.label,
                    valueText = formattedPrimary,
                    badgeText = null
                )
                if (res.deltaValue != null) {
                    setMetricRow(1, "Difference", formatNumber(res.deltaValue))
                } else {
                    setMetricRow(1, null, null)
                }
                if (res.secondaryValue != null) {
                    val altLabel = if (isDecrease) "If Increased (+${formatNumber(x)}%)" else "If Decreased (−${formatNumber(x)}%)"
                    setMetricRow(2, altLabel, formatNumber(res.secondaryValue))
                } else {
                    setMetricRow(2, null, null)
                }
                setMetricRow(3, null, null)
                setMetricRow(4, null, null)
            }
            is PercentageEngine.PercentageResult.Error -> {
                setHeroResult(activeMode.label, res.message, isError = true)
                setMetricRow(1, null, null)
                setMetricRow(2, null, null)
                setMetricRow(3, null, null)
                setMetricRow(4, null, null)
            }
        }
    }

    companion object {
        private const val STATE_MODE = "pct_mode"
        private const val STATE_DECREASE = "pct_decrease"
    }
}
