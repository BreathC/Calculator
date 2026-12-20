package com.calc.pvt.tools

import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatTextView
import com.calc.pvt.core.UiUtils
import com.calc.pvt.databinding.LayoutToolPriceCompareBinding
import com.calc.pvt.tools.engine.PriceCompareEngine
import com.calc.pvt.tools.engine.PriceCompareEngine.CompareResult
import com.calc.pvt.tools.engine.PriceCompareEngine.CompareUnit
import com.calc.pvt.tools.engine.PriceCompareEngine.ItemInput
import com.calc.pvt.tools.engine.PriceCompareEngine.UnitFamily
import com.calc.pvt.ui.NeuDrawable
import java.math.BigDecimal

/**
 * Daily Tool #14: Cross-unit Price Compare calculator for Weight, Volume, Count, and Length
 * across 2 or 3 package options with zero pre-filled default numbers.
 */
class PriceCompareActivity : BaseDailyToolActivity() {

    private lateinit var contentBinding: LayoutToolPriceCompareBinding

    private var selectedFamily = UnitFamily.WEIGHT
    private var unitA = CompareUnit.GRAM
    private var unitB = CompareUnit.KILOGRAM
    private var unitC = CompareUnit.GRAM
    private var isItemCEnabled = false

    private var latestSummaryCopy: String = ""

    override fun getToolTitle(): String = "Price Compare"

    override fun getHeroCopyText(): String = latestSummaryCopy

