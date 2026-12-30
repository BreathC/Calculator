package com.calc.pvt.os

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toDrawable
import com.calc.pvt.MainActivity
import com.calc.pvt.R
import com.calc.pvt.core.HapticEngine
import com.calc.pvt.core.PreferencesStore
import com.calc.pvt.core.ScreenWakeHelper
import com.calc.pvt.core.UiUtils
import com.calc.pvt.databinding.DialogProcessTextBinding
import com.calc.pvt.engine.AngleMode
import com.calc.pvt.engine.BrandSignatureHelper
import com.calc.pvt.engine.CalculatorEngine
import com.calc.pvt.engine.EvalResult
import com.calc.pvt.engine.ExpressionInputSanitizer
import com.calc.pvt.engine.NumberFormatter
import com.calc.pvt.overlay.FloatingOverlayService
import com.calc.pvt.ui.NeuDrawable

/**
 * Select-to-Calculate Activity handling [Intent.ACTION_PROCESS_TEXT] from external apps.
 * Sanitizes selected text via [ExpressionInputSanitizer], evaluates via [CalculatorEngine],
 * and renders a floating artifact-free rounded obsidian dialog with Copy & Open-in-Calculator.
 */
class ProcessTextActivity : AppCompatActivity() {

    private lateinit var binding: DialogProcessTextBinding
    private lateinit var prefs: PreferencesStore

    private var sanitizedExpr: String = ""
    private var resultToCopy: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = DialogProcessTextBinding.inflate(layoutInflater)
        setContentView(binding.root)

        configureFloatingWindow()

        prefs = PreferencesStore.getInstance(this)
        ScreenWakeHelper.apply(this)
        binding.btnProcessCopy.background = NeuDrawable.createFunctionKey(this, cornerRadiusDp = 12f)
        binding.btnProcessOpenApp.background = NeuDrawable.createEqualsKey(this, cornerRadiusDp = 12f)

        val selectedText = intent?.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
        sanitizedExpr = ExpressionInputSanitizer.sanitize(selectedText)

        evaluateAndRender()

        binding.btnProcessClose.setOnClickListener {
            UiUtils.performHaptic(it)
            finish()
        }

        binding.btnProcessCopy.setOnClickListener {
            if (resultToCopy.isEmpty()) {
                HapticEngine.reject(it)
                Toast.makeText(this, getString(R.string.msg_nothing_to_copy), Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            clipboard?.setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), resultToCopy))
            HapticEngine.confirm(it)
            Toast.makeText(this, getString(R.string.msg_copied), Toast.LENGTH_SHORT).show()
            finish()
        }

        binding.btnProcessOpenApp.setOnClickListener {
            UiUtils.performHaptic(it)
            val openIntent = Intent(this, MainActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP
                )
                putExtra(FloatingOverlayService.EXTRA_EXPANDED_EXPRESSION, sanitizedExpr)
            }
            startActivity(openIntent)
            finish()
        }
    }

    override fun onResume() {
        super.onResume()
        ScreenWakeHelper.apply(this)
    }

    private fun configureFloatingWindow() {
        window?.apply {
            setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
            if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R) {
                @Suppress("DEPRECATION")
                setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            }
            val widthPx = (resources.displayMetrics.widthPixels * 0.90f).toInt()
                .coerceAtMost(UiUtils.dpToPx(this@ProcessTextActivity, 400f))
            setLayout(widthPx, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
    }

    private fun evaluateAndRender() {
        val colorEquals = ContextCompat.getColor(this, R.color.accent_equals)
        val colorDanger = ContextCompat.getColor(this, R.color.danger_crimson)

        if (sanitizedExpr.isEmpty()) {
            binding.tvProcessExpr.text = "No valid expression selected"
            binding.tvProcessResult.text = "—"
            binding.tvProcessResult.setTextColor(colorDanger)
            resultToCopy = ""
            return
        }

        binding.tvProcessExpr.text = sanitizedExpr
        when (val sig = BrandSignatureHelper.checkOnEquals(sanitizedExpr, isCleanInput = true)) {
            is BrandSignatureHelper.CheckResult.SignatureMatch -> {
                binding.tvProcessResult.text = sig.message
                binding.tvProcessResult.setTextColor(colorEquals)
                resultToCopy = sig.message
                return
            }
            BrandSignatureHelper.CheckResult.NoMatch -> Unit
        }

        val angleMode = if (prefs.defaultAngleMode == PreferencesStore.ANGLE_RAD) {
            AngleMode.RAD
        } else {
            AngleMode.DEG
        }

        when (val eval = CalculatorEngine.evaluate(sanitizedExpr, angleMode, isLivePreview = false)) {
            is EvalResult.Success -> {
                val formatted = NumberFormatter.format(
                    eval.value,
                    indianGrouping = prefs.indianGrouping,
                    decimalPrecision = prefs.decimalPrecision
                )
                binding.tvProcessResult.text = formatted
                binding.tvProcessResult.setTextColor(colorEquals)
                resultToCopy = formatted
            }
            is EvalResult.Error -> {
                binding.tvProcessResult.text = eval.message
                binding.tvProcessResult.setTextColor(colorDanger)
                resultToCopy = ""
            }
            EvalResult.Empty -> {
                binding.tvProcessResult.text = "—"
                binding.tvProcessResult.setTextColor(colorEquals)
                resultToCopy = ""
            }
        }
    }
}
