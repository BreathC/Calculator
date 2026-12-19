package com.calc.pvt.tools

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.calc.pvt.core.UiUtils
import com.calc.pvt.databinding.LayoutToolTipSplitBinding
import com.calc.pvt.tools.engine.TipSplitEngine
import java.math.BigDecimal

/**
 * Tip & Bill Split Calculator with optional tax, quick tip chips, people stepper,
 * and per-person Round-Up toggle.
 */
class TipSplitActivity : BaseDailyToolActivity() {

    private lateinit var contentBinding: LayoutToolTipSplitBinding
    private val tipPresets = listOf("5", "10", "12", "15", "20")

    private var selectedChipIndex = 1 // 10%
    private var peopleCount = 2
    private var roundUpPerPerson = false
    private var updatingTipFromChip = false

    override fun getToolTitle(): String = "Tip & Bill Split"

    override fun onCreateToolContent(inflater: LayoutInflater, container: ViewGroup): View {
        contentBinding = LayoutToolTipSplitBinding.inflate(inflater, container, false)
        return contentBinding.root
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            selectedChipIndex = savedInstanceState.getInt(STATE_CHIP_IDX, 1)
            peopleCount = savedInstanceState.getInt(STATE_PEOPLE, 2).coerceIn(1, 500)
            roundUpPerPerson = savedInstanceState.getBoolean(STATE_ROUND_UP, false)
        }
        setupControls()
        recalculate()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_CHIP_IDX, selectedChipIndex)
        outState.putInt(STATE_PEOPLE, peopleCount)
        outState.putBoolean(STATE_ROUND_UP, roundUpPerPerson)
    }

    private fun setupControls() {
        rebuildTipChips()
        attachRecalcWatcher(contentBinding.etTipBill, contentBinding.etTipTax)

        contentBinding.etTipCustom.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (!updatingTipFromChip) {
                    val text = s?.toString()?.trim() ?: ""
                    val newIdx = tipPresets.indexOf(text)
                    if (newIdx != selectedChipIndex) {
                        selectedChipIndex = newIdx
                        rebuildTipChips()
                    }
                }
                recalculate()
            }
        })

        contentBinding.btnPeopleMinus.setOnClickListener {
            UiUtils.performHaptic(it)
            if (peopleCount > 1) {
                peopleCount--
                updatePeopleUi()
                recalculate()
            }
        }

        contentBinding.btnPeoplePlus.setOnClickListener {
            UiUtils.performHaptic(it)
            if (peopleCount < 500) {
                peopleCount++
                updatePeopleUi()
                recalculate()
            }
        }

        contentBinding.tabTipExact.setOnClickListener {
            UiUtils.performHaptic(it)
            roundUpPerPerson = false
            updateRoundToggleUi()
            recalculate()
        }

        contentBinding.tabTipRoundUp.setOnClickListener {
            UiUtils.performHaptic(it)
            roundUpPerPerson = true
            updateRoundToggleUi()
            recalculate()
        }

        updatePeopleUi()
        updateRoundToggleUi()
    }

    private fun rebuildTipChips() {
        populateChipRow(
            container = contentBinding.tipPctChipRow,
            labels = tipPresets.map { "$it%" },
            selectedIndex = selectedChipIndex
        ) { idx ->
            selectedChipIndex = idx
            updatingTipFromChip = true
            contentBinding.etTipCustom.setText(tipPresets[idx])
            contentBinding.etTipCustom.setSelection(tipPresets[idx].length)
            updatingTipFromChip = false
            rebuildTipChips()
            recalculate()
        }
    }

    private fun updatePeopleUi() {
        contentBinding.tvPeopleCount.text = peopleCount.toString()
        contentBinding.btnPeopleMinus.alpha = if (peopleCount <= 1) 0.4f else 1f
        contentBinding.btnPeoplePlus.alpha = if (peopleCount >= 500) 0.4f else 1f
    }

    private fun updateRoundToggleUi() {
        if (roundUpPerPerson) {
            styleSegmentedToggle(contentBinding.tabTipRoundUp, contentBinding.tabTipExact)
        } else {
            styleSegmentedToggle(contentBinding.tabTipExact, contentBinding.tabTipRoundUp)
        }
    }

    override fun recalculate() {
        if (!::contentBinding.isInitialized) return
        val bill = parseDecimal(contentBinding.etTipBill)
        val tax = parseDecimal(contentBinding.etTipTax)
        val tip = parseDecimal(contentBinding.etTipCustom)

        val result = TipSplitEngine.calculate(
            billAmount = bill,
            taxPercent = tax,
            tipPercent = tip,
            peopleCount = peopleCount,
            roundUpPerPerson = roundUpPerPerson
        )

        val peopleLabel = if (peopleCount == 1) "1 person" else "$peopleCount people"
        val badge = if (roundUpPerPerson) "$peopleLabel • Rounded" else peopleLabel

        setHeroResult(
            label = "Per Person Total",
            valueText = formatNumber(result.perPersonTotal, 2),
            badgeText = badge
        )
        setMetricRow(1, "Grand Total", formatNumber(result.grandTotal, 2))
        setMetricRow(2, "Tip Amount", formatNumber(result.tipAmount, 2))
        setMetricRow(3, "Tax Amount", formatNumber(result.taxAmount, 2))
        setMetricRow(4, "Base Bill", formatNumber(result.billAmount, 2))

        val billPlusTax = result.billAmount.add(result.taxAmount)
        setSplitBar(
            visible = result.grandTotal.signum() > 0 && result.tipAmount.signum() > 0,
            leftVal = billPlusTax,
            rightVal = result.tipAmount,
            leftLegend = "Bill + Tax",
            rightLegend = "Tip"
        )
    }

    companion object {
        private const val STATE_CHIP_IDX = "state_tip_chip_idx"
        private const val STATE_PEOPLE = "state_tip_people"
        private const val STATE_ROUND_UP = "state_tip_round_up"
    }
}
