package com.calc.pvt.overlay

import android.annotation.SuppressLint
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Toast
import androidx.appcompat.view.ContextThemeWrapper
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.content.ContextCompat
import com.calc.pvt.MainActivity
import com.calc.pvt.R
import com.calc.pvt.core.PreferencesStore
import com.calc.pvt.core.UiUtils
import com.calc.pvt.databinding.OverlayFloatingCalculatorBinding
import com.calc.pvt.engine.AngleMode
import com.calc.pvt.engine.BrandSignatureHelper
import com.calc.pvt.engine.CalculatorEngine
import com.calc.pvt.engine.EvalResult
import com.calc.pvt.engine.ExpressionEditor
import com.calc.pvt.engine.NumberFormatter
import com.calc.pvt.history.HistoryRepository
import com.calc.pvt.ui.BackspaceKeyDrawable
import com.calc.pvt.ui.NeuDrawable
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Resizable SYSTEM_ALERT_WINDOW Floating Calculator Overlay supporting:
 * - Slim Transparency Slider (30%–100% alpha persisted to PreferencesStore.floatingOpacity)
 * - Scientific 3-row tray + 4-column NeuDrawable keypad + BackspaceKeyDrawable hold-to-repeat
 * - Aspect-ratio-safe drag-to-resize & rotation bounds clamping
 * - Expand-to-Full-App expression handoff
 */
class FloatingOverlayService : Service() {

    private lateinit var prefs: PreferencesStore
    private lateinit var historyRepository: HistoryRepository
    private lateinit var windowManager: WindowManager
    private lateinit var binding: OverlayFloatingCalculatorBinding
    private lateinit var layoutParams: WindowManager.LayoutParams

    private val mainHandler = Handler(Looper.getMainLooper())
    private var isOverlayAttached = false

    private var rawExpression: String = ""
    private var lastPreviewText: String = ""
    private var isSignatureShown = false
    private var isErrorPreview = false
    private var justCommittedResult = false
    private var isScientificMode = false
    private var isInvMode = false
    private var angleMode = AngleMode.DEG

    private var currentWidthPx = 0
    private var currentHeightPx = 0
    private var currentX = 0
    private var currentY = 0

    private var lastCornerBasicDp = -1f
    private var lastCornerSciDp = -1f

    private var isBackspaceHeld = false
    private var touchSlopPx = 8

    private var colorTextPrimary = 0
    private var colorTextSecondary = 0
    private var colorAccentEquals = 0
    private var colorDangerCrimson = 0
    private var colorCanvasObsidian = 0

    private lateinit var numberKeys: List<AppCompatTextView>
    private lateinit var functionKeys: List<AppCompatTextView>
    private lateinit var operatorKeys: List<AppCompatTextView>
    private lateinit var sciKeys: List<AppCompatTextView>

    private val backspaceRepeatRunnable = object : Runnable {
        override fun run() {
            if (isBackspaceHeld && rawExpression.isNotEmpty()) {
                performBackspaceStep(fromRepeat = true)
                mainHandler.postDelayed(this, BACKSPACE_REPEAT_MS)
            } else {
                isBackspaceHeld = false
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }

        prefs = PreferencesStore.getInstance(this)
        historyRepository = HistoryRepository.getInstance(this)
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager

        val themedContext = ContextThemeWrapper(this, R.style.Theme_Calculator)
        touchSlopPx = ViewConfiguration.get(themedContext).scaledTouchSlop
        cacheColors(themedContext)

        binding = OverlayFloatingCalculatorBinding.inflate(LayoutInflater.from(themedContext))
        angleMode = if (prefs.defaultAngleMode == PreferencesStore.ANGLE_RAD) {
            AngleMode.RAD
        } else {
            AngleMode.DEG
        }

        initWindowParams()
        collectKeyGroups()
        setupTopBarAndSlider()
        setupMoveAndResizeHandles()
        setupUtilityAndKeypad(themedContext)
        updateAngleAndInvUi()
        renderExpressionAndPreview(evaluatePreview = false)
        applyBoundsAndScale()

        attachOverlayView()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (intent != null && ::binding.isInitialized) {
            val initialExpr = intent.getStringExtra(EXTRA_INITIAL_EXPRESSION)
            val initialSci = intent.getBooleanExtra(EXTRA_INITIAL_SCI_MODE, false)
            if (!initialExpr.isNullOrEmpty()) {
                rawExpression = initialExpr
                justCommittedResult = false
                isSignatureShown = false
                isErrorPreview = false
            }
            if (initialSci && !isScientificMode) {
                isScientificMode = true
            }
            updateSciTrayVisibility()
            renderExpressionAndPreview(evaluatePreview = rawExpression.isNotEmpty())
        }
        return START_NOT_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!::binding.isInitialized || !isOverlayAttached) return
        applyBoundsAndScale()
        safeUpdateWindowLayout()
    }

