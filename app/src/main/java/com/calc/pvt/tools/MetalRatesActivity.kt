package com.calc.pvt.tools

import android.graphics.Typeface
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.content.ContextCompat
import androidx.core.widget.TextViewCompat
import com.calc.pvt.R
import com.calc.pvt.core.UiUtils
import com.calc.pvt.databinding.LayoutToolMetalRatesBinding
import com.calc.pvt.tools.engine.MetalRatesEngine
import com.calc.pvt.tools.engine.MetalRatesEngine.MetalCategory
import com.calc.pvt.tools.engine.MetalRatesEngine.MetalPurity
import com.calc.pvt.ui.NeuDrawable
import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * India Bullion & Jewelry Estimator:
 * - Two-step Metal (Gold | Silver) & Purity Grid (3 Gold grades, 6 Silver fineness grades)
 * - Top Making Charge % vs ₹/g bar positioned directly above Weight & Making inputs
 * - Offline-first rates with silent background refresh on AppExecutors
 */
class MetalRatesActivity : BaseDailyToolActivity() {

    private data class PurityTileViews(
        val purity: MetalPurity,
        val container: LinearLayout,
        val tvCode: AppCompatTextView,
        val tvSub: AppCompatTextView
    )

    private lateinit var contentBinding: LayoutToolMetalRatesBinding
    private lateinit var repository: MetalRatesRepository

    private var selectedCategory = MetalCategory.GOLD
    private var selectedGoldPurity = MetalPurity.GOLD_22K
    private var selectedSilverPurity = MetalPurity.SILVER_999
    private var makingIsPercent = true
    private var activeCancelFlag = AtomicBoolean(false)

    private val goldTiles = ArrayList<PurityTileViews>(3)
    private val silverTiles = ArrayList<PurityTileViews>(6)
    private var colorSubtitleMuted: Int = 0
    private var colorCardTitle: Int = 0

    private val currentPurity: MetalPurity
        get() = if (selectedCategory == MetalCategory.GOLD) selectedGoldPurity else selectedSilverPurity

    override fun getToolTitle(): String = "Gold & Silver (INR)"

