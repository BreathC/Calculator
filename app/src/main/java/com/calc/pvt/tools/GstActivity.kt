package com.calc.pvt.tools

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.calc.pvt.core.UiUtils
import com.calc.pvt.databinding.LayoutToolGstBinding
import com.calc.pvt.tools.engine.GstEngine
import java.math.BigDecimal

class GstActivity : BaseDailyToolActivity() {

    private lateinit var contentBinding: LayoutToolGstBinding
    private val slabValues = listOf("3", "5", "12", "18", "28")

    private var isInclusive = false
    private var isInterState = false
    private var selectedSlabIndex = 3 // 18%
    private var updatingRateFromChip = false

    override fun getToolTitle(): String = "GST / Tax"

    override fun onCreateToolContent(inflater: LayoutInflater, container: ViewGroup): View {
        contentBinding = LayoutToolGstBinding.inflate(inflater, container, false)
        return contentBinding.root
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            isInclusive = savedInstanceState.getBoolean(STATE_INCLUSIVE, false)
            isInterState = savedInstanceState.getBoolean(STATE_INTER_STATE, false)
            selectedSlabIndex = savedInstanceState.getInt(STATE_SLAB_IDX, 3)
        }

        setupControls()
        recalculate()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_INCLUSIVE, isInclusive)
        outState.putBoolean(STATE_INTER_STATE, isInterState)
        outState.putInt(STATE_SLAB_IDX, selectedSlabIndex)
    }

    private fun setupControls() {
        contentBinding.tabExclusive.setOnClickListener {
            UiUtils.performHaptic(it)
            isInclusive = false
            updateToggleUi()
            recalculate()
        }
        contentBinding.tabInclusive.setOnClickListener {
            UiUtils.performHaptic(it)
            isInclusive = true
            updateToggleUi()
            recalculate()
        }

        contentBinding.tabIntraState.setOnClickListener {
            UiUtils.performHaptic(it)
            isInterState = false
            updateToggleUi()
            recalculate()
        }
        contentBinding.tabInterState.setOnClickListener {
            UiUtils.performHaptic(it)
            isInterState = true
            updateToggleUi()
            recalculate()
        }

        rebuildSlabChips()
        attachRecalcWatcher(contentBinding.etGstAmount, contentBinding.etGstQty)

        contentBinding.etGstCustomRate.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: android.text.Editable?) {
                if (!updatingRateFromChip) {
                    val text = s?.toString()?.trim() ?: ""
                    val newIdx = slabValues.indexOf(text)
                    if (newIdx != selectedSlabIndex) {
                        selectedSlabIndex = newIdx
                        rebuildSlabChips()
                    }
                }
                recalculate()
            }
        })

        contentBinding.btnOpenMetalRatesFromGst.setOnClickListener {
            UiUtils.performHaptic(it)
            startActivity(Intent(this, MetalRatesActivity::class.java))
        }

        contentBinding.btnOpenProfitFromGst.setOnClickListener {
            UiUtils.performHaptic(it)
            startActivity(Intent(this, ProfitMarginActivity::class.java))
        }

        updateToggleUi()
    }

    private fun rebuildSlabChips() {
        populateChipRow(
            container = contentBinding.gstSlabChipRow,
            labels = slabValues.map { "$it%" },
            selectedIndex = selectedSlabIndex
        ) { idx ->
            selectedSlabIndex = idx
            updatingRateFromChip = true
            contentBinding.etGstCustomRate.setText(slabValues[idx])
            contentBinding.etGstCustomRate.setSelection(slabValues[idx].length)
            updatingRateFromChip = false
            rebuildSlabChips()
        }
    }

    private fun updateToggleUi() {
        if (isInclusive) {
            styleSegmentedToggle(contentBinding.tabInclusive, contentBinding.tabExclusive)
        } else {
            styleSegmentedToggle(contentBinding.tabExclusive, contentBinding.tabInclusive)
        }
        if (isInterState) {
            styleSegmentedToggle(contentBinding.tabInterState, contentBinding.tabIntraState)
        } else {
            styleSegmentedToggle(contentBinding.tabIntraState, contentBinding.tabInterState)
        }
    }

    override fun recalculate() {
        if (!::contentBinding.isInitialized) return
        val amount = parseDecimal(contentBinding.etGstAmount)
        val qty = parseDecimal(contentBinding.etGstQty, BigDecimal.ONE)
        val rate = parseDecimal(contentBinding.etGstCustomRate)

        val result = GstEngine.calculate(
            unitAmount = amount,
            gstRatePercent = rate,
            quantity = qty,
            isInclusive = isInclusive,
            isInterState = isInterState
        )

        setHeroResult(
            label = "Grand Total",
            valueText = formatNumber(result.grandTotal),
            badgeText = "${formatNumber(rate)}% ${if (isInclusive) "Incl." else "Excl."}"
        )
        setMetricRow(1, "Net Amount", formatNumber(result.netAmount))
        setMetricRow(2, "Total GST", formatNumber(result.totalTax))
        if (isInterState) {
            setMetricRow(3, "IGST (${formatNumber(rate)}%)", formatNumber(result.igst))
            setMetricRow(4, null, null)
        } else {
            val halfRate = formatNumber(rate.divide(BigDecimal("2")))
            setMetricRow(3, "CGST ($halfRate%)", formatNumber(result.cgst))
            setMetricRow(4, "SGST ($halfRate%)", formatNumber(result.sgst))
        }
    }

    companion object {
        private const val STATE_INCLUSIVE = "gst_inclusive"
        private const val STATE_INTER_STATE = "gst_inter"
        private const val STATE_SLAB_IDX = "gst_slab_idx"
    }
}