    override fun onCreateToolContent(inflater: LayoutInflater, container: ViewGroup): View {
        contentBinding = LayoutToolPriceCompareBinding.inflate(inflater, container, false)
        return contentBinding.root
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (savedInstanceState != null) {
            selectedFamily = try {
                UnitFamily.valueOf(
                    savedInstanceState.getString(STATE_FAMILY, UnitFamily.WEIGHT.name)
                )
            } catch (_: IllegalArgumentException) {
                UnitFamily.WEIGHT
            }
            val validUnits = selectedFamily.units()
            unitA = restoreUnit(savedInstanceState.getString(STATE_UNIT_A), validUnits, validUnits.first())
            unitB = restoreUnit(
                savedInstanceState.getString(STATE_UNIT_B),
                validUnits,
                validUnits.getOrElse(1) { validUnits.first() }
            )
            unitC = restoreUnit(savedInstanceState.getString(STATE_UNIT_C), validUnits, validUnits.first())
            isItemCEnabled = savedInstanceState.getBoolean(STATE_ITEM_C_ENABLED, false)
        }

        setupControls()
        recalculate()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_FAMILY, selectedFamily.name)
        outState.putString(STATE_UNIT_A, unitA.name)
        outState.putString(STATE_UNIT_B, unitB.name)
        outState.putString(STATE_UNIT_C, unitC.name)
        outState.putBoolean(STATE_ITEM_C_ENABLED, isItemCEnabled)
    }

    private fun setupControls() {
        rebuildFamilyChips()
        rebuildAllUnitPickers()
        updateItemCVisibility()

        attachRecalcWatcher(
            contentBinding.etPriceA,
            contentBinding.etQtyA,
            contentBinding.etPriceB,
            contentBinding.etQtyB,
            contentBinding.etPriceC,
            contentBinding.etQtyC
        )

        contentBinding.btnToggleItemC.setOnClickListener {
            UiUtils.performHaptic(it)
            isItemCEnabled = !isItemCEnabled
            updateItemCVisibility()
            recalculate()
        }
    }

    private fun rebuildFamilyChips() {
        val families = UnitFamily.entries
        populateChipRow(
            container = contentBinding.familyChipRow,
            labels = families.map { it.label },
            selectedIndex = families.indexOf(selectedFamily),
            padHDp = 12f,
            gapDp = 6f
        ) { idx ->
            val nextFamily = families[idx]
            if (nextFamily != selectedFamily) {
                selectedFamily = nextFamily
                val units = nextFamily.units()
                unitA = units.first()
                unitB = units.getOrElse(1) { units.first() }
                unitC = units.first()
                rebuildFamilyChips()
                rebuildAllUnitPickers()
                recalculate()
            }
        }
    }

    private fun rebuildAllUnitPickers() {
        val units = selectedFamily.units()
        populateInlineUnitRow(contentBinding.unitRowA, units, unitA) { chosen ->
            unitA = chosen
            rebuildAllUnitPickers()
            recalculate()
        }
        populateInlineUnitRow(contentBinding.unitRowB, units, unitB) { chosen ->
            unitB = chosen
            rebuildAllUnitPickers()
            recalculate()
        }
        populateInlineUnitRow(contentBinding.unitRowC, units, unitC) { chosen ->
            unitC = chosen
            rebuildAllUnitPickers()
            recalculate()
        }
    }

    private fun populateInlineUnitRow(
        container: LinearLayout,
        units: List<CompareUnit>,
        selected: CompareUnit,
        onSelect: (CompareUnit) -> Unit
    ) {
        container.removeAllViews()
        val heightPx = UiUtils.dpToPx(this, 28f)
        val padH = UiUtils.dpToPx(this, 10f)
        val gapPx = UiUtils.dpToPx(this, 5f)

        units.forEachIndexed { idx, unit ->
            val isSelected = unit == selected
            val chip = AppCompatTextView(this).apply {
                text = unit.shortLabel
                textSize = 11.5f
                includeFontPadding = false
                gravity = Gravity.CENTER
                maxLines = 1
                isClickable = true
                isFocusable = true
                setPadding(padH, 0, padH, 0)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    heightPx
                ).apply {
                    if (idx < units.lastIndex) marginEnd = gapPx
                }
                background = if (isSelected) {
                    NeuDrawable.createOperatorKey(this@PriceCompareActivity, cornerRadiusDp = 9f)
                } else {
                    NeuDrawable.createFunctionKey(this@PriceCompareActivity, cornerRadiusDp = 9f)
                }
                setTextColor(if (isSelected) colorTextPrimary else colorTextSecondary)
                setOnClickListener {
                    UiUtils.performHaptic(this)
                    onSelect(unit)
                }
            }
            container.addView(chip)
        }
    }

    private fun updateItemCVisibility() {
        contentBinding.cardItemC.visibility = if (isItemCEnabled) View.VISIBLE else View.GONE
        contentBinding.btnToggleItemC.text = if (isItemCEnabled) {
            "− Remove Item C"
        } else {
            "+ Compare 3rd Item"
        }
    }

    override fun recalculate() {
        if (!::contentBinding.isInitialized) return

        val itemA = ItemInput(
            id = "A",
            label = "Item A",
            price = parsePositiveOrNull(contentBinding.etPriceA),
            quantity = parsePositiveOrNull(contentBinding.etQtyA),
            unit = unitA
        )
        val itemB = ItemInput(
            id = "B",
            label = "Item B",
            price = parsePositiveOrNull(contentBinding.etPriceB),
            quantity = parsePositiveOrNull(contentBinding.etQtyB),
            unit = unitB
        )
        val itemC = if (isItemCEnabled) {
            ItemInput(
                id = "C",
                label = "Item C",
                price = parsePositiveOrNull(contentBinding.etPriceC),
                quantity = parsePositiveOrNull(contentBinding.etQtyC),
                unit = unitC
            )
        } else {
            null
        }

        when (val result = PriceCompareEngine.compare(selectedFamily, itemA, itemB, itemC)) {
            is CompareResult.Incomplete -> {
                latestSummaryCopy = ""
                setHeroResult(
                    label = "Best Value",
                    valueText = "—",
                    badgeText = "Enter prices to compare"
                )
                for (rowIdx in 1..4) {
                    val eval = result.validItems.getOrNull(rowIdx - 1)
                    if (eval != null) {
                        setMetricRow(
                            rowIdx,
                            eval.label,
                            "${formatNumber(eval.pricePerDisplayUnit, 4)} / ${result.displayUnitLabel}",
                            highlight = false
                        )
                    } else {
                        setMetricRow(rowIdx, null, null)
                    }
                }
            }
            is CompareResult.Compared -> {
                if (result.isEqualValue) {
                    setHeroResult(
                        label = "All items offer equal value",
                        valueText = "Equal Value",
                        badgeText = "Equal Value"
                    )
                    latestSummaryCopy = buildSummaryText(result, headline = "Equal Value")
                } else {
                    val savePct = formatNumber(result.savingsPercent, 2)
                    val savePerUnit = formatNumber(result.savingsPerDisplayUnit, 4)
                    val headline = "Save $savePct%"
                    setHeroResult(
                        label = "${result.winnerLabel} wins • Save $savePerUnit / ${result.displayUnitLabel}",
                        valueText = headline,
                        badgeText = "Best Value • ${result.winnerLabel}"
                    )
                    latestSummaryCopy = buildSummaryText(
                        result,
                        headline = "${result.winnerLabel} wins ($headline)"
                    )
                }

                for (i in 0 until 3) {
                    val item = result.evaluatedItems.getOrNull(i)
                    if (item != null) {
                        val unitRateStr = "${formatNumber(item.pricePerDisplayUnit, 4)} / ${result.displayUnitLabel}"
                        setMetricRow(
                            index = i + 1,
                            label = if (item.isCheapest) "${item.label} (Best)" else item.label,
                            value = unitRateStr,
                            highlight = item.isCheapest
                        )
                    } else {
                        setMetricRow(i + 1, null, null)
                    }
                }

                if (result.evaluatedItems.size >= 3 &&
                    !result.isEqualValue &&
                    result.savingsVsHighestPercent > result.savingsPercent
                ) {
                    setMetricRow(
                        4,
                        "Savings vs Highest",
                        "${formatNumber(result.savingsVsHighestPercent, 2)}% (${formatNumber(result.savingsVsHighestPerDisplayUnit, 4)}/${result.displayUnitLabel})"
                    )
                } else {
                    setMetricRow(4, null, null)
                }
            }
        }
    }

    private fun buildSummaryText(result: CompareResult.Compared, headline: String): String {
        val breakdown = result.evaluatedItems.joinToString(" | ") { item ->
            "${item.label}: ${formatNumber(item.pricePerDisplayUnit, 4)}/${result.displayUnitLabel}"
        }
        return "$headline • $breakdown"
    }

    private fun parsePositiveOrNull(editText: EditText): BigDecimal? {
        val raw = editText.text?.toString()?.trim()?.replace(",", "") ?: return null
        if (raw.isEmpty() || raw == "." || raw == "-") return null
        return try {
            val parsed = BigDecimal(raw)
            if (parsed.signum() > 0) parsed else null
        } catch (_: NumberFormatException) {
            null
        }
    }

    private fun restoreUnit(
        name: String?,
        validUnits: List<CompareUnit>,
        fallback: CompareUnit
    ): CompareUnit {
        if (name.isNullOrEmpty()) return fallback
        return validUnits.firstOrNull { it.name == name } ?: fallback
    }

    companion object {
        private const val STATE_FAMILY = "pc_family"
        private const val STATE_UNIT_A = "pc_unit_a"
        private const val STATE_UNIT_B = "pc_unit_b"
        private const val STATE_UNIT_C = "pc_unit_c"
        private const val STATE_ITEM_C_ENABLED = "pc_item_c_enabled"
    }
}
