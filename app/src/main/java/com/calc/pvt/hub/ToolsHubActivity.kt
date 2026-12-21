package com.calc.pvt.hub

import android.animation.ValueAnimator
import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.TextViewCompat
import androidx.recyclerview.widget.GridLayoutManager
import com.calc.pvt.R
import com.calc.pvt.core.PreferencesStore
import com.calc.pvt.core.ScreenWakeHelper
import com.calc.pvt.core.UiUtils
import com.calc.pvt.databinding.ActivityToolsHubBinding
import kotlin.math.abs

/**
 * Tools & Converters Hub displaying Daily Tools (14) as Tab 1 and Unit Converter (16) as Tab 2,
 * with live usage-sorted search, responsive GridLayoutManager, and dynamic WindowInsets.
 */
class ToolsHubActivity : AppCompatActivity() {

    private lateinit var binding: ActivityToolsHubBinding
    private lateinit var prefs: PreferencesStore
    private lateinit var usageTracker: ToolUsageTracker
    private lateinit var gridLayoutManager: GridLayoutManager
    private lateinit var toolAdapter: ToolHubAdapter

    private val mainHandler = Handler(Looper.getMainLooper())
    private val decelerateInterpolator = DecelerateInterpolator()

    private var activeCategory: ToolCategory = ToolCategory.DAILY_TOOL
    private var currentQuery: String = ""
    private var lastMeasuredWidthPx: Int = -1
    private var currentSpanCount: Int = 2

    private var colorTextPrimary: Int = 0
    private var colorTextSecondary: Int = 0