    override fun onCreateToolContent(inflater: LayoutInflater, container: ViewGroup): View {
        contentBinding = LayoutToolMetalRatesBinding.inflate(inflater, container, false)
        return contentBinding.root
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repository = MetalRatesRepository.getInstance(this)
        colorSubtitleMuted = ContextCompat.getColor(this, R.color.hub_card_subtitle)
        colorCardTitle = ContextCompat.getColor(this, R.color.hub_card_title)

        if (savedInstanceState != null) {
            selectedCategory = try {
                MetalCategory.valueOf(
                    savedInstanceState.getString(STATE_CATEGORY, MetalCategory.GOLD.name)
                )
            } catch (_: IllegalArgumentException) {
                MetalCategory.GOLD
            }
            selectedGoldPurity = try {
                MetalPurity.valueOf(
                    savedInstanceState.getString(STATE_GOLD_PURITY, MetalPurity.GOLD_22K.name)
                )
            } catch (_: IllegalArgumentException) {
                MetalPurity.GOLD_22K
            }
            selectedSilverPurity = try {
                MetalPurity.valueOf(
                    savedInstanceState.getString(STATE_SILVER_PURITY, MetalPurity.SILVER_999.name)
                )
            } catch (_: IllegalArgumentException) {
                MetalPurity.SILVER_999
            }
            makingIsPercent = savedInstanceState.getBoolean(STATE_MAKING_PCT, true)
        }

        buildPurityGrids()
        setupControls()
        renderRatesSnapshot(repository.getSnapshot(), fromLive = false)
        recalculate()
        triggerBackgroundFetch(manual = false)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_CATEGORY, selectedCategory.name)
        outState.putString(STATE_GOLD_PURITY, selectedGoldPurity.name)
        outState.putString(STATE_SILVER_PURITY, selectedSilverPurity.name)
        outState.putBoolean(STATE_MAKING_PCT, makingIsPercent)
    }

    override fun onDestroy() {
        activeCancelFlag.set(true)
        super.onDestroy()
    }

    private fun setupControls() {
        contentBinding.btnRefreshMetalRates.setOnClickListener {
            UiUtils.performHaptic(it)
            triggerBackgroundFetch(manual = true)
        }

        contentBinding.tabMetalGold.setOnClickListener {
            if (selectedCategory != MetalCategory.GOLD) {
                UiUtils.performHaptic(it)
                selectedCategory = MetalCategory.GOLD
                updateMetalAndPurityUi()
                recalculate()
            }
        }

        contentBinding.tabMetalSilver.setOnClickListener {
            if (selectedCategory != MetalCategory.SILVER) {
                UiUtils.performHaptic(it)
                selectedCategory = MetalCategory.SILVER
                updateMetalAndPurityUi()
                recalculate()
            }
        }

        contentBinding.tabMakingPercent.setOnClickListener {
            UiUtils.performHaptic(it)
            makingIsPercent = true
            updateMakingToggleUi()
            recalculate()
        }

        contentBinding.tabMakingPerGram.setOnClickListener {
            UiUtils.performHaptic(it)
            makingIsPercent = false
            updateMakingToggleUi()
            recalculate()
        }

        attachRecalcWatcher(contentBinding.etMetalWeight, contentBinding.etMetalMaking)
        listOf(
            contentBinding.tvRateGold24,
            contentBinding.tvRateGold22,
            contentBinding.tvRateGold18,
            contentBinding.tvRateSilver999,
            contentBinding.tvRateSilver925
        ).forEach { tv ->
            TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                tv, 10, 13, 1, TypedValue.COMPLEX_UNIT_SP
            )
        }
        updateMetalAndPurityUi()
        updateMakingToggleUi()
    }

    private fun buildPurityGrids() {
        goldTiles.clear()
        silverTiles.clear()
        contentBinding.goldPurityRow.removeAllViews()
        contentBinding.silverPurityGrid.removeAllViews()

        val gapPx = UiUtils.dpToPx(this, 6f)

        // 1-row 3-column Gold grades
        MetalRatesEngine.goldPurities.forEachIndexed { idx, purity ->
            val tile = createPurityTile(
                purity = purity,
                marginEndPx = if (idx < 2) gapPx else 0
            ) {
                selectedGoldPurity = purity
                updateMetalAndPurityUi()
                recalculate()
            }
            goldTiles.add(tile)
            contentBinding.goldPurityRow.addView(tile.container)
        }

        // 3x2 Silver fineness grid (2 rows x 3 equal-width tiles)
        val silverList = MetalRatesEngine.silverPurities
        for (rowIdx in 0..1) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                clipChildren = false
                clipToPadding = false
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (rowIdx == 0) bottomMargin = gapPx
                }
            }
            for (colIdx in 0..2) {
                val purity = silverList[rowIdx * 3 + colIdx]
                val tile = createPurityTile(
                    purity = purity,
                    marginEndPx = if (colIdx < 2) gapPx else 0
                ) {
                    selectedSilverPurity = purity
                    updateMetalAndPurityUi()
                    recalculate()
                }
                silverTiles.add(tile)
                row.addView(tile.container)
            }
            contentBinding.silverPurityGrid.addView(row)
        }
    }

    private fun createPurityTile(
        purity: MetalPurity,
        marginEndPx: Int,
        onClick: () -> Unit
    ): PurityTileViews {
        val heightPx = UiUtils.dpToPx(this, 48f)
        val padH = UiUtils.dpToPx(this, 6f)

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            setPadding(padH, 0, padH, 0)
            layoutParams = LinearLayout.LayoutParams(0, heightPx, 1f).apply {
                marginEnd = marginEndPx
            }
            setOnClickListener {
                UiUtils.performHaptic(this)
                onClick()
            }
        }

        val tvCode = AppCompatTextView(this).apply {
            text = purity.code
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = Typeface.DEFAULT_BOLD
            includeFontPadding = false
            maxLines = 1
            gravity = Gravity.CENTER
        }

        val tvSub = AppCompatTextView(this).apply {
            text = purity.finenessLabel
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            includeFontPadding = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = UiUtils.dpToPx(this@MetalRatesActivity, 2f)
            }
        }

        container.addView(tvCode)
        container.addView(tvSub)
        return PurityTileViews(purity, container, tvCode, tvSub)
    }

    private fun updateMetalAndPurityUi() {
        val isGold = selectedCategory == MetalCategory.GOLD
        if (isGold) {
            styleSegmentedToggle(contentBinding.tabMetalGold, contentBinding.tabMetalSilver)
            contentBinding.goldPurityRow.visibility = View.VISIBLE
            contentBinding.silverPurityGrid.visibility = View.GONE
        } else {
            styleSegmentedToggle(contentBinding.tabMetalSilver, contentBinding.tabMetalGold)
            contentBinding.goldPurityRow.visibility = View.GONE
            contentBinding.silverPurityGrid.visibility = View.VISIBLE
        }

        goldTiles.forEach { applyTileSelectionStyle(it, it.purity == selectedGoldPurity) }
        silverTiles.forEach { applyTileSelectionStyle(it, it.purity == selectedSilverPurity) }
    }

    private fun applyTileSelectionStyle(tile: PurityTileViews, selected: Boolean) {
        tile.container.background = if (selected) {
            NeuDrawable.createOperatorKey(this, cornerRadiusDp = 12f)
        } else {
            NeuDrawable.createFunctionKey(this, cornerRadiusDp = 12f)
        }
        tile.tvCode.setTextColor(if (selected) colorTextPrimary else colorCardTitle)
        tile.tvSub.setTextColor(if (selected) colorAccentEquals else colorSubtitleMuted)
    }

    private fun updateMakingToggleUi() {
        if (makingIsPercent) {
            styleSegmentedToggle(contentBinding.tabMakingPercent, contentBinding.tabMakingPerGram)
            contentBinding.tvMakingLabel.text = "Making Charge (%)"
        } else {
            styleSegmentedToggle(contentBinding.tabMakingPerGram, contentBinding.tabMakingPercent)
            contentBinding.tvMakingLabel.text = "Making Charge (₹/g)"
        }
    }

    private fun triggerBackgroundFetch(manual: Boolean) {
        activeCancelFlag.set(true)
        val cancelFlag = AtomicBoolean(false)
        activeCancelFlag = cancelFlag

        if (manual) {
            contentBinding.tvMetalRateStatus.text = "Refreshing India bullion rates…"
        }

        repository.fetchLatestRatesAsync(cancelFlag) { outcome ->
            if (isFinishing || isDestroyed) return@fetchLatestRatesAsync
            when (outcome) {
                is MetalRatesRepository.FetchOutcome.Updated -> {
                    renderRatesSnapshot(outcome.snapshot, fromLive = true)
                    recalculate()
                    if (manual) showSnackbar("Live bullion rates updated")
                }
                is MetalRatesRepository.FetchOutcome.Offline -> {
                    renderRatesSnapshot(outcome.snapshot, fromLive = false)
                    if (manual) showSnackbar("Using offline India rates")
                }
            }
        }
    }

    private fun renderRatesSnapshot(
        snapshot: MetalRatesRepository.MetalSnapshot,
        fromLive: Boolean
    ) {
        val g24_1g = snapshot.gold24kPerGramInr
        val g22_1g = MetalRatesEngine.ratePerGram(MetalPurity.GOLD_22K, g24_1g, snapshot.silverPerGramInr)
        val g18_1g = MetalRatesEngine.ratePerGram(MetalPurity.GOLD_18K, g24_1g, snapshot.silverPerGramInr)
        val sil999_1g = MetalRatesEngine.ratePerGram(MetalPurity.SILVER_999, g24_1g, snapshot.silverPerGramInr)
        val sil925_1g = MetalRatesEngine.ratePerGram(MetalPurity.SILVER_925, g24_1g, snapshot.silverPerGramInr)
        val ten = BigDecimal("10")
        val kg = BigDecimal("1000")

        contentBinding.tvRateGold24.text =
            "24K Gold: ₹${formatNumber(g24_1g, 2)}/g  •  ₹${formatNumber(g24_1g.multiply(ten), 0)}/10g"
        contentBinding.tvRateGold22.text =
            "22K Gold: ₹${formatNumber(g22_1g, 2)}/g  •  ₹${formatNumber(g22_1g.multiply(ten), 0)}/10g"
        contentBinding.tvRateGold18.text =
            "18K Gold: ₹${formatNumber(g18_1g, 2)}/g  •  ₹${formatNumber(g18_1g.multiply(ten), 0)}/10g"
        contentBinding.tvRateSilver999.text =
            "Silver 999: ₹${formatNumber(sil999_1g, 2)}/g  •  ₹${formatNumber(sil999_1g.multiply(kg), 0)}/kg"
        contentBinding.tvRateSilver925.text =
            "Silver 925: ₹${formatNumber(sil925_1g, 2)}/g  •  ₹${formatNumber(sil925_1g.multiply(kg), 0)}/kg"

        contentBinding.tvMetalRateStatus.text = when {
            snapshot.isLiveCached && snapshot.lastUpdatedMillis > 0L -> {
                val timeStr = SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault())
                    .format(Date(snapshot.lastUpdatedMillis))
                if (fromLive) "Live India rates • $timeStr" else "Cached India rates • $timeStr"
            }
            else -> "Offline baseline India rates"
        }
    }

    override fun recalculate() {
        if (!::contentBinding.isInitialized || !::repository.isInitialized) return
        val snapshot = repository.getSnapshot()
        val weight = parseDecimal(contentBinding.etMetalWeight)
        val making = parseDecimal(contentBinding.etMetalMaking)
        val purity = currentPurity

        val estimate = MetalRatesEngine.estimateJewelry(
            weightGrams = weight,
            purity = purity,
            makingChargeValue = making,
            makingChargeIsPercent = makingIsPercent,
            gold24kPerGramInr = snapshot.gold24kPerGramInr,
            silverPerGramInr = snapshot.silverPerGramInr
        )

        setHeroResult(
            label = "Estimated Jewelry Total",
            valueText = "₹ ${formatNumber(estimate.grandTotal, 2)}",
            badgeText = "${purity.label} • 3% GST"
        )
        setMetricRow(1, "Metal Value (₹${formatNumber(estimate.ratePerGramInr, 2)}/g)", "₹ ${formatNumber(estimate.metalValue, 2)}")
        setMetricRow(2, "Making Charge", "₹ ${formatNumber(estimate.makingCharge, 2)}")
        setMetricRow(3, "Taxable Subtotal", "₹ ${formatNumber(estimate.subTotal, 2)}")
        setMetricRow(4, "GST (3%)", "₹ ${formatNumber(estimate.gst3Percent, 2)}")

        val extras = estimate.makingCharge.add(estimate.gst3Percent)
        setSplitBar(
            visible = estimate.grandTotal.signum() > 0,
            leftVal = estimate.metalValue,
            rightVal = extras,
            leftLegend = "Metal Value",
            rightLegend = "Making + GST"
        )
    }

    companion object {
        private const val STATE_CATEGORY = "state_metal_category"
        private const val STATE_GOLD_PURITY = "state_metal_gold_purity"
        private const val STATE_SILVER_PURITY = "state_metal_silver_purity"
        private const val STATE_MAKING_PCT = "state_metal_making_pct"
    }
}
