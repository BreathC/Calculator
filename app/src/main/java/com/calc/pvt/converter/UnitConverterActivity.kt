package com.calc.pvt.converter

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toDrawable
import androidx.recyclerview.widget.LinearLayoutManager
import com.calc.pvt.R
import com.calc.pvt.core.PreferencesStore
import com.calc.pvt.core.ScreenWakeHelper
import com.calc.pvt.core.UiUtils
import com.calc.pvt.databinding.ActivityUnitConverterBinding
import com.calc.pvt.databinding.DialogUnitPickerBinding
import com.calc.pvt.engine.NumberFormatter
import com.calc.pvt.engine.ResponsiveMetricsCalculator
import com.calc.pvt.ui.BackspaceKeyDrawable
import com.calc.pvt.ui.NeuDrawable
import java.math.BigDecimal
import java.math.BigInteger
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/**
 * Responsive 16+ category Unit Converter & Offline-First Currency Converter Activity.
 */
class UnitConverterActivity : AppCompatActivity() {

    private lateinit var binding: ActivityUnitConverterBinding
    private lateinit var prefs: PreferencesStore
    private lateinit var currencyRepo: CurrencyRateRepository

    private val mainHandler = Handler(Looper.getMainLooper())
    private val decelerateInterpolator = DecelerateInterpolator()
    private val fetchCancelFlag = AtomicBoolean(false)
    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

    private var category: ConversionCategory = ConversionCategory.LENGTH
    private var availableUnits: List<UnitDef> = emptyList()
    private lateinit var fromUnit: UnitDef
    private lateinit var toUnit: UnitDef
    private var rawInput: String = "1"
    private var lastConvertedRaw: String = ""
    private var lastConvertedFormatted: String = ""
    private var currencySnapshot: CurrencyRateRepository.CurrencySnapshot? = null

    private var pickerDialog: Dialog? = null
    private var isBackspaceHeld = false
    private var isBackspaceTouchActive = false

    private var lastMeasuredWidthPx = -1
    private var lastMeasuredHeightPx = -1
    private var lastAppliedUsableWidthPx = -1
    private var lastAppliedUsableHeightPx = -1
    private var lastAppliedFontScaleBits = -1
    private var lastAppliedHexVisible: Boolean? = null
    private var lastAppliedCornerDp = -1f

    private var colorTextPrimary = 0
    private var colorTextSecondary = 0
    private var colorAccentEquals = 0
    private var colorDangerCrimson = 0

    private lateinit var numberKeys: List<AppCompatTextView>
    private lateinit var functionKeys: List<AppCompatTextView>
    private lateinit var hexKeys: List<AppCompatTextView>

    private val backspaceRepeatRunnable = object : Runnable {
        override fun run() {
            if (isBackspaceHeld && rawInput.isNotEmpty()) {
                performBackspaceStep(fromRepeat = true)
                mainHandler.postDelayed(this, BACKSPACE_REPEAT_MS)
            } else {
                isBackspaceHeld = false
            }
        }
    }

