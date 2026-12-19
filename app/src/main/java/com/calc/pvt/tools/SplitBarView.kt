package com.calc.pvt.tools

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.calc.pvt.R
import java.math.BigDecimal

/**
 * Custom Canvas split bar visualizing Principal/Invested vs Interest/Returns.
 * Pre-allocates all [Paint], [RectF], and [Path] instances and computes geometry
 * only in [onSizeChanged] and [setRatio], performing ZERO allocations in [onDraw].
 */
class SplitBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.key_function)
        style = Paint.Style.FILL
    }

    private val leftPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.accent_operator)
        style = Paint.Style.FILL
    }

    private val rightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ContextCompat.getColor(context, R.color.accent_equals)
        style = Paint.Style.FILL
    }

    private val fullRect = RectF()
    private val leftRect = RectF()
    private val rightRect = RectF()
    private val clipPath = Path()

    private var leftFraction: Float = 0.5f
    private var hasData: Boolean = false

    fun setValues(leftValue: BigDecimal, rightValue: BigDecimal) {
        val safeLeft = if (leftValue.signum() < 0) BigDecimal.ZERO else leftValue
        val safeRight = if (rightValue.signum() < 0) BigDecimal.ZERO else rightValue
        val sum = safeLeft.add(safeRight)
        if (sum.compareTo(BigDecimal.ZERO) <= 0) {
            hasData = false
            leftFraction = 0.5f
        } else {
            hasData = true
            val ratio = safeLeft.divide(sum, java.math.MathContext.DECIMAL32).toFloat()
            leftFraction = if (ratio.isFinite()) ratio.coerceIn(0f, 1f) else 0.5f
        }
        updateGeometry()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateGeometry()
    }

    private fun updateGeometry() {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        fullRect.set(0f, 0f, w, h)
        val radius = h * 0.5f
        clipPath.reset()
        clipPath.addRoundRect(fullRect, radius, radius, Path.Direction.CW)

        val splitX = w * leftFraction
        leftRect.set(0f, 0f, splitX, h)
        rightRect.set(splitX, 0f, w, h)
    }

    override fun onDraw(canvas: Canvas) {
        if (width <= 0 || height <= 0) return

        val saveCount = canvas.save()
        canvas.clipPath(clipPath)
        if (!hasData) {
            canvas.drawRect(fullRect, trackPaint)
        } else {
            if (leftRect.width() > 0f) {
                canvas.drawRect(leftRect, leftPaint)
            }
            if (rightRect.width() > 0f) {
                canvas.drawRect(rightRect, rightPaint)
            }
        }
        canvas.restoreToCount(saveCount)
    }
}
