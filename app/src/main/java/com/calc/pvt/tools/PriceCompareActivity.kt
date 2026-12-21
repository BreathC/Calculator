package com.calc.pvt.tools

import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatTextView
import com.calc.pvt.R
import com.calc.pvt.core.UiUtils
import com.calc.pvt.databinding.LayoutToolPriceCompareBinding
import com.calc.pvt.tools.engine.PriceCompareEngine
import com.calc.pvt.tools.engine.PriceCompareEngine.CompareResult
import com.calc.pvt.tools.engine.PriceCompareEngine.CompareUnit
import com.calc.pvt.tools.engine.PriceCompareEngine.ItemInput
import com.calc.pvt.tools.engine.PriceCompareEngine.UnitFamily
import java.math.BigDecimal

/**
 * Daily Tool #14: Cross-unit Price Compare calculator for Weight, Volume, Count, and Length
 * across 2 or 3 package options with unified mini segmented unit selectors and zero pre-filled defaults.
 */
class PriceCompareActivity : BaseDailyToolActivity() {

    private lateinit var contentBinding: LayoutToolPriceCompareBinding

    private var selectedFamily = UnitFamily.WEIGHT
    private var unitA = CompareUnit.GRAM
    private var unitB = CompareUnit.KILOGRAM
    private var unitC = CompareUnit.GRAM
    private var isItemCEnabled = false

    private var latestSummaryCopy: String = ""
    private val segmentTypeface: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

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
        populateSegmentedUnits(contentBinding.unitRowA, units, unitA) { chosen ->
            unitA = chosen
            rebuildAllUnitPickers()
            recalculate()
        }
        populateSegmentedUnits(contentBinding.unitRowB, units, unitB) { chosen ->
            unitB = chosen
            rebuildAllUnitPickers()
            recalculate()
        }
        populateSegmentedUnits(contentBinding.unitRowC, units, unitC) { chosen ->
            unitC = chosen
            rebuildAllUnitPickers()
            recalculate()
        }
    }

    private fun populateSegmentedUnits(
        container: LinearLayout,
        units: List<CompareUnit>,
        selected: CompareUnit,
        onSelect: (CompareUnit) -> Unit
    ) {
        container.removeAllViews()
        val isCompactThree = units.size >= 3
        val heightPx = UiUtils.dpToPx(this, 29f)
        val minW = UiUtils.dpToPx(this, if (isCompactThree) 34f else 38f)
        val padH = UiUtils.dpToPx(this, if (isCompactThree) 8f else 10f)

        units.forEach { unit ->
            val isSelected = unit == selected
            val segment = AppCompatTextView(this).apply {
                text = unit.shortLabel
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = segmentTypeface
                includeFontPadding = false
                isSingleLine = true
                maxLines = 1
                gravity = Gravity.CENTER
                minWidth = minW
                isClickable = true
                isFocusable = true
                setPadding(padH, 0, padH, 0)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    heightPx
                )
                setBackgroundResource(
                    if (isSelected) R.drawable.bg_unit_segment_active
                    else R.drawable.bg_unit_segment_inactive
                )
                setTextColor(if (isSelected) colorTextPrimary else colorSegmentInactive)
                setOnClickListener {
                    if (!isSelected) {
                        UiUtils.performHaptic(this)
                        onSelect(unit)
                    }
                }
            }
            container.addView(segment)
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
                    label = "Enter prices",
                    valueText = "—",
                    badgeText = null
                )
                for (rowIdx in 1..4) {
                    val eval = result.validItems.getOrNull(rowIdx - 1)
                    if (eval != null) {
                        setMetricRow(
                            index = rowIdx,
                            label = eval.label,
                            value = "${formatNumber(eval.pricePerDisplayUnit, 4)} / ${result.displayUnitLabel}",
                            highlight = false
                        )
                    } else {
                        setMetricRow(rowIdx, null, null)
                    }
                }
            }
            is CompareResult.Compared -> {
                val savePct = formatNumber(result.savingsPercent, 2)
                val savePerUnit = formatNumber(result.savingsPerDisplayUnit, 4)

                if (result.isEqualValue) {
                    setHeroResult(
                        label = "Comparison Result",
                        valueText = "Equal Value",
                        badgeText = "Equal Value"
                    )
                    latestSummaryCopy = buildSummaryText(result, headline = "Equal Value", savePerUnit = null)
                } else {
                    val headline = "Save $savePct%"
                    setHeroResult(
                        label = "${result.winnerLabel} wins",
                        valueText = headline,
                        badgeText = "Best Value • ${result.winnerLabel}"
                    )
                    latestSummaryCopy = buildSummaryText(
                        result,
                        headline = "${result.winnerLabel} wins ($headline)",
                        savePerUnit = savePerUnit
                    )
                }

                // Clear all 4 metric rows cleanly, then populate active item rows + dedicated Savings row
                for (rowIdx in 1..4) {
                    setMetricRow(rowIdx, null, null)
                }

                result.evaluatedItems.forEachIndexed { idx, item ->
                    val unitRateStr = "${formatNumber(item.pricePerDisplayUnit, 4)} / ${result.displayUnitLabel}"
                    setMetricRow(
                        index = idx + 1,
                        label = if (item.isCheapest) "${item.label} (Best)" else item.label,
                        value = unitRateStr,
                        highlight = item.isCheapest
                    )
                }

                val savingsRowIndex = (result.evaluatedItems.size + 1).coerceAtMost(4)
                val savingsText = if (result.isEqualValue) {
                    "0 / ${result.displayUnitLabel}"
                } else {
                    "$savePerUnit / ${result.displayUnitLabel}"
                }
                setMetricRow(
                    index = savingsRowIndex,
                    label = "Savings",
                    value = savingsText,
                    highlight = true,
                    mutedLabel = true
                )
            }
        }
    }

    private fun buildSummaryText(
        result: CompareResult.Compared,
        headline: String,
        savePerUnit: String?
    ): String {
        val breakdown = result.evaluatedItems.joinToString(" | ") { item ->
            "${item.label}: ${formatNumber(item.pricePerDisplayUnit, 4)}/${result.displayUnitLabel}"
        }
        return if (savePerUnit != null) {
            "$headline • Save $savePerUnit/${result.displayUnitLabel} • $breakdown"
        } else {
            "$headline • $breakdown"
        }
    }

    private fun parsePositiveOrNull(editText: EditText): BigDecimal? {
        val raw = editText.text?.toString()?.trim()?.replace(",", "") ?: return null
        if (raw.isEmpty() || raw == "." || raw == "-" || raw.length > 64) return null
        return try {
            val parsed = BigDecimal(raw)
            if (parsed.signum() > 0 && parsed.scale() in -1000..1000) parsed else null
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