    private val hideSnackbarRunnable = Runnable {
        val snackbar = binding.tvConvSnackbar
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        UiUtils.configureObsidianSystemBars(this)
        binding = ActivityUnitConverterBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = PreferencesStore.getInstance(this)
        ScreenWakeHelper.apply(this)
        currencyRepo = CurrencyRateRepository.getInstance(this)

        cacheThemeColors()
        collectKeyGroups()
        initCategoryAndState(savedInstanceState)

        UiUtils.applySystemBarInsets(binding.rootConverterCanvas) { _, _, _, _ ->
            applyResponsiveBounds(force = true)
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                UiUtils.hideImeAndFinish(this@UnitConverterActivity)
            }
        })

        setupTopBar()
        setupCardsAndSwap()
        setupKeypadListeners()
        setupResponsiveListener()

        updateUnitChipsUi()
        updateHexAndRadixKeyStates()
        applyResponsiveBounds(force = true)
        recalculate()

        if (category == ConversionCategory.CURRENCY) {
            initCurrencyRates()
        }
    }

    override fun onResume() {
        super.onResume()
        ScreenWakeHelper.apply(this)
        applyResponsiveBounds(force = true)
        recalculate()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyResponsiveBounds(force = true)
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        applyResponsiveBounds(force = true)
    }

    override fun onPause() {
        cancelBackspaceRepeat()
        dismissPickerSafely()
        mainHandler.removeCallbacks(hideSnackbarRunnable)
        binding.tvConvSnackbar.animate().cancel()
        binding.tvConvSnackbar.visibility = View.GONE
        super.onPause()
    }

    override fun onDestroy() {
        fetchCancelFlag.set(true)
        cancelBackspaceRepeat()
        dismissPickerSafely()
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun dismissPickerSafely() {
        val dlg = pickerDialog
        pickerDialog = null
        if (dlg != null && dlg.isShowing) {
            try {
                dlg.dismiss()
            } catch (_: IllegalArgumentException) {
                // Window already detached
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_CATEGORY, category.name)
        outState.putString(STATE_FROM_CODE, fromUnit.code)
        outState.putString(STATE_TO_CODE, toUnit.code)
        outState.putString(STATE_RAW_INPUT, rawInput)
    }

    private fun cacheThemeColors() {
        colorTextPrimary = ContextCompat.getColor(this, R.color.text_primary)
        colorTextSecondary = ContextCompat.getColor(this, R.color.text_secondary)
        colorAccentEquals = ContextCompat.getColor(this, R.color.accent_equals)
        colorDangerCrimson = ContextCompat.getColor(this, R.color.danger_crimson)
    }

    private fun collectKeyGroups() {
        numberKeys = listOf(
            binding.btnConv7, binding.btnConv8, binding.btnConv9,
            binding.btnConv4, binding.btnConv5, binding.btnConv6,
            binding.btnConv1, binding.btnConv2, binding.btnConv3,
            binding.btnConv00, binding.btnConv0, binding.btnConvDot
        )
        functionKeys = listOf(binding.btnConvAc, binding.btnConvSign)
        hexKeys = listOf(
            binding.btnHexA, binding.btnHexB, binding.btnHexC,
            binding.btnHexD, binding.btnHexE, binding.btnHexF
        )
    }

    private fun initCategoryAndState(savedInstanceState: Bundle?) {
        val catName = savedInstanceState?.getString(STATE_CATEGORY)
            ?: intent.getStringExtra(EXTRA_CATEGORY)
            ?: ConversionCategory.LENGTH.name

        category = try {
            ConversionCategory.valueOf(catName)
        } catch (_: IllegalArgumentException) {
            ConversionCategory.LENGTH
        }

        availableUnits = UnitConversionEngine.unitsFor(category)
        val defaults = UnitConversionEngine.defaultPair(category)

        val savedFrom = savedInstanceState?.getString(STATE_FROM_CODE)
        val savedTo = savedInstanceState?.getString(STATE_TO_CODE)
        fromUnit = availableUnits.firstOrNull { it.code == savedFrom } ?: defaults.first
        toUnit = availableUnits.firstOrNull { it.code == savedTo } ?: defaults.second

        rawInput = savedInstanceState?.getString(STATE_RAW_INPUT) ?: ""

        binding.tvCategoryTitle.text = category.title
    }

    private fun setupTopBar() {
        binding.btnBack.setOnClickListener {
            UiUtils.performHaptic(it)
            UiUtils.hideImeAndFinish(this)
        }

        val isCurrency = category == ConversionCategory.CURRENCY
        binding.tvRateStatus.visibility = if (isCurrency) View.VISIBLE else View.GONE
        binding.btnRefreshRates.visibility = if (isCurrency) View.VISIBLE else View.GONE

        if (isCurrency) {
            attachTactileFeedback(binding.btnRefreshRates)
            binding.btnRefreshRates.setOnClickListener {
                refreshCurrencyRates(manual = true)
            }
        }
    }

    private fun setupCardsAndSwap() {
        attachTactileFeedback(binding.btnFromUnitPicker)
        binding.btnFromUnitPicker.setOnClickListener {
            showUnitPickerDialog(isFrom = true)
        }

        attachTactileFeedback(binding.btnToUnitPicker)
        binding.btnToUnitPicker.setOnClickListener {
            showUnitPickerDialog(isFrom = false)
        }

        binding.btnSwapUnits.background = NeuDrawable.createFunctionKey(this, cornerRadiusDp = 14f)
        attachTactileFeedback(binding.btnSwapUnits)
        binding.btnSwapUnits.setOnClickListener { swapUnits() }

        attachTactileFeedback(binding.btnCopyResult)
        binding.btnCopyResult.setOnClickListener { copyResult() }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupKeypadListeners() {
        val digitButtons = mapOf(
            binding.btnConv0 to "0",
            binding.btnConv00 to "00",
            binding.btnConv1 to "1",
            binding.btnConv2 to "2",
            binding.btnConv3 to "3",
            binding.btnConv4 to "4",
            binding.btnConv5 to "5",
            binding.btnConv6 to "6",
            binding.btnConv7 to "7",
            binding.btnConv8 to "8",
            binding.btnConv9 to "9",
            binding.btnHexA to "A",
            binding.btnHexB to "B",
            binding.btnHexC to "C",
            binding.btnHexD to "D",
            binding.btnHexE to "E",
            binding.btnHexF to "F"
        )
        digitButtons.forEach { (view, ch) ->
            attachTactileFeedback(view)
            view.setOnClickListener { appendDigitOrHex(ch) }
        }

        attachTactileFeedback(binding.btnConvDot)
        binding.btnConvDot.setOnClickListener { appendDot() }

        attachTactileFeedback(binding.btnConvSign)
        binding.btnConvSign.setOnClickListener { toggleSign() }

        attachTactileFeedback(binding.btnConvAc)
        binding.btnConvAc.setOnClickListener {
            rawInput = ""
            recalculate()
        }

        attachTactileFeedback(binding.btnConvSwapKey)
        binding.btnConvSwapKey.setOnClickListener { swapUnits() }

        binding.btnConvBackspace.setImageDrawable(
            BackspaceKeyDrawable(
                normalColor = colorTextPrimary,
                pressedColor = colorTextSecondary
            )
        )
        binding.btnConvBackspace.setOnClickListener {
            if (!isBackspaceTouchActive) {
                performBackspaceStep(fromRepeat = false)
            }
        }
        binding.btnConvBackspace.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    isBackspaceTouchActive = true
                    isBackspaceHeld = true
                    view.isPressed = true
                    animatePressDown(view)
                    UiUtils.performHaptic(view)
                    performBackspaceStep(fromRepeat = false)
                    mainHandler.removeCallbacks(backspaceRepeatRunnable)
                    mainHandler.postDelayed(backspaceRepeatRunnable, BACKSPACE_INITIAL_DELAY_MS)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    cancelBackspaceRepeat()
                    view.isPressed = false
                    animatePressRelease(view)
                    view.performClick()
                    isBackspaceTouchActive = false
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    cancelBackspaceRepeat()
                    view.isPressed = false
                    animatePressRelease(view)
                    isBackspaceTouchActive = false
                    true
                }
                else -> false
            }
        }
    }

    private fun setupResponsiveListener() {
        binding.rootConverterCanvas.addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
            val w = right - left
            val h = bottom - top
            if (w <= 0 || h <= 0) return@addOnLayoutChangeListener
            if (abs(w - lastMeasuredWidthPx) >= 4 || abs(h - lastMeasuredHeightPx) >= 4) {
                lastMeasuredWidthPx = w
                lastMeasuredHeightPx = h
                applyResponsiveBounds(force = false)
            }
        }
    }

    private fun applyResponsiveBounds(force: Boolean) {
        val root = binding.rootConverterCanvas
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val systemFontScale = resources.configuration.fontScale
        val usableWidthPx = if (root.width > 0) {
            (root.width - root.paddingLeft - root.paddingRight).coerceAtLeast(1)
        } else {
            (resources.configuration.screenWidthDp * density).toInt().coerceAtLeast(1)
        }
        val usableHeightPx = if (root.height > 0) {
            (root.height - root.paddingTop - root.paddingBottom).coerceAtLeast(1)
        } else {
            (resources.configuration.screenHeightDp * density).toInt().coerceAtLeast(1)
        }

        val showHexRow = category == ConversionCategory.NUMERAL && fromUnit.code == "HEX"
        val fontBits = systemFontScale.toBits()
        if (!force &&
            abs(usableWidthPx - lastAppliedUsableWidthPx) < 4 &&
            abs(usableHeightPx - lastAppliedUsableHeightPx) < 4 &&
            lastAppliedFontScaleBits == fontBits &&
            lastAppliedHexVisible == showHexRow
        ) {
            return
        }
        lastAppliedUsableWidthPx = usableWidthPx
        lastAppliedUsableHeightPx = usableHeightPx
        lastAppliedFontScaleBits = fontBits
        lastAppliedHexVisible = showHexRow

        val usableHeightDp = usableHeightPx / density
        val effectiveScale = ResponsiveMetricsCalculator.clampFontScale(systemFontScale)
        val safeSysScale = if (systemFontScale.isFinite() && systemFontScale > 0f) systemFontScale else 1f
        val fontRatio = effectiveScale / safeSysScale

        val topBarDp: Float
        val cardPadVDp: Float
        val pickerHeightDp: Float
        val valueSp: Float
        val swapRowDp: Float
        val hexRowDp: Float
        val keypadRowDp: Float
        val keyMarginDp: Float
        val keyNumberSp: Float
        val keyFuncSp: Float
        val cornerDp: Float

        when {
            usableHeightDp >= 600f -> {
                topBarDp = 44f
                cardPadVDp = 12f
                pickerHeightDp = 34f
                valueSp = 32f * fontRatio
                swapRowDp = 42f
                hexRowDp = 42f
                keypadRowDp = 58f
                keyMarginDp = 3.5f
                keyNumberSp = 23f * fontRatio
                keyFuncSp = 18f * fontRatio
                cornerDp = 16f
            }
            usableHeightDp >= 420f -> {
                topBarDp = 36f
                cardPadVDp = 8f
                pickerHeightDp = 30f
                valueSp = 25f * fontRatio
                swapRowDp = 36f
                hexRowDp = 34f
                keypadRowDp = if (showHexRow) 40f else 46f
                keyMarginDp = 2.5f
                keyNumberSp = 19f * fontRatio
                keyFuncSp = 15f * fontRatio
                cornerDp = 13f
            }
            usableHeightDp >= 300f -> {
                topBarDp = 32f
                cardPadVDp = 6f
                pickerHeightDp = 28f
                valueSp = 20f * fontRatio
                swapRowDp = 30f
                hexRowDp = 28f
                keypadRowDp = if (showHexRow) 31f else 35f
                keyMarginDp = 2f
                keyNumberSp = 16f * fontRatio
                keyFuncSp = 13f * fontRatio
                cornerDp = 10f
            }
            else -> {
                topBarDp = 28f
                cardPadVDp = 4f
                pickerHeightDp = 25f
                valueSp = 16.5f * fontRatio
                swapRowDp = 26f
                hexRowDp = 23f
                keypadRowDp = if (showHexRow) 23f else 27f
                keyMarginDp = 1.5f
                keyNumberSp = 13.5f * fontRatio
                keyFuncSp = 11f * fontRatio
                cornerDp = 8f
            }
        }

        val topBarPx = UiUtils.dpToPx(this, topBarDp)
        if (binding.convTopBar.layoutParams.height != topBarPx) {
            binding.convTopBar.layoutParams = binding.convTopBar.layoutParams.apply { height = topBarPx }
        }

        val cardPadH = UiUtils.dpToPx(this, 14f)
        val cardPadV = UiUtils.dpToPx(this, cardPadVDp)
        binding.cardFrom.setPadding(cardPadH, cardPadV, cardPadH, cardPadV)
        binding.cardTo.setPadding(cardPadH, cardPadV, cardPadH, cardPadV)

        val pickerPx = UiUtils.dpToPx(this, pickerHeightDp)
        if (binding.btnFromUnitPicker.layoutParams.height != pickerPx) {
            binding.btnFromUnitPicker.layoutParams = binding.btnFromUnitPicker.layoutParams.apply { height = pickerPx }
        }
        if (binding.btnToUnitPicker.layoutParams.height != pickerPx) {
            binding.btnToUnitPicker.layoutParams = binding.btnToUnitPicker.layoutParams.apply { height = pickerPx }
        }

        binding.tvFromValue.setTextSize(TypedValue.COMPLEX_UNIT_SP, valueSp)
        binding.tvToValue.setTextSize(TypedValue.COMPLEX_UNIT_SP, valueSp)
        binding.tvCategoryTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f * fontRatio)
        binding.tvRateStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f * fontRatio)
        binding.tvFromUnit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f * fontRatio)
        binding.tvToUnit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f * fontRatio)
        binding.tvReferenceRate.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f * fontRatio)

        val swapRowPx = UiUtils.dpToPx(this, swapRowDp)
        if (binding.swapRefRow.layoutParams.height != swapRowPx) {
            binding.swapRefRow.layoutParams = binding.swapRefRow.layoutParams.apply { height = swapRowPx }
        }

        binding.hexKeypadRow.visibility = if (showHexRow) View.VISIBLE else View.GONE
        val hexRowPx = UiUtils.dpToPx(this, hexRowDp)
        if (binding.hexKeypadRow.layoutParams.height != hexRowPx) {
            binding.hexKeypadRow.layoutParams = binding.hexKeypadRow.layoutParams.apply { height = hexRowPx }
        }

        val keypadPx = UiUtils.dpToPx(this, keypadRowDp * 4f)
        if (binding.converterKeypad.layoutParams.height != keypadPx) {
            binding.converterKeypad.layoutParams = binding.converterKeypad.layoutParams.apply { height = keypadPx }
        }

        val marginPx = UiUtils.dpToPx(this, keyMarginDp)
        numberKeys.forEach { key ->
            (key.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                lp.setMargins(marginPx, marginPx, marginPx, marginPx)
                key.layoutParams = lp
            }
            key.setTextSize(TypedValue.COMPLEX_UNIT_SP, keyNumberSp)
        }
        functionKeys.forEach { key ->
            (key.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                lp.setMargins(marginPx, marginPx, marginPx, marginPx)
                key.layoutParams = lp
            }
            key.setTextSize(TypedValue.COMPLEX_UNIT_SP, keyFuncSp)
        }
        (binding.btnConvBackspace.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
            lp.setMargins(marginPx, marginPx, marginPx, marginPx)
            binding.btnConvBackspace.layoutParams = lp
        }
        (binding.btnConvSwapKey.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
            lp.setMargins(marginPx, marginPx, marginPx, marginPx)
            binding.btnConvSwapKey.layoutParams = lp
        }
        binding.btnConvSwapKey.setTextSize(TypedValue.COMPLEX_UNIT_SP, keyFuncSp + 2f)

        val hexSp = (keyFuncSp - 1f * fontRatio).coerceAtLeast(10f * fontRatio)
        hexKeys.forEach { key ->
            (key.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                lp.setMargins(marginPx, marginPx, marginPx, marginPx)
                key.layoutParams = lp
            }
            key.setTextSize(TypedValue.COMPLEX_UNIT_SP, hexSp)
        }

        if (lastAppliedCornerDp != cornerDp) {
            lastAppliedCornerDp = cornerDp
            numberKeys.forEach { it.background = NeuDrawable.createNumberKey(this, cornerDp) }
            functionKeys.forEach { it.background = NeuDrawable.createFunctionKey(this, cornerDp) }
            binding.btnConvBackspace.background = NeuDrawable.createFunctionKey(this, cornerDp)
            binding.btnConvSwapKey.background = NeuDrawable.createEqualsKey(this, cornerDp)
            hexKeys.forEach { it.background = NeuDrawable.createNumberKey(this, (cornerDp - 2f).coerceAtLeast(6f)) }
        }
    }

    private fun initCurrencyRates() {
        val cached = currencyRepo.getSnapshot()
        currencySnapshot = cached
        updateCurrencyStatusPill(cached, updating = false)
        refreshCurrencyRates(manual = false)
    }

    private fun refreshCurrencyRates(manual: Boolean) {
        if (category != ConversionCategory.CURRENCY) return
        binding.tvRateStatus.text = getString(R.string.conv_rates_updating)
        currencyRepo.fetchLatestRatesAsync(fetchCancelFlag) { outcome ->
            when (outcome) {
                is CurrencyRateRepository.FetchOutcome.Updated -> {
                    currencySnapshot = outcome.snapshot
                    updateCurrencyStatusPill(outcome.snapshot, updating = false)
                    recalculate()
                    if (manual) showSnackbar(getString(R.string.conv_rates_refreshed))
                }
                is CurrencyRateRepository.FetchOutcome.Offline -> {
                    currencySnapshot = outcome.snapshot
                    updateCurrencyStatusPill(outcome.snapshot, updating = false)
                    if (manual) showSnackbar(getString(R.string.conv_rates_failed))
                }
            }
        }
    }

    private fun updateCurrencyStatusPill(
        snapshot: CurrencyRateRepository.CurrencySnapshot,
        updating: Boolean
    ) {
        if (updating) {
            binding.tvRateStatus.text = getString(R.string.conv_rates_updating)
            return
        }
        if (snapshot.isLiveCached && snapshot.lastUpdatedMillis > 0L) {
            val formattedTime = timeFormat.format(Date(snapshot.lastUpdatedMillis))
            binding.tvRateStatus.text = getString(R.string.conv_rates_updated, formattedTime)
            binding.tvRateStatus.setTextColor(colorAccentEquals)
        } else {
            binding.tvRateStatus.text = getString(R.string.conv_rates_offline)
            binding.tvRateStatus.setTextColor(colorTextSecondary)
        }
    }

    private fun appendDigitOrHex(ch: String) {
        if (!isCharacterAllowedForCurrentUnit(ch)) return
        if (category == ConversionCategory.NUMERAL && rawInput.length >= MAX_NUMERAL_DIGITS) return

        if (ch == "00") {
            rawInput = if (rawInput.isEmpty() || rawInput == "0" || rawInput == "-0") {
                "0"
            } else {
                rawInput + "00"
            }
        } else {
            rawInput = when (rawInput) {
                "", "0" -> ch
                "-0" -> "-$ch"
                else -> rawInput + ch
            }
        }
        recalculate()
    }

    private fun appendDot() {
        if (category == ConversionCategory.NUMERAL) return
        if (!rawInput.contains('.')) {
            rawInput = if (rawInput.isEmpty() || rawInput == "-") "${rawInput}0." else "$rawInput."
            recalculate()
        }
    }

    private fun toggleSign() {
        if (category != ConversionCategory.TEMPERATURE) {
            return
        }
        rawInput = if (rawInput.isEmpty()) {
            "-"
        } else if (rawInput.startsWith("-")) {
            rawInput.removePrefix("-")
        } else if (rawInput == "0") {
            "-"
        } else {
            "-$rawInput"
        }
        recalculate()
    }

    private fun performBackspaceStep(fromRepeat: Boolean) {
        if (fromRepeat) UiUtils.performHaptic(binding.btnConvBackspace)
        rawInput = if (rawInput.length <= 1) {
            ""
        } else {
            val dropped = rawInput.dropLast(1)
            if (dropped == "-") "" else dropped
        }
        recalculate()
    }

    private fun cancelBackspaceRepeat() {
        isBackspaceHeld = false
        mainHandler.removeCallbacks(backspaceRepeatRunnable)
    }

    private fun swapUnits() {
        val oldFrom = fromUnit
        fromUnit = toUnit
        toUnit = oldFrom

        if (category == ConversionCategory.NUMERAL) {
            if (lastConvertedRaw.isNotEmpty()) {
                val isValid = try {
                    BigInteger(lastConvertedRaw, UnitConversionEngine.radixForCode(fromUnit.code))
                    true
                } catch (_: NumberFormatException) {
                    false
                }
                rawInput = if (isValid) lastConvertedRaw else ""
            } else if (rawInput.isNotEmpty()) {
                val isValid = try {
                    BigInteger(rawInput, UnitConversionEngine.radixForCode(fromUnit.code))
                    true
                } catch (_: NumberFormatException) {
                    false
                }
                if (!isValid) rawInput = ""
            }
        }

        updateUnitChipsUi()
        updateHexAndRadixKeyStates()
        applyResponsiveBounds(force = true)
        recalculate()
    }

    private fun updateUnitChipsUi() {
        binding.tvFromUnit.text = UnitConversionEngine.formatUnitPillLabel(category, fromUnit)
        binding.tvToUnit.text = UnitConversionEngine.formatUnitPillLabel(category, toUnit)
    }

    private fun updateHexAndRadixKeyStates() {
        val isNumeral = category == ConversionCategory.NUMERAL
        val radix = if (isNumeral) UnitConversionEngine.radixForCode(fromUnit.code) else 10

        val digitValues = mapOf(
            binding.btnConv0 to 0, binding.btnConv00 to 0,
            binding.btnConv1 to 1, binding.btnConv2 to 2,
            binding.btnConv3 to 3, binding.btnConv4 to 4,
            binding.btnConv5 to 5, binding.btnConv6 to 6,
            binding.btnConv7 to 7, binding.btnConv8 to 8,
            binding.btnConv9 to 9
        )
        digitValues.forEach { (view, v) ->
            val enabled = !isNumeral || v < radix
            view.isEnabled = enabled
            view.isClickable = enabled
            view.isFocusable = enabled
            view.alpha = if (enabled) 1f else 0.32f
        }

        val hexEnabled = isNumeral && fromUnit.code == "HEX"
        hexKeys.forEach { view ->
            view.isEnabled = hexEnabled
            view.isClickable = hexEnabled
            view.isFocusable = hexEnabled
            view.alpha = if (hexEnabled) 1f else 0.32f
        }

        val dotEnabled = !isNumeral
        binding.btnConvDot.isEnabled = dotEnabled
        binding.btnConvDot.isClickable = dotEnabled
        binding.btnConvDot.isFocusable = dotEnabled
        binding.btnConvDot.alpha = if (dotEnabled) 1f else 0.32f

        val signEnabled = category == ConversionCategory.TEMPERATURE
        binding.btnConvSign.isEnabled = signEnabled
        binding.btnConvSign.isClickable = signEnabled
        binding.btnConvSign.isFocusable = signEnabled
        binding.btnConvSign.alpha = if (signEnabled) 1f else 0.32f
    }

    private fun isCharacterAllowedForCurrentUnit(ch: String): Boolean {
        if (category != ConversionCategory.NUMERAL) {
            return ch.all { it in '0'..'9' }
        }
        val radix = UnitConversionEngine.radixForCode(fromUnit.code)
        return ch.all { c ->
            val d = Character.digit(c, radix)
            d >= 0
        }
    }

    private fun recalculate() {
        val displayFrom = if (category == ConversionCategory.NUMERAL) {
            rawInput
        } else {
            NumberFormatter.formatExpressionNumbers(rawInput.replace('-', '−'), prefs.indianGrouping)
        }
        binding.tvFromValue.text = displayFrom
        binding.hsvFromValue.post { binding.hsvFromValue.fullScroll(View.FOCUS_RIGHT) }

        val rates = currencySnapshot?.ratesUsd ?: UnitConversionEngine.DEFAULT_CURRENCY_RATES_USD
        when (val result = UnitConversionEngine.convert(
            category = category,
            rawInput = rawInput,
            fromUnit = fromUnit,
            toUnit = toUnit,
            indianGrouping = prefs.indianGrouping,
            decimalPrecision = prefs.decimalPrecision,
            currencyRatesUsd = rates
        )) {
            is ConversionResult.Success -> {
                lastConvertedRaw = result.rawValue
                lastConvertedFormatted = result.formattedValue
                binding.tvToValue.text = result.formattedValue
                binding.tvToValue.setTextColor(colorAccentEquals)
            }
            is ConversionResult.Error -> {
                lastConvertedRaw = ""
                lastConvertedFormatted = ""
                binding.tvToValue.text = result.message
                binding.tvToValue.setTextColor(colorDangerCrimson)
            }
        }
        binding.hsvToValue.post { binding.hsvToValue.fullScroll(View.FOCUS_RIGHT) }

        updateReferenceRatePill(rates)
    }

    private fun updateReferenceRatePill(rates: Map<String, BigDecimal>) {
        val sampleInput = if (category == ConversionCategory.TEMPERATURE) "0" else "1"
        val ref = UnitConversionEngine.convert(
            category = category,
            rawInput = sampleInput,
            fromUnit = fromUnit,
            toUnit = toUnit,
            indianGrouping = prefs.indianGrouping,
            decimalPrecision = minOf(prefs.decimalPrecision, 6),
            currencyRatesUsd = rates
        )
        binding.tvReferenceRate.text = when (ref) {
            is ConversionResult.Success -> "$sampleInput ${fromUnit.symbol} = ${ref.formattedValue} ${toUnit.symbol}"
            is ConversionResult.Error -> "${fromUnit.symbol} → ${toUnit.symbol}"
        }
    }

    private fun showUnitPickerDialog(isFrom: Boolean) {
        if (isFinishing || isDestroyed) return
        pickerDialog?.dismiss()
        val dialog = Dialog(this, R.style.Theme_Calculator_ObsidianDialog)
        val dialogBinding = DialogUnitPickerBinding.inflate(layoutInflater)
        dialogBinding.root.setBackgroundResource(R.drawable.bg_dialog_obsidian)
        dialog.setContentView(dialogBinding.root)
        dialog.window?.apply {
            setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
            if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R) {
                @Suppress("DEPRECATION")
                setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            }
            val baseW = binding.rootConverterCanvas.width.takeIf { it > 0 }
                ?: resources.displayMetrics.widthPixels
            val widthPx = (baseW * 0.90f).toInt()
                .coerceAtMost(UiUtils.dpToPx(this@UnitConverterActivity, 400f))
            setLayout(widthPx, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        val usableH = binding.rootConverterCanvas.height.takeIf { it > 0 }
            ?: resources.displayMetrics.heightPixels
        val listHeight = (usableH * 0.42f).toInt()
            .coerceIn(UiUtils.dpToPx(this, 120f), UiUtils.dpToPx(this, 280f))
        dialogBinding.rvUnitPicker.layoutParams = dialogBinding.rvUnitPicker.layoutParams.apply {
            height = listHeight
        }

        val pickerAdapter = UnitPickerAdapter { chosen ->
            UiUtils.performHaptic(dialogBinding.rvUnitPicker)
            if (isFrom) {
                fromUnit = chosen
                if (category == ConversionCategory.NUMERAL) {
                    val radix = UnitConversionEngine.radixForCode(fromUnit.code)
                    val valid = try {
                        BigInteger(rawInput, radix)
                        true
                    } catch (_: NumberFormatException) {
                        false
                    }
                    if (!valid) rawInput = "0"
                }
            } else {
                toUnit = chosen
            }
            dialog.dismiss()
            updateUnitChipsUi()
            updateHexAndRadixKeyStates()
            applyResponsiveBounds(force = true)
            recalculate()
        }

        dialogBinding.rvUnitPicker.apply {
            layoutManager = LinearLayoutManager(this@UnitConverterActivity)
            adapter = pickerAdapter
            setHasFixedSize(true)
        }
        pickerAdapter.submitList(availableUnits)

        dialogBinding.etPickerSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString()?.trim()?.lowercase() ?: ""
                val filtered = if (q.isEmpty()) {
                    availableUnits
                } else {
                    availableUnits.filter {
                        it.name.lowercase().contains(q) ||
                            it.code.lowercase().contains(q) ||
                            it.symbol.lowercase().contains(q)
                    }
                }
                pickerAdapter.submitList(filtered)
            }
        })

        try {
            pickerDialog = dialog
            dialog.show()
        } catch (_: android.view.WindowManager.BadTokenException) {
            pickerDialog = null
        } catch (_: IllegalStateException) {
            pickerDialog = null
        }
    }

    private fun copyResult() {
        val text = lastConvertedFormatted
        if (text.isEmpty()) {
            showSnackbar(getString(R.string.msg_nothing_to_copy))
            return
        }
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("Converted Value", text))
        UiUtils.performConfirmHaptic(binding.btnCopyResult)
        showSnackbar(getString(R.string.msg_copied))
    }

    private fun showSnackbar(message: String) {
        mainHandler.removeCallbacks(hideSnackbarRunnable)
        val snackbar = binding.tvConvSnackbar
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

    @SuppressLint("ClickableViewAccessibility")
    private fun attachTactileFeedback(view: View) {
        view.setOnTouchListener { v, event ->
            if (!v.isEnabled) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    animatePressDown(v)
                    UiUtils.performHaptic(v)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    animatePressRelease(v)
                }
            }
            false
        }
    }

    private fun animatePressDown(view: View) {
        view.animate().cancel()
        if (areSystemAnimationsEnabled()) {
            view.scaleX = PRESS_SCALE
            view.scaleY = PRESS_SCALE
        }
    }

    private fun animatePressRelease(view: View) {
        view.animate().cancel()
        if (areSystemAnimationsEnabled()) {
            view.animate()
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(RELEASE_ANIM_MS)
                .setInterpolator(decelerateInterpolator)
                .start()
        } else {
            view.scaleX = 1f
            view.scaleY = 1f
        }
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

    companion object {
        const val EXTRA_CATEGORY = "extra_conversion_category"

        private const val PRESS_SCALE = 0.94f
        private const val RELEASE_ANIM_MS = 90L
        private const val BACKSPACE_INITIAL_DELAY_MS = 360L
        private const val BACKSPACE_REPEAT_MS = 65L
        private const val MAX_NUMERAL_DIGITS = 64

        private const val STATE_CATEGORY = "state_conv_category"
        private const val STATE_FROM_CODE = "state_conv_from"
        private const val STATE_TO_CODE = "state_conv_to"
        private const val STATE_RAW_INPUT = "state_conv_input"
    }
}
