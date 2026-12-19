package com.calc.pvt

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.calc.pvt.core.PreferencesStore
import com.calc.pvt.core.UiUtils
import com.calc.pvt.databinding.ActivityMainBinding
import com.calc.pvt.engine.AngleMode
import com.calc.pvt.engine.BrandSignatureHelper
import com.calc.pvt.engine.CalculatorEngine
import com.calc.pvt.engine.EvalResult
import com.calc.pvt.engine.ExpressionEditor
import com.calc.pvt.engine.ExpressionInputSanitizer
import com.calc.pvt.engine.NumberFormatter
import com.calc.pvt.ui.BackspaceKeyDrawable
import com.calc.pvt.ui.NeuDrawable
import com.calc.pvt.ui.ObsidianOverflowMenu
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Primary Basic Calculator Activity on Deep Obsidian-Charcoal (#0F1012) canvas.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: PreferencesStore
    private lateinit var overflowMenu: ObsidianOverflowMenu

    private val mainHandler = Handler(Looper.getMainLooper())
    private val decelerateInterpolator = DecelerateInterpolator()

    private var rawExpression: String = ""
    private var lastPreviewText: String = ""
    private var previewColorMode: Int = PREVIEW_NORMAL
    private var isScientificMode: Boolean = false
    private var isInvMode: Boolean = false
    private var angleMode: AngleMode = AngleMode.DEG
    private var isSignatureShown: Boolean = false
    private var justCommittedResult: Boolean = false

    private var isBackspaceHeld: Boolean = false
    private var isBackspaceTouchActive: Boolean = false

    private var colorTextPrimary: Int = 0
    private var colorTextSecondary: Int = 0
    private var colorAccentEquals: Int = 0
    private var colorDangerCrimson: Int = 0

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
        UiUtils.applySystemBarInsets(binding.rootCanvas)

        cacheThemeColors()
        restoreState(savedInstanceState)
        setupTopBar()
        setupUtilityAndMemoryBar()
        setupKeypadAppearance()
        setupKeypadListeners()

        updateMemoryIndicators()
        updateScientificToggleAppearance()
        renderExpressionAndPreview(evaluatePreview = savedInstanceState == null || previewColorMode == PREVIEW_NORMAL && !isSignatureShown)
    }

    override fun onResume() {
        super.onResume()
        UiUtils.applyKeepScreenOn(this, prefs.keepScreenOn)
        updateMemoryIndicators()
        renderExpressionAndPreview(evaluatePreview = !isSignatureShown && previewColorMode != PREVIEW_ERROR)
    }

    override fun onPause() {
        cancelBackspaceRepeat()
        overflowMenu.dismiss()
        mainHandler.removeCallbacks(hideSnackbarRunnable)
        binding.tvSnackbar.animate().cancel()
        binding.tvSnackbar.visibility = View.GONE
        super.onPause()
    }

    override fun onDestroy() {
        cancelBackspaceRepeat()
        mainHandler.removeCallbacksAndMessages(null)
        overflowMenu.dismiss()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_EXPRESSION, rawExpression)
        outState.putString(STATE_PREVIEW_TEXT, lastPreviewText)
        outState.putInt(STATE_PREVIEW_MODE, previewColorMode)
        outState.putBoolean(STATE_SCI_MODE, isScientificMode)
        outState.putBoolean(STATE_INV_MODE, isInvMode)
        outState.putString(STATE_ANGLE_MODE, angleMode.name)
        outState.putBoolean(STATE_SIGNATURE_SHOWN, isSignatureShown)
        outState.putBoolean(STATE_JUST_COMMITTED, justCommittedResult)
    }

    private fun cacheThemeColors() {
        colorTextPrimary = ContextCompat.getColor(this, R.color.text_primary)
        colorTextSecondary = ContextCompat.getColor(this, R.color.text_secondary)
        colorAccentEquals = ContextCompat.getColor(this, R.color.accent_equals)
        colorDangerCrimson = ContextCompat.getColor(this, R.color.danger_crimson)
    }

    private fun restoreState(savedInstanceState: Bundle?) {
        if (savedInstanceState == null) {
            angleMode = if (prefs.defaultAngleMode == PreferencesStore.ANGLE_RAD) {
                AngleMode.RAD
            } else {
                AngleMode.DEG
            }
            return
        }

        rawExpression = savedInstanceState.getString(STATE_EXPRESSION, "")
        lastPreviewText = savedInstanceState.getString(STATE_PREVIEW_TEXT, "")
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
    }

    private fun setupTopBar() {
        overflowMenu = ObsidianOverflowMenu(
            context = this,
            onPaste = { pasteFromClipboard() },
            onToggleGrouping = {
                prefs.indianGrouping = !prefs.indianGrouping
                renderExpressionAndPreview(evaluatePreview = !isSignatureShown && previewColorMode != PREVIEW_ERROR)
            },
            onClearMemory = { clearMemory() }
        )

        attachTactileFeedback(binding.btnToolsHub)
        binding.btnToolsHub.setOnClickListener {
            showSnackbar(getString(R.string.msg_tools_soon))
        }

        attachTactileFeedback(binding.btnFloatingCalc)
        binding.btnFloatingCalc.setOnClickListener {
            showSnackbar(getString(R.string.msg_floating_soon))
        }

        attachTactileFeedback(binding.btnOverflowMenu)
        binding.btnOverflowMenu.setOnClickListener { anchor ->
            overflowMenu.show(anchor, prefs.indianGrouping)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupUtilityAndMemoryBar() {
        attachTactileFeedback(binding.btnMc)
        binding.btnMc.setOnClickListener { clearMemory() }

        attachTactileFeedback(binding.btnMr)
        binding.btnMr.setOnClickListener { recallMemory() }

        attachTactileFeedback(binding.btnMPlus)
        binding.btnMPlus.setOnClickListener { mutateMemory(add = true) }

        attachTactileFeedback(binding.btnMMinus)
        binding.btnMMinus.setOnClickListener { mutateMemory(add = false) }

        attachTactileFeedback(binding.btnCopy)
        binding.btnCopy.setOnClickListener { copyResultToClipboard() }

        binding.btnBackspace.setImageDrawable(
            BackspaceKeyDrawable(
                normalColor = colorTextPrimary,
                pressedColor = colorTextSecondary
            )
        )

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

    private fun setupKeypadAppearance() {
        val numberKeys = listOf(
            binding.btn7, binding.btn8, binding.btn9,
            binding.btn4, binding.btn5, binding.btn6,
            binding.btn1, binding.btn2, binding.btn3,
            binding.btn00, binding.btn0, binding.btnDot
        )
        numberKeys.forEach { key ->
            key.background = NeuDrawable.createNumberKey(this)
        }

        val functionKeys = listOf(
            binding.btnAc, binding.btnSciToggle, binding.btnPercent
        )
        functionKeys.forEach { key ->
            key.background = NeuDrawable.createFunctionKey(this)
        }

        val operatorKeys = listOf(
            binding.btnDiv, binding.btnMul, binding.btnSub, binding.btnAdd
        )
        operatorKeys.forEach { key ->
            key.background = NeuDrawable.createOperatorKey(this)
        }

        binding.btnEquals.background = NeuDrawable.createEqualsKey(this)
    }

    private fun setupKeypadListeners() {
        val digitMap = mapOf(
            binding.btn0 to "0",
            binding.btn00 to "00",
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
            attachTactileFeedback(view)
            view.setOnClickListener { onDigitPressed(digit) }
        }

        attachTactileFeedback(binding.btnDot)
        binding.btnDot.setOnClickListener { onDecimalPressed() }

        val operatorMap = mapOf(
            binding.btnAdd to "+",
            binding.btnSub to "−",
            binding.btnMul to "×",
            binding.btnDiv to "÷"
        )
        operatorMap.forEach { (view, op) ->
            attachTactileFeedback(view)
            view.setOnClickListener { onOperatorPressed(op) }
        }

        attachTactileFeedback(binding.btnPercent)
        binding.btnPercent.setOnClickListener { onPercentPressed() }

        attachTactileFeedback(binding.btnAc)
        binding.btnAc.setOnClickListener { onAllClearPressed() }

        attachTactileFeedback(binding.btnSciToggle)
        binding.btnSciToggle.setOnClickListener {
            isScientificMode = !isScientificMode
            updateScientificToggleAppearance()
            showSnackbar(
                getString(if (isScientificMode) R.string.msg_sci_on else R.string.msg_sci_off)
            )
        }

        attachTactileFeedback(binding.btnEquals)
        binding.btnEquals.setOnClickListener { onEqualsPressed() }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachTactileFeedback(view: View) {
        view.setOnTouchListener { v, event ->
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
        rawExpression = ExpressionEditor.appendDigit(rawExpression, digit, justCommittedResult)
        justCommittedResult = false
        isSignatureShown = false
        renderExpressionAndPreview(evaluatePreview = true)
    }

    private fun onDecimalPressed() {
        rawExpression = ExpressionEditor.appendDecimal(rawExpression, justCommittedResult)
        justCommittedResult = false
        isSignatureShown = false
        renderExpressionAndPreview(evaluatePreview = true)
    }

    private fun onOperatorPressed(op: String) {
        rawExpression = ExpressionEditor.appendOperator(rawExpression, op)
        justCommittedResult = false
        isSignatureShown = false
        renderExpressionAndPreview(evaluatePreview = true)
    }

    private fun onPercentPressed() {
        rawExpression = ExpressionEditor.appendPercent(rawExpression)
        justCommittedResult = false
        isSignatureShown = false
        renderExpressionAndPreview(evaluatePreview = true)
    }

    private fun onAllClearPressed() {
        rawExpression = ""
        lastPreviewText = ""
        previewColorMode = PREVIEW_NORMAL
        justCommittedResult = false
        isSignatureShown = false
        renderExpressionAndPreview(evaluatePreview = false)
    }

    private fun performBackspaceStep(fromRepeat: Boolean) {
        if (rawExpression.isEmpty()) {
            cancelBackspaceRepeat()
            return
        }
        if (fromRepeat) {
            UiUtils.performHaptic(binding.btnBackspace)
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
                lastPreviewText = sig.message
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
                rawExpression = canonical
                lastPreviewText = ""
                previewColorMode = PREVIEW_NORMAL
                justCommittedResult = true
                isSignatureShown = false
                renderExpressionAndPreview(evaluatePreview = false)
            }
            is EvalResult.Error -> {
                lastPreviewText = result.message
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
        binding.hsvExpression.post {
            binding.hsvExpression.fullScroll(View.FOCUS_RIGHT)
        }

        if (!evaluatePreview) {
            applyPreviewText(lastPreviewText, previewColorMode)
            return
        }

        if (rawExpression.isEmpty() || !hasOperationOrFunction(rawExpression)) {
            lastPreviewText = ""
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
                previewColorMode = PREVIEW_NORMAL
                applyPreviewText(formatted, PREVIEW_NORMAL)
            }
            is EvalResult.Error -> {
                lastPreviewText = res.message
                previewColorMode = PREVIEW_ERROR
                applyPreviewText(res.message, PREVIEW_ERROR)
            }
            EvalResult.Empty -> {
                lastPreviewText = ""
                previewColorMode = PREVIEW_NORMAL
                applyPreviewText("", PREVIEW_NORMAL)
            }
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
        prefs.memoryValue = "0"
        updateMemoryIndicators()
        showSnackbar(getString(R.string.msg_memory_cleared))
    }

    private fun recallMemory() {
        val memRaw = prefs.memoryValue
        val memFormatted = try {
            val bd = BigDecimal(memRaw).stripTrailingZeros()
            if (bd.compareTo(BigDecimal.ZERO) == 0) "0" else bd.toPlainString()
        } catch (_: NumberFormatException) {
            "0"
        }.replace('-', '−')

        rawExpression = if (justCommittedResult || rawExpression.isEmpty()) {
            memFormatted
        } else {
            val last = rawExpression.last()
            if (last == '+' || last == '−' || last == '×' || last == '÷' || last == '^' || last == '(' || last == '|') {
                rawExpression + memFormatted
            } else {
                "$rawExpression×$memFormatted"
            }
        }
        justCommittedResult = false
        isSignatureShown = false
        renderExpressionAndPreview(evaluatePreview = true)
    }

    private fun mutateMemory(add: Boolean) {
        if (isSignatureShown) return
        val currentOperand = resolveNumericOperandForMemory() ?: return
        val currentMem = try {
            BigDecimal(prefs.memoryValue)
        } catch (_: NumberFormatException) {
            BigDecimal.ZERO
        }
        val updated = if (add) currentMem.add(currentOperand) else currentMem.subtract(currentOperand)
        val clean = updated.stripTrailingZeros()
        prefs.memoryValue = if (clean.compareTo(BigDecimal.ZERO) == 0) "0" else clean.toPlainString()
        updateMemoryIndicators()
    }

    private fun resolveNumericOperandForMemory(): BigDecimal? {
        if (rawExpression.isEmpty()) return BigDecimal.ZERO
        return when (val eval = CalculatorEngine.evaluate(rawExpression, angleMode, isLivePreview = true)) {
            is EvalResult.Success -> eval.value
            EvalResult.Empty -> BigDecimal.ZERO
            is EvalResult.Error -> {
                showSnackbar(eval.message)
                null
            }
        }
    }

    private fun updateMemoryIndicators() {
        val hasMemory = try {
            BigDecimal(prefs.memoryValue).compareTo(BigDecimal.ZERO) != 0
        } catch (_: NumberFormatException) {
            false
        }

        val activeBg = R.drawable.bg_memory_pill_active
        val inactiveBg = R.drawable.bg_memory_pill
        binding.btnMr.setBackgroundResource(if (hasMemory) activeBg else inactiveBg)
        binding.btnMc.setBackgroundResource(if (hasMemory) activeBg else inactiveBg)
        binding.btnMr.setTextColor(if (hasMemory) colorAccentEquals else colorTextSecondary)
        binding.btnMc.setTextColor(if (hasMemory) colorAccentEquals else colorTextSecondary)
    }

    private fun updateScientificToggleAppearance() {
        binding.btnSciToggle.setTextColor(
            if (isScientificMode) colorAccentEquals else colorTextPrimary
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
        UiUtils.performConfirmHaptic(binding.btnCopy)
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
            showSnackbar(getString(R.string.msg_clipboard_empty))
            return
        }

        rawExpression = sanitized
        justCommittedResult = false
        isSignatureShown = false
        renderExpressionAndPreview(evaluatePreview = true)
        showSnackbar(getString(R.string.msg_pasted))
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
        private const val PRESS_SCALE = 0.94f
        private const val RELEASE_ANIM_MS = 90L
        private const val BACKSPACE_INITIAL_DELAY_MS = 360L
        private const val BACKSPACE_REPEAT_MS = 65L
        private const val SNACKBAR_DURATION_MS = 1600L

        private const val PREVIEW_NORMAL = 0
        private const val PREVIEW_ERROR = 1
        private const val PREVIEW_SIGNATURE = 2

        private const val STATE_EXPRESSION = "state_expression"
        private const val STATE_PREVIEW_TEXT = "state_preview_text"
        private const val STATE_PREVIEW_MODE = "state_preview_mode"
        private const val STATE_SCI_MODE = "state_sci_mode"
        private const val STATE_INV_MODE = "state_inv_mode"
        private const val STATE_ANGLE_MODE = "state_angle_mode"
        private const val STATE_SIGNATURE_SHOWN = "state_signature_shown"
        private const val STATE_JUST_COMMITTED = "state_just_committed"
    }
}
