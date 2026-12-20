package com.calc.pvt.tools

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.calc.pvt.core.UiUtils
import com.calc.pvt.databinding.LayoutToolEmiBinding
import com.calc.pvt.tools.engine.EmiEngine
import java.math.BigDecimal

class EmiActivity : BaseDailyToolActivity() {

    private lateinit var contentBinding: LayoutToolEmiBinding
    private var isTenureYears = true
    private var prepayType = EmiEngine.PrepaymentType.NONE

    override fun getToolTitle(): String = "Loan / EMI"

    override fun onCreateToolContent(inflater: LayoutInflater, container: ViewGroup): View {
        contentBinding = LayoutToolEmiBinding.inflate(inflater, container, false)
        return contentBinding.root
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            isTenureYears = savedInstanceState.getBoolean(STATE_TENURE_YEARS, true)
            prepayType = try {
                EmiEngine.PrepaymentType.valueOf(
                    savedInstanceState.getString(STATE_PREPAY_TYPE, EmiEngine.PrepaymentType.NONE.name)
                )
            } catch (_: IllegalArgumentException) {
                EmiEngine.PrepaymentType.NONE
            }
        }
        setupControls()
        recalculate()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_TENURE_YEARS, isTenureYears)
        outState.putString(STATE_PREPAY_TYPE, prepayType.name)
    }

    private fun setupControls() {
        contentBinding.tabTenureYears.setOnClickListener {
            UiUtils.performHaptic(it)
            isTenureYears = true
            updateTenureToggleUi()
            recalculate()
        }
        contentBinding.tabTenureMonths.setOnClickListener {
            UiUtils.performHaptic(it)
            isTenureYears = false
            updateTenureToggleUi()
            recalculate()
        }

        rebuildPrepayChips()
        attachRecalcWatcher(
            contentBinding.etEmiPrincipal,
            contentBinding.etEmiRate,
            contentBinding.etEmiTenure,
            contentBinding.etEmiPrepay
        )
        updateTenureToggleUi()
        updatePrepayInputVisibility()
    }

    private fun rebuildPrepayChips() {
        val types = EmiEngine.PrepaymentType.entries
        val labels = listOf("None", "Monthly Extra", "Lump-Sum")
        populateChipRow(
            container = contentBinding.emiPrepayChipRow,
            labels = labels,
            selectedIndex = types.indexOf(prepayType)
        ) { idx ->
            prepayType = types[idx]
            rebuildPrepayChips()
            updatePrepayInputVisibility()
            recalculate()
        }
    }

    private fun updateTenureToggleUi() {
        if (isTenureYears) {
            styleSegmentedToggle(contentBinding.tabTenureYears, contentBinding.tabTenureMonths)
            contentBinding.etEmiTenure.hint = "e.g. 20"
        } else {
            styleSegmentedToggle(contentBinding.tabTenureMonths, contentBinding.tabTenureYears)
            contentBinding.etEmiTenure.hint = "e.g. 240"
        }
    }

    private fun updatePrepayInputVisibility() {
        contentBinding.etEmiPrepay.visibility =
            if (prepayType == EmiEngine.PrepaymentType.NONE) View.GONE else View.VISIBLE
    }

    override fun recalculate() {
        if (!::contentBinding.isInitialized) return
        if (contentBinding.etEmiPrincipal.text.isNullOrBlank() ||
            contentBinding.etEmiTenure.text.isNullOrBlank()
        ) {
            setHeroResult(label = "Monthly EMI", valueText = "—")
            setSplitBar(visible = false)
            setMetricRow(1, null, null)
            setMetricRow(2, null, null)
            setMetricRow(3, null, null)
            setMetricRow(4, null, null)
            return
        }
        val principal = parseDecimal(contentBinding.etEmiPrincipal)
        val rate = parseDecimal(contentBinding.etEmiRate)
        val maxRaw = if (isTenureYears) BigDecimal(50) else BigDecimal(600)
        val rawTenure = parseDecimal(contentBinding.etEmiTenure, BigDecimal.ONE)
            .coerceIn(BigDecimal.ONE, maxRaw)
            .toInt()
        val tenureMonths = if (isTenureYears) (rawTenure * 12).coerceAtMost(600) else rawTenure.coerceAtMost(600)
        val prepayAmount = parseDecimal(contentBinding.etEmiPrepay)

        val result = EmiEngine.calculate(
            principal = principal,
            annualRatePercent = rate,
            tenureMonths = tenureMonths,
            extraPrepayment = prepayAmount,
            prepaymentType = prepayType
        )

        setHeroResult(
            label = "Monthly EMI",
            valueText = formatNumber(result.monthlyEmi),
            badgeText = if (result.monthsSaved > 0) "${result.monthsSaved} mo saved" else null
        )

        val shownInterest = if (prepayType == EmiEngine.PrepaymentType.NONE) {
            result.totalInterest
        } else {
            result.actualInterestWithPrepay
        }
        val shownPayment = if (prepayType == EmiEngine.PrepaymentType.NONE) {
            result.totalPayment
        } else {
            result.actualPaymentWithPrepay
        }

        setSplitBar(
            visible = true,
            leftVal = principal,
            rightVal = shownInterest,
            leftLegend = "Principal: ${formatNumber(principal)}",
            rightLegend = "Interest: ${formatNumber(shownInterest)}"
        )

        setMetricRow(1, "Total Interest", formatNumber(shownInterest))
        setMetricRow(2, "Total Payment", formatNumber(shownPayment))
        if (prepayType != EmiEngine.PrepaymentType.NONE && prepayAmount.signum() > 0) {
            setMetricRow(3, "Interest Saved", formatNumber(result.interestSaved))
            setMetricRow(4, "Effective Tenure", "${result.effectiveTenureMonths} mo (${result.monthsSaved} saved)")
        } else {
            setMetricRow(3, "Tenure", "$tenureMonths months")
            setMetricRow(4, null, null)
        }
    }

    companion object {
        private const val STATE_TENURE_YEARS = "emi_tenure_years"
        private const val STATE_PREPAY_TYPE = "emi_prepay_type"
    }
}
