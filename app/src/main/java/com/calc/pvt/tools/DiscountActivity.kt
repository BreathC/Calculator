package com.calc.pvt.tools

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.calc.pvt.core.UiUtils
import com.calc.pvt.databinding.LayoutToolDiscountBinding
import com.calc.pvt.tools.engine.DiscountEngine

class DiscountActivity : BaseDailyToolActivity() {

    private lateinit var contentBinding: LayoutToolDiscountBinding
    private val presetDiscounts = listOf("5", "10", "15", "20", "25", "30", "50", "75")

    private var selectedChipIndex = 3 // 20%
    private var updatingFromChip = false

    override fun getToolTitle(): String = "Discount"

    override fun onCreateToolContent(inflater: LayoutInflater, container: ViewGroup): View {
        contentBinding = LayoutToolDiscountBinding.inflate(inflater, container, false)
        return contentBinding.root
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            selectedChipIndex = savedInstanceState.getInt(STATE_CHIP_IDX, 3)
        }
        setupControls()
        recalculate()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_CHIP_IDX, selectedChipIndex)
    }

    private fun setupControls() {
        rebuildDiscountChips()
        attachRecalcWatcher(contentBinding.etOrigPrice, contentBinding.etCouponPct)

        contentBinding.etDiscountPct.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (!updatingFromChip) {
                    val txt = s?.toString()?.trim() ?: ""
                    val idx = if (txt.isEmpty()) selectedChipIndex else presetDiscounts.indexOf(txt)
                    if (idx != selectedChipIndex) {
                        selectedChipIndex = idx
                        rebuildDiscountChips()
                    }
                }
                recalculate()
            }
        })

        contentBinding.btnOpenProfitFromDiscount.setOnClickListener {
            UiUtils.performHaptic(it)
            startActivity(Intent(this, ProfitMarginActivity::class.java))
        }
    }

    private fun rebuildDiscountChips() {
        populateChipRow(
            container = contentBinding.discountChipRow,
            labels = presetDiscounts.map { "$it%" },
            selectedIndex = selectedChipIndex
        ) { idx ->
            selectedChipIndex = idx
            updatingFromChip = true
            contentBinding.etDiscountPct.setText("")
            contentBinding.etDiscountPct.hint = presetDiscounts[idx]
            updatingFromChip = false
            rebuildDiscountChips()
            recalculate()
        }
    }

    override fun recalculate() {
        if (!::contentBinding.isInitialized) return
        val price = parseDecimal(contentBinding.etOrigPrice)
        val chipPct = if (selectedChipIndex in presetDiscounts.indices) {
            java.math.BigDecimal(presetDiscounts[selectedChipIndex])
        } else {
            java.math.BigDecimal.ZERO
        }
        val discPct = parseDecimal(contentBinding.etDiscountPct, chipPct)
        val couponPct = parseDecimal(contentBinding.etCouponPct)

        val result = DiscountEngine.calculate(price, discPct, couponPct)
        setHeroResult(
            label = "Final Price",
            valueText = formatNumber(result.finalPrice),
            badgeText = "${formatNumber(result.effectiveDiscountPercent)}% OFF"
        )
        setMetricRow(1, "Total Savings", formatNumber(result.totalSavings))
        setMetricRow(2, "Effective Discount", "${formatNumber(result.effectiveDiscountPercent)}%")
        setMetricRow(3, "Original Price", formatNumber(result.originalPrice))
        setMetricRow(4, null, null)
    }

    companion object {
        private const val STATE_CHIP_IDX = "discount_chip_idx"
    }
}
