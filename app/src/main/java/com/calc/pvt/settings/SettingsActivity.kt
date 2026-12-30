package com.calc.pvt.settings

import android.os.Bundle
import android.util.TypedValue
import android.widget.SeekBar
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.content.ContextCompat
import androidx.core.widget.TextViewCompat
import com.calc.pvt.R
import com.calc.pvt.core.HapticEngine
import com.calc.pvt.core.PreferencesStore
import com.calc.pvt.core.ScreenWakeHelper
import com.calc.pvt.core.UiUtils
import com.calc.pvt.databinding.ActivitySettingsBinding
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Clean, minimal Settings Activity wired strictly to [PreferencesStore]
 * (Haptics, Number Grouping, Decimal Precision, Default Angle Unit, Keep Screen On,
 * Floating Calculator default opacity). Strictly omits About/Version/Privacy rows.
 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var prefs: PreferencesStore

    private var colorTextPrimary = 0
    private var colorTextSecondary = 0
    private var colorAccentEquals = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        UiUtils.configureObsidianSystemBars(this)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = PreferencesStore.getInstance(this)
        ScreenWakeHelper.apply(this)
        colorTextPrimary = ContextCompat.getColor(this, R.color.text_primary)
        colorTextSecondary = ContextCompat.getColor(this, R.color.text_secondary)
        colorAccentEquals = ContextCompat.getColor(this, R.color.accent_equals)

        UiUtils.applySystemBarInsets(binding.rootSettingsCanvas, includeIme = true)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                UiUtils.hideImeAndFinish(this@SettingsActivity)
            }
        })

        setupHeader()
        setupControls()
        renderAllPreferences()
    }

    override fun onResume() {
        super.onResume()
        ScreenWakeHelper.apply(this)
        renderAllPreferences()
    }

    private fun setupHeader() {
        TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
            binding.tvSettingsTitle,
            14,
            19,
            1,
            TypedValue.COMPLEX_UNIT_SP
        )

        binding.btnBack.setOnClickListener {
            UiUtils.performHaptic(it)
            UiUtils.hideImeAndFinish(this)
        }
    }

    private fun setupControls() {
        binding.rowHaptics.setOnClickListener {
            val enabled = !prefs.hapticsEnabled
            prefs.hapticsEnabled = enabled
            if (enabled) {
                HapticEngine.confirm(it)
            }
            renderHapticsPill()
        }

        binding.tabGroupingIntl.setOnClickListener {
            HapticEngine.action(it)
            prefs.indianGrouping = false
            renderGroupingTabs()
        }
        binding.tabGroupingIndian.setOnClickListener {
            HapticEngine.action(it)
            prefs.indianGrouping = true
            renderGroupingTabs()
        }

        binding.btnPrecisionMinus.setOnClickListener {
            if (prefs.decimalPrecision > PreferencesStore.MIN_PRECISION) {
                prefs.decimalPrecision -= 1
                HapticEngine.tick(it)
                renderPrecision()
            } else {
                HapticEngine.reject(it)
            }
        }
        binding.btnPrecisionPlus.setOnClickListener {
            if (prefs.decimalPrecision < PreferencesStore.MAX_PRECISION) {
                prefs.decimalPrecision += 1
                HapticEngine.tick(it)
                renderPrecision()
            } else {
                HapticEngine.reject(it)
            }
        }

        binding.tabAngleDeg.setOnClickListener {
            HapticEngine.action(it)
            prefs.defaultAngleMode = PreferencesStore.ANGLE_DEG
            renderAngleTabs()
        }
        binding.tabAngleRad.setOnClickListener {
            HapticEngine.action(it)
            prefs.defaultAngleMode = PreferencesStore.ANGLE_RAD
            renderAngleTabs()
        }

        binding.rowKeepScreenOn.setOnClickListener {
            val enabled = !prefs.keepScreenOn
            prefs.keepScreenOn = enabled
            ScreenWakeHelper.apply(this)
            if (enabled) HapticEngine.confirm(it) else HapticEngine.action(it)
            renderKeepScreenOnPill()
        }

        var lastOpacityHapticStep = (prefs.floatingOpacity.coerceIn(0.30f, 1.0f) * 100f).roundToInt() / 5
        binding.seekDefaultFloatingOpacity.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val pct = (30 + progress).coerceIn(30, 100)
                binding.tvDefaultOpacityPct.text = "${pct}%"
                if (fromUser) {
                    prefs.floatingOpacity = pct / 100f
                    val step = pct / 5
                    if (step != lastOpacityHapticStep) {
                        lastOpacityHapticStep = step
                        seekBar?.let { HapticEngine.tick(it) }
                    }
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                val pct = (30 + (seekBar?.progress ?: 65)).coerceIn(30, 100)
                prefs.floatingOpacity = pct / 100f
            }
        })
    }

    private fun renderAllPreferences() {
        renderHapticsPill()
        renderGroupingTabs()
        renderPrecision()
        renderAngleTabs()
        renderKeepScreenOnPill()
        renderFloatingOpacity()
    }

    private fun renderHapticsPill() {
        styleBooleanPill(binding.pillHaptics, prefs.hapticsEnabled)
    }

    private fun renderKeepScreenOnPill() {
        styleBooleanPill(binding.pillKeepScreenOn, prefs.keepScreenOn)
    }

    private fun styleBooleanPill(view: AppCompatTextView, enabled: Boolean) {
        if (enabled) {
            view.text = "ON"
            view.setBackgroundResource(R.drawable.bg_memory_pill_active)
            view.setTextColor(colorAccentEquals)
        } else {
            view.text = "OFF"
            view.setBackgroundResource(R.drawable.bg_memory_pill)
            view.setTextColor(colorTextSecondary)
        }
    }

    private fun renderGroupingTabs() {
        if (prefs.indianGrouping) {
            styleTab(binding.tabGroupingIndian, binding.tabGroupingIntl)
        } else {
            styleTab(binding.tabGroupingIntl, binding.tabGroupingIndian)
        }
    }

    private fun renderPrecision() {
        val p = prefs.decimalPrecision
        binding.tvPrecisionValue.text = String.format(Locale.getDefault(), "%d", p)
        binding.btnPrecisionMinus.alpha = if (p <= PreferencesStore.MIN_PRECISION) 0.4f else 1f
        binding.btnPrecisionPlus.alpha = if (p >= PreferencesStore.MAX_PRECISION) 0.4f else 1f
    }

    private fun renderAngleTabs() {
        if (prefs.defaultAngleMode == PreferencesStore.ANGLE_RAD) {
            styleTab(binding.tabAngleRad, binding.tabAngleDeg)
        } else {
            styleTab(binding.tabAngleDeg, binding.tabAngleRad)
        }
    }

    private fun renderFloatingOpacity() {
        val pct = (prefs.floatingOpacity.coerceIn(0.30f, 1.0f) * 100f).roundToInt().coerceIn(30, 100)
        binding.seekDefaultFloatingOpacity.progress = pct - 30
        binding.tvDefaultOpacityPct.text = "${pct}%"
    }

    private fun styleTab(active: AppCompatTextView, inactive: AppCompatTextView) {
        listOf(active, inactive).forEach { tab ->
            tab.maxLines = 1
            tab.ellipsize = android.text.TextUtils.TruncateAt.END
            TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                tab,
                9,
                13,
                1,
                TypedValue.COMPLEX_UNIT_SP
            )
        }
        active.setBackgroundResource(R.drawable.bg_tab_pill_active)
        active.setTextColor(colorTextPrimary)
        inactive.background = null
        inactive.setTextColor(colorTextSecondary)
    }
}
