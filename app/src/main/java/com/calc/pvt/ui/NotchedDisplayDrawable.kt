package com.calc.pvt.ui

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import androidx.annotation.ColorInt
import kotlin.math.abs

/**
 * Allocation-free sculpted display basin drawable rendering an obsidian (#1E1F23) card
 * with optional top-right cutout pocket or borderless full-width rounded silhouette.
 */
class NotchedDisplayDrawable(
    @ColorInt fillColor: Int,
    @ColorInt strokeColor: Int,
    private val strokeWidthPx: Float
) : Drawable() {

    data class ClampedGeometry(
        val isNotched: Boolean,
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        val cutoutW: Float,
        val cutoutH: Float,
        val rTopLeft: Float,
        val rTab: Float,
        val rInner: Float,
        val rShoulder: Float,
        val rBottomRight: Float,
        val rBottomLeft: Float
    )

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = fillColor
    }

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = strokeWidthPx.coerceAtLeast(0f)
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = strokeColor
    }

    private val path = Path()
    private val arcRect = RectF()

    private var cutoutWidthPx: Float = 0f
    private var cutoutHeightPx: Float = 0f
    private var outerRadiusPx: Float = 0f
    private var tabRadiusPx: Float = 0f
    private var innerFilletRadiusPx: Float = 0f
    private var flatTopCorners: Boolean = false

    private val cornerRadii = FloatArray(8)
    private var pathDirty: Boolean = true
    private var lastBoundsW: Int = -1
    private var lastBoundsH: Int = -1

    fun updateCutout(
        cutoutWidthPx: Float,
        cutoutHeightPx: Float,
        outerRadiusPx: Float,
        tabRadiusPx: Float,
        innerFilletRadiusPx: Float,
        flatTopCorners: Boolean = false
    ) {
        val safeW = cutoutWidthPx.coerceAtLeast(0f)
        val safeH = cutoutHeightPx.coerceAtLeast(0f)
        val safeOuter = outerRadiusPx.coerceAtLeast(0f)
        val safeTab = tabRadiusPx.coerceAtLeast(0f)
        val safeInner = innerFilletRadiusPx.coerceAtLeast(0f)

        if (abs(this.cutoutWidthPx - safeW) < 0.25f &&
            abs(this.cutoutHeightPx - safeH) < 0.25f &&
            abs(this.outerRadiusPx - safeOuter) < 0.25f &&
            abs(this.tabRadiusPx - safeTab) < 0.25f &&
            abs(this.innerFilletRadiusPx - safeInner) < 0.25f &&
            this.flatTopCorners == flatTopCorners
        ) {
            return
        }

        this.cutoutWidthPx = safeW
        this.cutoutHeightPx = safeH
        this.outerRadiusPx = safeOuter
        this.tabRadiusPx = safeTab
        this.innerFilletRadiusPx = safeInner
        this.flatTopCorners = flatTopCorners
        this.pathDirty = true
        invalidateSelf()
    }

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        val bw = bounds.width()
        val bh = bounds.height()
        if (bw != lastBoundsW || bh != lastBoundsH) {
            lastBoundsW = bw
            lastBoundsH = bh
            pathDirty = true
        }
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        if (pathDirty || b.width() != lastBoundsW || b.height() != lastBoundsH) {
            lastBoundsW = b.width()
            lastBoundsH = b.height()
            rebuildPath(b)
            pathDirty = false
        }
        if (path.isEmpty) return
        canvas.drawPath(path, fillPaint)
        if (strokePaint.strokeWidth > 0f) {
            canvas.drawPath(path, strokePaint)
        }
    }

    private fun rebuildPath(b: Rect) {
        path.reset()
        val g = computeClampedGeometry(
            boundsLeft = b.left.toFloat(),
            boundsTop = b.top.toFloat(),
            boundsRight = b.right.toFloat(),
            boundsBottom = b.bottom.toFloat(),
            cutoutWidthPx = cutoutWidthPx,
            cutoutHeightPx = cutoutHeightPx,
            outerRadiusPx = outerRadiusPx,
            tabRadiusPx = tabRadiusPx,
            innerFilletRadiusPx = innerFilletRadiusPx,
            strokeWidthPx = strokeWidthPx
        ) ?: return

        if (!g.isNotched) {
            arcRect.set(g.left, g.top, g.right, g.bottom)
            if (flatTopCorners) {
                cornerRadii[0] = 0f
                cornerRadii[1] = 0f
                cornerRadii[2] = 0f
                cornerRadii[3] = 0f
                cornerRadii[4] = g.rBottomRight
                cornerRadii[5] = g.rBottomRight
                cornerRadii[6] = g.rBottomLeft
                cornerRadii[7] = g.rBottomLeft
                path.addRoundRect(arcRect, cornerRadii, Path.Direction.CW)
            } else {
                path.addRoundRect(arcRect, g.rTopLeft, g.rTopLeft, Path.Direction.CW)
            }
            return
        }

        val cutoutLeft = g.right - g.cutoutW
        val cutoutBottom = g.top + g.cutoutH

        // 1. Top-left outer corner
        path.moveTo(g.left, g.top + g.rTopLeft)
        if (g.rTopLeft > 0f) {
            arcRect.set(g.left, g.top, g.left + 2f * g.rTopLeft, g.top + 2f * g.rTopLeft)
            path.arcTo(arcRect, 180f, 90f, false)
        }

        // 2. Raised top edge -> convex tab corner
        path.lineTo(cutoutLeft - g.rTab, g.top)
        if (g.rTab > 0f) {
            arcRect.set(cutoutLeft - 2f * g.rTab, g.top, cutoutLeft, g.top + 2f * g.rTab)
            path.arcTo(arcRect, 270f, 90f, false)
        }

        // 3. Vertical drop -> smooth concave inner fillet around (cutoutLeft, cutoutBottom)
        path.lineTo(cutoutLeft, cutoutBottom - g.rInner)
        if (g.rInner > 0f) {
            arcRect.set(cutoutLeft, cutoutBottom - 2f * g.rInner, cutoutLeft + 2f * g.rInner, cutoutBottom)
            path.arcTo(arcRect, 180f, -90f, false)
        }

        // 4. Horizontal shoulder underneath icons -> convex right shoulder corner
        path.lineTo(g.right - g.rShoulder, cutoutBottom)
        if (g.rShoulder > 0f) {
            arcRect.set(g.right - 2f * g.rShoulder, cutoutBottom, g.right, cutoutBottom + 2f * g.rShoulder)
            path.arcTo(arcRect, 270f, 90f, false)
        }

        // 5. Right edge -> bottom-right -> bottom -> bottom-left -> close
        path.lineTo(g.right, g.bottom - g.rBottomRight)
        if (g.rBottomRight > 0f) {
            arcRect.set(g.right - 2f * g.rBottomRight, g.bottom - 2f * g.rBottomRight, g.right, g.bottom)
            path.arcTo(arcRect, 0f, 90f, false)
        }

        path.lineTo(g.left + g.rBottomLeft, g.bottom)
        if (g.rBottomLeft > 0f) {
            arcRect.set(g.left, g.bottom - 2f * g.rBottomLeft, g.left + 2f * g.rBottomLeft, g.bottom)
            path.arcTo(arcRect, 90f, 90f, false)
        }

        path.close()
    }

    override fun setAlpha(alpha: Int) {
        fillPaint.alpha = alpha
        strokePaint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fillPaint.colorFilter = colorFilter
        strokePaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java", ReplaceWith("PixelFormat.TRANSLUCENT"))
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    companion object {
        private const val MIN_CUTOUT_PX = 4f
        private const val MAX_CUTOUT_WIDTH_FRACTION = 0.60f
        private const val MAX_CUTOUT_HEIGHT_FRACTION = 0.45f

        /**
         * Pure-Kotlin geometry clamping guaranteeing non-negative, non-intersecting radii
         * across narrow freeform, split-screen, and zero-cutout fallbacks.
         */
        fun computeClampedGeometry(
            boundsLeft: Float,
            boundsTop: Float,
            boundsRight: Float,
            boundsBottom: Float,
            cutoutWidthPx: Float,
            cutoutHeightPx: Float,
            outerRadiusPx: Float,
            tabRadiusPx: Float,
            innerFilletRadiusPx: Float,
            strokeWidthPx: Float,
            minShoulderRoomPx: Float = strokeWidthPx.coerceAtLeast(1f) * 14f
        ): ClampedGeometry? {
            val halfStroke = strokeWidthPx.coerceAtLeast(0f) * 0.5f
            val left = boundsLeft + halfStroke
            val top = boundsTop + halfStroke
            val right = boundsRight - halfStroke
            val bottom = boundsBottom - halfStroke
            val w = right - left
            val h = bottom - top
            if (!w.isFinite() || !h.isFinite() || w <= 1f || h <= 1f) return null

            val safeOuter = outerRadiusPx.coerceAtLeast(0f)
            val safeTab = tabRadiusPx.coerceAtLeast(0f)
            val safeInner = innerFilletRadiusPx.coerceAtLeast(0f)

            val cutoutW = cutoutWidthPx.coerceIn(0f, w * MAX_CUTOUT_WIDTH_FRACTION)
            val rawCutoutH = cutoutHeightPx.coerceAtLeast(0f)
            val minRoom = minShoulderRoomPx.coerceAtLeast(0f)
            val maxAllowedCutoutH = if (h <= rawCutoutH + minRoom) {
                h * 0.52f
            } else {
                h * MAX_CUTOUT_HEIGHT_FRACTION
            }
            val effectiveCutoutH = rawCutoutH.coerceIn(0f, maxAllowedCutoutH)

            if (cutoutW < MIN_CUTOUT_PX || effectiveCutoutH < MIN_CUTOUT_PX) {
                val r = safeOuter.coerceIn(0f, minOf(w * 0.5f, h * 0.5f))
                return ClampedGeometry(
                    isNotched = false,
                    left = left,
                    top = top,
                    right = right,
                    bottom = bottom,
                    cutoutW = 0f,
                    cutoutH = 0f,
                    rTopLeft = r,
                    rTab = r,
                    rInner = 0f,
                    rShoulder = r,
                    rBottomRight = r,
                    rBottomLeft = r
                )
            }

            val heightScale = if (rawCutoutH > 0f && effectiveCutoutH < rawCutoutH) {
                (effectiveCutoutH / rawCutoutH).coerceIn(0f, 1f)
            } else {
                1f
            }
            val scaledTab = safeTab * heightScale
            val scaledInner = safeInner * heightScale
            val scaledShoulder = safeOuter * heightScale

            val raisedW = (w - cutoutW).coerceAtLeast(0f)
            val rightEdgeH = (h - effectiveCutoutH).coerceAtLeast(0f)

            val rTopLeft = safeOuter.coerceIn(0f, minOf(raisedW * 0.5f, h * 0.5f))
            val rTab = scaledTab.coerceIn(0f, minOf(raisedW * 0.5f, effectiveCutoutH * 0.5f))
            val rInner = scaledInner.coerceIn(0f, minOf(cutoutW * 0.5f, effectiveCutoutH * 0.5f))
            val rShoulder = scaledShoulder.coerceIn(0f, minOf(cutoutW * 0.5f, rightEdgeH * 0.5f))
            val rBottomRight = safeOuter.coerceIn(0f, minOf(w * 0.5f, rightEdgeH * 0.5f))
            val rBottomLeft = safeOuter.coerceIn(0f, minOf(w * 0.5f, h * 0.5f))

            return ClampedGeometry(
                isNotched = true,
                left = left,
                top = top,
                right = right,
                bottom = bottom,
                cutoutW = cutoutW,
                cutoutH = effectiveCutoutH,
                rTopLeft = rTopLeft,
                rTab = rTab,
                rInner = rInner,
                rShoulder = rShoulder,
                rBottomRight = rBottomRight,
                rBottomLeft = rBottomLeft
            )
        }
    }
}
