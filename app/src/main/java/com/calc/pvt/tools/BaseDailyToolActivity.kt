package com.calc.pvt.tools

import android.animation.ValueAnimator
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.EditText
import android.widget.LinearLayout
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.content.ContextCompat
import androidx.core.widget.TextViewCompat
import com.calc.pvt.R
import com.calc.pvt.core.PreferencesStore
import com.calc.pvt.core.ScreenWakeHelper
import com.calc.pvt.core.UiUtils
import com.calc.pvt.databinding.ActivityDailyToolBaseBinding
import com.calc.pvt.engine.ExpressionInputSanitizer
import com.calc.pvt.engine.NumberFormatter
import com.calc.pvt.ui.NeuDrawable
import java.math.BigDecimal

/**
 * Shared obsidian shell for Daily Tools providing:
 * - Dynamic WindowInsets (including IME)
 * - Auto-sized single-line header title
 * - ScrollView with fillViewport=true
 * - Two-Layer Hero Result Card with overflow-proof HorizontalScrollView metrics
 * - Optional SplitBarView
 * - Copy Result action and clean IME dismissal before finish()
 */
abstract class BaseDailyToolActivity : AppCompatActivity() {

    protected lateinit var baseBinding: ActivityDailyToolBaseBinding
    protected lateinit var prefs: PreferencesStore

    private val mainHandler = Handler(Looper.getMainLooper())
    private val decelerateInterpolator = DecelerateInterpolator()

    private var heroCopyValue: String = ""
    protected var colorTextPrimary: Int = 0
    protected var colorTextSecondary: Int = 0
    protected var colorSegmentInactive: Int = 0
    protected var colorAccentEquals: Int = 0
    protected var colorDangerCrimson: Int = 0

    private val hideSnackbarRunnable = Runnable {
        val snackbar = baseBinding.tvToolSnackbar
        if (areSystemAnimationsEnabled()) {
            snackbar.animate()
                .alpha(0f)
                .translationY(UiUtils.dpToPxF(this, 8f))
                .setDuration(140L)
                .withEndAction { snackbar.visibility = View.GONE }
                .start()
        } else {
            snackbar.visibility = View.GONE
        }
    }

    abstract fun getToolTitle(): String
    abstract fun onCreateToolContent(inflater: LayoutInflater, container: android.view.ViewGroup): View
    abstract fun recalculate()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        UiUtils.configureObsidianSystemBars(this)
        baseBinding = ActivityDailyToolBaseBinding.inflate(layoutInflater)
        setContentView(baseBinding.root)

        prefs = PreferencesStore.getInstance(this)
        ScreenWakeHelper.apply(this)
        colorTextPrimary = ContextCompat.getColor(this, R.color.text_primary)
        colorTextSecondary = ContextCompat.getColor(this, R.color.text_secondary)
        colorSegmentInactive = ContextCompat.getColor(this, R.color.segment_inactive_text)
        colorAccentEquals = ContextCompat.getColor(this, R.color.accent_equals)
        colorDangerCrimson = ContextCompat.getColor(this, R.color.danger_crimson)

