package com.calc.pvt.tools

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.calc.pvt.core.UiUtils
import com.calc.pvt.databinding.LayoutToolSipFdBinding
import com.calc.pvt.tools.engine.SipFdEngine
import java.math.BigDecimal

class SipFdActivity : BaseDailyToolActivity() {

    private lateinit var contentBinding: LayoutToolSipFdBinding
    private var isFdMode = false
    private var fdCompounding = SipFdEngine.FdCompounding.QUARTERLY

    override fun getToolTitle(): String = "SIP & FD"

    override fun onCreateToolContent(inflater: LayoutInflater, container: ViewGroup): View {
        contentBinding = LayoutToolSipFdBinding.inflate(inflater, container, false)
        return contentBinding.root
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            isFdMode = savedInstanceState.getBoolean(STATE_FD_MODE, false)
            fdCompounding = try {
                SipFdEngine.FdCompounding.valueOf(
                    savedInstanceState.getString(STATE_COMPOUNDING, SipFdEngine.FdCompounding.QUARTERLY.name)
                )
            } catch (_: IllegalArgumentException) {
                SipFdEngine.FdCompounding.QUARTERLY
            }
        }
        setupControls()
        recalculate()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_FD_MODE, isFdMode)
        outState.putString(STATE_COMPOUNDING, fdCompounding.name)
    }

    private fun setupControls() {
        contentBinding.tabModeSip.setOnClickListener {
            UiUtils.performHaptic(it)
            if (isFdMode) {
                isFdMode = false
                updateModeUi()
                recalculate()
            }
        }

        contentBinding.tabModeFd.setOnClickListener {
            UiUtils.performHaptic(it)
            if (!isFdMode) {
                isFdMode = true
                updateModeUi()
                recalculate()
            }
        }

        rebuildCompoundingChips()
        attachRecalcWatcher(
            contentBinding.etSipFdAmount,
            contentBinding.etSipFdRate,
            contentBinding.etSipFdYears,
            contentBinding.etSipStepUp
        )
        updateModeUi()
    }

    private fun rebuildCompoundingChips() {
        val values = SipFdEngine.FdCompounding.entries
        populateChipRow(
            container = contentBinding.fdCompoundingChipRow,
            labels = values.map { it.label },
            selectedIndex = values.indexOf(fdCompounding)
        ) { idx ->
            fdCompounding = values[idx]
            rebuildCompoundingChips()
            recalculate()
        }
    }

    private fun updateModeUi() {
        if (isFdMode) {
            styleSegmentedToggle(contentBinding.tabModeFd, contentBinding.tabModeSip)
            contentBinding.tvSipFdAmountLabel.text = "Deposit Amount"
            contentBinding.tvSipFdRateLabel.text = "Interest Rate (% p.a.)"
            contentBinding.etSipFdRate.hint = "e.g. 7.25"
            contentBinding.sipStepUpContainer.visibility = View.GONE
            contentBinding.fdCompoundingContainer.visibility = View.VISIBLE
        } else {
            styleSegmentedToggle(contentBinding.tabModeSip, contentBinding.tabModeFd)
            contentBinding.tvSipFdAmountLabel.text = "Monthly Investment"
            contentBinding.tvSipFdRateLabel.text = "Expected Return (% p.a.)"
            contentBinding.etSipFdRate.hint = "e.g. 12"
            contentBinding.sipStepUpContainer.visibility = View.VISIBLE
            contentBinding.fdCompoundingContainer.visibility = View.GONE
        }
    }

    override fun recalculate() {
        if (!::contentBinding.isInitialized) return
        if (contentBinding.etSipFdAmount.text.isNullOrBlank() ||
            contentBinding.etSipFdYears.text.isNullOrBlank()
        ) {
            setHeroResult(label = "Maturity Value", valueText = "0")
            setSplitBar(visible = false)
            setMetricRow(1, null, null)
            setMetricRow(2, null, null)
            setMetricRow(3, null, null)
            setMetricRow(4, null, null)
            return
        }
        val amount = parseDecimal(contentBinding.etSipFdAmount)
        val rate = parseDecimal(contentBinding.etSipFdRate)
        val yearsDec = parseDecimal(contentBinding.etSipFdYears, BigDecimal.ONE)

        val result = if (isFdMode) {
            SipFdEngine.calculateFixedDeposit(
                depositAmount = amount,
                annualRatePercent = rate,
                years = yearsDec,
                compounding = fdCompounding
            )
        } else {
            val stepUp = parseDecimal(contentBinding.etSipStepUp)
            SipFdEngine.calculateStepUpSip(
                monthlyInvestment = amount,
                annualStepUpPercent = stepUp,
                annualReturnPercent = rate,
                years = yearsDec.coerceIn(BigDecimal.ONE, BigDecimal(60)).toInt()
            )
        }

        val badge = result.effectiveApyPercent?.let { "APY ${formatNumber(it)}%" }
        setHeroResult(
            label = "Maturity Value",
            valueText = formatNumber(result.maturityValue),
            badgeText = badge
        )

        setSplitBar(
            visible = true,
            leftVal = result.investedAmount,
            rightVal = result.estimatedReturns,
            leftLegend = "Invested: ${formatNumber(result.investedAmount)}",
            rightLegend = "Returns: ${formatNumber(result.estimatedReturns)}"
        )

        setMetricRow(1, "Invested Amount", formatNumber(result.investedAmount))
        setMetricRow(2, "Est. Returns", formatNumber(result.estimatedReturns))
        if (result.effectiveApyPercent != null) {
            setMetricRow(3, "Effective APY", "${formatNumber(result.effectiveApyPercent)}%")
            setMetricRow(4, "Compounding", fdCompounding.label)
        } else {
            setMetricRow(3, null, null)
            setMetricRow(4, null, null)
        }
    }

    companion object {
        private const val STATE_FD_MODE = "sipfd_is_fd"
        private const val STATE_COMPOUNDING = "sipfd_compounding"
    }
}
