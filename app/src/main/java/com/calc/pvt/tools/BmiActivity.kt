package com.calc.pvt.tools

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.calc.pvt.core.UiUtils
import com.calc.pvt.databinding.LayoutToolBmiBinding
import com.calc.pvt.tools.engine.BmiEngine

/**
 * BMI Calculator supporting Metric (kg/cm) and Imperial (lb/ft+in) with
 * custom Canvas 4-Zone Color Spectrum Bar and Healthy Weight Range.
 */
class BmiActivity : BaseDailyToolActivity() {

    private lateinit var contentBinding: LayoutToolBmiBinding
    private var isImperial = false

    override fun getToolTitle(): String = "BMI Calculator"

    override fun onCreateToolContent(inflater: LayoutInflater, container: ViewGroup): View {
        contentBinding = LayoutToolBmiBinding.inflate(inflater, container, false)
        return contentBinding.root
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            isImperial = savedInstanceState.getBoolean(STATE_IMPERIAL, false)
        }
        setupControls()
        recalculate()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_IMPERIAL, isImperial)
    }

    private fun setupControls() {
        contentBinding.tabBmiMetric.setOnClickListener {
            UiUtils.performHaptic(it)
            if (isImperial) {
                isImperial = false
                updateUnitUi()
                recalculate()
            }
        }
        contentBinding.tabBmiImperial.setOnClickListener {
            UiUtils.performHaptic(it)
            if (!isImperial) {
                isImperial = true
                updateUnitUi()
                recalculate()
            }
        }

        attachRecalcWatcher(
            contentBinding.etBmiWeight,
            contentBinding.etBmiHeightCm,
            contentBinding.etBmiFeet,
            contentBinding.etBmiInches
        )
        updateUnitUi()
    }

    private fun updateUnitUi() {
        if (isImperial) {
            styleSegmentedToggle(contentBinding.tabBmiImperial, contentBinding.tabBmiMetric)
            contentBinding.tvBmiWeightLabel.text = "Weight (lb)"
            contentBinding.metricHeightContainer.visibility = View.GONE
            contentBinding.imperialHeightContainer.visibility = View.VISIBLE
        } else {
            styleSegmentedToggle(contentBinding.tabBmiMetric, contentBinding.tabBmiImperial)
            contentBinding.tvBmiWeightLabel.text = "Weight (kg)"
            contentBinding.metricHeightContainer.visibility = View.VISIBLE
            contentBinding.imperialHeightContainer.visibility = View.GONE
        }
    }

    override fun recalculate() {
        if (!::contentBinding.isInitialized) return
        setSplitBar(visible = false)

        val weightBlank = contentBinding.etBmiWeight.text.isNullOrBlank()
        val heightBlank = if (isImperial) {
            contentBinding.etBmiFeet.text.isNullOrBlank() && contentBinding.etBmiInches.text.isNullOrBlank()
        } else {
            contentBinding.etBmiHeightCm.text.isNullOrBlank()
        }
        if (weightBlank || heightBlank) {
            contentBinding.bmiSpectrumBar.setBmi(null)
            setHeroResult("Body Mass Index", "—")
            setMetricRow(1, null, null)
            setMetricRow(2, null, null)
            setMetricRow(3, null, null)
            setMetricRow(4, null, null)
            return
        }

        val result = if (isImperial) {
            BmiEngine.calculateImperial(
                weightLb = parseDecimal(contentBinding.etBmiWeight),
                feet = parseDecimal(contentBinding.etBmiFeet),
                inches = parseDecimal(contentBinding.etBmiInches)
            )
        } else {
            BmiEngine.calculateMetric(
                weightKg = parseDecimal(contentBinding.etBmiWeight),
                heightCm = parseDecimal(contentBinding.etBmiHeightCm)
            )
        }

        when (result) {
            is BmiEngine.BmiResult.Error -> {
                contentBinding.bmiSpectrumBar.setBmi(null)
                setHeroResult("Body Mass Index", result.message, isError = true)
                setMetricRow(1, null, null)
                setMetricRow(2, null, null)
                setMetricRow(3, null, null)
                setMetricRow(4, null, null)
            }
            is BmiEngine.BmiResult.Success -> {
                contentBinding.bmiSpectrumBar.setBmi(result.bmi.toFloat())
                setHeroResult(
                    label = "Body Mass Index",
                    valueText = formatNumber(result.bmi, 1),
                    badgeText = result.zone.label
                )
                setMetricRow(1, "Category", result.zone.label)
                setMetricRow(
                    2,
                    "Healthy Weight (kg)",
                    "${formatNumber(result.healthyMinKg, 1)} – ${formatNumber(result.healthyMaxKg, 1)} kg"
                )
                setMetricRow(
                    3,
                    "Healthy Weight (lb)",
                    "${formatNumber(result.healthyMinLb, 1)} – ${formatNumber(result.healthyMaxLb, 1)} lb"
                )
                setMetricRow(4, null, null)
            }
        }
    }

    companion object {
        private const val STATE_IMPERIAL = "state_bmi_imperial"
    }
}