        UiUtils.applySystemBarInsets(baseBinding.rootToolCanvas, includeIme = true)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                UiUtils.hideImeAndFinish(this@BaseDailyToolActivity)
            }
        })

        baseBinding.tvToolHeaderTitle.text = getToolTitle()
        TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
            baseBinding.tvToolHeaderTitle,
            14,
            19,
            1,
            TypedValue.COMPLEX_UNIT_SP
        )

        baseBinding.btnBack.setOnClickListener {
            UiUtils.performHaptic(it)
            UiUtils.hideImeAndFinish(this)
        }

        baseBinding.btnCopyHero.setOnClickListener { copyHeroValue() }

        val contentView = onCreateToolContent(layoutInflater, baseBinding.toolContentContainer)
        if (contentView.parent == null) {
            baseBinding.toolContentContainer.addView(contentView)
        }
    }

    override fun onResume() {
        super.onResume()
        ScreenWakeHelper.apply(this)
        recalculate()
    }

    override fun onPause() {
        mainHandler.removeCallbacks(hideSnackbarRunnable)
        baseBinding.tvToolSnackbar.animate().cancel()
        baseBinding.tvToolSnackbar.visibility = View.GONE
        super.onPause()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    protected fun setHeroResult(
        label: String,
        valueText: String,
        badgeText: String? = null,
        isError: Boolean = false
    ) {
        baseBinding.tvHeroLabel.text = label
        baseBinding.tvHeroValue.text = valueText
        baseBinding.tvHeroValue.setTextColor(if (isError) colorDangerCrimson else colorAccentEquals)
        heroCopyValue = if (isError) "" else valueText

        if (badgeText.isNullOrBlank()) {
            baseBinding.tvHeroBadge.visibility = View.GONE
        } else {
            baseBinding.tvHeroBadge.visibility = View.VISIBLE
            baseBinding.tvHeroBadge.text = badgeText
        }

        baseBinding.hsvHeroValue.post {
            baseBinding.hsvHeroValue.fullScroll(View.FOCUS_RIGHT)
        }
    }

    protected fun setMetricRow(
        index: Int,
        label: String?,
        value: String?,
        highlight: Boolean = false,
        mutedLabel: Boolean = false
    ) {
        val row: View
        val tvLabel: AppCompatTextView
        val tvValue: AppCompatTextView
        when (index) {
            1 -> {
                row = baseBinding.metricRow1
                tvLabel = baseBinding.tvMetric1Label
                tvValue = baseBinding.tvMetric1Value
            }
            2 -> {
                row = baseBinding.metricRow2
                tvLabel = baseBinding.tvMetric2Label
                tvValue = baseBinding.tvMetric2Value
            }
            3 -> {
                row = baseBinding.metricRow3
                tvLabel = baseBinding.tvMetric3Label
                tvValue = baseBinding.tvMetric3Value
            }
            else -> {
                row = baseBinding.metricRow4
                tvLabel = baseBinding.tvMetric4Label
                tvValue = baseBinding.tvMetric4Value
            }
        }

        if (label.isNullOrBlank() || value == null) {
            row.visibility = View.GONE
        } else {
            row.visibility = View.VISIBLE
            tvLabel.text = label
            tvValue.text = value
            tvLabel.setTextColor(
                when {
                    mutedLabel -> colorSegmentInactive
                    highlight -> colorAccentEquals
                    else -> colorTextSecondary
                }
            )
            tvValue.setTextColor(if (highlight) colorAccentEquals else colorTextPrimary)
        }
    }

    protected fun setSplitBar(
        visible: Boolean,
        leftVal: BigDecimal = BigDecimal.ZERO,
        rightVal: BigDecimal = BigDecimal.ZERO,
        leftLegend: String = "",
        rightLegend: String = ""
    ) {
        if (!visible) {
            baseBinding.splitBarSection.visibility = View.GONE
            return
        }
        baseBinding.splitBarSection.visibility = View.VISIBLE
        baseBinding.splitBarView.setValues(leftVal, rightVal)
        baseBinding.tvSplitLeftLegend.text = leftLegend
        baseBinding.tvSplitRightLegend.text = rightLegend
    }

    protected fun formatNumber(value: BigDecimal, precision: Int = minOf(prefs.decimalPrecision, 4)): String {
        return NumberFormatter.format(value, prefs.indianGrouping, precision)
    }

    protected fun parseDecimal(editText: EditText, fallback: BigDecimal = BigDecimal.ZERO): BigDecimal {
        val text = editText.text?.toString() ?: return fallback
        val raw = ExpressionInputSanitizer.normalizeDecimalText(text)
        if (raw.isEmpty() || raw == "." || raw == "-" || raw.length > 64) return fallback
        return try {
            val parsed = BigDecimal(raw)
            if (parsed.scale() in -1000..1000) parsed else fallback
        } catch (_: NumberFormatException) {
            fallback
        }
    }

    protected fun attachRecalcWatcher(vararg fields: EditText) {
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                recalculate()
            }
        }
        fields.forEach { it.addTextChangedListener(watcher) }
    }

    protected fun styleSegmentedToggle(activeView: AppCompatTextView, vararg others: AppCompatTextView) {
        configureSegmentedTabSizing(activeView)
        activeView.setBackgroundResource(R.drawable.bg_tab_pill_active)
        activeView.setTextColor(colorTextPrimary)
        others.forEach {
            configureSegmentedTabSizing(it)
            it.background = null
            it.setTextColor(colorTextSecondary)
        }
    }

    private fun configureSegmentedTabSizing(tab: AppCompatTextView) {
        tab.maxLines = 1
        tab.ellipsize = android.text.TextUtils.TruncateAt.END
        if (tab.paddingLeft == 0 && tab.paddingRight == 0) {
            val padH = UiUtils.dpToPx(this, 6f)
            tab.setPadding(padH, 0, padH, 0)
        }
        TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
            tab,
            9,
            13,
            1,
            TypedValue.COMPLEX_UNIT_SP
        )
    }

    protected fun populateChipRow(
        container: LinearLayout,
        labels: List<String>,
        selectedIndex: Int,
        padHDp: Float = 14f,
        gapDp: Float = 8f,
        onSelect: (Int) -> Unit
    ) {
        container.removeAllViews()
        val padH = UiUtils.dpToPx(this, padHDp)
        val marginEnd = UiUtils.dpToPx(this, gapDp)
        val heightPx = UiUtils.dpToPx(this, 36f)

        labels.forEachIndexed { idx, label ->
            val chip = AppCompatTextView(this).apply {
                text = label
                textSize = 13f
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
                    if (idx < labels.lastIndex) this.marginEnd = marginEnd
                }
                val isSelected = idx == selectedIndex
                background = if (isSelected) {
                    NeuDrawable.createOperatorKey(this@BaseDailyToolActivity, cornerRadiusDp = 12f)
                } else {
                    NeuDrawable.createFunctionKey(this@BaseDailyToolActivity, cornerRadiusDp = 12f)
                }
                setTextColor(if (isSelected) colorTextPrimary else colorTextSecondary)
                setOnClickListener {
                    UiUtils.performHaptic(this)
                    onSelect(idx)
                }
            }
            container.addView(chip)
        }
    }

    protected fun showSnackbar(message: String) {
        mainHandler.removeCallbacks(hideSnackbarRunnable)
        val snackbar = baseBinding.tvToolSnackbar
        snackbar.animate().cancel()
        snackbar.text = message
        snackbar.visibility = View.VISIBLE
        if (areSystemAnimationsEnabled()) {
            snackbar.alpha = 0f
            snackbar.translationY = UiUtils.dpToPxF(this, 8f)
            snackbar.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(140L)
                .setInterpolator(decelerateInterpolator)
                .start()
        } else {
            snackbar.alpha = 1f
            snackbar.translationY = 0f
        }
        mainHandler.postDelayed(hideSnackbarRunnable, 1500L)
    }

    protected open fun getHeroCopyText(): String = heroCopyValue

    private fun copyHeroValue() {
        val toCopy = getHeroCopyText()
        if (toCopy.isEmpty()) {
            showSnackbar(getString(R.string.msg_nothing_to_copy))
            return
        }
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(getToolTitle(), toCopy))
        UiUtils.performConfirmHaptic(baseBinding.btnCopyHero)
        showSnackbar(getString(R.string.msg_copied))
    }

    private fun areSystemAnimationsEnabled(): Boolean {
        if (!ValueAnimator.areAnimatorsEnabled()) return false
        return try {
            Settings.Global.getFloat(
                contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) > 0f
        } catch (_: SecurityException) {
            true
        }
    }
}
