package com.calc.pvt.overlay

import android.annotation.SuppressLint
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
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
import com.calc.pvt.core.HapticEngine
import com.calc.pvt.core.PreferencesStore
import com.calc.pvt.core.ScreenWakeHelper
import com.calc.pvt.core.UiUtils
import com.calc.pvt.databinding.OverlayFloatingCalculatorBinding
import com.calc.pvt.engine.AngleMode
import com.calc.pvt.engine.BrandSignatureHelper
import com.calc.pvt.engine.CalculatorEngine
import com.calc.pvt.engine.EvalResult
import com.calc.pvt.engine.ExpressionEditor
import com.calc.pvt.engine.NumberFormatter
import com.calc.pvt.engine.ResponsiveMetricsCalculator
import com.calc.pvt.history.HistoryRepository
import com.calc.pvt.security.InternalVaultCodec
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
    private var lastPreviewRawResult: String = ""
    private var activeDraftHistoryId: String? = null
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
    private var cachedUsableWidthPx = 0
    private var cachedUsableHeightPx = 0

    private var lastCornerBasicDp = -1f
    private var lastCornerSciDp = -1f
    private var lastCornerSciToggleDp = -1f
    private var lastSciToggleActive: Boolean? = null
    private var lastSliderThumbSizePx = -1
    private var lastLayoutMetrics: OverlayLayoutMetrics? = null

    private var isBackspaceHeld = false
    private var touchSlopPx = 8

    private var colorTextPrimary = 0
    private var colorTextSecondary = 0
    private var colorTextLastCalc = 0
    private var colorHeaderIconSoft = 0
    private var colorBackspaceNormal = 0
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

    private val autoSaveRunnable = Runnable {
        flushPendingAutoSaveDraft()
    }

    private val scrollExprToEndRunnable = Runnable {
        if (isOverlayAttached && ::binding.isInitialized) {
            binding.hsvOverlayExpr.fullScroll(View.FOCUS_RIGHT)
        }
    }

    private val prefChangeListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (!isOverlayAttached || !::layoutParams.isInitialized) return@OnSharedPreferenceChangeListener
        when (key) {
            PreferencesStore.KEY_KEEP_SCREEN_ON -> {
                ScreenWakeHelper.applyToOverlayParams(layoutParams, prefs.keepScreenOn)
                safeUpdateWindowLayout()
            }
            PreferencesStore.KEY_INDIAN_GROUPING, PreferencesStore.KEY_DECIMAL_PRECISION -> {
                renderLastCalcBanner()
                renderExpressionAndPreview(
                    evaluatePreview = rawExpression.isNotEmpty() && !isSignatureShown && !isErrorPreview
                )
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
        refreshCachedScreenSize()

        binding = OverlayFloatingCalculatorBinding.inflate(LayoutInflater.from(themedContext))
        angleMode = if (prefs.defaultAngleMode == PreferencesStore.ANGLE_RAD) {
            AngleMode.RAD
        } else {
            AngleMode.DEG
        }

        initWindowParams()
        prefs.registerChangeListener(prefChangeListener)
        collectKeyGroups()
        setupTopBarAndSlider()
        setupMoveAndResizeHandles()
        setupUtilityAndKeypad(themedContext)
        updateAngleAndInvUi()
        updateSciTrayVisibility()
        renderLastCalcBanner()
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
            var sizeChanged = false
            if (!initialExpr.isNullOrEmpty()) {
                rawExpression = initialExpr
                justCommittedResult = false
                isSignatureShown = false
                isErrorPreview = false
            }
            if (initialSci && !isScientificMode) {
                isScientificMode = true
                currentHeightPx += FloatingOverlayBoundsCalculator.scientificHeightDeltaPx(
                    resources.displayMetrics.density,
                    currentWidthPx
                )
                sizeChanged = true
            }
            updateSciTrayVisibility()
            renderLastCalcBanner()
            ScreenWakeHelper.applyToOverlayParams(layoutParams, prefs.keepScreenOn)
            if (sizeChanged) {
                applyBoundsAndScale()
                safeUpdateWindowLayout()
            } else {
                lastLayoutMetrics?.let { metrics ->
                    applyKeyBackgroundsIfChanged(
                        metrics.keyCornerRadiusDp,
                        metrics.sciCornerRadiusDp,
                        metrics.sciToggleCornerRadiusDp
                    )
                }
            }
            renderExpressionAndPreview(evaluatePreview = rawExpression.isNotEmpty())
        }
        return START_NOT_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (!::binding.isInitialized || !isOverlayAttached) return
        refreshCachedScreenSize()
        ScreenWakeHelper.applyToOverlayParams(layoutParams, prefs.keepScreenOn)
        applyBoundsAndScale()
        safeUpdateWindowLayout()
    }

    override fun onDestroy() {
        flushPendingAutoSaveDraft()
        cancelBackspaceRepeat()
        mainHandler.removeCallbacksAndMessages(null)
        if (::prefs.isInitialized) {
            prefs.unregisterChangeListener(prefChangeListener)
        }
        releaseViewListeners()
        detachOverlayView()
        super.onDestroy()
    }

    private fun cacheColors(ctx: Context) {
        colorTextPrimary = ContextCompat.getColor(ctx, R.color.text_primary)
        colorTextSecondary = ContextCompat.getColor(ctx, R.color.text_secondary)
        colorTextLastCalc = ContextCompat.getColor(ctx, R.color.text_last_calc)
        colorHeaderIconSoft = ContextCompat.getColor(ctx, R.color.header_icon_soft)
        colorBackspaceNormal = ContextCompat.getColor(ctx, R.color.backspace_normal)
        colorAccentEquals = ContextCompat.getColor(ctx, R.color.accent_equals)
        colorDangerCrimson = ContextCompat.getColor(ctx, R.color.danger_crimson)
        colorCanvasObsidian = ContextCompat.getColor(ctx, R.color.canvas_obsidian)
    }

    private fun initWindowParams() {
        val (screenW, screenH) = getCachedOrQueryScreenSizePx()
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
            ScreenWakeHelper.applyToOverlayParams(this, prefs.keepScreenOn)
        }
    }

    private fun collectKeyGroups() {
        numberKeys = listOf(
            binding.btnOv7, binding.btnOv8, binding.btnOv9,
            binding.btnOv4, binding.btnOv5, binding.btnOv6,
            binding.btnOv1, binding.btnOv2, binding.btnOv3,
            binding.btnOv0, binding.btnOvDot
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
        var lastOpacityHapticStep = initialPct / 5

        binding.seekOverlayOpacity.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val pct = (30 + progress).coerceIn(30, 100)
                val alphaVal = pct / 100f
                binding.tvOverlayOpacityPct.text = "${pct}%"
                layoutParams.alpha = alphaVal
                if (fromUser) {
                    val step = pct / 5
                    if (step != lastOpacityHapticStep) {
                        lastOpacityHapticStep = step
                        seekBar?.let { HapticEngine.tick(it) }
                    }
                }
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

        attachOverlayTouchHaptic(binding.btnOverlaySciToggle, HapticEngine.HapticAction.OPERATOR)
        binding.btnOverlaySciToggle.setOnClickListener {
            toggleScientificMode()
        }

        attachOverlayTouchHaptic(binding.btnOverlayExpand, HapticEngine.HapticAction.OPERATOR)
        binding.btnOverlayExpand.setOnClickListener {
            expandToMainApp()
        }

        attachOverlayTouchHaptic(binding.btnOverlayClose, HapticEngine.HapticAction.OPERATOR)
        binding.btnOverlayClose.setOnClickListener {
            stopSelf()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupMoveAndResizeHandles() {
        var dragStartX = 0
        var dragStartY = 0
        var touchStartRawX = 0f
        var touchStartRawY = 0f

        binding.overlayTopDragZone.setOnTouchListener { _, event ->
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
                    val (screenW, screenH) = getCachedOrQueryScreenSizePx()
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
                    HapticEngine.action(view)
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
                    if (applyBoundsAndScale(force = false)) {
                        safeUpdateWindowLayout()
                    }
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
    private fun attachOverlayTouchHaptic(view: View, action: HapticEngine.HapticAction) {
        view.setOnTouchListener { v, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN && v.isEnabled) {
                HapticEngine.dispatch(v, action)
            }
            false
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupUtilityAndKeypad(themedContext: Context) {
        attachOverlayTouchHaptic(binding.tvOverlayAngleBadge, HapticEngine.HapticAction.OPERATOR)
        binding.tvOverlayAngleBadge.setOnClickListener {
            toggleAngleMode()
        }

        binding.btnOverlayCopy.setOnClickListener {
            copyResult(themedContext)
        }

        binding.btnOverlayBackspace.setImageDrawable(
            BackspaceKeyDrawable(
                normalColor = colorBackspaceNormal,
                pressedColor = colorAccentEquals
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
                    HapticEngine.clearDelete(view)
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
            attachOverlayTouchHaptic(view, HapticEngine.HapticAction.DIGIT)
            view.setOnClickListener {
                rawExpression = ExpressionEditor.appendDigit(rawExpression, digit, justCommittedResult)
                justCommittedResult = false
                isSignatureShown = false
                renderExpressionAndPreview(evaluatePreview = true)
            }
        }

        attachOverlayTouchHaptic(binding.btnOvDot, HapticEngine.HapticAction.DIGIT)
        binding.btnOvDot.setOnClickListener {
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
            attachOverlayTouchHaptic(view, HapticEngine.HapticAction.OPERATOR)
            view.setOnClickListener {
                rawExpression = ExpressionEditor.appendOperator(rawExpression, op)
                justCommittedResult = false
                isSignatureShown = false
                renderExpressionAndPreview(evaluatePreview = true)
            }
        }

        attachOverlayTouchHaptic(binding.btnOvPercent, HapticEngine.HapticAction.OPERATOR)
        binding.btnOvPercent.setOnClickListener {
            rawExpression = ExpressionEditor.appendPercent(rawExpression)
            justCommittedResult = false
            isSignatureShown = false
            renderExpressionAndPreview(evaluatePreview = true)
        }

        attachOverlayTouchHaptic(binding.btnOvAc, HapticEngine.HapticAction.CLEAR_DELETE)
        binding.btnOvAc.setOnClickListener {
            flushPendingAutoSaveDraft()
            activeDraftHistoryId = null
            rawExpression = ""
            lastPreviewText = ""
            lastPreviewRawResult = ""
            isErrorPreview = false
            isSignatureShown = false
            justCommittedResult = false
            renderExpressionAndPreview(evaluatePreview = false)
        }

        attachOverlayTouchHaptic(binding.btnOvSciKey, HapticEngine.HapticAction.OPERATOR)
        binding.btnOvSciKey.setOnClickListener {
            toggleScientificMode()
        }

        attachOverlayTouchHaptic(binding.btnOvEquals, HapticEngine.HapticAction.CONFIRM)
        binding.btnOvEquals.setOnClickListener {
            onEqualsPressed()
        }

        // Scientific 3-row listeners
        attachOverlayTouchHaptic(binding.btnOvDegRad, HapticEngine.HapticAction.OPERATOR)
        binding.btnOvDegRad.setOnClickListener {
            toggleAngleMode()
        }
        attachOverlayTouchHaptic(binding.btnOvInv, HapticEngine.HapticAction.OPERATOR)
        binding.btnOvInv.setOnClickListener {
            isInvMode = !isInvMode
            updateAngleAndInvUi()
        }
        attachOverlayTouchHaptic(binding.btnOvSin, HapticEngine.HapticAction.OPERATOR)
        binding.btnOvSin.setOnClickListener {
            appendSciFn(if (isInvMode) "asin(" else "sin(")
        }
        attachOverlayTouchHaptic(binding.btnOvCos, HapticEngine.HapticAction.OPERATOR)
        binding.btnOvCos.setOnClickListener {
            appendSciFn(if (isInvMode) "acos(" else "cos(")
        }
        attachOverlayTouchHaptic(binding.btnOvTan, HapticEngine.HapticAction.OPERATOR)
        binding.btnOvTan.setOnClickListener {
            appendSciFn(if (isInvMode) "atan(" else "tan(")
        }
        attachOverlayTouchHaptic(binding.btnOvLn, HapticEngine.HapticAction.OPERATOR)
        binding.btnOvLn.setOnClickListener {
            appendSciFn(if (isInvMode) "e^(" else "ln(")
        }
        attachOverlayTouchHaptic(binding.btnOvLog, HapticEngine.HapticAction.OPERATOR)
        binding.btnOvLog.setOnClickListener {
            appendSciFn(if (isInvMode) "10^(" else "log(")
        }
        attachOverlayTouchHaptic(binding.btnOvRecip, HapticEngine.HapticAction.OPERATOR)
        binding.btnOvRecip.setOnClickListener {
            appendSciFn(if (isInvMode) "abs(" else "inv(")
        }
        attachOverlayTouchHaptic(binding.btnOvPow2, HapticEngine.HapticAction.OPERATOR)
        binding.btnOvPow2.setOnClickListener {
            appendPostfix(if (isInvMode) "³" else "²")
        }
        attachOverlayTouchHaptic(binding.btnOvSqrt, HapticEngine.HapticAction.OPERATOR)
        binding.btnOvSqrt.setOnClickListener {
            appendSciFn(if (isInvMode) "∛(" else "√(")
        }
        attachOverlayTouchHaptic(binding.btnOvLParen, HapticEngine.HapticAction.OPERATOR)
        binding.btnOvLParen.setOnClickListener {
            rawExpression = ExpressionEditor.appendOpenParen(rawExpression, justCommittedResult)
            justCommittedResult = false
            isSignatureShown = false
            renderExpressionAndPreview(evaluatePreview = true)
        }
        attachOverlayTouchHaptic(binding.btnOvRParen, HapticEngine.HapticAction.OPERATOR)
        binding.btnOvRParen.setOnClickListener {
            rawExpression = ExpressionEditor.appendCloseParen(rawExpression)
            justCommittedResult = false
            isSignatureShown = false
            renderExpressionAndPreview(evaluatePreview = true)
        }
        attachOverlayTouchHaptic(binding.btnOvPowY, HapticEngine.HapticAction.OPERATOR)
        binding.btnOvPowY.setOnClickListener {
            rawExpression = ExpressionEditor.appendPowerY(rawExpression)
            justCommittedResult = false
            isSignatureShown = false
            renderExpressionAndPreview(evaluatePreview = true)
        }
        attachOverlayTouchHaptic(binding.btnOvPi, HapticEngine.HapticAction.OPERATOR)
        binding.btnOvPi.setOnClickListener {
            rawExpression = ExpressionEditor.appendConstant(rawExpression, "π", justCommittedResult)
            justCommittedResult = false
            isSignatureShown = false
            renderExpressionAndPreview(evaluatePreview = true)
        }
        attachOverlayTouchHaptic(binding.btnOvEuler, HapticEngine.HapticAction.OPERATOR)
        binding.btnOvEuler.setOnClickListener {
            rawExpression = ExpressionEditor.appendConstant(rawExpression, "e", justCommittedResult)
            justCommittedResult = false
            isSignatureShown = false
            renderExpressionAndPreview(evaluatePreview = true)
        }
        attachOverlayTouchHaptic(binding.btnOvFact, HapticEngine.HapticAction.OPERATOR)
        binding.btnOvFact.setOnClickListener {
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
        val deltaH = FloatingOverlayBoundsCalculator.scientificHeightDeltaPx(
            resources.displayMetrics.density,
            currentWidthPx
        )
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
        binding.tvOverlayAngleBadge.visibility = if (isScientificMode) View.GONE else View.VISIBLE
        binding.btnOverlaySciToggle.setTextColor(
            if (isScientificMode) colorTextPrimary else colorHeaderIconSoft
        )
        binding.btnOvSciKey.setTextColor(
            if (isScientificMode) colorAccentEquals else colorTextPrimary
        )
        lastLayoutMetrics?.let { metrics ->
            applySciToggleBackgroundIfChanged(metrics.sciToggleCornerRadiusDp)
        }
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
            HapticEngine.clearDelete(binding.btnOverlayBackspace)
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
        mainHandler.removeCallbacks(autoSaveRunnable)

        when (val sig = BrandSignatureHelper.checkOnEquals(rawExpression, isCleanInput = !justCommittedResult)) {
            is BrandSignatureHelper.CheckResult.SignatureMatch -> {
                isSignatureShown = true
                isErrorPreview = false
                lastPreviewText = sig.message
                lastPreviewRawResult = ""
                activeDraftHistoryId = null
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
                historyRepository.finalizeCalculation(
                    draftId = activeDraftHistoryId,
                    expression = rawExpression,
                    formattedResult = formatted,
                    rawResult = canonical,
                    isSignature = false,
                    isError = false
                )
                activeDraftHistoryId = null
                renderLastCalcBanner()
                rawExpression = canonical
                justCommittedResult = true
                isSignatureShown = false
                isErrorPreview = false
                lastPreviewText = ""
                lastPreviewRawResult = ""
                renderExpressionAndPreview(evaluatePreview = false)
            }
            is EvalResult.Error -> {
                HapticEngine.reject(binding.btnOvEquals)
                isSignatureShown = false
                isErrorPreview = true
                lastPreviewText = res.message
                lastPreviewRawResult = ""
                binding.tvOverlayPreview.text = res.message
                binding.tvOverlayPreview.setTextColor(colorDangerCrimson)
            }
            EvalResult.Empty -> {
                isErrorPreview = false
                lastPreviewText = ""
                lastPreviewRawResult = ""
                binding.tvOverlayPreview.text = ""
            }
        }
    }

    private fun renderExpressionAndPreview(evaluatePreview: Boolean) {
        val shownExpr = if (rawExpression.isEmpty()) {
            ""
        } else {
            NumberFormatter.formatExpressionNumbers(rawExpression, prefs.indianGrouping)
        }
        binding.tvOverlayExpr.text = shownExpr
        lastLayoutMetrics?.let { applyOverlaySteppedExprSize(shownExpr, it) }
        mainHandler.removeCallbacks(scrollExprToEndRunnable)
        mainHandler.post(scrollExprToEndRunnable)

        if (!evaluatePreview) {
            mainHandler.removeCallbacks(autoSaveRunnable)
            if (!isSignatureShown && !isErrorPreview) {
                if (rawExpression.isEmpty()) {
                    showIdlePrevOrEmpty()
                } else {
                    binding.tvOverlayPreview.text = lastPreviewText
                    binding.tvOverlayPreview.setTextColor(colorTextSecondary)
                }
            }
            return
        }

        if (rawExpression.isEmpty() || !hasOperationOrFunction(rawExpression)) {
            mainHandler.removeCallbacks(autoSaveRunnable)
            lastPreviewText = ""
            lastPreviewRawResult = ""
            isErrorPreview = false
            if (justCommittedResult) {
                binding.tvOverlayPreview.text = ""
            } else {
                showIdlePrevOrEmpty()
            }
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
                lastPreviewRawResult = toCanonicalString(res.value)
                binding.tvOverlayPreview.text = formatted
                binding.tvOverlayPreview.setTextColor(colorTextSecondary)
                scheduleDebouncedAutoSave()
            }
            is EvalResult.Error -> {
                mainHandler.removeCallbacks(autoSaveRunnable)
                isErrorPreview = true
                lastPreviewText = res.message
                lastPreviewRawResult = ""
                binding.tvOverlayPreview.text = res.message
                binding.tvOverlayPreview.setTextColor(colorDangerCrimson)
            }
            EvalResult.Empty -> {
                mainHandler.removeCallbacks(autoSaveRunnable)
                isErrorPreview = false
                lastPreviewText = ""
                lastPreviewRawResult = ""
                binding.tvOverlayPreview.text = ""
            }
        }
    }

    private fun showIdlePrevOrEmpty() {
        renderLastCalcBanner()
        binding.tvOverlayPreview.text = ""
        binding.tvOverlayPreview.setTextColor(colorTextSecondary)
    }

    private fun renderLastCalcBanner() {
        val prevLabel = MainActivity.formatPrevResultLabel(prefs.lastCalcResult)
        if (prevLabel != null) {
            binding.tvOverlayLastCalc.text = prevLabel
            binding.tvOverlayLastCalc.setTextColor(colorTextLastCalc)
            binding.tvOverlayLastCalc.visibility = View.VISIBLE
        } else {
            binding.tvOverlayLastCalc.text = " "
            binding.tvOverlayLastCalc.visibility = View.INVISIBLE
        }
    }

    private fun applyOverlaySteppedExprSize(shownExpr: String, metrics: OverlayLayoutMetrics) {
        var targetSp = FloatingOverlayBoundsCalculator.steppedExpressionTextSp(shownExpr.length, metrics)
        binding.tvOverlayExpr.setTextSize(TypedValue.COMPLEX_UNIT_SP, targetSp)

        val containerW = binding.hsvOverlayExpr.width
        val availW = if (containerW > 0) {
            (containerW - binding.tvOverlayExpr.paddingLeft - binding.tvOverlayExpr.paddingRight).toFloat()
        } else {
            (metrics.widthPx - metrics.containerPadHPx * 2 - metrics.displayPaddingHPx * 2 - UiUtils.dpToPx(this, 6f))
                .coerceAtLeast(1)
                .toFloat()
        }
        if (availW > 0f && shownExpr.isNotEmpty()) {
            val paint = binding.tvOverlayExpr.paint
            while (targetSp > metrics.exprMinTextSp && paint.measureText(shownExpr) > availW) {
                targetSp = (targetSp - 1.5f).coerceAtLeast(metrics.exprMinTextSp)
                binding.tvOverlayExpr.setTextSize(TypedValue.COMPLEX_UNIT_SP, targetSp)
            }
        }
    }

    private fun hasOperationOrFunction(expr: String): Boolean {
        for (i in expr.indices) {
            val ch = expr[i]
            if (ch == '+' || ch == '×' || ch == '÷' || ch == '^' ||
                ch == '%' || ch == '!' || ch == '²' || ch == '³' ||
                ch == '(' || ch == ')' || ch == '|' || ch == 'π' ||
                ch == '√' || ch == '∛' || ch.isLetter()
            ) {
                return true
            }
            if ((ch == '−' || ch == '-') && i > 0) {
                return true
            }
        }
        return false
    }

    private fun shouldAutoSaveHistory(): Boolean {
        if (rawExpression.isBlank()) return false
        if (InternalVaultCodec.matchesSignatureTrigger(rawExpression)) return false
        if (!hasOperationOrFunction(rawExpression)) return false
        if (isSignatureShown || isErrorPreview) return false
        if (lastPreviewText.isBlank() || lastPreviewRawResult.isBlank()) return false
        return historyRepository.isValidForHistory(
            expression = rawExpression,
            formattedResult = lastPreviewText,
            rawResult = lastPreviewRawResult,
            isSignature = false,
            isError = false
        )
    }

    private fun scheduleDebouncedAutoSave() {
        mainHandler.removeCallbacks(autoSaveRunnable)
        if (shouldAutoSaveHistory()) {
            mainHandler.postDelayed(autoSaveRunnable, AUTO_SAVE_DEBOUNCE_MS)
        }
    }

    private fun flushPendingAutoSaveDraft() {
        mainHandler.removeCallbacks(autoSaveRunnable)
        if (!shouldAutoSaveHistory()) return
        val saved = historyRepository.upsertDraft(
            draftId = activeDraftHistoryId,
            expression = rawExpression,
            formattedResult = lastPreviewText,
            rawResult = lastPreviewRawResult
        )
        if (saved != null) {
            activeDraftHistoryId = saved.id
            prefs.lastCalcResult = saved.formattedResult
        }
    }

    private fun applyBoundsAndScale(force: Boolean = true): Boolean {
        val (screenW, screenH) = getCachedOrQueryScreenSizePx()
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

        if (!force && lastLayoutMetrics == metrics) {
            return false
        }
        lastLayoutMetrics = metrics

        layoutParams.width = currentWidthPx
        layoutParams.height = currentHeightPx
        layoutParams.x = currentX
        layoutParams.y = currentY

        // Outer padding, top drag pill & compact bottom padding
        binding.overlayContentColumn.setPadding(
            metrics.containerPadHPx,
            metrics.containerPadTopPx,
            metrics.containerPadHPx,
            metrics.containerPadBottomPx
        )
        binding.overlayBasicKeypad.setPadding(0, 0, 0, metrics.keypadPadBottomPx)

        binding.viewOverlayDragPill.layoutParams?.let { lp ->
            lp.width = metrics.dragPillWidthPx
            lp.height = metrics.dragPillHeightPx
            binding.viewOverlayDragPill.layoutParams = lp
        }

        // Top drag bar + proportional icons + scaled opacity slider
        binding.overlayTopDragBar.layoutParams?.let { lp ->
            lp.height = metrics.headerHeightPx
            binding.overlayTopDragBar.layoutParams = lp
        }
        binding.btnOverlaySciToggle.layoutParams?.let { lp ->
            lp.width = metrics.sciToggleWidthPx
            lp.height = metrics.sciToggleHeightPx
            binding.btnOverlaySciToggle.layoutParams = lp
        }
        binding.btnOverlaySciToggle.setTextSize(TypedValue.COMPLEX_UNIT_SP, metrics.sciToggleTextSp)
        binding.tvOverlayOpacityPct.setTextSize(TypedValue.COMPLEX_UNIT_SP, metrics.opacityTextSp)

        val topPad = ((metrics.headerIconSizePx - metrics.topBarIconVisualPx) / 2).coerceAtLeast(1)
        listOf(binding.btnOverlayExpand, binding.btnOverlayClose).forEach { btn ->
            btn.layoutParams?.let { lp ->
                lp.width = metrics.headerIconSizePx
                lp.height = metrics.headerIconSizePx
                btn.layoutParams = lp
            }
            btn.setPadding(topPad, topPad, topPad, topPad)
        }

        if (lastSliderThumbSizePx != metrics.sliderThumbSizePx) {
            lastSliderThumbSizePx = metrics.sliderThumbSizePx
            val thumb = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setSize(metrics.sliderThumbSizePx, metrics.sliderThumbSizePx)
                setColor(colorAccentEquals)
            }
            binding.seekOverlayOpacity.thumb = thumb
            binding.seekOverlayOpacity.minHeight = metrics.sliderTrackHeightPx
            binding.seekOverlayOpacity.maxHeight = metrics.sliderTrackHeightPx
        }

        binding.overlayDisplayBasin.setPadding(
            metrics.displayPaddingHPx,
            metrics.displayPaddingVPx,
            metrics.displayPaddingHPx,
            metrics.displayPaddingVPx
        )
        applyOverlaySteppedExprSize(binding.tvOverlayExpr.text?.toString().orEmpty(), metrics)
        binding.tvOverlayLastCalc.setTextSize(TypedValue.COMPLEX_UNIT_SP, metrics.lastCalcTextSp)
        binding.tvOverlayPreview.setTextSize(TypedValue.COMPLEX_UNIT_SP, metrics.previewTextSp)

        binding.overlayUtilityRow.layoutParams?.let { lp ->
            lp.height = metrics.utilityHeightPx
            binding.overlayUtilityRow.layoutParams = lp
        }
        binding.tvOverlayAngleBadge.layoutParams?.let { lp ->
            lp.height = metrics.angleBadgeHeightPx
            binding.tvOverlayAngleBadge.layoutParams = lp
        }
        binding.tvOverlayAngleBadge.setPadding(
            metrics.angleBadgePadHPx,
            0,
            metrics.angleBadgePadHPx,
            0
        )
        binding.tvOverlayAngleBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, metrics.angleBadgeTextSp)

        val copyPadH = ((metrics.copyBtnWidthPx - metrics.copyIconVisualPx) / 2).coerceAtLeast(1)
        val copyPadV = ((metrics.copyBtnHeightPx - metrics.copyIconVisualPx) / 2).coerceAtLeast(1)
        binding.btnOverlayCopy.layoutParams?.let { lp ->
            lp.width = metrics.copyBtnWidthPx
            lp.height = metrics.copyBtnHeightPx
            binding.btnOverlayCopy.layoutParams = lp
        }
        binding.btnOverlayCopy.setPadding(copyPadH, copyPadV, copyPadH, copyPadV)

        binding.btnOverlayBackspace.layoutParams?.let { lp ->
            lp.width = metrics.backspaceWidthPx
            lp.height = metrics.backspaceHeightPx
            binding.btnOverlayBackspace.layoutParams = lp
        }
        binding.btnOverlayBackspace.setPadding(
            metrics.backspacePadHPx,
            metrics.backspacePadVPx,
            metrics.backspacePadHPx,
            metrics.backspacePadVPx
        )

        val resizeEdgePad = UiUtils.dpToPx(this, 4f)
        val resizePadStart = (metrics.resizeTouchWidthPx - metrics.resizeIconVisualPx - resizeEdgePad)
            .coerceAtLeast(1)
        val resizePadTop = (metrics.resizeTouchHeightPx - metrics.resizeIconVisualPx - resizeEdgePad)
            .coerceAtLeast(1)
        binding.btnOverlayResize.layoutParams?.let { lp ->
            lp.width = metrics.resizeTouchWidthPx
            lp.height = metrics.resizeTouchHeightPx
            binding.btnOverlayResize.layoutParams = lp
        }
        binding.btnOverlayResize.setPadding(resizePadStart, resizePadTop, resizeEdgePad, resizeEdgePad)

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

        // Apply spacebar-style wide 0 width aligned flush with Columns 1 + 2
        val keypadRowW = (currentWidthPx - metrics.containerPadHPx * 2).coerceAtLeast(1)
        val wideZeroPx = ResponsiveMetricsCalculator.computeWideZeroGapOnlyWidthPx(keypadRowW, metrics.keyGapPx)
        (binding.btnOv0.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
            lp.width = wideZeroPx
            lp.weight = 0f
            lp.marginEnd = metrics.keyGapPx
            binding.btnOv0.layoutParams = lp
        }

        // Scale typography cleanly
        val sysScale = resources.configuration.fontScale.let {
            if (it.isFinite() && it > 0f) it else 1f
        }
        val funcScaleDivisor = (ResponsiveMetricsCalculator.clampFontScale(sysScale) / sysScale).coerceAtMost(1f)
        numberKeys.forEach { it.setTextSize(TypedValue.COMPLEX_UNIT_SP, metrics.basicTextSp) }
        functionKeys.forEach {
            it.setTextSize(
                TypedValue.COMPLEX_UNIT_SP,
                (metrics.basicTextSp - 1.5f * funcScaleDivisor).coerceAtLeast(11f * funcScaleDivisor)
            )
        }
        operatorKeys.forEach { it.setTextSize(TypedValue.COMPLEX_UNIT_SP, metrics.opTextSp) }
        binding.btnOvEquals.setTextSize(TypedValue.COMPLEX_UNIT_SP, metrics.opTextSp)
        sciKeys.forEach { it.setTextSize(TypedValue.COMPLEX_UNIT_SP, metrics.sciTextSp) }

        applyKeyBackgroundsIfChanged(
            metrics.keyCornerRadiusDp,
            metrics.sciCornerRadiusDp,
            metrics.sciToggleCornerRadiusDp
        )
        return true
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

    private fun applyKeyBackgroundsIfChanged(
        basicCornerDp: Float,
        sciCornerDp: Float,
        sciToggleCornerDp: Float
    ) {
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
        }
        applySciToggleBackgroundIfChanged(sciToggleCornerDp)
    }

    private fun applySciToggleBackgroundIfChanged(sciToggleCornerDp: Float) {
        if (lastSciToggleActive != isScientificMode || abs(sciToggleCornerDp - lastCornerSciToggleDp) >= 0.4f) {
            lastSciToggleActive = isScientificMode
            lastCornerSciToggleDp = sciToggleCornerDp
            binding.btnOverlaySciToggle.background = if (isScientificMode) {
                NeuDrawable.createOperatorKey(this, sciToggleCornerDp)
            } else {
                NeuDrawable.createFunctionKey(this, sciToggleCornerDp)
            }
        }
    }

    private fun expandToMainApp() {
        flushPendingAutoSaveDraft()
        activeDraftHistoryId = null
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
            HapticEngine.reject(binding.btnOverlayCopy)
            Toast.makeText(ctx.applicationContext, getString(R.string.msg_nothing_to_copy), Toast.LENGTH_SHORT).show()
            return
        }
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), valueToCopy))
        HapticEngine.confirm(binding.btnOverlayCopy)
        Toast.makeText(ctx.applicationContext, getString(R.string.msg_copied), Toast.LENGTH_SHORT).show()
    }

    private fun refreshCachedScreenSize() {
        val (w, h) = getUsableScreenSizePx()
        cachedUsableWidthPx = w
        cachedUsableHeightPx = h
    }

    private fun getCachedOrQueryScreenSizePx(): Pair<Int, Int> {
        return if (cachedUsableWidthPx > 0 && cachedUsableHeightPx > 0) {
            cachedUsableWidthPx to cachedUsableHeightPx
        } else {
            refreshCachedScreenSize()
            cachedUsableWidthPx to cachedUsableHeightPx
        }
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
        binding.overlayTopDragZone.setOnTouchListener(null)
        binding.btnOverlayResize.setOnTouchListener(null)
        binding.btnOverlayBackspace.setOnTouchListener(null)
        binding.btnOverlaySciToggle.setOnTouchListener(null)
        binding.btnOverlayExpand.setOnTouchListener(null)
        binding.btnOverlayClose.setOnTouchListener(null)
        binding.tvOverlayAngleBadge.setOnTouchListener(null)
        binding.btnOvEquals.setOnTouchListener(null)
        binding.btnOvEquals.setOnClickListener(null)
        binding.btnOverlaySciToggle.setOnClickListener(null)
        binding.btnOverlayExpand.setOnClickListener(null)
        binding.btnOverlayClose.setOnClickListener(null)
        binding.tvOverlayAngleBadge.setOnClickListener(null)
        binding.btnOverlayCopy.setOnClickListener(null)
        binding.btnOvAc.setOnClickListener(null)
        numberKeys.forEach {
            it.setOnTouchListener(null)
            it.setOnClickListener(null)
        }
        functionKeys.forEach {
            it.setOnTouchListener(null)
            it.setOnClickListener(null)
        }
        operatorKeys.forEach {
            it.setOnTouchListener(null)
            it.setOnClickListener(null)
        }
        sciKeys.forEach {
            it.setOnTouchListener(null)
            it.setOnClickListener(null)
        }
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
        private const val AUTO_SAVE_DEBOUNCE_MS = 700L
    }
}