    private val hideSnackbarRunnable = Runnable {
        val snackbar = binding.tvHubSnackbar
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
        binding = ActivityToolsHubBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = PreferencesStore.getInstance(this)
        ScreenWakeHelper.apply(this)
        usageTracker = ToolUsageTracker.getInstance(this)
        colorTextPrimary = ContextCompat.getColor(this, R.color.hub_tab_active_text)
        colorTextSecondary = ContextCompat.getColor(this, R.color.hub_card_subtitle)

        UiUtils.applySystemBarInsets(binding.rootToolsCanvas, includeIme = true) { _, _, _, _ ->
            updateGridSpanFromContainer()
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                UiUtils.hideImeAndFinish(this@ToolsHubActivity)
            }
        })

        if (savedInstanceState != null) {
            activeCategory = try {
                ToolCategory.valueOf(
                    savedInstanceState.getString(STATE_CATEGORY, ToolCategory.DAILY_TOOL.name)
                )
            } catch (_: IllegalArgumentException) {
                ToolCategory.DAILY_TOOL
            }
            currentQuery = savedInstanceState.getString(STATE_QUERY, "")
        } else {
            val requestedCategory = intent.getStringExtra(EXTRA_INITIAL_CATEGORY)
            if (!requestedCategory.isNullOrEmpty()) {
                activeCategory = try {
                    ToolCategory.valueOf(requestedCategory)
                } catch (_: IllegalArgumentException) {
                    ToolCategory.DAILY_TOOL
                }
            }
        }

        setupTopBar()
        setupTabs()
        setupSearchBar()
        setupGrid()
        setupResponsiveSpanListener()

        updateTabUi()
        refreshToolsList()
    }

    override fun onResume() {
        super.onResume()
        ScreenWakeHelper.apply(this)
        updateGridSpanFromContainer()
        refreshToolsList()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateGridSpanFromContainer()
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        updateGridSpanFromContainer()
    }

    override fun onPause() {
        mainHandler.removeCallbacks(hideSnackbarRunnable)
        binding.tvHubSnackbar.animate().cancel()
        binding.tvHubSnackbar.visibility = View.GONE
        super.onPause()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        if (::binding.isInitialized) {
            binding.rvToolsGrid.adapter = null
        }
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_CATEGORY, activeCategory.name)
        outState.putString(STATE_QUERY, currentQuery)
    }

    private fun setupTopBar() {
        binding.btnBack.setOnClickListener {
            UiUtils.performHaptic(it)
            UiUtils.hideImeAndFinish(this)
        }
    }

    private fun setupTabs() {
        // Auto-size single-line tab text so labels never wrap or clip on 320dp or 1.3x fontScale
        listOf(binding.tabDailyTools, binding.tabUnitConverter).forEach { tab ->
            TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                tab,
                10,
                14,
                1,
                TypedValue.COMPLEX_UNIT_SP
            )
        }

        binding.tabDailyTools.setOnClickListener {
            if (activeCategory != ToolCategory.DAILY_TOOL) {
                UiUtils.performHaptic(it)
                activeCategory = ToolCategory.DAILY_TOOL
                updateTabUi()
                refreshToolsList()
            }
        }

        binding.tabUnitConverter.setOnClickListener {
            if (activeCategory != ToolCategory.UNIT_CONVERTER) {
                UiUtils.performHaptic(it)
                activeCategory = ToolCategory.UNIT_CONVERTER
                updateTabUi()
                refreshToolsList()
            }
        }
    }

    private fun setupSearchBar() {
        if (currentQuery.isNotEmpty()) {
            binding.etSearchTools.setText(currentQuery)
            binding.etSearchTools.setSelection(currentQuery.length)
            binding.btnClearSearch.visibility = View.VISIBLE
        }

        binding.etSearchTools.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                currentQuery = s?.toString() ?: ""
                binding.btnClearSearch.visibility = if (currentQuery.isNotEmpty()) View.VISIBLE else View.GONE
                refreshToolsList()
            }
        })

        binding.btnClearSearch.setOnClickListener {
            UiUtils.performHaptic(it)
            binding.etSearchTools.setText("")
        }
    }

    private fun setupGrid() {
        val initWidthDp = resources.configuration.screenWidthDp.toFloat()
        currentSpanCount = computeGridSpanCount(initWidthDp)
        gridLayoutManager = GridLayoutManager(this, currentSpanCount)
        toolAdapter = ToolHubAdapter(
            animationsEnabled = { areSystemAnimationsEnabled() },
            onToolClick = { item -> onToolSelected(item) }
        )
        toolAdapter.setIconSizePx(UiUtils.dpToPx(this, computeHubIconDp(initWidthDp)))

        binding.rvToolsGrid.apply {
            layoutManager = gridLayoutManager
            adapter = toolAdapter
            setHasFixedSize(true)
        }
    }

    private fun setupResponsiveSpanListener() {
        binding.rootToolsCanvas.addOnLayoutChangeListener { _, left, _, right, _, _, _, _, _ ->
            val w = right - left
            if (w <= 0) return@addOnLayoutChangeListener
            if (abs(w - lastMeasuredWidthPx) >= 4) {
                lastMeasuredWidthPx = w
                updateGridSpanFromContainer()
            }
        }
    }

    private fun updateGridSpanFromContainer() {
        val root = binding.rootToolsCanvas
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val usableWidthDp = if (root.width > 0) {
            (root.width - root.paddingLeft - root.paddingRight) / density
        } else {
            resources.configuration.screenWidthDp.toFloat()
        }
        val targetSpan = computeGridSpanCount(usableWidthDp)
        if (targetSpan != currentSpanCount) {
            currentSpanCount = targetSpan
            gridLayoutManager.spanCount = targetSpan
        }
        toolAdapter.setIconSizePx(UiUtils.dpToPx(this, computeHubIconDp(usableWidthDp)))
    }

    private fun updateTabUi() {
        val dailySelected = activeCategory == ToolCategory.DAILY_TOOL
        if (dailySelected) {
            binding.tabDailyTools.setBackgroundResource(R.drawable.bg_tab_pill_active)
            binding.tabDailyTools.setTextColor(colorTextPrimary)
            binding.tabUnitConverter.background = null
            binding.tabUnitConverter.setTextColor(colorTextSecondary)
        } else {
            binding.tabUnitConverter.setBackgroundResource(R.drawable.bg_tab_pill_active)
            binding.tabUnitConverter.setTextColor(colorTextPrimary)
            binding.tabDailyTools.background = null
            binding.tabDailyTools.setTextColor(colorTextSecondary)
        }
    }

    private fun refreshToolsList() {
        val baseList = ToolRegistry.forCategory(activeCategory)
        val filteredSorted = usageTracker.filterAndSort(baseList, currentQuery)
        toolAdapter.submitList(filteredSorted)

        val empty = filteredSorted.isEmpty()
        binding.tvHubEmpty.visibility = if (empty) View.VISIBLE else View.GONE
        binding.rvToolsGrid.visibility = if (empty) View.GONE else View.VISIBLE
    }

    private fun onToolSelected(tool: ToolItem) {
        when (val result = ToolRouter.openTool(this, tool, usageTracker)) {
            is ToolRouter.DispatchResult.Ready -> refreshToolsList()
            is ToolRouter.DispatchResult.PendingModule -> {
                refreshToolsList()
                showSnackbar(getString(R.string.hub_module_ready, result.tool.title, result.routeKey))
            }
        }
    }

    private fun showSnackbar(message: String) {
        mainHandler.removeCallbacks(hideSnackbarRunnable)
        val snackbar = binding.tvHubSnackbar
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

    companion object {
        const val EXTRA_INITIAL_CATEGORY = "extra_hub_initial_category"

        private const val STATE_CATEGORY = "state_hub_category"
        private const val STATE_QUERY = "state_hub_query"

        fun computeGridSpanCount(usableWidthDp: Float): Int {
            return when {
                usableWidthDp >= 840f -> 4
                usableWidthDp >= 560f -> 3
                else -> 2
            }
        }

        fun computeHubIconDp(usableWidthDp: Float): Float {
            return when {
                usableWidthDp >= 600f -> 24f
                usableWidthDp < 350f -> 20f
                else -> 22f
            }
        }
    }
}
