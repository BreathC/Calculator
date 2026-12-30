package com.calc.pvt.tools

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.graphics.withClip
import com.calc.pvt.R

/**
 * Zero-allocation 4-zone BMI color spectrum bar (Underweight, Normal, Overweight, Obese)
 * with a crisp live indicator marker.
 */
class BmiSpectrumBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val underweightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF4FA3E3.toInt() }
    private val normalPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF47C479.toInt() }
    private val overweightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF0A83C.toInt() }
    private val obesePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE5484D.toInt() }

    private val markerFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF5F6FA.toInt()
        style = Paint.Style.FILL
    }
    private val markerStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.canvas_obsidian)
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }

    private val fullBarRect = RectF()
    private val zone1Rect = RectF()
    private val zone2Rect = RectF()
    private val zone3Rect = RectF()
    private val zone4Rect = RectF()
    private val clipPath = Path()

    private var markerFraction: Float = 0.35f
    private var markerX: Float = 0f
    private var markerY: Float = 0f
    private var markerRadius: Float = 0f

    fun setBmi(bmiValue: Float?) {
        markerFraction = if (bmiValue == null || !bmiValue.isFinite()) {
            -1f
        } else {
            mapBmiToFraction(bmiValue)
        }
        updateGeometry()
        invalidate()
    }

    private fun mapBmiToFraction(bmi: Float): Float {
        // Equal visual quarters corresponding to clinical cutoffs:
        // [0.00..0.25]: < 18.5 (mapped from 12..18.5)
        // [0.25..0.50]: 18.5..25.0
        // [0.50..0.75]: 25.0..30.0
        // [0.75..1.00]: 30.0..40.0
        return when {
            bmi < 18.5f -> ((bmi - 12f) / (18.5f - 12f)).coerceIn(0.02f, 1f) * 0.25f
            bmi < 25.0f -> 0.25f + ((bmi - 18.5f) / (25.0f - 18.5f)) * 0.25f
            bmi < 30.0f -> 0.50f + ((bmi - 25.0f) / (30.0f - 25.0f)) * 0.25f
            else -> (0.75f + ((bmi - 30.0f) / (40.0f - 30.0f)).coerceIn(0f, 0.98f) * 0.25f)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateGeometry()
    }

    private fun updateGeometry() {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val barH = h * 0.44f
        val top = (h - barH) * 0.5f
        val bottom = top + barH
        val radius = barH * 0.5f

        fullBarRect.set(0f, top, w, bottom)
        clipPath.reset()
        clipPath.addRoundRect(fullBarRect, radius, radius, Path.Direction.CW)

        val q1 = w * 0.25f
        val q2 = w * 0.50f
        val q3 = w * 0.75f
        zone1Rect.set(0f, top, q1, bottom)
        zone2Rect.set(q1, top, q2, bottom)
        zone3Rect.set(q2, top, q3, bottom)
        zone4Rect.set(q3, top, w, bottom)

        markerRadius = (h * 0.36f).coerceAtLeast(barH * 0.7f)
        markerStrokePaint.strokeWidth = (h * 0.1f).coerceIn(2f, 5f)
        markerY = h * 0.5f
        markerX = if (markerFraction >= 0f) {
            (w * markerFraction).coerceIn(markerRadius, w - markerRadius)
        } else {
            -1f
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (width <= 0 || height <= 0) return

        canvas.withClip(clipPath) {
            drawRect(zone1Rect, underweightPaint)
            drawRect(zone2Rect, normalPaint)
            drawRect(zone3Rect, overweightPaint)
            drawRect(zone4Rect, obesePaint)
        }

        if (markerX >= 0f) {
            canvas.drawCircle(markerX, markerY, markerRadius, markerFillPaint)
            canvas.drawCircle(markerX, markerY, markerRadius, markerStrokePaint)
        }
    }
}
