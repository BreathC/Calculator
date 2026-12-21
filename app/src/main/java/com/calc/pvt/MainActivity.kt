package com.calc.pvt

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.DragEvent
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import com.calc.pvt.core.HapticEngine
import com.calc.pvt.core.PreferencesStore
import com.calc.pvt.core.ScreenWakeHelper
import com.calc.pvt.core.UiUtils
import com.calc.pvt.databinding.ActivityMainBinding
import com.calc.pvt.engine.AngleMode
import com.calc.pvt.engine.BrandSignatureHelper
import com.calc.pvt.engine.CalculatorEngine
import com.calc.pvt.engine.EvalResult
import com.calc.pvt.engine.ExpressionEditor
import com.calc.pvt.engine.ExpressionHistoryStack
import com.calc.pvt.engine.ExpressionInputSanitizer
import com.calc.pvt.engine.HardwareKeyboardMapper
import com.calc.pvt.engine.MemoryStateMachine
import com.calc.pvt.engine.NumberFormatter
import com.calc.pvt.engine.ResponsiveMetrics
import com.calc.pvt.engine.ResponsiveMetricsCalculator
import com.calc.pvt.history.HistoryActivity
import com.calc.pvt.history.HistoryRepository
import com.calc.pvt.hub.ToolCategory
import com.calc.pvt.hub.ToolUsageTracker
import com.calc.pvt.hub.ToolsHubActivity
import com.calc.pvt.notes.NotesActivity
import com.calc.pvt.overlay.FloatingOverlayService
import com.calc.pvt.settings.SettingsActivity
import com.calc.pvt.security.InternalVaultCodec
import com.calc.pvt.ui.BackspaceKeyDrawable
import com.calc.pvt.ui.NeuDrawable
import com.calc.pvt.ui.ObsidianOverflowMenu
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Primary Calculator Activity with Unified 4-Tier Window-Bounds Responsive Engine,
 * dynamic WindowInsets handling, Portrait Scientific tray, w600dp-land wide layout,
 * and Predictive Back navigation.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: PreferencesStore
    private lateinit var historyRepository: HistoryRepository
    private lateinit var overflowMenu: ObsidianOverflowMenu

    private val historyLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { activityResult ->
        if (activityResult.resultCode != RESULT_OK) return@registerForActivityResult
        val data = activityResult.data ?: return@registerForActivityResult
        val selectedResult = data.getStringExtra(HistoryActivity.EXTRA_SELECTED_RESULT) ?: return@registerForActivityResult
        val selectedOp = data.getStringExtra(HistoryActivity.EXTRA_SELECTED_OPERATOR)
        injectHistorySelection(selectedResult, selectedOp)
    }

    private val overlayPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (Settings.canDrawOverlays(this)) {
            startFloatingOverlay()
        } else {
            showSnackbar("Overlay permission denied")
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val decelerateInterpolator = DecelerateInterpolator()

    private var rawExpression: String = ""
    private var lastPreviewText: String = ""
    private var lastPreviewRawResult: String = ""
    private var lastCalculationText: String = ""
    private var lastCalculationResultText: String = ""
    private var activeDraftHistoryId: String? = null
    private var previewColorMode: Int = PREVIEW_NORMAL
    private var isScientificMode: Boolean = false
    private var isInvMode: Boolean = false
    private var angleMode: AngleMode = AngleMode.DEG
    private var isSignatureShown: Boolean = false
    private var justCommittedResult: Boolean = false
    private var lastActionWasMemoryRecall: Boolean = false
    private var isWideLandscapeActive: Boolean = false

    private var isBackspaceHeld: Boolean = false
    private var isBackspaceTouchActive: Boolean = false

    private val undoHistoryStack = ExpressionHistoryStack()

    private var colorTextPrimary: Int = 0
    private var colorTextSecondary: Int = 0
    private var colorMemoryInactive: Int = 0
    private var colorMemoryDisabled: Int = 0
    private var colorUndoRedoEnabled: Int = 0
    private var colorUndoRedoDisabled: Int = 0
    private var colorBackspaceNormal: Int = 0
    private var colorAccentEquals: Int = 0
    private var colorDangerCrimson: Int = 0

    private var lastResponsiveMetrics: ResponsiveMetrics? = null
    private var lastWideZeroWidthPx: Int = -1
    private var lastAppliedUndoCornerDp: Float = -1f

    private lateinit var invInactiveDrawable: NeuDrawable
    private lateinit var invActiveDrawable: NeuDrawable
    private lateinit var degActiveDrawable: NeuDrawable
    private lateinit var radActiveDrawable: NeuDrawable

    private var lastMeasuredRootWidthPx: Int = -1
    private var lastMeasuredRootHeightPx: Int = -1
    private var lastAppliedUsableWidthPx: Int = -1
    private var lastAppliedUsableHeightPx: Int = -1
    private var lastAppliedSciMode: Boolean? = null
    private var lastAppliedFontScale: Float = -1f
    private var lastAppliedBasicCornerDp: Float = -1f
    private var lastAppliedSciCornerDp: Float = -1f

    private lateinit var numberKeys: List<AppCompatTextView>
    private lateinit var functionKeys: List<AppCompatTextView>
    private lateinit var operatorKeys: List<AppCompatTextView>
    private lateinit var standardSciKeys: List<AppCompatTextView>
    private lateinit var allSciKeys: List<AppCompatTextView>
    private lateinit var memoryPillViews: List<AppCompatTextView>

    private val scientificBackCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            if (isScientificMode && !isWideLandscapeActive) {
                setScientificMode(enabled = false, animate = true)
            }
        }
    }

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

    private val hideSnackbarRunnable = Runnable {
        val snackbar = binding.tvSnackbar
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
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = PreferencesStore.getInstance(this)
        ScreenWakeHelper.apply(this)
        prefs.normalizeLegacyMemoryState()
        historyRepository = HistoryRepository.getInstance(this)
        onBackPressedDispatcher.addCallback(this, scientificBackCallback)

        cacheThemeColors()
        collectKeyGroups()
        restoreState(savedInstanceState)
        if (savedInstanceState == null) {
            applyExpandedOverlayIntent(intent)
            handleLauncherShortcutIntent(intent)
        }
        setupTopBar()
        setupDisplayDragAndDrop()
        setupUtilityAndMemoryBar()
        setupKeypadListeners()
        setupScientificKeypadListeners()
        setupResponsiveListeners()

        updateMemoryButtonsState()
        updateUndoRedoButtonsState()
        renderLastCalculationBanner()
        applyResponsiveWindowMetrics(force = true)
        applyScientificTrayState(animate = false)
        updateInvModeUi()
        updateAngleModeUi()
        renderExpressionAndPreview(
            evaluatePreview = savedInstanceState == null ||
                (previewColorMode == PREVIEW_NORMAL && !isSignatureShown)
        )
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (applyExpandedOverlayIntent(intent)) {
            applyScientificTrayState(animate = false)
            updateAngleModeUi()
            renderExpressionAndPreview(evaluatePreview = rawExpression.isNotEmpty())
        }
        handleLauncherShortcutIntent(intent)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (event != null && handleHardwareKeyEvent(event)) {
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onResume() {
        super.onResume()
        ScreenWakeHelper.apply(this)
        applyResponsiveWindowMetrics(force = true)
        updateMemoryButtonsState()
        if (historyRepository.size() == 0 && lastCalculationText.isNotEmpty()) {
            lastCalculationText = ""
            lastCalculationResultText = ""
            renderLastCalculationBanner()
        } else if (historyRepository.size() > 0) {
            loadLastCalculationFromHistory()
            renderLastCalculationBanner()
        }
        renderExpressionAndPreview(evaluatePreview = !isSignatureShown && previewColorMode != PREVIEW_ERROR)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyResponsiveWindowMetrics(force = true)
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        applyResponsiveWindowMetrics(force = true)
    }

    override fun onPause() {
        flushPendingAutoSaveDraft()
        cancelBackspaceRepeat()
        overflowMenu.dismiss()
        mainHandler.removeCallbacks(hideSnackbarRunnable)
        binding.tvSnackbar.animate().cancel()
        binding.tvSnackbar.visibility = View.GONE
        super.onPause()
    }

    override fun onStop() {
        flushPendingAutoSaveDraft()
        super.onStop()
    }

    override fun onDestroy() {
        cancelBackspaceRepeat()
        mainHandler.removeCallbacks(autoSaveRunnable)
        mainHandler.removeCallbacksAndMessages(null)
        overflowMenu.dismiss()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_EXPRESSION, rawExpression)
        outState.putString(STATE_PREVIEW_TEXT, lastPreviewText)
        outState.putString(STATE_PREVIEW_RAW_RESULT, lastPreviewRawResult)
        outState.putString(STATE_LAST_CALC_TEXT, lastCalculationText)
        outState.putString(STATE_LAST_CALC_RESULT, lastCalculationResultText)
        outState.putString(STATE_ACTIVE_DRAFT_ID, activeDraftHistoryId)
        outState.putInt(STATE_PREVIEW_MODE, previewColorMode)
        outState.putBoolean(STATE_SCI_MODE, isScientificMode)
        outState.putBoolean(STATE_INV_MODE, isInvMode)
        outState.putString(STATE_ANGLE_MODE, angleMode.name)
        outState.putBoolean(STATE_SIGNATURE_SHOWN, isSignatureShown)
        outState.putBoolean(STATE_JUST_COMMITTED, justCommittedResult)
        outState.putBoolean(STATE_LAST_ACTION_WAS_MR, lastActionWasMemoryRecall)
        outState.putStringArrayList(STATE_UNDO_EXPRS, ArrayList(undoHistoryStack.exportUndoExpressions()))
        outState.putBooleanArray(STATE_UNDO_COMMITS, undoHistoryStack.exportUndoCommitted())
        outState.putStringArrayList(STATE_REDO_EXPRS, ArrayList(undoHistoryStack.exportRedoExpressions()))
        outState.putBooleanArray(STATE_REDO_COMMITS, undoHistoryStack.exportRedoCommitted())
    }

    private fun cacheThemeColors() {
        colorTextPrimary = ContextCompat.getColor(this, R.color.text_primary)
        colorTextSecondary = ContextCompat.getColor(this, R.color.text_secondary)
        colorMemoryInactive = ContextCompat.getColor(this, R.color.memory_text_inactive)
        colorMemoryDisabled = ContextCompat.getColor(this, R.color.memory_text_disabled)
        colorUndoRedoEnabled = ContextCompat.getColor(this, R.color.undo_redo_enabled)
        colorUndoRedoDisabled = ContextCompat.getColor(this, R.color.undo_redo_disabled)
        colorBackspaceNormal = ContextCompat.getColor(this, R.color.backspace_normal)
        colorAccentEquals = ContextCompat.getColor(this, R.color.accent_equals)
        colorDangerCrimson = ContextCompat.getColor(this, R.color.danger_crimson)
    }

    private fun collectKeyGroups() {
        numberKeys = listOf(
            binding.btn7, binding.btn8, binding.btn9,
            binding.btn4, binding.btn5, binding.btn6,
            binding.btn1, binding.btn2, binding.btn3,
            binding.btn0, binding.btnDot
        )
        functionKeys = listOf(binding.btnAc, binding.btnSciToggle, binding.btnPercent)
        operatorKeys = listOf(binding.btnDiv, binding.btnMul, binding.btnSub, binding.btnAdd)
        standardSciKeys = listOf(
            binding.btnSin, binding.btnCos, binding.btnTan,
            binding.btnLn, binding.btnLog, binding.btnReciprocal,
            binding.btnPow2, binding.btnSqrt,
            binding.btnLParen, binding.btnRParen, binding.btnPowY,
            binding.btnPi, binding.btnEuler, binding.btnFactorial
        )
        allSciKeys = standardSciKeys + listOf(binding.btnDegRad, binding.btnInv)
        memoryPillViews = listOf(binding.btnMc, binding.btnMr, binding.btnMPlus, binding.btnMMinus)
    }

    private fun restoreState(savedInstanceState: Bundle?) {
        if (savedInstanceState == null) {
            angleMode = if (prefs.defaultAngleMode == PreferencesStore.ANGLE_RAD) {
                AngleMode.RAD
            } else {
                AngleMode.DEG
            }
            loadLastCalculationFromHistory()
            return
        }

        rawExpression = savedInstanceState.getString(STATE_EXPRESSION, "")
        lastPreviewText = savedInstanceState.getString(STATE_PREVIEW_TEXT, "")
        lastPreviewRawResult = savedInstanceState.getString(STATE_PREVIEW_RAW_RESULT, "")
        lastCalculationText = savedInstanceState.getString(STATE_LAST_CALC_TEXT, "")
        lastCalculationResultText = savedInstanceState.getString(STATE_LAST_CALC_RESULT, "")
        activeDraftHistoryId = savedInstanceState.getString(STATE_ACTIVE_DRAFT_ID, null)
        previewColorMode = savedInstanceState.getInt(STATE_PREVIEW_MODE, PREVIEW_NORMAL)
        isScientificMode = savedInstanceState.getBoolean(STATE_SCI_MODE, false)
        isInvMode = savedInstanceState.getBoolean(STATE_INV_MODE, false)
        angleMode = try {
            AngleMode.valueOf(savedInstanceState.getString(STATE_ANGLE_MODE, AngleMode.DEG.name))
        } catch (_: IllegalArgumentException) {
            AngleMode.DEG
        }
        isSignatureShown = savedInstanceState.getBoolean(STATE_SIGNATURE_SHOWN, false)
        justCommittedResult = savedInstanceState.getBoolean(STATE_JUST_COMMITTED, false)
        lastActionWasMemoryRecall = savedInstanceState.getBoolean(STATE_LAST_ACTION_WAS_MR, false)
        undoHistoryStack.restore(
            undoExpressions = savedInstanceState.getStringArrayList(STATE_UNDO_EXPRS).orEmpty(),
            undoCommitted = savedInstanceState.getBooleanArray(STATE_UNDO_COMMITS),
            redoExpressions = savedInstanceState.getStringArrayList(STATE_REDO_EXPRS).orEmpty(),
            redoCommitted = savedInstanceState.getBooleanArray(STATE_REDO_COMMITS)
        )
    }

    private fun setupResponsiveListeners() {
        UiUtils.applySystemBarInsets(binding.rootCanvas) { _, _, _, _ ->
            applyResponsiveWindowMetrics(force = true)
        }

        binding.rootCanvas.addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
            val w = right - left
            val h = bottom - top
            if (w <= 0 || h <= 0) return@addOnLayoutChangeListener
            if (abs(w - lastMeasuredRootWidthPx) >= LAYOUT_DELTA_THRESHOLD_PX ||
                abs(h - lastMeasuredRootHeightPx) >= LAYOUT_DELTA_THRESHOLD_PX
            ) {
                lastMeasuredRootWidthPx = w
                lastMeasuredRootHeightPx = h
                applyResponsiveWindowMetrics(force = false)
            }
        }

        binding.basicKeypad.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            val newW = right - left
            val oldW = oldRight - oldLeft
            if (newW > 0 && newW != oldW) {
                lastResponsiveMetrics?.let { applyWideZeroWidth(it, forceUpdate = true) }
            }
        }
    }

    private fun applyResponsiveWindowMetrics(force: Boolean = false) {
        val root = binding.rootCanvas
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val systemFontScale = resources.configuration.fontScale

        val usableWidthPx: Int
        val usableHeightPx: Int
        if (root.width > 0 && root.height > 0) {
            usableWidthPx = (root.width - root.paddingLeft - root.paddingRight).coerceAtLeast(1)
            usableHeightPx = (root.height - root.paddingTop - root.paddingBottom).coerceAtLeast(1)
        } else {
            usableWidthPx = (resources.configuration.screenWidthDp * density).toInt().coerceAtLeast(1)
            usableHeightPx = (resources.configuration.screenHeightDp * density).toInt().coerceAtLeast(1)
        }

        if (!force &&
            abs(usableWidthPx - lastAppliedUsableWidthPx) < LAYOUT_DELTA_THRESHOLD_PX &&
            abs(usableHeightPx - lastAppliedUsableHeightPx) < LAYOUT_DELTA_THRESHOLD_PX &&
            lastAppliedSciMode == isScientificMode &&
            lastAppliedFontScale == systemFontScale
        ) {
            return
        }

        lastAppliedUsableWidthPx = usableWidthPx
        lastAppliedUsableHeightPx = usableHeightPx
        lastAppliedSciMode = isScientificMode
        lastAppliedFontScale = systemFontScale

        val metrics = ResponsiveMetricsCalculator.calculate(
            usableWidthDp = usableWidthPx / density,
            usableHeightDp = usableHeightPx / density,
            isScientificExpanded = isScientificMode,
            systemFontScale = systemFontScale
        )

        applyMetricsToViews(metrics)
    }

    private fun applyMetricsToViews(metrics: ResponsiveMetrics) {
        lastResponsiveMetrics = metrics
        val sidePanel = binding.sciWidePanel
        isWideLandscapeActive = sidePanel != null && metrics.wideLandscapeAllowed
        sidePanel?.visibility = if (metrics.wideLandscapeAllowed) View.VISIBLE else View.GONE
        updateScientificBackCallbackState()

        val padH = UiUtils.dpToPx(this, metrics.containerPaddingHDp)
        val padBottom = UiUtils.dpToPx(this, metrics.containerPaddingBottomDp)
        binding.mainVerticalLayout.setPadding(padH, 0, padH, padBottom)

        // Top Bar (top-left Undo/Redo pill aligned with display basin + right-aligned Tools & 3-dot)
        val topBarH = UiUtils.dpToPx(this, metrics.topBarHeightDp)
        binding.topActionBar.layoutParams = binding.topActionBar.layoutParams.apply { height = topBarH }
        val dispMarginH = UiUtils.dpToPx(this, metrics.displayMarginHDp)
        val undoPillH = UiUtils.dpToPx(this, metrics.undoRedoPillHeightDp)
        val undoBtnW = UiUtils.dpToPx(this, metrics.undoRedoButtonWidthDp)
        val undoIconPx = UiUtils.dpToPx(this, metrics.undoRedoIconSizeDp)
        val undoPillPadPx = UiUtils.dpToPx(this, 2f)
        val undoInnerH = (undoPillH - undoPillPadPx * 2).coerceAtLeast(1)
        val undoPadH = ((undoBtnW - undoIconPx) / 2).coerceAtLeast(1)
        val undoPadV = ((undoInnerH - undoIconPx) / 2).coerceAtLeast(1)
        val undoDividerH = UiUtils.dpToPx(this, if (metrics.undoRedoPillHeightDp >= 35f) 14f else 12f)
        if (lastAppliedUndoCornerDp != metrics.undoRedoCornerRadiusDp) {
            lastAppliedUndoCornerDp = metrics.undoRedoCornerRadiusDp
            binding.headerUndoRedoPill.setBackgroundResource(
                if (metrics.undoRedoCornerRadiusDp >= 17f) R.drawable.bg_undo_redo_pill
                else R.drawable.bg_undo_redo_pill_compact
            )
        }
        (binding.headerUndoRedoPill.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
            lp.height = undoPillH
            lp.marginStart = dispMarginH
            binding.headerUndoRedoPill.layoutParams = lp
        }
        binding.headerUndoRedoPill.setPadding(undoPillPadPx, undoPillPadPx, undoPillPadPx, undoPillPadPx)
        listOf(binding.btnUndo, binding.btnRedo).forEach { btn ->
            (btn.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                lp.width = undoBtnW
                btn.layoutParams = lp
            }
            btn.setPadding(undoPadH, undoPadV, undoPadH, undoPadV)
        }
        (binding.dividerUndoRedo.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
            lp.height = undoDividerH
            binding.dividerUndoRedo.layoutParams = lp
        }
        val topIconPadV = UiUtils.dpToPx(this, metrics.topBarIconPaddingDp)
        val topTouchW = UiUtils.dpToPx(this, metrics.topBarButtonWidthDp)
        val topGlyphPx = (topBarH - topIconPadV * 2).coerceAtLeast(1)
        val topIconPadH = ((topTouchW - topGlyphPx) / 2).coerceAtLeast(1)
        val topIconGap = UiUtils.dpToPx(this, metrics.topBarButtonGapDp)
        (binding.btnToolsHub.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
            lp.width = topTouchW
            lp.height = topBarH
            lp.marginEnd = topIconGap
            binding.btnToolsHub.layoutParams = lp
        }
        binding.btnToolsHub.setPadding(topIconPadH, topIconPadV, topIconPadH, topIconPadV)
        (binding.btnOverflowMenu.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
            lp.width = topTouchW
            lp.height = topBarH
            lp.marginEnd = 0
            binding.btnOverflowMenu.layoutParams = lp
        }
        binding.btnOverflowMenu.setPadding(topIconPadH, topIconPadV, topIconPadH, topIconPadV)

        // Display Basin (tightened outer horizontal margin & inner padding, top-right Prev anchor)
        binding.displayBasin.minimumHeight = UiUtils.dpToPx(this, metrics.displayMinHeightDp)
        (binding.displayBasin.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
            lp.weight = metrics.displayWeight
            lp.marginStart = dispMarginH
            lp.marginEnd = dispMarginH
            binding.displayBasin.layoutParams = lp
        }
        val dispPadH = UiUtils.dpToPx(this, metrics.displayPadHDp)
        val dispPadV = UiUtils.dpToPx(this, metrics.displayPadVDp)
        binding.displayBasin.setPadding(dispPadH, dispPadV, dispPadH, dispPadV)

        binding.tvLastCalculation.includeFontPadding = false
        binding.tvLastCalculation.setTextSize(TypedValue.COMPLEX_UNIT_SP, metrics.lastCalcTextSp)
        (binding.tvLastCalculation.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
            lp.bottomMargin = UiUtils.dpToPx(this, metrics.lastCalcMarginBottomDp)
            binding.tvLastCalculation.layoutParams = lp
        }

        binding.tvExpression.includeFontPadding = false
        applyDynamicExpressionTextSize(binding.tvExpression.text?.toString().orEmpty(), metrics)
        binding.tvPreview.includeFontPadding = false
        binding.tvPreview.setTextSize(TypedValue.COMPLEX_UNIT_SP, metrics.previewTextSp)
        (binding.tvPreview.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
            lp.topMargin = UiUtils.dpToPx(this, metrics.previewMarginTopDp)
            binding.tvPreview.layoutParams = lp
        }

        // Utility & Memory Bar (sleeker MC/MR/M+/M- pills, balanced Copy & enlarged Backspace)
        val memBarH = UiUtils.dpToPx(this, metrics.memoryBarHeightDp)
        (binding.utilityMemoryBar.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
            lp.height = memBarH
            lp.marginStart = dispMarginH
            lp.marginEnd = dispMarginH
            lp.topMargin = UiUtils.dpToPx(this, metrics.memoryBarMarginTopDp)
            lp.bottomMargin = UiUtils.dpToPx(this, metrics.memoryBarMarginBottomDp)
            binding.utilityMemoryBar.layoutParams = lp
        }

        val pillW = UiUtils.dpToPx(this, metrics.memoryPillWidthDp)
        val pillH = UiUtils.dpToPx(this, metrics.memoryPillHeightDp)
        val pillGap = UiUtils.dpToPx(this, metrics.memoryPillMarginEndDp)
        memoryPillViews.forEachIndexed { index, pill ->
            (pill.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                lp.width = pillW
                lp.height = pillH
                lp.marginEnd = if (index < memoryPillViews.lastIndex || isWideLandscapeActive) pillGap else 0
                pill.layoutParams = lp
            }
            pill.setPadding(0, 0, 0, 0)
            pill.includeFontPadding = false
            pill.letterSpacing = 0.02f
            pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, metrics.memoryTextSp)
        }

        val copyW = UiUtils.dpToPx(this, metrics.copyButtonWidthDp)
        val copyH = UiUtils.dpToPx(this, metrics.copyButtonHeightDp)
        val copyPad = UiUtils.dpToPx(this, metrics.copyButtonPaddingDp)
        val backW = UiUtils.dpToPx(this, metrics.backspaceWidthDp)
        val backH = UiUtils.dpToPx(this, metrics.backspaceHeightDp)
        val backPadH = UiUtils.dpToPx(this, metrics.backspacePadHDp)
        val backPadV = UiUtils.dpToPx(this, metrics.backspacePadVDp)
        val copyGapEnd = UiUtils.dpToPx(this, 6f)
        binding.btnCopy.layoutParams = (binding.btnCopy.layoutParams as LinearLayout.LayoutParams).apply {
            width = copyW
            height = copyH
            marginEnd = copyGapEnd
        }
        binding.btnCopy.setPadding(copyPad, copyPad, copyPad, copyPad)
        binding.btnBackspace.layoutParams = (binding.btnBackspace.layoutParams as LinearLayout.LayoutParams).apply {
            width = backW
            height = backH
        }
        binding.btnBackspace.setPadding(backPadH, backPadV, backPadH, backPadV)

        // Scientific Tray & Keys
        binding.scientificTray?.let { tray ->
            (tray.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                lp.weight = metrics.sciTrayWeight
                tray.layoutParams = lp
            }
        }
        val sciMargin = UiUtils.dpToPx(this, metrics.sciKeyMarginDp)
        allSciKeys.forEach { key ->
            (key.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                lp.setMargins(sciMargin, sciMargin, sciMargin, sciMargin)
                key.layoutParams = lp
            }
            key.setPadding(0, 0, 0, 0)
            key.includeFontPadding = false
            val textSp = if (key === binding.btnDegRad || key === binding.btnInv) {
                (metrics.sciKeyTextSp - 1.5f).coerceAtLeast(9.5f)
            } else {
                metrics.sciKeyTextSp
            }
            key.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp)
        }
        if (isWideLandscapeActive) {
            (binding.btnDegRad.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                lp.width = UiUtils.dpToPx(this, (metrics.memoryPillWidthDp + 8f))
                lp.height = pillH
                lp.setMargins(pillGap, 0, 0, 0)
                binding.btnDegRad.layoutParams = lp
            }
        }

        // Basic Keypad & Keys
        (binding.basicKeypad.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
            lp.weight = metrics.basicKeypadWeight
            binding.basicKeypad.layoutParams = lp
        }
        val basicMargin = UiUtils.dpToPx(this, metrics.basicKeyMarginDp)
        applyBasicKeyStyle(numberKeys, basicMargin, metrics.basicKeyNumberTextSp)
        applyBasicKeyStyle(functionKeys, basicMargin, metrics.basicKeyFunctionTextSp)
        applyBasicKeyStyle(operatorKeys, basicMargin, metrics.basicKeyOperatorTextSp)
        applyBasicKeyStyle(listOf(binding.btnEquals), basicMargin, metrics.basicKeyEqualsTextSp)
        applyWideZeroWidth(metrics, forceUpdate = false)

        applyKeyBackgroundsIfNeeded(metrics.basicKeyCornerRadiusDp, metrics.sciKeyCornerRadiusDp)
        updateMemoryButtonsState()
    }

    private fun applyWideZeroWidth(metrics: ResponsiveMetrics, forceUpdate: Boolean) {
        val basicMargin = UiUtils.dpToPx(this, metrics.basicKeyMarginDp)
        val measuredKeypadW = binding.basicKeypad.width
        val rowWidthPx = if (measuredKeypadW > 0) {
            measuredKeypadW
        } else {
            val usableInnerW = (lastAppliedUsableWidthPx - UiUtils.dpToPx(this, metrics.containerPaddingHDp) * 2)
                .coerceAtLeast(1)
            if (isWideLandscapeActive) {
                val gap = UiUtils.dpToPx(this, 6f)
                ((usableInnerW - gap) * (4f / 7f)).roundToInt().coerceAtLeast(1)
            } else {
                usableInnerW
            }
        }
        val wideZeroPx = ResponsiveMetricsCalculator.computeWideZeroWidthPx(rowWidthPx, basicMargin)
        if (!forceUpdate && wideZeroPx == lastWideZeroWidthPx &&
            binding.btn0.layoutParams.width == wideZeroPx
        ) {
            return
        }
        lastWideZeroWidthPx = wideZeroPx
        (binding.btn0.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
            lp.width = wideZeroPx
            lp.weight = 0f
            lp.setMargins(basicMargin, basicMargin, basicMargin, basicMargin)
            binding.btn0.layoutParams = lp
        }
    }

    private fun applyBasicKeyStyle(
        keys: List<AppCompatTextView>,
        marginPx: Int,
        textSizeSp: Float
    ) {
        keys.forEach { key ->
            (key.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                lp.setMargins(marginPx, marginPx, marginPx, marginPx)
                key.layoutParams = lp
            }
            key.setPadding(0, 0, 0, 0)
            key.includeFontPadding = false
            key.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSizeSp)
        }
    }

    private fun applyKeyBackgroundsIfNeeded(basicCornerDp: Float, sciCornerDp: Float) {
        if (lastAppliedBasicCornerDp != basicCornerDp) {
            lastAppliedBasicCornerDp = basicCornerDp
            numberKeys.forEach { it.background = NeuDrawable.createNumberKey(this, cornerRadiusDp = basicCornerDp) }
            functionKeys.forEach { it.background = NeuDrawable.createFunctionKey(this, cornerRadiusDp = basicCornerDp) }
            operatorKeys.forEach { it.background = NeuDrawable.createOperatorKey(this, cornerRadiusDp = basicCornerDp) }
            binding.btnEquals.background = NeuDrawable.createEqualsKey(this, cornerRadiusDp = basicCornerDp)
        }

        if (lastAppliedSciCornerDp != sciCornerDp) {
            lastAppliedSciCornerDp = sciCornerDp
            standardSciKeys.forEach {
                it.background = NeuDrawable.createFunctionKey(this, cornerRadiusDp = sciCornerDp)
            }
            invInactiveDrawable = NeuDrawable.createFunctionKey(this, cornerRadiusDp = sciCornerDp)
            invActiveDrawable = NeuDrawable.createOperatorKey(this, cornerRadiusDp = sciCornerDp)
            degActiveDrawable = NeuDrawable(
                fillColor = ContextCompat.getColor(this, R.color.key_function),
                cornerRadiusPx = UiUtils.dpToPxF(this, sciCornerDp),
                elevationPx = UiUtils.dpToPxF(this, 4f),
                highlightColor = ContextCompat.getColor(this, R.color.neu_highlight),
                shadowColor = ContextCompat.getColor(this, R.color.neu_shadow),
                strokeColor = ContextCompat.getColor(this, R.color.accent_operator),
                strokeWidthPx = UiUtils.dpToPxF(this, 1f)
            )
            radActiveDrawable = NeuDrawable.createOperatorKey(this, cornerRadiusDp = sciCornerDp)
            updateInvModeUi()
            updateAngleModeUi()
        }
    }

    private fun updateScientificBackCallbackState() {
        scientificBackCallback.isEnabled = isScientificMode && !isWideLandscapeActive
    }

    private fun setupTopBar() {
        overflowMenu = ObsidianOverflowMenu(
            context = this,
            onOpenNotes = {
                flushPendingAutoSaveDraft()
                startActivity(Intent(this, NotesActivity::class.java))
            },
            onOpenHistory = {
                flushPendingAutoSaveDraft()
                historyLauncher.launch(Intent(this, HistoryActivity::class.java))
            },
            onOpenFloatingCalc = {
                launchFloatingOverlayOrRequestPermission()
            },
            onOpenSettings = {
                flushPendingAutoSaveDraft()
                startActivity(Intent(this, SettingsActivity::class.java))
            }
        )

        attachTactileFeedback(binding.btnUndo, HapticEngine.HapticAction.OPERATOR)
        binding.btnUndo.setOnClickListener { performUndo() }

        attachTactileFeedback(binding.btnRedo, HapticEngine.HapticAction.OPERATOR)
        binding.btnRedo.setOnClickListener { performRedo() }

        attachTactileFeedback(binding.btnToolsHub, HapticEngine.HapticAction.OPERATOR)
        binding.btnToolsHub.setOnClickListener {
            startActivity(Intent(this, ToolsHubActivity::class.java))
        }

        attachTactileFeedback(binding.btnOverflowMenu, HapticEngine.HapticAction.OPERATOR)
        binding.btnOverflowMenu.setOnClickListener { anchor ->
            overflowMenu.show(anchor)
        }

        binding.tvLastCalculation.setOnClickListener { view ->
            if (lastCalculationText.isEmpty() || lastCalculationResultText.isEmpty()) return@setOnClickListener
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            clipboard?.setPrimaryClip(ClipData.newPlainText("Last Result", lastCalculationResultText))
            HapticEngine.confirm(view)
            showSnackbar(getString(R.string.msg_copied))
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupUtilityAndMemoryBar() {
        attachTactileFeedback(binding.btnMc, HapticEngine.HapticAction.CLEAR_DELETE)
        binding.btnMc.setOnClickListener { clearMemory() }

        attachTactileFeedback(binding.btnMr, HapticEngine.HapticAction.OPERATOR)
        binding.btnMr.setOnClickListener { recallMemory() }

        attachTactileFeedback(binding.btnMPlus, HapticEngine.HapticAction.OPERATOR, performHapticOnDown = false)
        binding.btnMPlus.setOnClickListener { mutateMemory(add = true) }

        attachTactileFeedback(binding.btnMMinus, HapticEngine.HapticAction.OPERATOR, performHapticOnDown = false)
        binding.btnMMinus.setOnClickListener { mutateMemory(add = false) }

        attachTactileFeedback(binding.btnCopy, HapticEngine.HapticAction.CONFIRM)
        binding.btnCopy.setOnClickListener { copyResultToClipboard() }

        binding.btnBackspace.setImageDrawable(
            BackspaceKeyDrawable(
                normalColor = colorBackspaceNormal,
                pressedColor = colorAccentEquals
            )
        )

        binding.btnBackspace.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) {
                cancelBackspaceRepeat()
                isBackspaceTouchActive = false
            }
        })

        binding.btnBackspace.setOnClickListener {
            if (!isBackspaceTouchActive) {
                performBackspaceStep(fromRepeat = false)
            }
        }

        binding.btnBackspace.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    isBackspaceTouchActive = true
                    isBackspaceHeld = true
                    view.isPressed = true
                    animatePressDown(view)
                    HapticEngine.clearDelete(view)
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

    private fun setupKeypadListeners() {
        val digitMap = mapOf(
            binding.btn0 to "0",
            binding.btn1 to "1",
            binding.btn2 to "2",
            binding.btn3 to "3",
            binding.btn4 to "4",
            binding.btn5 to "5",
            binding.btn6 to "6",
            binding.btn7 to "7",
            binding.btn8 to "8",
            binding.btn9 to "9"
        )
        digitMap.forEach { (view, digit) ->
            attachTactileFeedback(view, HapticEngine.HapticAction.DIGIT)
            view.setOnClickListener { onDigitPressed(digit) }
        }

        attachTactileFeedback(binding.btnDot, HapticEngine.HapticAction.DIGIT)
        binding.btnDot.setOnClickListener { onDecimalPressed() }

        val operatorMap = mapOf(
            binding.btnAdd to "+",
            binding.btnSub to "−",
            binding.btnMul to "×",
            binding.btnDiv to "÷"
        )
        operatorMap.forEach { (view, op) ->
            attachTactileFeedback(view, HapticEngine.HapticAction.OPERATOR)
            view.setOnClickListener { onOperatorPressed(op) }
        }

        attachTactileFeedback(binding.btnPercent, HapticEngine.HapticAction.OPERATOR)
        binding.btnPercent.setOnClickListener { onPercentPressed() }

        attachTactileFeedback(binding.btnAc, HapticEngine.HapticAction.CLEAR_DELETE)
        binding.btnAc.setOnClickListener { onAllClearPressed() }

        attachTactileFeedback(binding.btnSciToggle, HapticEngine.HapticAction.OPERATOR)
        binding.btnSciToggle.setOnClickListener {
            if (isWideLandscapeActive) {
                showSnackbar(getString(R.string.msg_wide_sci_active))
            } else {
                setScientificMode(enabled = !isScientificMode, animate = true)
            }
        }

        attachTactileFeedback(binding.btnEquals, HapticEngine.HapticAction.CONFIRM)
        binding.btnEquals.setOnClickListener { onEqualsPressed() }
    }

    private fun setupScientificKeypadListeners() {
        attachTactileFeedback(binding.btnDegRad, HapticEngine.HapticAction.OPERATOR)
        binding.btnDegRad.setOnClickListener {
            angleMode = if (angleMode == AngleMode.DEG) AngleMode.RAD else AngleMode.DEG
            updateAngleModeUi()
            if (!isSignatureShown && rawExpression.isNotEmpty()) {
                renderExpressionAndPreview(evaluatePreview = true)
            }
        }

        attachTactileFeedback(binding.btnInv, HapticEngine.HapticAction.OPERATOR)
        binding.btnInv.setOnClickListener {
            isInvMode = !isInvMode
            updateInvModeUi()
        }

        attachTactileFeedback(binding.btnSin, HapticEngine.HapticAction.OPERATOR)
        binding.btnSin.setOnClickListener {
            onScientificFunctionPressed(if (isInvMode) "asin(" else "sin(")
        }

        attachTactileFeedback(binding.btnCos, HapticEngine.HapticAction.OPERATOR)
        binding.btnCos.setOnClickListener {
            onScientificFunctionPressed(if (isInvMode) "acos(" else "cos(")
        }

        attachTactileFeedback(binding.btnTan, HapticEngine.HapticAction.OPERATOR)
        binding.btnTan.setOnClickListener {
            onScientificFunctionPressed(if (isInvMode) "atan(" else "tan(")
        }

        attachTactileFeedback(binding.btnLn, HapticEngine.HapticAction.OPERATOR)
        binding.btnLn.setOnClickListener {
            onScientificFunctionPressed(if (isInvMode) "e^(" else "ln(")
        }

        attachTactileFeedback(binding.btnLog, HapticEngine.HapticAction.OPERATOR)
        binding.btnLog.setOnClickListener {
            onScientificFunctionPressed(if (isInvMode) "10^(" else "log(")
        }

        attachTactileFeedback(binding.btnReciprocal, HapticEngine.HapticAction.OPERATOR)
        binding.btnReciprocal.setOnClickListener {
            onScientificFunctionPressed(if (isInvMode) "abs(" else "inv(")
        }

        attachTactileFeedback(binding.btnPow2, HapticEngine.HapticAction.OPERATOR)
        binding.btnPow2.setOnClickListener {
            onPostfixPressed(if (isInvMode) "³" else "²")
        }

        attachTactileFeedback(binding.btnSqrt, HapticEngine.HapticAction.OPERATOR)
        binding.btnSqrt.setOnClickListener {
            onScientificFunctionPressed(if (isInvMode) "∛(" else "√(")
        }

        attachTactileFeedback(binding.btnLParen, HapticEngine.HapticAction.OPERATOR)
        binding.btnLParen.setOnClickListener { onOpenParenPressed() }

        attachTactileFeedback(binding.btnRParen, HapticEngine.HapticAction.OPERATOR)
        binding.btnRParen.setOnClickListener { onCloseParenPressed() }

        attachTactileFeedback(binding.btnPowY, HapticEngine.HapticAction.OPERATOR)
        binding.btnPowY.setOnClickListener { onPowerYPressed() }

        attachTactileFeedback(binding.btnPi, HapticEngine.HapticAction.OPERATOR)
        binding.btnPi.setOnClickListener { onConstantPressed("π") }

        attachTactileFeedback(binding.btnEuler, HapticEngine.HapticAction.OPERATOR)
        binding.btnEuler.setOnClickListener { onConstantPressed("e") }

        attachTactileFeedback(binding.btnFactorial, HapticEngine.HapticAction.OPERATOR)
        binding.btnFactorial.setOnClickListener { onPostfixPressed("!") }
    }

    private fun setScientificMode(enabled: Boolean, animate: Boolean) {
        if (isScientificMode == enabled) return
        isScientificMode = enabled
        updateScientificBackCallbackState()
        applyResponsiveWindowMetrics(force = true)
        applyScientificTrayState(animate = animate)
    }

    private fun applyScientificTrayState(animate: Boolean) {
        updateScientificToggleAppearance()
        val tray = binding.scientificTray ?: return

        tray.animate().cancel()
        if (isScientificMode) {
            tray.visibility = View.VISIBLE
            if (animate && areSystemAnimationsEnabled()) {
                tray.alpha = 0f
                tray.translationY = UiUtils.dpToPxF(this, -10f)
                tray.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(140L)
                    .setInterpolator(decelerateInterpolator)
                    .start()
            } else {
                tray.alpha = 1f
                tray.translationY = 0f
            }
        } else {
            if (animate && areSystemAnimationsEnabled() && tray.visibility == View.VISIBLE) {
                tray.animate()
                    .alpha(0f)
                    .translationY(UiUtils.dpToPxF(this, -10f))
                    .setDuration(110L)
                    .setInterpolator(decelerateInterpolator)
                    .withEndAction {
                        tray.visibility = View.GONE
                        tray.alpha = 1f
                        tray.translationY = 0f
                    }
                    .start()
            } else {
                tray.visibility = View.GONE
                tray.alpha = 1f
                tray.translationY = 0f
            }
        }
    }

    private fun updateInvModeUi() {
        binding.btnInv.background = if (isInvMode) invActiveDrawable else invInactiveDrawable
        binding.btnInv.setTextColor(colorTextPrimary)

        binding.btnSin.setText(if (isInvMode) R.string.sci_asin else R.string.sci_sin)
        binding.btnCos.setText(if (isInvMode) R.string.sci_acos else R.string.sci_cos)
        binding.btnTan.setText(if (isInvMode) R.string.sci_atan else R.string.sci_tan)
        binding.btnLn.setText(if (isInvMode) R.string.sci_exp else R.string.sci_ln)
        binding.btnLog.setText(if (isInvMode) R.string.sci_pow10 else R.string.sci_log)
        binding.btnReciprocal.setText(if (isInvMode) R.string.sci_abs else R.string.sci_reciprocal)
        binding.btnPow2.setText(if (isInvMode) R.string.sci_pow3 else R.string.sci_pow2)
        binding.btnSqrt.setText(if (isInvMode) R.string.sci_cbrt else R.string.sci_sqrt)
    }

    private fun updateAngleModeUi() {
        val isRad = angleMode == AngleMode.RAD
        binding.btnDegRad.setText(if (isRad) R.string.sci_rad else R.string.sci_deg)
        binding.btnDegRad.background = if (isRad) radActiveDrawable else degActiveDrawable
        binding.btnDegRad.setTextColor(if (isRad) colorTextPrimary else colorAccentEquals)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachTactileFeedback(
        view: View,
        hapticAction: HapticEngine.HapticAction = HapticEngine.HapticAction.DIGIT,
        performHapticOnDown: Boolean = true
    ) {
        view.setOnTouchListener { v, event ->
            if (!v.isEnabled) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    animatePressDown(v)
                    if (performHapticOnDown) {
                        HapticEngine.dispatch(v, hapticAction)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    animatePressRelease(v)
                }
            }
            false
        }
    }

    private inline fun applyExpressionMutation(block: () -> Unit) {
        val before = ExpressionHistoryStack.Snapshot(rawExpression, justCommittedResult)
        block()
        val after = ExpressionHistoryStack.Snapshot(rawExpression, justCommittedResult)
        undoHistoryStack.recordTransition(before, after)
        updateUndoRedoButtonsState()
    }

    private fun performUndo() {
        val current = ExpressionHistoryStack.Snapshot(rawExpression, justCommittedResult)
        val restored = undoHistoryStack.undo(current) ?: return
        applyRestoredHistorySnapshot(restored)
    }

    private fun performRedo() {
        val current = ExpressionHistoryStack.Snapshot(rawExpression, justCommittedResult)
        val restored = undoHistoryStack.redo(current) ?: return
        applyRestoredHistorySnapshot(restored)
    }

    private fun applyRestoredHistorySnapshot(snapshot: ExpressionHistoryStack.Snapshot) {
        cancelBackspaceRepeat()
        rawExpression = snapshot.expression
        justCommittedResult = snapshot.justCommittedResult
        lastActionWasMemoryRecall = false
        isSignatureShown = false
        if (rawExpression.isEmpty() || justCommittedResult) {
            lastPreviewText = ""
            lastPreviewRawResult = ""
            previewColorMode = PREVIEW_NORMAL
        }
        updateUndoRedoButtonsState()
        renderExpressionAndPreview(evaluatePreview = rawExpression.isNotEmpty() && !justCommittedResult)
    }

    private fun updateUndoRedoButtonsState() {
        val undoEnabled = undoHistoryStack.canUndo
        val redoEnabled = undoHistoryStack.canRedo

        binding.btnUndo.isEnabled = undoEnabled
        binding.btnUndo.isClickable = undoEnabled
        binding.btnUndo.isFocusable = undoEnabled
        binding.btnUndo.alpha = if (undoEnabled) 1.0f else 0.40f
        ImageViewCompat.setImageTintList(
            binding.btnUndo,
            ColorStateList.valueOf(if (undoEnabled) colorUndoRedoEnabled else colorUndoRedoDisabled)
        )

        binding.btnRedo.isEnabled = redoEnabled
        binding.btnRedo.isClickable = redoEnabled
        binding.btnRedo.isFocusable = redoEnabled
        binding.btnRedo.alpha = if (redoEnabled) 1.0f else 0.40f
        ImageViewCompat.setImageTintList(
            binding.btnRedo,
            ColorStateList.valueOf(if (redoEnabled) colorUndoRedoEnabled else colorUndoRedoDisabled)
        )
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
                .scaleX(1.0f)
                .scaleY(1.0f)
                .setDuration(RELEASE_ANIM_MS)
                .setInterpolator(decelerateInterpolator)
                .start()
        } else {
            view.scaleX = 1.0f
            view.scaleY = 1.0f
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

    private fun onDigitPressed(digit: String) {
        applyExpressionMutation {
            rawExpression = ExpressionEditor.appendDigit(rawExpression, digit, justCommittedResult)
            justCommittedResult = false
        }
        lastActionWasMemoryRecall = false
        isSignatureShown = false
        renderExpressionAndPreview(evaluatePreview = true)
    }

    private fun onDecimalPressed() {
        applyExpressionMutation {
            rawExpression = ExpressionEditor.appendDecimal(rawExpression, justCommittedResult)
            justCommittedResult = false
        }
        lastActionWasMemoryRecall = false
        isSignatureShown = false
        renderExpressionAndPreview(evaluatePreview = true)
    }

    private fun onOperatorPressed(op: String) {
        applyExpressionMutation {
            rawExpression = ExpressionEditor.appendOperator(rawExpression, op)
            justCommittedResult = false
        }
        lastActionWasMemoryRecall = false
        isSignatureShown = false
        renderExpressionAndPreview(evaluatePreview = true)
    }

    private fun onPercentPressed() {
        applyExpressionMutation {
            rawExpression = ExpressionEditor.appendPercent(rawExpression)
            justCommittedResult = false
        }
        lastActionWasMemoryRecall = false
        isSignatureShown = false
        renderExpressionAndPreview(evaluatePreview = true)
    }

    private fun onPostfixPressed(postfix: String) {
        applyExpressionMutation {
            rawExpression = ExpressionEditor.appendPostfix(rawExpression, postfix)
            justCommittedResult = false
        }
        lastActionWasMemoryRecall = false
        isSignatureShown = false
        renderExpressionAndPreview(evaluatePreview = true)
    }

    private fun onPowerYPressed() {
        applyExpressionMutation {
            rawExpression = ExpressionEditor.appendPowerY(rawExpression)
            justCommittedResult = false
        }
        lastActionWasMemoryRecall = false
        isSignatureShown = false
        renderExpressionAndPreview(evaluatePreview = true)
    }

    private fun onScientificFunctionPressed(fnToken: String) {
        applyExpressionMutation {
            rawExpression = ExpressionEditor.appendFunction(rawExpression, fnToken, justCommittedResult)
            justCommittedResult = false
        }
        lastActionWasMemoryRecall = false
        isSignatureShown = false
        renderExpressionAndPreview(evaluatePreview = true)
    }

    private fun onConstantPressed(constant: String) {
        applyExpressionMutation {
            rawExpression = ExpressionEditor.appendConstant(rawExpression, constant, justCommittedResult)
            justCommittedResult = false
        }
        lastActionWasMemoryRecall = false
        isSignatureShown = false
        renderExpressionAndPreview(evaluatePreview = true)
    }

    private fun onOpenParenPressed() {
        applyExpressionMutation {
            rawExpression = ExpressionEditor.appendOpenParen(rawExpression, justCommittedResult)
            justCommittedResult = false
        }
        lastActionWasMemoryRecall = false
        isSignatureShown = false
        renderExpressionAndPreview(evaluatePreview = true)
    }

    private fun onCloseParenPressed() {
        applyExpressionMutation {
            rawExpression = ExpressionEditor.appendCloseParen(rawExpression)
            justCommittedResult = false
        }
        lastActionWasMemoryRecall = false
        isSignatureShown = false
        renderExpressionAndPreview(evaluatePreview = true)
    }

    private fun onAllClearPressed() {
        flushPendingAutoSaveDraft()
        activeDraftHistoryId = null
        applyExpressionMutation {
            rawExpression = ""
            justCommittedResult = false
        }
        lastPreviewText = ""
        lastPreviewRawResult = ""
        previewColorMode = PREVIEW_NORMAL
        lastActionWasMemoryRecall = false
        isSignatureShown = false
        renderExpressionAndPreview(evaluatePreview = false)
    }

    private fun performBackspaceStep(fromRepeat: Boolean) {
        if (rawExpression.isEmpty()) {
            cancelBackspaceRepeat()
            return
        }
        if (fromRepeat) {
            HapticEngine.clearDelete(binding.btnBackspace)
        }
        applyExpressionMutation {
            rawExpression = ExpressionEditor.backspace(rawExpression)
            justCommittedResult = false
        }
        lastActionWasMemoryRecall = false
        isSignatureShown = false
        renderExpressionAndPreview(evaluatePreview = true)
    }

    private fun cancelBackspaceRepeat() {
        isBackspaceHeld = false
        mainHandler.removeCallbacks(backspaceRepeatRunnable)
    }

    private fun onEqualsPressed() {
        if (rawExpression.isEmpty()) return
        lastActionWasMemoryRecall = false
        mainHandler.removeCallbacks(autoSaveRunnable)

        when (val sig = BrandSignatureHelper.checkOnEquals(rawExpression, isCleanInput = !justCommittedResult)) {
            is BrandSignatureHelper.CheckResult.SignatureMatch -> {
                isSignatureShown = true
                lastPreviewText = sig.message
                lastPreviewRawResult = ""
                activeDraftHistoryId = null
                previewColorMode = PREVIEW_SIGNATURE
                applyPreviewText(sig.message, PREVIEW_SIGNATURE)
                return
            }
            BrandSignatureHelper.CheckResult.NoMatch -> Unit
        }

        when (val result = CalculatorEngine.evaluate(rawExpression, angleMode, isLivePreview = false)) {
            is EvalResult.Success -> {
                val canonical = toCanonicalResultString(result.value)
                val formattedForPrefs = NumberFormatter.format(
                    result.value,
                    indianGrouping = prefs.indianGrouping,
                    decimalPrecision = prefs.decimalPrecision
                )
                prefs.lastCalcResult = formattedForPrefs
                val committedExpr = rawExpression
                historyRepository.finalizeCalculation(
                    draftId = activeDraftHistoryId,
                    expression = committedExpr,
                    formattedResult = formattedForPrefs,
                    rawResult = canonical,
                    isSignature = false,
                    isError = false
                )
                activeDraftHistoryId = null
                lastCalculationResultText = formattedForPrefs
                lastCalculationText = formatPrevResultLabel(formattedForPrefs).orEmpty()
                renderLastCalculationBanner()

                applyExpressionMutation {
                    rawExpression = canonical
                    justCommittedResult = true
                }
                lastPreviewText = ""
                lastPreviewRawResult = ""
                previewColorMode = PREVIEW_NORMAL
                isSignatureShown = false
                renderExpressionAndPreview(evaluatePreview = false)
            }
            is EvalResult.Error -> {
                HapticEngine.reject(binding.btnEquals)
                lastPreviewText = result.message
                lastPreviewRawResult = ""
                previewColorMode = PREVIEW_ERROR
                isSignatureShown = false
                applyPreviewText(result.message, PREVIEW_ERROR)
            }
            EvalResult.Empty -> Unit
        }
    }

    private fun renderExpressionAndPreview(evaluatePreview: Boolean) {
        val displayExpr = if (rawExpression.isEmpty()) {
            getString(R.string.key_0)
        } else {
            NumberFormatter.formatExpressionNumbers(rawExpression, prefs.indianGrouping)
        }
        binding.tvExpression.text = displayExpr
        lastResponsiveMetrics?.let { applyDynamicExpressionTextSize(displayExpr, it) }
        binding.hsvExpression.post {
            binding.hsvExpression.fullScroll(View.FOCUS_RIGHT)
        }

        if (!evaluatePreview) {
            mainHandler.removeCallbacks(autoSaveRunnable)
            applyPreviewText(lastPreviewText, previewColorMode)
            return
        }

        if (rawExpression.isEmpty() || !hasOperationOrFunction(rawExpression)) {
            mainHandler.removeCallbacks(autoSaveRunnable)
            lastPreviewText = ""
            lastPreviewRawResult = ""
            previewColorMode = PREVIEW_NORMAL
            applyPreviewText("", PREVIEW_NORMAL)
            return
        }

        when (val res = CalculatorEngine.evaluate(rawExpression, angleMode, isLivePreview = true)) {
            is EvalResult.Success -> {
                val formatted = NumberFormatter.format(
                    res.value,
                    indianGrouping = prefs.indianGrouping,
                    decimalPrecision = prefs.decimalPrecision
                )
                lastPreviewText = formatted
                lastPreviewRawResult = toCanonicalResultString(res.value)
                previewColorMode = PREVIEW_NORMAL
                applyPreviewText(formatted, PREVIEW_NORMAL)
                scheduleDebouncedAutoSave()
            }
            is EvalResult.Error -> {
                mainHandler.removeCallbacks(autoSaveRunnable)
                lastPreviewText = res.message
                lastPreviewRawResult = ""
                previewColorMode = PREVIEW_ERROR
                applyPreviewText(res.message, PREVIEW_ERROR)
            }
            EvalResult.Empty -> {
                mainHandler.removeCallbacks(autoSaveRunnable)
                lastPreviewText = ""
                lastPreviewRawResult = ""
                previewColorMode = PREVIEW_NORMAL
                applyPreviewText("", PREVIEW_NORMAL)
            }
        }
    }

    private fun applyDynamicExpressionTextSize(displayExpr: String, metrics: ResponsiveMetrics) {
        var targetSp = ResponsiveMetricsCalculator.computeSteppedExpressionTextSp(displayExpr.length, metrics)
        binding.tvExpression.setTextSize(TypedValue.COMPLEX_UNIT_SP, targetSp)

        val containerW = binding.hsvExpression.width
        val availableW = if (containerW > 0) {
            (containerW - binding.tvExpression.paddingLeft - binding.tvExpression.paddingRight).toFloat()
        } else {
            val outerPadPx = UiUtils.dpToPx(this, metrics.containerPaddingHDp) * 2 +
                UiUtils.dpToPx(this, metrics.displayMarginHDp) * 2 +
                UiUtils.dpToPx(this, metrics.displayPadHDp) * 2 +
                UiUtils.dpToPx(this, 10f)
            (lastAppliedUsableWidthPx - outerPadPx).coerceAtLeast(1).toFloat()
        }

        if (availableW > 0f && displayExpr.isNotEmpty()) {
            val paint = binding.tvExpression.paint
            while (targetSp > metrics.expressionMinTextSp && paint.measureText(displayExpr) > availableW) {
                targetSp = (targetSp - 1.5f).coerceAtLeast(metrics.expressionMinTextSp)
                binding.tvExpression.setTextSize(TypedValue.COMPLEX_UNIT_SP, targetSp)
            }
        }
    }

    private fun shouldAutoSaveHistory(): Boolean {
        if (rawExpression.isBlank()) return false
        if (InternalVaultCodec.matchesSignatureTrigger(rawExpression)) return false
        if (!hasOperationOrFunction(rawExpression)) return false
        if (isSignatureShown || previewColorMode != PREVIEW_NORMAL) return false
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
        }
    }

    private fun loadLastCalculationFromHistory() {
        val latest = historyRepository.getAll()
            .filter { entry ->
                entry.id != activeDraftHistoryId &&
                    historyRepository.isValidForHistory(entry.expression, entry.formattedResult, entry.rawResult)
            }
            .maxByOrNull { it.timestamp }
        if (latest != null) {
            val formattedResult = try {
                val decimal = BigDecimal(latest.rawResult)
                NumberFormatter.format(
                    decimal,
                    indianGrouping = prefs.indianGrouping,
                    decimalPrecision = prefs.decimalPrecision
                )
            } catch (_: NumberFormatException) {
                latest.formattedResult
            }
            val prevLabel = formatPrevResultLabel(formattedResult)
            if (prevLabel != null) {
                lastCalculationResultText = formattedResult
                lastCalculationText = prevLabel
            } else {
                lastCalculationResultText = ""
                lastCalculationText = ""
            }
        } else {
            lastCalculationResultText = ""
            lastCalculationText = ""
        }
    }

    private fun renderLastCalculationBanner() {
        val prevLabel = formatPrevResultLabel(lastCalculationResultText)
        if (prevLabel != null && lastCalculationText.isNotEmpty()) {
            lastCalculationText = prevLabel
            binding.tvLastCalculation.text = prevLabel
            binding.tvLastCalculation.visibility = View.VISIBLE
        } else {
            binding.tvLastCalculation.text = " "
            binding.tvLastCalculation.visibility = View.INVISIBLE
        }
    }

    private fun applyPreviewText(text: String, mode: Int) {
        binding.tvPreview.text = text
        val color = when (mode) {
            PREVIEW_SIGNATURE -> colorAccentEquals
            PREVIEW_ERROR -> colorDangerCrimson
            else -> colorTextSecondary
        }
        binding.tvPreview.setTextColor(color)
    }

    private fun toCanonicalResultString(value: BigDecimal): String {
        if (value.compareTo(BigDecimal.ZERO) == 0) return "0"
        val absVal = value.abs()
        val high = BigDecimal("1e15")
        val low = BigDecimal("1e-9")
        return if (absVal >= high || absVal < low) {
            NumberFormatter.format(value, indianGrouping = false, decimalPrecision = prefs.decimalPrecision)
        } else {
            val rounded = value.setScale(prefs.decimalPrecision, RoundingMode.HALF_UP).stripTrailingZeros()
            if (rounded.compareTo(BigDecimal.ZERO) == 0) "0" else rounded.toPlainString()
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

    private fun clearMemory() {
        if (!prefs.hasMemoryValue) return
        if (MemoryStateMachine.applyMemoryClear(prefs)) {
            lastActionWasMemoryRecall = false
            updateMemoryButtonsState()
            showSnackbar(getString(R.string.msg_memory_cleared))
        }
    }

    private fun recallMemory() {
        when (
            val res = MemoryStateMachine.recallMemory(
                prefs = prefs,
                rawExpression = rawExpression,
                isErrorState = previewColorMode == PREVIEW_ERROR,
                justCommittedResult = justCommittedResult,
                lastActionWasMemoryRecall = lastActionWasMemoryRecall
            )
        ) {
            MemoryStateMachine.RecallResult.Ignored -> Unit
            is MemoryStateMachine.RecallResult.Applied -> {
                applyExpressionMutation {
                    rawExpression = res.newExpression
                    justCommittedResult = res.justCommittedResult
                }
                lastActionWasMemoryRecall = res.lastActionWasMemoryRecall
                isSignatureShown = false
                renderExpressionAndPreview(evaluatePreview = true)
            }
        }
    }

    private fun mutateMemory(add: Boolean) {
        if (isSignatureShown) return
        val operand = MemoryStateMachine.evaluateOperandForMemory(rawExpression, angleMode, isSignatureShown)
            ?: return
        val updated = if (add) {
            MemoryStateMachine.applyMemoryAdd(prefs, operand)
        } else {
            MemoryStateMachine.applyMemorySubtract(prefs, operand)
        }
        if (updated) {
            HapticEngine.action(if (add) binding.btnMPlus else binding.btnMMinus)
            updateMemoryButtonsState()
        }
    }

    private fun updateMemoryButtonsState() {
        val hasMemory = prefs.hasMemoryValue
        val pillBg = if (hasMemory) R.drawable.bg_memory_pill_active else R.drawable.bg_memory_pill
        val textColor = if (hasMemory) colorAccentEquals else colorMemoryDisabled
        val alphaVal = if (hasMemory) 1.0f else 0.35f

        listOf(binding.btnMc, binding.btnMr).forEach { btn ->
            btn.isEnabled = hasMemory
            btn.isClickable = hasMemory
            btn.isFocusable = hasMemory
            btn.alpha = alphaVal
            btn.setBackgroundResource(pillBg)
            btn.setTextColor(textColor)
        }

        binding.btnMc.contentDescription = getString(
            if (hasMemory) R.string.cd_mc_active else R.string.cd_mc_disabled
        )
        binding.btnMr.contentDescription = getString(
            if (hasMemory) R.string.cd_mr_active else R.string.cd_mr_disabled
        )

        binding.btnMPlus.isEnabled = true
        binding.btnMPlus.isClickable = true
        binding.btnMPlus.isFocusable = true
        binding.btnMPlus.alpha = 1.0f
        binding.btnMPlus.setTextColor(colorMemoryInactive)

        binding.btnMMinus.isEnabled = true
        binding.btnMMinus.isClickable = true
        binding.btnMMinus.isFocusable = true
        binding.btnMMinus.alpha = 1.0f
        binding.btnMMinus.setTextColor(colorMemoryInactive)
    }

    private fun updateScientificToggleAppearance() {
        binding.btnSciToggle.setTextColor(
            if (isScientificMode && !isWideLandscapeActive) colorAccentEquals else colorTextPrimary
        )
    }

    private fun copyResultToClipboard() {
        val textToCopy = when {
            previewColorMode == PREVIEW_NORMAL && lastPreviewText.isNotEmpty() -> lastPreviewText
            rawExpression.isNotEmpty() && !isSignatureShown -> {
                NumberFormatter.formatExpressionNumbers(rawExpression, prefs.indianGrouping)
            }
            else -> ""
        }
        if (textToCopy.isEmpty()) {
            showSnackbar(getString(R.string.msg_nothing_to_copy))
            return
        }

        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("Calculator Result", textToCopy))
        HapticEngine.confirm(binding.btnCopy)
        showSnackbar(getString(R.string.msg_copied))
    }

    private fun pasteFromClipboard() {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val clip = clipboard?.primaryClip
        val rawClip = if (clip != null && clip.itemCount > 0) {
            clip.getItemAt(0).coerceToText(this)?.toString()
        } else {
            null
        }
        val sanitized = ExpressionInputSanitizer.sanitize(rawClip)
        if (sanitized.isEmpty()) {
            HapticEngine.reject(binding.displayBasin)
            showSnackbar(getString(R.string.msg_clipboard_empty))
            return
        }

        applyExpressionMutation {
            rawExpression = sanitized
            justCommittedResult = false
        }
        lastActionWasMemoryRecall = false
        isSignatureShown = false
        renderExpressionAndPreview(evaluatePreview = true)
        showSnackbar(getString(R.string.msg_pasted))
    }

    private fun injectHistorySelection(rawResult: String, operator: String?) {
        val normalizedResult = rawResult.replace('-', '−')
        val payload = if (operator.isNullOrEmpty()) normalizedResult else "$normalizedResult$operator"
        applyExpressionMutation {
            rawExpression = if (justCommittedResult || rawExpression.isEmpty()) {
                payload
            } else {
                val last = rawExpression.last()
                if (last == '+' || last == '−' || last == '×' || last == '÷' || last == '^' || last == '(' || last == '|') {
                    rawExpression + payload
                } else {
                    "$rawExpression×$payload"
                }
            }
            justCommittedResult = false
        }
        lastActionWasMemoryRecall = false
        isSignatureShown = false
        renderExpressionAndPreview(evaluatePreview = true)
    }

    private fun launchFloatingOverlayOrRequestPermission() {
        if (Settings.canDrawOverlays(this)) {
            startFloatingOverlay()
            return
        }
        val packageUri = Uri.parse("package:$packageName")
        val permIntent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, packageUri)
        try {
            overlayPermissionLauncher.launch(permIntent)
        } catch (_: ActivityNotFoundException) {
            try {
                overlayPermissionLauncher.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
            } catch (_: ActivityNotFoundException) {
                showSnackbar("Overlay settings unavailable on this device")
            }
        }
    }

    private fun startFloatingOverlay() {
        val serviceIntent = Intent(this, FloatingOverlayService::class.java).apply {
            if (rawExpression.isNotEmpty() && !isSignatureShown) {
                putExtra(FloatingOverlayService.EXTRA_INITIAL_EXPRESSION, rawExpression)
            }
            putExtra(FloatingOverlayService.EXTRA_INITIAL_SCI_MODE, isScientificMode)
        }
        try {
            startService(serviceIntent)
            moveTaskToBack(true)
        } catch (_: SecurityException) {
            showSnackbar("Overlay permission required")
        } catch (_: IllegalStateException) {
            showSnackbar("Unable to start floating calculator")
        }
    }

    private fun applyExpandedOverlayIntent(sourceIntent: Intent?): Boolean {
        if (sourceIntent == null || !sourceIntent.hasExtra(FloatingOverlayService.EXTRA_EXPANDED_EXPRESSION)) {
            return false
        }
        val expr = sourceIntent.getStringExtra(FloatingOverlayService.EXTRA_EXPANDED_EXPRESSION) ?: ""
        val sciMode = sourceIntent.getBooleanExtra(FloatingOverlayService.EXTRA_EXPANDED_SCI_MODE, false)
        val angleName = sourceIntent.getStringExtra(FloatingOverlayService.EXTRA_EXPANDED_ANGLE_MODE)

        sourceIntent.removeExtra(FloatingOverlayService.EXTRA_EXPANDED_EXPRESSION)
        sourceIntent.removeExtra(FloatingOverlayService.EXTRA_EXPANDED_SCI_MODE)
        sourceIntent.removeExtra(FloatingOverlayService.EXTRA_EXPANDED_ANGLE_MODE)

        applyExpressionMutation {
            rawExpression = expr
            justCommittedResult = false
        }
        lastActionWasMemoryRecall = false
        isSignatureShown = false
        if (!isWideLandscapeActive) {
            isScientificMode = sciMode
            updateScientificBackCallbackState()
        }
        if (angleName != null) {
            angleMode = if (angleName == AngleMode.RAD.name) AngleMode.RAD else AngleMode.DEG
        }
        return true
    }

    private fun setupDisplayDragAndDrop() {
        val startGlobalDrag: (View) -> Boolean = { view ->
            val dragValue = when {
                previewColorMode == PREVIEW_NORMAL && lastPreviewText.isNotEmpty() -> lastPreviewText
                rawExpression.isNotEmpty() -> rawExpression
                else -> ""
            }
            if (dragValue.isEmpty()) {
                false
            } else {
                HapticEngine.action(view)
                val clip = ClipData.newPlainText("Calculator Result", dragValue)
                view.startDragAndDrop(
                    clip,
                    View.DragShadowBuilder(view),
                    null,
                    View.DRAG_FLAG_GLOBAL
                )
                true
            }
        }

        binding.tvPreview.setOnLongClickListener(startGlobalDrag)
        binding.tvExpression.setOnLongClickListener(startGlobalDrag)

        binding.displayBasin.setOnDragListener { view, event ->
            when (event.action) {
                DragEvent.ACTION_DRAG_STARTED -> {
                    val desc = event.clipDescription
                    desc != null && (
                        desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) ||
                            desc.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML)
                        )
                }
                DragEvent.ACTION_DRAG_ENTERED -> {
                    view.alpha = 0.85f
                    true
                }
                DragEvent.ACTION_DRAG_EXITED, DragEvent.ACTION_DRAG_ENDED -> {
                    view.alpha = 1.0f
                    true
                }
                DragEvent.ACTION_DROP -> {
                    view.alpha = 1.0f
                    val clip = event.clipData ?: return@setOnDragListener false
                    if (clip.itemCount == 0) return@setOnDragListener false
                    val droppedRaw = clip.getItemAt(0).coerceToText(this)?.toString()
                    val sanitized = ExpressionInputSanitizer.sanitize(droppedRaw)
                    if (sanitized.isEmpty()) {
                        HapticEngine.reject(view)
                        showSnackbar(getString(R.string.msg_clipboard_empty))
                        return@setOnDragListener false
                    }
                    applyExpressionMutation {
                        rawExpression = sanitized
                        justCommittedResult = false
                    }
                    lastActionWasMemoryRecall = false
                    isSignatureShown = false
                    HapticEngine.confirm(view)
                    renderExpressionAndPreview(evaluatePreview = true)
                    true
                }
                else -> false
            }
        }
    }

    private fun handleLauncherShortcutIntent(sourceIntent: Intent?) {
        val action = sourceIntent?.action ?: return
        val tracker = ToolUsageTracker.getInstance(this)
        when (action) {
            ACTION_SHORTCUT_SCIENTIFIC -> {
                sourceIntent.action = null
                tracker.recordOpen(SHORTCUT_ID_SCIENTIFIC)
                if (!isWideLandscapeActive) {
                    setScientificMode(enabled = true, animate = false)
                }
            }
            ACTION_SHORTCUT_CONVERTER -> {
                sourceIntent.action = null
                tracker.recordOpen(SHORTCUT_ID_CONVERTER)
                val hubIntent = Intent(this, ToolsHubActivity::class.java).apply {
                    putExtra(ToolsHubActivity.EXTRA_INITIAL_CATEGORY, ToolCategory.UNIT_CONVERTER.name)
                }
                startActivity(hubIntent)
            }
            ACTION_SHORTCUT_DAILY_TOOLS -> {
                sourceIntent.action = null
                tracker.recordOpen(SHORTCUT_ID_DAILY_TOOLS)
                val hubIntent = Intent(this, ToolsHubActivity::class.java).apply {
                    putExtra(ToolsHubActivity.EXTRA_INITIAL_CATEGORY, ToolCategory.DAILY_TOOL.name)
                }
                startActivity(hubIntent)
            }
            ACTION_SHORTCUT_NOTES -> {
                sourceIntent.action = null
                tracker.recordOpen(SHORTCUT_ID_NOTES)
                startActivity(Intent(this, NotesActivity::class.java))
            }
        }
    }

    private fun handleHardwareKeyEvent(event: KeyEvent): Boolean {
        return when (val action = HardwareKeyboardMapper.map(event)) {
            is HardwareKeyboardMapper.KeyboardAction.Digit -> {
                onDigitPressed(action.digit)
                true
            }
            HardwareKeyboardMapper.KeyboardAction.Decimal -> {
                onDecimalPressed()
                true
            }
            is HardwareKeyboardMapper.KeyboardAction.Operator -> {
                onOperatorPressed(action.op)
                true
            }
            HardwareKeyboardMapper.KeyboardAction.OpenParen -> {
                onOpenParenPressed()
                true
            }
            HardwareKeyboardMapper.KeyboardAction.CloseParen -> {
                onCloseParenPressed()
                true
            }
            HardwareKeyboardMapper.KeyboardAction.Percent -> {
                onPercentPressed()
                true
            }
            HardwareKeyboardMapper.KeyboardAction.PowerY -> {
                onPowerYPressed()
                true
            }
            HardwareKeyboardMapper.KeyboardAction.Equals -> {
                onEqualsPressed()
                true
            }
            HardwareKeyboardMapper.KeyboardAction.Backspace -> {
                performBackspaceStep(fromRepeat = false)
                true
            }
            HardwareKeyboardMapper.KeyboardAction.ClearAll -> {
                onAllClearPressed()
                true
            }
            HardwareKeyboardMapper.KeyboardAction.Copy -> {
                copyResultToClipboard()
                true
            }
            HardwareKeyboardMapper.KeyboardAction.Paste -> {
                pasteFromClipboard()
                true
            }
            HardwareKeyboardMapper.KeyboardAction.None -> false
        }
    }

    private fun showSnackbar(message: String) {
        mainHandler.removeCallbacks(hideSnackbarRunnable)
        val snackbar = binding.tvSnackbar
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
        mainHandler.postDelayed(hideSnackbarRunnable, SNACKBAR_DURATION_MS)
    }

    companion object {
        private const val LAYOUT_DELTA_THRESHOLD_PX = 4
        private const val PRESS_SCALE = 0.94f
        private const val RELEASE_ANIM_MS = 90L
        private const val BACKSPACE_INITIAL_DELAY_MS = 360L
        private const val BACKSPACE_REPEAT_MS = 65L
        private const val AUTO_SAVE_DEBOUNCE_MS = 700L
        private const val SNACKBAR_DURATION_MS = 1600L

        private const val PREVIEW_NORMAL = 0
        private const val PREVIEW_ERROR = 1
        private const val PREVIEW_SIGNATURE = 2

        private const val STATE_EXPRESSION = "state_expression"
        private const val STATE_PREVIEW_TEXT = "state_preview_text"
        private const val STATE_PREVIEW_RAW_RESULT = "state_preview_raw_result"
        private const val STATE_LAST_CALC_TEXT = "state_last_calc_text"
        private const val STATE_LAST_CALC_RESULT = "state_last_calc_result"
        private const val STATE_ACTIVE_DRAFT_ID = "state_active_draft_id"
        private const val STATE_PREVIEW_MODE = "state_preview_mode"
        private const val STATE_SCI_MODE = "state_sci_mode"
        private const val STATE_INV_MODE = "state_inv_mode"
        private const val STATE_ANGLE_MODE = "state_angle_mode"
        private const val STATE_SIGNATURE_SHOWN = "state_signature_shown"
        private const val STATE_JUST_COMMITTED = "state_just_committed"
        private const val STATE_LAST_ACTION_WAS_MR = "state_last_action_was_mr"
        private const val STATE_UNDO_EXPRS = "state_undo_exprs"
        private const val STATE_UNDO_COMMITS = "state_undo_commits"
        private const val STATE_REDO_EXPRS = "state_redo_exprs"
        private const val STATE_REDO_COMMITS = "state_redo_commits"

        const val ACTION_SHORTCUT_SCIENTIFIC = "com.calc.pvt.ACTION_SHORTCUT_SCIENTIFIC"
        const val ACTION_SHORTCUT_CONVERTER = "com.calc.pvt.ACTION_SHORTCUT_CONVERTER"
        const val ACTION_SHORTCUT_DAILY_TOOLS = "com.calc.pvt.ACTION_SHORTCUT_DAILY_TOOLS"
        const val ACTION_SHORTCUT_NOTES = "com.calc.pvt.ACTION_SHORTCUT_NOTES"

        private const val SHORTCUT_ID_SCIENTIFIC = "shortcut_scientific"
        private const val SHORTCUT_ID_CONVERTER = "shortcut_unit_converter"
        private const val SHORTCUT_ID_DAILY_TOOLS = "shortcut_daily_tools"
        private const val SHORTCUT_ID_NOTES = "shortcut_notes_vault"

        internal fun isWideLandscapePermitted(usableWidthDp: Float, usableHeightDp: Float): Boolean {
            return ResponsiveMetricsCalculator.isWideLandscapePermitted(usableWidthDp, usableHeightDp)
        }

        internal fun formatPrevResultLabel(formattedResult: String?): String? {
            val trimmed = formattedResult?.trim().orEmpty()
            if (trimmed.isEmpty()) return null
            if (trimmed.contains("Error", ignoreCase = true) ||
                trimmed.equals("NaN", ignoreCase = true) ||
                trimmed.contains("Infinity", ignoreCase = true)
            ) {
                return null
            }
            if (InternalVaultCodec.matchesSignatureTrigger(trimmed) ||
                InternalVaultCodec.matchesSignatureText(trimmed)
            ) {
                return null
            }
            return "Prev: $trimmed"
        }
    }
}
