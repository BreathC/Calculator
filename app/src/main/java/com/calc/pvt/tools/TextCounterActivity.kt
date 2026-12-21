package com.calc.pvt.tools

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.content.ContextCompat
import androidx.core.widget.TextViewCompat
import com.calc.pvt.R
import com.calc.pvt.core.AppExecutors
import com.calc.pvt.core.PreferencesStore
import com.calc.pvt.core.ScreenWakeHelper
import com.calc.pvt.core.UiUtils
import com.calc.pvt.databinding.ActivityTextCounterBinding
import com.calc.pvt.engine.NumberFormatter
import com.calc.pvt.tools.engine.TextCounterEngine
import com.calc.pvt.tools.engine.TextCounterEngine.TextStats
import com.calc.pvt.ui.NeuDrawable
import java.io.File
import java.math.BigDecimal
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pro Text Counter (Daily Tool #12):
 * - Unicode grapheme, Bengali/Hindi, Emoji ZWJ, URL/Email/Number, UTF-8 byte & time analytics
 * - Runs on AppExecutors.compute with 120ms debounce & generation cancellation (500K+ smooth)
 * - Adaptive EditText height + responsive 2/3-column #151619 metric cards
 * - TransactionTooLargeException immune: never stores draft text in Bundle
 */
class TextCounterActivity : AppCompatActivity() {

    private lateinit var binding: ActivityTextCounterBinding
    private lateinit var prefs: PreferencesStore
    private lateinit var analyzer: TextCounterEngine.DebouncedAnalyzer

    private val mainHandler = Handler(Looper.getMainLooper())
    private val decelerateInterpolator = DecelerateInterpolator()
    private val loadCancelled = AtomicBoolean(false)

    private var draftKey: String = ""
    private var suppressWatcher = false
    private var currentStats: TextStats = TextStats.EMPTY

    private var lastWidthPx: Int = -1
    private var lastHeightPx: Int = -1
    private var currentColumns: Int = -1

    private val valueViews = ArrayList<AppCompatTextView>(METRIC_COUNT)
    private var colorTextPrimary: Int = 0
    private var colorTextSecondary: Int = 0
    private var colorAccentEquals: Int = 0

    private val hideSnackbarRunnable = Runnable {
        val snackbar = binding.tvTextSnackbar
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
        binding = ActivityTextCounterBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = PreferencesStore.getInstance(this)
        ScreenWakeHelper.apply(this)
        colorTextPrimary = ContextCompat.getColor(this, R.color.text_primary)
        colorTextSecondary = ContextCompat.getColor(this, R.color.text_secondary)
        colorAccentEquals = ContextCompat.getColor(this, R.color.accent_equals)

        draftKey = savedInstanceState?.getString(STATE_DRAFT_KEY) ?: UUID.randomUUID().toString()

        analyzer = TextCounterEngine.DebouncedAnalyzer { stats ->
            if (!isFinishing && !isDestroyed) {
                currentStats = stats
                binding.tvLiveBadge.text = "Unicode • Live"
                renderStats(stats)
            }
        }

        UiUtils.applySystemBarInsets(binding.rootTextCounterCanvas, includeIme = true) { _, _, _, _ ->
            applyAdaptiveMetricsLayout(force = false)
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                UiUtils.hideImeAndFinish(this@TextCounterActivity)
            }
        })

        setupTopAndActions()
        setupEditor()
        setupResponsiveObserver()

        val initialCols = computeColumnsFromResources()
        rebuildMetricCardsGrid(initialCols)
        renderStats(TextStats.EMPTY)

        restoreDraft(savedInstanceState)
    }

    override fun onResume() {
        super.onResume()
        ScreenWakeHelper.apply(this)
        applyAdaptiveMetricsLayout(force = false)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyAdaptiveMetricsLayout(force = true)
    }

    override fun onPause() {
        mainHandler.removeCallbacks(hideSnackbarRunnable)
        binding.tvTextSnackbar.animate().cancel()
        binding.tvTextSnackbar.visibility = View.GONE
        val currentText = binding.etTextInput.text?.toString().orEmpty()
        DraftStore.saveToCacheFileAsync(applicationContext, currentText)
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // CRITICAL: Never put large text inside Bundle (prevents TransactionTooLargeException on 500K chars).
        val currentText = binding.etTextInput.text?.toString().orEmpty()
        DraftStore.putMemoryDraft(draftKey, currentText)
        DraftStore.saveToCacheFileAsync(applicationContext, currentText)

        outState.putString(STATE_DRAFT_KEY, draftKey)
        outState.putInt(STATE_SEL_START, binding.etTextInput.selectionStart.coerceAtLeast(0))
        outState.putInt(STATE_SEL_END, binding.etTextInput.selectionEnd.coerceAtLeast(0))
    }

    override fun onDestroy() {
        loadCancelled.set(true)
        analyzer.cancelAll()
        mainHandler.removeCallbacksAndMessages(null)
        if (isFinishing) {
            DraftStore.clearMemoryDraft(draftKey)
        }
        super.onDestroy()
    }

    private fun setupTopAndActions() {
        TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
            binding.tvTextCounterTitle,
            14,
            19,
            1,
            TypedValue.COMPLEX_UNIT_SP
        )

        binding.btnBack.setOnClickListener {
            UiUtils.performHaptic(it)
            UiUtils.hideImeAndFinish(this)
        }

        binding.btnPasteText.background = NeuDrawable.createFunctionKey(this, cornerRadiusDp = 12f)
        binding.btnCopySummary.background = NeuDrawable.createOperatorKey(this, cornerRadiusDp = 12f)
        binding.btnClearText.background = NeuDrawable.createFunctionKey(this, cornerRadiusDp = 12f)

        binding.btnPasteText.setOnClickListener {
            UiUtils.performHaptic(it)
            pasteFromClipboard()
        }

        binding.btnCopySummary.setOnClickListener {
            UiUtils.performHaptic(it)
            copySummary()
        }

        binding.btnClearText.setOnClickListener {
            UiUtils.performHaptic(it)
            clearDraft()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupEditor() {
        binding.etTextInput.setOnTouchListener { view, event ->
            val canScroll = view.canScrollVertically(1) || view.canScrollVertically(-1)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    view.parent?.requestDisallowInterceptTouchEvent(canScroll)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.parent?.requestDisallowInterceptTouchEvent(false)
                }
            }
            false
        }

        binding.etTextInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (suppressWatcher) return
                val text = s?.toString().orEmpty()
                if (text.length > 10_000) {
                    binding.tvLiveBadge.text = "Analyzing…"
                }
                analyzer.submit(text)
            }
        })
    }

    private fun setupResponsiveObserver() {
        binding.rootTextCounterCanvas.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            applyAdaptiveMetricsLayout(force = false)
        }
    }

    private fun applyAdaptiveMetricsLayout(force: Boolean) {
        val root = binding.rootTextCounterCanvas
        val usableWidthPx = (root.width - root.paddingLeft - root.paddingRight).coerceAtLeast(0)
        val usableHeightPx = (root.height - root.paddingTop - root.paddingBottom).coerceAtLeast(0)
        if (usableWidthPx == 0 || usableHeightPx == 0) return

        val deltaW = abs(usableWidthPx - lastWidthPx)
        val deltaH = abs(usableHeightPx - lastHeightPx)
        if (!force && deltaW < 4 && deltaH < 4) return

        lastWidthPx = usableWidthPx
        lastHeightPx = usableHeightPx

        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val usableWidthDp = usableWidthPx / density
        val usableHeightDp = usableHeightPx / density

        // Adaptive editor height so metric cards remain accessible in Portrait, Landscape & Split-Screen
        val minEditorPx = UiUtils.dpToPx(this, if (usableHeightDp < 360f) 84f else 112f)
        val maxEditorPx = UiUtils.dpToPx(this, if (usableHeightDp < 360f) 128f else 220f)
        val targetEditorPx = (usableHeightPx * 0.28f).roundToInt().coerceIn(minEditorPx, maxEditorPx)

        val editorLp = binding.etTextInput.layoutParams
        if (editorLp != null && abs(editorLp.height - targetEditorPx) >= 4) {
            editorLp.height = targetEditorPx
            binding.etTextInput.layoutParams = editorLp
        }

        val targetCols = if (usableWidthDp >= 560f) 3 else 2
        if (targetCols != currentColumns) {
            rebuildMetricCardsGrid(targetCols)
            renderStats(currentStats)
        }
    }

    private fun computeColumnsFromResources(): Int {
        val widthDp = resources.configuration.screenWidthDp.toFloat()
        return if (widthDp >= 560f) 3 else 2
    }

    private fun rebuildMetricCardsGrid(columns: Int) {
        currentColumns = columns
        val container = binding.metricsGridContainer
        container.removeAllViews()
        valueViews.clear()

        val gapPx = UiUtils.dpToPx(this, 8f)
        val cardPadH = UiUtils.dpToPx(this, 12f)
        val cardPadV = UiUtils.dpToPx(this, 10f)

        var idx = 0
        while (idx < METRIC_LABELS.size) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (idx + columns < METRIC_LABELS.size) {
                        bottomMargin = gapPx
                    }
                }
            }

            for (col in 0 until columns) {
                val metricIndex = idx + col
                if (metricIndex >= METRIC_LABELS.size) break

                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setBackgroundResource(R.drawable.bg_obsidian_card)
                    setPadding(cardPadH, cardPadV, cardPadH, cardPadV)
                    layoutParams = LinearLayout.LayoutParams(
                        0,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        1f
                    ).apply {
                        if (col < columns - 1) {
                            marginEnd = gapPx
                        }
                    }
                }

                val tvValue = AppCompatTextView(this).apply {
                    includeFontPadding = false
                    maxLines = 1
                    gravity = Gravity.START
                    setTextColor(colorAccentEquals)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                        this,
                        12,
                        18,
                        1,
                        TypedValue.COMPLEX_UNIT_SP
                    )
                }

                val tvLabel = AppCompatTextView(this).apply {
                    text = METRIC_LABELS[metricIndex]
                    includeFontPadding = false
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setTextColor(colorTextSecondary)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        topMargin = UiUtils.dpToPx(this@TextCounterActivity, 4f)
                    }
                }

                card.addView(tvValue)
                card.addView(tvLabel)
                row.addView(card)
                valueViews.add(tvValue)
            }

            container.addView(row)
            idx += columns
        }
    }

    private fun renderStats(stats: TextStats) {
        if (valueViews.size < METRIC_COUNT) return
        val indian = prefs.indianGrouping

        valueViews[0].text = formatCount(stats.charsWithSpaces, indian)
        valueViews[1].text = formatCount(stats.charsWithoutSpaces, indian)
        valueViews[2].text = formatCount(stats.words, indian)
        valueViews[3].text = formatCount(stats.sentences, indian)
        valueViews[4].text = formatCount(stats.paragraphs, indian)
        valueViews[5].text = formatCount(stats.lines, indian)
        valueViews[6].text = TextCounterEngine.formatDuration(stats.readingTimeSeconds)
        valueViews[7].text = TextCounterEngine.formatDuration(stats.speakingTimeSeconds)
        valueViews[8].text = formatCount(stats.utf8Bytes, indian)
        valueViews[9].text = formatCount(stats.urls, indian)
        valueViews[10].text = formatCount(stats.emails, indian)
        valueViews[11].text = formatCount(stats.numbers, indian)
    }

    private fun formatCount(value: Int, indianGrouping: Boolean): String {
        return NumberFormatter.format(BigDecimal.valueOf(value.toLong()), indianGrouping, 0)
    }

    private fun pasteFromClipboard() {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val clip = clipboard?.primaryClip
        if (clip == null || clip.itemCount == 0) {
            showSnackbar("Clipboard is empty")
            return
        }
        val pasted = clip.getItemAt(0).coerceToText(this)?.toString().orEmpty()
        if (pasted.isEmpty()) {
            showSnackbar("Clipboard is empty")
            return
        }

        val editable = binding.etTextInput.text
        if (editable == null || editable.isEmpty()) {
            binding.etTextInput.setText(pasted)
            binding.etTextInput.setSelection(pasted.length)
        } else {
            val start = binding.etTextInput.selectionStart.coerceIn(0, editable.length)
            val end = binding.etTextInput.selectionEnd.coerceIn(0, editable.length)
            val minIdx = minOf(start, end)
            val maxIdx = maxOf(start, end)
            editable.replace(minIdx, maxIdx, pasted)
        }
        showSnackbar("Text pasted")
    }

    private fun copySummary() {
        val s = currentStats
        val indian = prefs.indianGrouping
        val summary = buildString {
            appendLine("Text Counter Summary")
            appendLine("Characters (with spaces): ${formatCount(s.charsWithSpaces, indian)}")
            appendLine("Characters (no spaces): ${formatCount(s.charsWithoutSpaces, indian)}")
            appendLine("Words: ${formatCount(s.words, indian)}")
            appendLine("Sentences: ${formatCount(s.sentences, indian)}")
            appendLine("Paragraphs: ${formatCount(s.paragraphs, indian)}")
            appendLine("Lines: ${formatCount(s.lines, indian)}")
            appendLine("Reading Time: ${TextCounterEngine.formatDuration(s.readingTimeSeconds)}")
            appendLine("Speaking Time: ${TextCounterEngine.formatDuration(s.speakingTimeSeconds)}")
            appendLine("UTF-8 Bytes: ${formatCount(s.utf8Bytes, indian)}")
            appendLine("URLs: ${formatCount(s.urls, indian)}")
            appendLine("Emails: ${formatCount(s.emails, indian)}")
            append("Numbers: ${formatCount(s.numbers, indian)}")
        }
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("Text Counter Summary", summary))
        UiUtils.performConfirmHaptic(binding.btnCopySummary)
        showSnackbar("Summary copied")
    }

    private fun clearDraft() {
        analyzer.cancelAll()
        DraftStore.clearMemoryDraft(draftKey)
        DraftStore.saveToCacheFileAsync(applicationContext, "")

        suppressWatcher = true
        binding.etTextInput.setText("")
        suppressWatcher = false

        currentStats = TextStats.EMPTY
        binding.tvLiveBadge.text = "Unicode • Live"
        renderStats(TextStats.EMPTY)
        showSnackbar("Cleared")
    }

    private fun restoreDraft(savedInstanceState: Bundle?) {
        if (savedInstanceState != null) {
            val memDraft = DraftStore.takeMemoryDraft(draftKey)
            if (memDraft != null) {
                applyRestoredText(
                    memDraft,
                    savedInstanceState.getInt(STATE_SEL_START, memDraft.length),
                    savedInstanceState.getInt(STATE_SEL_END, memDraft.length)
                )
                return
            }
        }

        val savedStart = savedInstanceState?.getInt(STATE_SEL_START, -1) ?: -1
        val savedEnd = savedInstanceState?.getInt(STATE_SEL_END, -1) ?: -1
        DraftStore.loadFromCacheFileAsync(applicationContext, loadCancelled) { diskDraft ->
            if (isFinishing || isDestroyed) return@loadFromCacheFileAsync
            if (diskDraft.isNotEmpty() && binding.etTextInput.text.isNullOrEmpty()) {
                val start = if (savedStart >= 0) savedStart else diskDraft.length
                val end = if (savedEnd >= 0) savedEnd else diskDraft.length
                applyRestoredText(diskDraft, start, end)
            }
        }
    }

    private fun applyRestoredText(text: String, selStart: Int, selEnd: Int) {
        suppressWatcher = true
        binding.etTextInput.setText(text)
        val safeStart = selStart.coerceIn(0, text.length)
        val safeEnd = selEnd.coerceIn(safeStart, text.length)
        binding.etTextInput.setSelection(safeStart, safeEnd)
        suppressWatcher = false

        if (text.length > 10_000) {
            binding.tvLiveBadge.text = "Analyzing…"
        }
        analyzer.submit(text)
    }

    private fun showSnackbar(message: String) {
        mainHandler.removeCallbacks(hideSnackbarRunnable)
        val snackbar = binding.tvTextSnackbar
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

    /**
     * Thread-safe draft storage backing large 500K+ texts across rotation and process restarts
     * without touching Binder Parcel IPC limits.
     */
    private object DraftStore {
        private const val DRAFT_FILE_NAME = "text_counter_draft.txt"
        private val memoryDrafts = ConcurrentHashMap<String, String>()

        fun putMemoryDraft(key: String, text: String) {
            if (memoryDrafts.size > 4) {
                memoryDrafts.clear()
            }
            memoryDrafts[key] = text
        }

        fun takeMemoryDraft(key: String): String? = memoryDrafts.remove(key)

        fun clearMemoryDraft(key: String) {
            memoryDrafts.remove(key)
        }

        fun saveToCacheFileAsync(appContext: Context, text: String) {
            AppExecutors.runIo {
                try {
                    val file = File(appContext.cacheDir, DRAFT_FILE_NAME)
                    if (text.isEmpty()) {
                        if (file.exists()) file.delete()
                    } else {
                        file.writeText(text, Charsets.UTF_8)
                    }
                } catch (_: Exception) {
                    // Best-effort cache persistence; ignore storage errors safely
                }
            }
        }

        fun loadFromCacheFileAsync(
            appContext: Context,
            cancelled: AtomicBoolean,
            onLoaded: (String) -> Unit
        ) {
            AppExecutors.runIo {
                if (cancelled.get()) return@runIo
                val text = try {
                    val file = File(appContext.cacheDir, DRAFT_FILE_NAME)
                    if (file.exists()) file.readText(Charsets.UTF_8) else ""
                } catch (_: Exception) {
                    ""
                }
                if (!cancelled.get()) {
                    AppExecutors.postMain {
                        if (!cancelled.get()) {
                            onLoaded(text)
                        }
                    }
                }
            }
        }
    }

    companion object {
        private const val STATE_DRAFT_KEY = "state_text_draft_key"
        private const val STATE_SEL_START = "state_text_sel_start"
        private const val STATE_SEL_END = "state_text_sel_end"

        private val METRIC_LABELS = listOf(
            "Chars (with spaces)",
            "Chars (no spaces)",
            "Words",
            "Sentences",
            "Paragraphs",
            "Lines",
            "Reading Time",
            "Speaking Time",
            "UTF-8 Bytes",
            "URLs",
            "Emails",
            "Numbers"
        )
        private val METRIC_COUNT = METRIC_LABELS.size
    }
}
