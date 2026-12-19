package com.calc.pvt.tools

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.calc.pvt.core.UiUtils
import com.calc.pvt.databinding.LayoutToolMetalRatesBinding
import com.calc.pvt.tools.engine.MetalRatesEngine
import com.calc.pvt.tools.engine.MetalRatesEngine.MetalPurity
import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * India Bullion & Jewelry Estimator:
 * - Gold 24K / 22K / 18K & Silver INR snapshot (1g, 10g, 1kg)
 * - Offline-first rates with silent background refresh on AppExecutors
 * - Weight, Purity, Making Charge (% or ₹/g), and 3% GST Hero breakdown
 */
class MetalRatesActivity : BaseDailyToolActivity() {

    private lateinit var contentBinding: LayoutToolMetalRatesBinding
    private lateinit var repository: MetalRatesRepository

    private var selectedPurity = MetalPurity.GOLD_22K
    private var makingIsPercent = true
    private var activeCancelFlag = AtomicBoolean(false)

    override fun getToolTitle(): String = "Gold & Silver (INR)"

    override fun onCreateToolContent(inflater: LayoutInflater, container: ViewGroup): View {
        contentBinding = LayoutToolMetalRatesBinding.inflate(inflater, container, false)
        return contentBinding.root
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repository = MetalRatesRepository.getInstance(this)

        if (savedInstanceState != null) {
            selectedPurity = try {
                MetalPurity.valueOf(
                    savedInstanceState.getString(STATE_PURITY, MetalPurity.GOLD_22K.name)
                )
            } catch (_: IllegalArgumentException) {
                MetalPurity.GOLD_22K
            }
            makingIsPercent = savedInstanceState.getBoolean(STATE_MAKING_PCT, true)
        }

        setupControls()
        renderRatesSnapshot(repository.getSnapshot(), fromLive = false)
        recalculate()
        triggerBackgroundFetch(manual = false)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_PURITY, selectedPurity.name)
        outState.putBoolean(STATE_MAKING_PCT, makingIsPercent)
    }

    override fun onDestroy() {
        activeCancelFlag.set(true)
        super.onDestroy()
    }

    private fun setupControls() {
        rebuildPurityChips()

        contentBinding.btnRefreshMetalRates.setOnClickListener {
            UiUtils.performHaptic(it)
            triggerBackgroundFetch(manual = true)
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
        updateMakingToggleUi()
    }

    private fun rebuildPurityChips() {
        val purities = MetalPurity.entries
        populateChipRow(
            container = contentBinding.metalPurityChipRow,
            labels = purities.map { it.label },
            selectedIndex = purities.indexOf(selectedPurity)
        ) { idx ->
            selectedPurity = purities[idx]
            rebuildPurityChips()
            recalculate()
        }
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
        val sil_1g = snapshot.silverPerGramInr
        val ten = BigDecimal("10")
        val kg = BigDecimal("1000")

        contentBinding.tvRateGold24.text =
            "24K Gold: ₹${formatNumber(g24_1g, 2)}/g  •  ₹${formatNumber(g24_1g.multiply(ten), 0)}/10g"
        contentBinding.tvRateGold22.text =
            "22K Gold: ₹${formatNumber(g22_1g, 2)}/g  •  ₹${formatNumber(g22_1g.multiply(ten), 0)}/10g"
        contentBinding.tvRateGold18.text =
            "18K Gold: ₹${formatNumber(g18_1g, 2)}/g  •  ₹${formatNumber(g18_1g.multiply(ten), 0)}/10g"
        contentBinding.tvRateSilver.text =
            "Silver: ₹${formatNumber(sil_1g, 2)}/g  •  ₹${formatNumber(sil_1g.multiply(ten), 0)}/10g  •  ₹${formatNumber(sil_1g.multiply(kg), 0)}/kg"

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

        val estimate = MetalRatesEngine.estimateJewelry(
            weightGrams = weight,
            purity = selectedPurity,
            makingChargeValue = making,
            makingChargeIsPercent = makingIsPercent,
            gold24kPerGramInr = snapshot.gold24kPerGramInr,
            silverPerGramInr = snapshot.silverPerGramInr
        )

        setHeroResult(
            label = "Estimated Jewelry Total",
            valueText = "₹ ${formatNumber(estimate.grandTotal, 2)}",
            badgeText = "${selectedPurity.label} • 3% GST"
        )
        setMetricRow(1, "Metal Value (${formatNumber(estimate.ratePerGramInr, 2)}/g)", "₹ ${formatNumber(estimate.metalValue, 2)}")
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
        private const val STATE_PURITY = "state_metal_purity"
        private const val STATE_MAKING_PCT = "state_metal_making_pct"
    }
}