    override fun onDestroy() {
        cancelBackspaceRepeat()
        mainHandler.removeCallbacksAndMessages(null)
        releaseViewListeners()
        detachOverlayView()
        super.onDestroy()
    }

    private fun cacheColors(ctx: Context) {
        colorTextPrimary = ContextCompat.getColor(ctx, R.color.text_primary)
        colorTextSecondary = ContextCompat.getColor(ctx, R.color.text_secondary)
        colorAccentEquals = ContextCompat.getColor(ctx, R.color.accent_equals)
        colorDangerCrimson = ContextCompat.getColor(ctx, R.color.danger_crimson)
        colorCanvasObsidian = ContextCompat.getColor(ctx, R.color.canvas_obsidian)
    }

    private fun initWindowParams() {
        val (screenW, screenH) = getUsableScreenSizePx()
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val (defW, defH) = FloatingOverlayBoundsCalculator.defaultSizePx(density, isScientificMode)

        currentWidthPx = defW
        currentHeightPx = defH
        currentX = ((screenW - defW) * 0.5f).roundToInt().coerceAtLeast(0)
        currentY = (48f * density).roundToInt().coerceIn(0, (screenH - defH).coerceAtLeast(0))

        val initialAlpha = prefs.floatingOpacity.coerceIn(MIN_OVERLAY_ALPHA, 1.0f)

        layoutParams = WindowManager.LayoutParams(
            currentWidthPx,
            currentHeightPx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = currentX
            y = currentY
            alpha = initialAlpha
        }
    }

    private fun collectKeyGroups() {
        numberKeys = listOf(
            binding.btnOv7, binding.btnOv8, binding.btnOv9,
            binding.btnOv4, binding.btnOv5, binding.btnOv6,
            binding.btnOv1, binding.btnOv2, binding.btnOv3,
            binding.btnOv00, binding.btnOv0, binding.btnOvDot
        )
        functionKeys = listOf(binding.btnOvAc, binding.btnOvSciKey, binding.btnOvPercent)
        operatorKeys = listOf(binding.btnOvDiv, binding.btnOvMul, binding.btnOvSub, binding.btnOvAdd)
        sciKeys = listOf(
            binding.btnOvDegRad, binding.btnOvInv, binding.btnOvSin, binding.btnOvCos, binding.btnOvTan,
            binding.btnOvLn, binding.btnOvLog, binding.btnOvRecip, binding.btnOvPow2, binding.btnOvSqrt,
            binding.btnOvLParen, binding.btnOvRParen, binding.btnOvPowY, binding.btnOvPi,
            binding.btnOvEuler, binding.btnOvFact
        )
    }

