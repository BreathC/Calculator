package com.calc.pvt.ui

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable

/**
 * Custom Canvas drawable rendering a crisp backspace key icon.
 * Pre-allocates all [Paint] and [Path] instances and recomputes geometry only in [onBoundsChange],
 * guaranteeing ZERO object allocations inside [draw].
 */
class BackspaceKeyDrawable(
    private val normalColor: Int,
    private val pressedColor: Int
) : Drawable() {

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = normalColor
    }

    private val outlinePath = Path()
    private val crossPath = Path()
    private var isPressedState = false

    override fun isStateful(): Boolean = true

    override fun onStateChange(stateSet: IntArray): Boolean {
        var pressed = false
        for (state in stateSet) {
            if (state == android.R.attr.state_pressed) {
                pressed = true
                break
            }
        }
        if (pressed != isPressedState) {
            isPressedState = pressed
            invalidateSelf()
            return true
        }
        return false
    }

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        if (w <= 0f || h <= 0f) return

        val cx = bounds.left + w * 0.5f
        val cy = bounds.top + h * 0.5f
        val iconW = minOf(w * 0.64f, h * 0.88f)
        val iconH = iconW * 0.72f
        val stroke = (iconW * 0.076f).coerceIn(2f, 8f)
        strokePaint.strokeWidth = stroke

        val left = cx - iconW * 0.5f
        val right = cx + iconW * 0.5f
        val top = cy - iconH * 0.5f
        val bottom = cy + iconH * 0.5f
        val tipW = iconW * 0.28f
        val radius = iconH * 0.14f

        outlinePath.reset()
        outlinePath.moveTo(left + tipW, top)
        outlinePath.lineTo(right - radius, top)
        outlinePath.quadTo(right, top, right, top + radius)
        outlinePath.lineTo(right, bottom - radius)
        outlinePath.quadTo(right, bottom, right - radius, bottom)
        outlinePath.lineTo(left + tipW, bottom)
        outlinePath.lineTo(left, cy)
        outlinePath.close()

        val crossCenterX = left + tipW + (right - (left + tipW)) * 0.5f
        val crossHalf = iconH * 0.21f
        crossPath.reset()
        crossPath.moveTo(crossCenterX - crossHalf, cy - crossHalf)
        crossPath.lineTo(crossCenterX + crossHalf, cy + crossHalf)
        crossPath.moveTo(crossCenterX + crossHalf, cy - crossHalf)
        crossPath.lineTo(crossCenterX - crossHalf, cy + crossHalf)
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.width() <= 0 || b.height() <= 0) return

        val tint = if (isPressedState) pressedColor else normalColor
        strokePaint.color = tint
        canvas.drawPath(outlinePath, strokePaint)
        canvas.drawPath(crossPath, strokePaint)
    }

    override fun setAlpha(alpha: Int) {
        if (strokePaint.alpha != alpha) {
            strokePaint.alpha = alpha
            invalidateSelf()
        }
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        if (strokePaint.colorFilter !== colorFilter) {
            strokePaint.colorFilter = colorFilter
            invalidateSelf()
        }
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