    private fun setupTopBarAndSlider() {
        val savedAlpha = prefs.floatingOpacity.coerceIn(MIN_OVERLAY_ALPHA, 1.0f)
        val initialPct = (savedAlpha * 100f).roundToInt().coerceIn(30, 100)
        binding.seekOverlayOpacity.max = 70
        binding.seekOverlayOpacity.progress = initialPct - 30
        binding.tvOverlayOpacityPct.text = "${initialPct}%"

        binding.seekOverlayOpacity.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val pct = (30 + progress).coerceIn(30, 100)
                val alphaVal = pct / 100f
                binding.tvOverlayOpacityPct.text = "${pct}%"
                layoutParams.alpha = alphaVal
                if (isOverlayAttached) {
                    safeUpdateWindowLayout()
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                val pct = (30 + (seekBar?.progress ?: 65)).coerceIn(30, 100)
                prefs.floatingOpacity = pct / 100f
            }
        })

        binding.btnOverlaySciToggle.setOnClickListener {
            UiUtils.performHaptic(it)
            toggleScientificMode()
        }

        binding.btnOverlayExpand.setOnClickListener {
            UiUtils.performHaptic(it)
            expandToMainApp()
        }

        binding.btnOverlayClose.setOnClickListener {
            UiUtils.performHaptic(it)
            stopSelf()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupMoveAndResizeHandles() {
        var dragStartX = 0
        var dragStartY = 0
        var touchStartRawX = 0f
        var touchStartRawY = 0f

        binding.overlayTopDragBar.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragStartX = currentX
                    dragStartY = currentY
                    touchStartRawX = event.rawX
                    touchStartRawY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchStartRawX).roundToInt()
                    val dy = (event.rawY - touchStartRawY).roundToInt()
                    val (screenW, screenH) = getUsableScreenSizePx()
                    val metrics = FloatingOverlayBoundsCalculator.calculate(
                        screenWidthPx = screenW,
                        screenHeightPx = screenH,
                        density = resources.displayMetrics.density,
                        fontScale = resources.configuration.fontScale,
                        requestedWidthPx = currentWidthPx,
                        requestedHeightPx = currentHeightPx,
                        requestedX = dragStartX + dx,
                        requestedY = dragStartY + dy,
                        isScientificMode = isScientificMode
                    )
                    currentX = metrics.clampedX
                    currentY = metrics.clampedY
                    layoutParams.x = currentX
                    layoutParams.y = currentY
                    safeUpdateWindowLayout()
                    true
                }
                else -> false
            }
        }

        var resizeStartW = 0
        var resizeStartH = 0
        var resizeTouchStartX = 0f
        var resizeTouchStartY = 0f

        binding.btnOverlayResize.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    UiUtils.performHaptic(view)
                    resizeStartW = currentWidthPx
                    resizeStartH = currentHeightPx
                    resizeTouchStartX = event.rawX
                    resizeTouchStartY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dw = (event.rawX - resizeTouchStartX).roundToInt()
                    val dh = (event.rawY - resizeTouchStartY).roundToInt()
                    currentWidthPx = resizeStartW + dw
                    currentHeightPx = resizeStartH + dh
                    applyBoundsAndScale()
                    safeUpdateWindowLayout()
                    true
                }
                MotionEvent.ACTION_UP -> {
                    view.performClick()
                    true
                }
                else -> false
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupUtilityAndKeypad(themedContext: Context) {
        binding.tvOverlayAngleBadge.setOnClickListener {
            UiUtils.performHaptic(it)
            toggleAngleMode()
        }

        binding.btnOverlayCopy.setOnClickListener {
            copyResult(themedContext)
        }

        binding.btnOverlayBackspace.setImageDrawable(
            BackspaceKeyDrawable(
                normalColor = colorTextPrimary,
                pressedColor = colorTextSecondary
            )
        )

        var bsDownX = 0f
        var bsDownY = 0f
        val longPressTrigger = Runnable {
            isBackspaceHeld = true
            mainHandler.post(backspaceRepeatRunnable)
        }
        binding.btnOverlayBackspace.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    bsDownX = event.x
                    bsDownY = event.y
                    view.isPressed = true
                    UiUtils.performHaptic(view)
                    performBackspaceStep(fromRepeat = false)
                    mainHandler.removeCallbacks(longPressTrigger)
                    mainHandler.postDelayed(longPressTrigger, BACKSPACE_REPEAT_INITIAL_DELAY_MS)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (abs(event.x - bsDownX) > touchSlopPx || abs(event.y - bsDownY) > touchSlopPx) {
                        view.isPressed = false
                        mainHandler.removeCallbacks(longPressTrigger)
                        cancelBackspaceRepeat()
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    view.isPressed = false
                    mainHandler.removeCallbacks(longPressTrigger)
                    cancelBackspaceRepeat()
                    view.performClick()
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    view.isPressed = false
                    mainHandler.removeCallbacks(longPressTrigger)
                    cancelBackspaceRepeat()
                    true
                }
                else -> false
            }
        }

        val digitMap = mapOf(
            binding.btnOv0 to "0",
            binding.btnOv00 to "00",
            binding.btnOv1 to "1",
            binding.btnOv2 to "2",
            binding.btnOv3 to "3",
            binding.btnOv4 to "4",
            binding.btnOv5 to "5",
            binding.btnOv6 to "6",
            binding.btnOv7 to "7",
            binding.btnOv8 to "8",
            binding.btnOv9 to "9"
        )
        digitMap.forEach { (view, digit) ->
            view.setOnClickListener {
                UiUtils.performHaptic(it)
                rawExpression = ExpressionEditor.appendDigit(rawExpression, digit, justCommittedResult)
                justCommittedResult = false
                isSignatureShown = false
                renderExpressionAndPreview(evaluatePreview = true)
            }
        }

        binding.btnOvDot.setOnClickListener {
            UiUtils.performHaptic(it)
            rawExpression = ExpressionEditor.appendDecimal(rawExpression, justCommittedResult)
            justCommittedResult = false
            isSignatureShown = false
            renderExpressionAndPreview(evaluatePreview = true)
        }

        val opMap = mapOf(
            binding.btnOvAdd to "+",
            binding.btnOvSub to "−",
            binding.btnOvMul to "×",
            binding.btnOvDiv to "÷"
        )
        opMap.forEach { (view, op) ->
            view.setOnClickListener {
                UiUtils.performHaptic(it)
                rawExpression = ExpressionEditor.appendOperator(rawExpression, op)
                justCommittedResult = false
                isSignatureShown = false
                renderExpressionAndPreview(evaluatePreview = true)
            }
        }

        binding.btnOvPercent.setOnClickListener {
            UiUtils.performHaptic(it)
            rawExpression = ExpressionEditor.appendPercent(rawExpression)
            justCommittedResult = false
            isSignatureShown = false
            renderExpressionAndPreview(evaluatePreview = true)
        }

        binding.btnOvAc.setOnClickListener {
            UiUtils.performHaptic(it)
            rawExpression = ""
            lastPreviewText = ""
            isErrorPreview = false
            isSignatureShown = false
            justCommittedResult = false
            renderExpressionAndPreview(evaluatePreview = false)
        }

        binding.btnOvSciKey.setOnClickListener {
            UiUtils.performHaptic(it)
            toggleScientificMode()
        }

        binding.btnOvEquals.setOnClickListener {
            UiUtils.performConfirmHaptic(it)
            onEqualsPressed()
        }

        // Scientific 3-row listeners
        binding.btnOvDegRad.setOnClickListener {
            UiUtils.performHaptic(it)
            toggleAngleMode()
        }
        binding.btnOvInv.setOnClickListener {
            UiUtils.performHaptic(it)
            isInvMode = !isInvMode
            updateAngleAndInvUi()
        }
        binding.btnOvSin.setOnClickListener {
            UiUtils.performHaptic(it)
            appendSciFn(if (isInvMode) "asin(" else "sin(")
        }
        binding.btnOvCos.setOnClickListener {
            UiUtils.performHaptic(it)
            appendSciFn(if (isInvMode) "acos(" else "cos(")
        }
        binding.btnOvTan.setOnClickListener {
            UiUtils.performHaptic(it)
            appendSciFn(if (isInvMode) "atan(" else "tan(")
        }
        binding.btnOvLn.setOnClickListener {
            UiUtils.performHaptic(it)
            appendSciFn(if (isInvMode) "e^(" else "ln(")
        }
        binding.btnOvLog.setOnClickListener {
            UiUtils.performHaptic(it)
            appendSciFn(if (isInvMode) "10^(" else "log(")
        }
        binding.btnOvRecip.setOnClickListener {
            UiUtils.performHaptic(it)
            appendSciFn(if (isInvMode) "abs(" else "inv(")
        }
        binding.btnOvPow2.setOnClickListener {
            UiUtils.performHaptic(it)
            appendPostfix(if (isInvMode) "³" else "²")
        }
        binding.btnOvSqrt.setOnClickListener {
            UiUtils.performHaptic(it)
            appendSciFn(if (isInvMode) "∛(" else "√(")
        }
        binding.btnOvLParen.setOnClickListener {
            UiUtils.performHaptic(it)
            rawExpression = ExpressionEditor.appendOpenParen(rawExpression, justCommittedResult)
            justCommittedResult = false
            isSignatureShown = false
            renderExpressionAndPreview(evaluatePreview = true)
        }
        binding.btnOvRParen.setOnClickListener {
            UiUtils.performHaptic(it)
            rawExpression = ExpressionEditor.appendCloseParen(rawExpression)
            justCommittedResult = false
            isSignatureShown = false
            renderExpressionAndPreview(evaluatePreview = true)
        }
        binding.btnOvPowY.setOnClickListener {
            UiUtils.performHaptic(it)
            rawExpression = ExpressionEditor.appendPowerY(rawExpression)
            justCommittedResult = false
            isSignatureShown = false
            renderExpressionAndPreview(evaluatePreview = true)
        }
        binding.btnOvPi.setOnClickListener {
            UiUtils.performHaptic(it)
            rawExpression = ExpressionEditor.appendConstant(rawExpression, "π", justCommittedResult)
            justCommittedResult = false
            isSignatureShown = false
            renderExpressionAndPreview(evaluatePreview = true)
        }
        binding.btnOvEuler.setOnClickListener {
            UiUtils.performHaptic(it)
            rawExpression = ExpressionEditor.appendConstant(rawExpression, "e", justCommittedResult)
            justCommittedResult = false
            isSignatureShown = false
            renderExpressionAndPreview(evaluatePreview = true)
        }
        binding.btnOvFact.setOnClickListener {
            UiUtils.performHaptic(it)
            appendPostfix("!")
        }
    }

    private fun appendSciFn(fnToken: String) {
        rawExpression = ExpressionEditor.appendFunction(rawExpression, fnToken, justCommittedResult)
        justCommittedResult = false
        isSignatureShown = false
        renderExpressionAndPreview(evaluatePreview = true)
    }

    private fun appendPostfix(postfix: String) {
        rawExpression = ExpressionEditor.appendPostfix(rawExpression, postfix)
        justCommittedResult = false
        isSignatureShown = false
        renderExpressionAndPreview(evaluatePreview = true)
    }

    private fun toggleScientificMode() {
        isScientificMode = !isScientificMode
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val deltaH = (92f * density).roundToInt()
        currentHeightPx = if (isScientificMode) {
            currentHeightPx + deltaH
        } else {
            currentHeightPx - deltaH
        }
        updateSciTrayVisibility()
        applyBoundsAndScale()
        safeUpdateWindowLayout()
    }

    private fun updateSciTrayVisibility() {
        binding.overlaySciTray.visibility = if (isScientificMode) View.VISIBLE else View.GONE
        binding.btnOverlaySciToggle.setTextColor(
            if (isScientificMode) colorAccentEquals else colorTextPrimary
        )
        binding.btnOvSciKey.setTextColor(
            if (isScientificMode) colorAccentEquals else colorTextPrimary
        )
    }

    private fun toggleAngleMode() {
        angleMode = if (angleMode == AngleMode.DEG) AngleMode.RAD else AngleMode.DEG
        updateAngleAndInvUi()
        if (!isSignatureShown && rawExpression.isNotEmpty()) {
            renderExpressionAndPreview(evaluatePreview = true)
        }
    }

    private fun updateAngleAndInvUi() {
        val angleText = if (angleMode == AngleMode.DEG) "DEG" else "RAD"
        binding.tvOverlayAngleBadge.text = angleText
        binding.btnOvDegRad.text = angleText
        binding.btnOvDegRad.setTextColor(
            if (angleMode == AngleMode.RAD) colorAccentEquals else colorTextPrimary
        )

        binding.btnOvInv.setTextColor(if (isInvMode) colorAccentEquals else colorTextPrimary)
        binding.btnOvSin.text = getString(if (isInvMode) R.string.sci_asin else R.string.sci_sin)
        binding.btnOvCos.text = getString(if (isInvMode) R.string.sci_acos else R.string.sci_cos)
        binding.btnOvTan.text = getString(if (isInvMode) R.string.sci_atan else R.string.sci_tan)
        binding.btnOvLn.text = getString(if (isInvMode) R.string.sci_exp else R.string.sci_ln)
        binding.btnOvLog.text = getString(if (isInvMode) R.string.sci_pow10 else R.string.sci_log)
        binding.btnOvRecip.text = getString(if (isInvMode) R.string.sci_abs else R.string.sci_reciprocal)
        binding.btnOvPow2.text = getString(if (isInvMode) R.string.sci_pow3 else R.string.sci_pow2)
        binding.btnOvSqrt.text = getString(if (isInvMode) R.string.sci_cbrt else R.string.sci_sqrt)
    }

    private fun performBackspaceStep(fromRepeat: Boolean) {
        if (rawExpression.isEmpty()) {
            cancelBackspaceRepeat()
            return
        }
        if (fromRepeat) {
            UiUtils.performHaptic(binding.btnOverlayBackspace)
        }
        rawExpression = ExpressionEditor.backspace(rawExpression)
        justCommittedResult = false
        isSignatureShown = false
        renderExpressionAndPreview(evaluatePreview = true)
    }

    private fun cancelBackspaceRepeat() {
        isBackspaceHeld = false
        mainHandler.removeCallbacks(backspaceRepeatRunnable)
    }

    private fun onEqualsPressed() {
        if (rawExpression.isEmpty()) return

        when (val sig = BrandSignatureHelper.checkOnEquals(rawExpression, isCleanInput = !justCommittedResult)) {
            is BrandSignatureHelper.CheckResult.SignatureMatch -> {
                isSignatureShown = true
                isErrorPreview = false
                lastPreviewText = sig.message
                binding.tvOverlayPreview.text = sig.message
                binding.tvOverlayPreview.setTextColor(colorAccentEquals)
                return
            }
            BrandSignatureHelper.CheckResult.NoMatch -> Unit
        }

        when (val res = CalculatorEngine.evaluate(rawExpression, angleMode, isLivePreview = false)) {
            is EvalResult.Success -> {
                val canonical = toCanonicalString(res.value)
                val formatted = NumberFormatter.format(
                    res.value,
                    indianGrouping = prefs.indianGrouping,
                    decimalPrecision = prefs.decimalPrecision
                )
                prefs.lastCalcResult = formatted
                historyRepository.saveCalculation(
                    expression = rawExpression,
                    formattedResult = formatted,
                    rawResult = canonical,
                    isSignature = false,
                    isError = false
                )
                rawExpression = canonical
                justCommittedResult = true
                isSignatureShown = false
                isErrorPreview = false
                lastPreviewText = ""
                renderExpressionAndPreview(evaluatePreview = false)
            }
            is EvalResult.Error -> {
                isSignatureShown = false
                isErrorPreview = true
                lastPreviewText = res.message
                binding.tvOverlayPreview.text = res.message
                binding.tvOverlayPreview.setTextColor(colorDangerCrimson)
            }
            EvalResult.Empty -> {
                isErrorPreview = false
                lastPreviewText = ""
                binding.tvOverlayPreview.text = ""
            }
        }
    }

    private fun renderExpressionAndPreview(evaluatePreview: Boolean) {
        binding.tvOverlayExpr.text = rawExpression
        binding.hsvOverlayExpr.post {
            if (isOverlayAttached) {
                binding.hsvOverlayExpr.fullScroll(View.FOCUS_RIGHT)
            }
        }

        if (!evaluatePreview) {
            if (!isSignatureShown && !isErrorPreview) {
                binding.tvOverlayPreview.text = lastPreviewText
                binding.tvOverlayPreview.setTextColor(colorTextSecondary)
            }
            return
        }

        if (rawExpression.isEmpty()) {
            lastPreviewText = ""
            isErrorPreview = false
            binding.tvOverlayPreview.text = ""
            return
        }

        when (val res = CalculatorEngine.evaluate(rawExpression, angleMode, isLivePreview = true)) {
            is EvalResult.Success -> {
                val formatted = NumberFormatter.format(
                    res.value,
                    indianGrouping = prefs.indianGrouping,
                    decimalPrecision = prefs.decimalPrecision
                )
                isErrorPreview = false
                lastPreviewText = formatted
                binding.tvOverlayPreview.text = formatted
                binding.tvOverlayPreview.setTextColor(colorTextSecondary)
            }
            is EvalResult.Error -> {
                isErrorPreview = true
                lastPreviewText = res.message
                binding.tvOverlayPreview.text = res.message
                binding.tvOverlayPreview.setTextColor(colorDangerCrimson)
            }
            EvalResult.Empty -> {
                isErrorPreview = false
                lastPreviewText = ""
                binding.tvOverlayPreview.text = ""
            }
        }
    }

    private fun applyBoundsAndScale() {
        val (screenW, screenH) = getUsableScreenSizePx()
        val metrics = FloatingOverlayBoundsCalculator.calculate(
            screenWidthPx = screenW,
            screenHeightPx = screenH,
            density = resources.displayMetrics.density,
            fontScale = resources.configuration.fontScale,
            requestedWidthPx = currentWidthPx,
            requestedHeightPx = currentHeightPx,
            requestedX = currentX,
            requestedY = currentY,
            isScientificMode = isScientificMode
        )

        currentWidthPx = metrics.widthPx
        currentHeightPx = metrics.heightPx
        currentX = metrics.clampedX
        currentY = metrics.clampedY

        layoutParams.width = currentWidthPx
        layoutParams.height = currentHeightPx
        layoutParams.x = currentX
        layoutParams.y = currentY

        // Top drag bar + icons
        binding.overlayTopDragBar.layoutParams?.let { lp ->
            lp.height = metrics.headerHeightPx
            binding.overlayTopDragBar.layoutParams = lp
        }
        listOf(binding.btnOverlayExpand, binding.btnOverlayClose).forEach { btn ->
            btn.layoutParams?.let { lp ->
                lp.width = metrics.headerIconSizePx
                lp.height = metrics.headerIconSizePx
                btn.layoutParams = lp
            }
        }

        binding.overlayDisplayBasin.setPadding(
            UiUtils.dpToPx(this, 10f),
            metrics.displayPaddingV,
            UiUtils.dpToPx(this, 10f),
            metrics.displayPaddingV
        )
        binding.tvOverlayExpr.setTextSize(TypedValue.COMPLEX_UNIT_SP, metrics.exprTextSp)
        binding.tvOverlayPreview.setTextSize(TypedValue.COMPLEX_UNIT_SP, metrics.previewTextSp)

        binding.overlayUtilityRow.layoutParams?.let { lp ->
            lp.height = metrics.utilityHeightPx
            binding.overlayUtilityRow.layoutParams = lp
        }

        binding.overlayFooterBar.layoutParams?.let { lp ->
            lp.height = metrics.footerHeightPx
            binding.overlayFooterBar.layoutParams = lp
        }

        // Apply gap & scaled height to Scientific rows
        val sciRows = listOf(binding.ovSciRow1, binding.ovSciRow2, binding.ovSciRow3)
        sciRows.forEachIndexed { idx, row ->
            (row.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                lp.height = metrics.sciRowHeightPx
                lp.topMargin = if (idx == 0) 0 else metrics.keyGapPx
                row.layoutParams = lp
            }
            applyGapBetweenChildren(row, metrics.keyGapPx)
        }

        // Apply gaps between Basic keypad rows & columns
        val basicRows = listOf(
            binding.ovRow1, binding.ovRow2, binding.ovRow3, binding.ovRow4, binding.ovRow5
        )
        basicRows.forEachIndexed { idx, row ->
            (row.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                lp.topMargin = if (idx == 0) 0 else metrics.keyGapPx
                row.layoutParams = lp
            }
            applyGapBetweenChildren(row, metrics.keyGapPx)
        }

        // Scale typography cleanly
        numberKeys.forEach { it.setTextSize(TypedValue.COMPLEX_UNIT_SP, metrics.basicTextSp) }
        functionKeys.forEach {
            it.setTextSize(TypedValue.COMPLEX_UNIT_SP, (metrics.basicTextSp - 1.5f).coerceAtLeast(11f))
        }
        operatorKeys.forEach { it.setTextSize(TypedValue.COMPLEX_UNIT_SP, metrics.opTextSp) }
        binding.btnOvEquals.setTextSize(TypedValue.COMPLEX_UNIT_SP, metrics.opTextSp)
        sciKeys.forEach { it.setTextSize(TypedValue.COMPLEX_UNIT_SP, metrics.sciTextSp) }

        applyKeyBackgroundsIfChanged(metrics.keyCornerRadiusDp, metrics.sciCornerRadiusDp)
    }

    private fun applyGapBetweenChildren(row: LinearLayout, gapPx: Int) {
        val count = row.childCount
        for (i in 0 until count) {
            val child = row.getChildAt(i)
            val lp = child.layoutParams as? LinearLayout.LayoutParams ?: continue
            val targetEnd = if (i < count - 1) gapPx else 0
            if (lp.marginEnd != targetEnd) {
                lp.marginEnd = targetEnd
                child.layoutParams = lp
            }
        }
    }

    private fun applyKeyBackgroundsIfChanged(basicCornerDp: Float, sciCornerDp: Float) {
        if (abs(basicCornerDp - lastCornerBasicDp) >= 0.5f) {
            lastCornerBasicDp = basicCornerDp
            numberKeys.forEach { it.background = NeuDrawable.createNumberKey(this, basicCornerDp) }
            functionKeys.forEach { it.background = NeuDrawable.createFunctionKey(this, basicCornerDp) }
            operatorKeys.forEach { it.background = NeuDrawable.createOperatorKey(this, basicCornerDp) }
            binding.btnOvEquals.background = NeuDrawable.createEqualsKey(this, basicCornerDp)
        }
        if (abs(sciCornerDp - lastCornerSciDp) >= 0.5f) {
            lastCornerSciDp = sciCornerDp
            sciKeys.forEach { it.background = NeuDrawable.createFunctionKey(this, sciCornerDp) }
            binding.btnOverlaySciToggle.background = NeuDrawable.createFunctionKey(this, sciCornerDp)
        }
    }

    private fun expandToMainApp() {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            )
            putExtra(EXTRA_EXPANDED_EXPRESSION, rawExpression)
            putExtra(EXTRA_EXPANDED_SCI_MODE, isScientificMode)
            putExtra(EXTRA_EXPANDED_ANGLE_MODE, angleMode.name)
        }
        startActivity(launchIntent)
        stopSelf()
    }

    private fun copyResult(ctx: Context) {
        val valueToCopy = when {
            !isErrorPreview && !isSignatureShown && lastPreviewText.isNotEmpty() -> lastPreviewText
            rawExpression.isNotEmpty() -> rawExpression
            else -> ""
        }
        if (valueToCopy.isEmpty()) {
            Toast.makeText(ctx, getString(R.string.msg_nothing_to_copy), Toast.LENGTH_SHORT).show()
            return
        }
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), valueToCopy))
        UiUtils.performConfirmHaptic(binding.btnOverlayCopy)
        Toast.makeText(ctx, getString(R.string.msg_copied), Toast.LENGTH_SHORT).show()
    }

    private fun getUsableScreenSizePx(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = windowManager.currentWindowMetrics
            val bounds = metrics.bounds
            val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                android.view.WindowInsets.Type.systemBars() or
                    android.view.WindowInsets.Type.displayCutout()
            )
            val w = (bounds.width() - insets.left - insets.right).coerceAtLeast(1)
            val h = (bounds.height() - insets.top - insets.bottom).coerceAtLeast(1)
            w to h
        } else {
            val dm = resources.displayMetrics
            dm.widthPixels to dm.heightPixels
        }
    }

    private fun attachOverlayView() {
        if (isOverlayAttached || !::binding.isInitialized) return
        try {
            windowManager.addView(binding.root, layoutParams)
            isOverlayAttached = true
        } catch (_: SecurityException) {
            isOverlayAttached = false
            stopSelf()
        } catch (_: WindowManager.BadTokenException) {
            isOverlayAttached = false
            stopSelf()
        } catch (_: IllegalStateException) {
            isOverlayAttached = false
            stopSelf()
        }
    }

    private fun safeUpdateWindowLayout() {
        if (!isOverlayAttached || !::binding.isInitialized) return
        try {
            windowManager.updateViewLayout(binding.root, layoutParams)
        } catch (_: IllegalArgumentException) {
            isOverlayAttached = false
        } catch (_: SecurityException) {
            isOverlayAttached = false
        } catch (_: WindowManager.BadTokenException) {
            isOverlayAttached = false
        }
    }

    private fun detachOverlayView() {
        if (!isOverlayAttached || !::binding.isInitialized) return
        try {
            windowManager.removeViewImmediate(binding.root)
        } catch (_: IllegalArgumentException) {
            // View not attached
        } catch (_: SecurityException) {
            // Permission revoked
        } finally {
            isOverlayAttached = false
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun releaseViewListeners() {
        if (!::binding.isInitialized) return
        binding.seekOverlayOpacity.setOnSeekBarChangeListener(null)
        binding.overlayTopDragBar.setOnTouchListener(null)
        binding.btnOverlayResize.setOnTouchListener(null)
        binding.btnOverlayBackspace.setOnTouchListener(null)
    }

    private fun toCanonicalString(value: BigDecimal): String {
        if (value.compareTo(BigDecimal.ZERO) == 0) return "0"
        val rounded = value.setScale(12, RoundingMode.HALF_UP).stripTrailingZeros()
        return if (rounded.compareTo(BigDecimal.ZERO) == 0) {
            "0"
        } else {
            rounded.toPlainString().replace('-', '−')
        }
    }

    companion object {
        const val EXTRA_INITIAL_EXPRESSION = "extra_overlay_initial_expr"
        const val EXTRA_INITIAL_SCI_MODE = "extra_overlay_initial_sci"

        const val EXTRA_EXPANDED_EXPRESSION = "extra_expanded_expr"
        const val EXTRA_EXPANDED_SCI_MODE = "extra_expanded_sci"
        const val EXTRA_EXPANDED_ANGLE_MODE = "extra_expanded_angle"

        private const val MIN_OVERLAY_ALPHA = 0.30f
        private const val BACKSPACE_REPEAT_INITIAL_DELAY_MS = 380L
        private const val BACKSPACE_REPEAT_MS = 65L
    }
}
