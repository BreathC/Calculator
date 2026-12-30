package com.calc.pvt.ui

import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.Bitmap
import android.util.LruCache
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withClip
import com.calc.pvt.R
import com.calc.pvt.core.UiUtils
import kotlin.math.roundToInt

/**
 * Soft Dark Neumorphism drawable with subtle 3D top-left highlight, bottom-right shadow,
 * pressed-state inset depression, and shared [LruCache] bitmap caching.
 *
 * Strictly performs ZERO object allocations inside [draw].
 */
class NeuDrawable(
    private val fillColor: Int,
    private val cornerRadiusPx: Float,
    private val elevationPx: Float,
    private val highlightColor: Int,
    private val shadowColor: Int,
    private val strokeColor: Int = Color.TRANSPARENT,
    private val strokeWidthPx: Float = 0f,
    private val shadowScale: Float = 1f
) : Drawable() {

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var isPressedState: Boolean = false
    private var cacheKey: String = ""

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
            updateCacheKey(bounds.width(), bounds.height())
            invalidateSelf()
            return true
        }
        return false
    }

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        updateCacheKey(bounds.width(), bounds.height())
    }

    override fun draw(canvas: Canvas) {
        val width = bounds.width()
        val height = bounds.height()
        if (width <= 0 || height <= 0) return

        val key = cacheKey
        if (key.isEmpty()) return

        var bitmap = sharedCache.get(key)
        if (bitmap == null || bitmap.isRecycled) {
            bitmap = renderBitmap(width, height, isPressedState)
            sharedCache.put(key, bitmap)
        }
        canvas.drawBitmap(bitmap, bounds.left.toFloat(), bounds.top.toFloat(), bitmapPaint)
    }

    override fun setAlpha(alpha: Int) {
        if (bitmapPaint.alpha != alpha) {
            bitmapPaint.alpha = alpha
            invalidateSelf()
        }
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        if (bitmapPaint.colorFilter !== colorFilter) {
            bitmapPaint.colorFilter = colorFilter
            invalidateSelf()
        }
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    private fun updateCacheKey(width: Int, height: Int) {
        cacheKey = if (width <= 0 || height <= 0) {
            ""
        } else {
            buildCacheKey(
                width = width,
                height = height,
                pressed = isPressedState,
                fillColor = fillColor,
                cornerRadiusBits = cornerRadiusPx.toBits(),
                elevationBits = elevationPx.toBits(),
                highlightColor = highlightColor,
                shadowColor = shadowColor,
                strokeColor = strokeColor,
                strokeWidthBits = strokeWidthPx.toBits(),
                shadowScaleBits = shadowScale.toBits()
            )
        }
    }

    private fun renderBitmap(width: Int, height: Int, pressed: Boolean): Bitmap {
        val bitmap = createBitmap(width, height)
        val canvas = Canvas(bitmap)

        val maxInset = minOf(width, height) * 0.18f
        val inset = elevationPx.coerceIn(1f, maxInset.coerceAtLeast(1f))
        val bodyRect = RectF(inset, inset, width - inset, height - inset)
        val maxRadius = minOf(bodyRect.width(), bodyRect.height()) * 0.5f
        val radius = cornerRadiusPx.coerceIn(0f, maxRadius)

        if (!pressed) {
            drawRaisedState(canvas, bodyRect, radius, inset)
        } else {
            drawPressedInsetState(canvas, bodyRect, radius, inset)
        }
        return bitmap
    }

    private fun drawRaisedState(
        canvas: Canvas,
        bodyRect: RectF,
        radius: Float,
        inset: Float
    ) {
        val clampedShadowScale = shadowScale.coerceIn(0.25f, 1.5f)
        val offset = inset * 0.25f * clampedShadowScale
        val blur = (inset * 0.45f * clampedShadowScale).coerceAtLeast(0.75f)
        val shadowAlpha = (55f * clampedShadowScale).roundToInt().coerceIn(20, 75)

        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = withAlpha(shadowColor, shadowAlpha)
            maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
        }
        val shadowRect = RectF(bodyRect).apply { offset(0f, offset) }
        canvas.drawRoundRect(shadowRect, radius, radius, shadowPaint)

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fillColor
        }
        canvas.drawRoundRect(bodyRect, radius, radius, fillPaint)

        if (Color.alpha(strokeColor) > 0 && strokeWidthPx > 0f) {
            val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = strokeWidthPx
                color = strokeColor
            }
            val rimRect = RectF(bodyRect).apply {
                val half = strokeWidthPx * 0.5f
                inset(half, half)
            }
            val rimRadius = (radius - strokeWidthPx * 0.5f).coerceAtLeast(0f)
            canvas.drawRoundRect(rimRect, rimRadius, rimRadius, rimPaint)
        }
    }

    private fun drawPressedInsetState(
        canvas: Canvas,
        bodyRect: RectF,
        radius: Float,
        inset: Float
    ) {
        val depressedColor = darkenColor(fillColor, 0.12f)
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = depressedColor
        }
        canvas.drawRoundRect(bodyRect, radius, radius, fillPaint)

        val clipPath = Path().apply {
            addRoundRect(bodyRect, radius, radius, Path.Direction.CW)
        }
        canvas.withClip(clipPath) {
            val innerStroke = (inset * 0.7f).coerceAtLeast(1.5f)
            val innerBlur = (inset * 0.5f).coerceAtLeast(1f)

            val topLeftShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = innerStroke
                color = withAlpha(shadowColor, 140)
                maskFilter = BlurMaskFilter(innerBlur, BlurMaskFilter.Blur.NORMAL)
            }
            val innerShadowRect = RectF(bodyRect).apply {
                offset(inset * 0.3f, inset * 0.3f)
            }
            drawRoundRect(innerShadowRect, radius, radius, topLeftShadowPaint)
        }

        if (Color.alpha(strokeColor) > 0 && strokeWidthPx > 0f) {
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = strokeWidthPx
                color = withAlpha(strokeColor, 160)
            }
            canvas.drawRoundRect(bodyRect, radius, radius, borderPaint)
        }
    }

    companion object {
        private val maxCacheKb =
            (Runtime.getRuntime().maxMemory() / 1024L / 16L).toInt().coerceIn(2048, 8192)

        private val sharedCache: LruCache<String, Bitmap> = object : LruCache<String, Bitmap>(maxCacheKb) {
            override fun sizeOf(key: String, value: Bitmap): Int {
                return (value.allocationByteCount / 1024).coerceAtLeast(1)
            }
        }

        fun clearCache() {
            sharedCache.evictAll()
        }

        fun cacheSize(): Int = sharedCache.size()

        internal fun buildCacheKey(
            width: Int,
            height: Int,
            pressed: Boolean,
            fillColor: Int,
            cornerRadiusBits: Int,
            elevationBits: Int,
            highlightColor: Int,
            shadowColor: Int,
            strokeColor: Int,
            strokeWidthBits: Int,
            shadowScaleBits: Int = 1f.toBits()
        ): String {
            return "$width:$height:${if (pressed) 1 else 0}:$fillColor:$cornerRadiusBits:$elevationBits:$highlightColor:$shadowColor:$strokeColor:$strokeWidthBits:$shadowScaleBits"
        }

        fun createNumberKey(
            context: Context,
            cornerRadiusDp: Float = 18f,
            shadowScale: Float = 1f
        ): NeuDrawable {
            return NeuDrawable(
                fillColor = ContextCompat.getColor(context, R.color.key_number),
                cornerRadiusPx = UiUtils.dpToPxF(context, cornerRadiusDp),
                elevationPx = UiUtils.dpToPxF(context, 4f),
                highlightColor = ContextCompat.getColor(context, R.color.neu_highlight),
                shadowColor = ContextCompat.getColor(context, R.color.neu_shadow),
                strokeColor = ContextCompat.getColor(context, R.color.neu_stroke_subtle),
                strokeWidthPx = UiUtils.dpToPxF(context, 0.75f),
                shadowScale = shadowScale
            )
        }

        fun createFunctionKey(
            context: Context,
            cornerRadiusDp: Float = 18f,
            shadowScale: Float = 1f
        ): NeuDrawable {
            return NeuDrawable(
                fillColor = ContextCompat.getColor(context, R.color.key_function),
                cornerRadiusPx = UiUtils.dpToPxF(context, cornerRadiusDp),
                elevationPx = UiUtils.dpToPxF(context, 4f),
                highlightColor = ContextCompat.getColor(context, R.color.neu_highlight),
                shadowColor = ContextCompat.getColor(context, R.color.neu_shadow),
                strokeColor = ContextCompat.getColor(context, R.color.neu_stroke_subtle),
                strokeWidthPx = UiUtils.dpToPxF(context, 0.75f),
                shadowScale = shadowScale
            )
        }

        fun createOperatorKey(
            context: Context,
            cornerRadiusDp: Float = 18f,
            shadowScale: Float = 1f
        ): NeuDrawable {
            return NeuDrawable(
                fillColor = ContextCompat.getColor(context, R.color.accent_operator),
                cornerRadiusPx = UiUtils.dpToPxF(context, cornerRadiusDp),
                elevationPx = UiUtils.dpToPxF(context, 4f),
                highlightColor = ContextCompat.getColor(context, R.color.neu_operator_highlight),
                shadowColor = ContextCompat.getColor(context, R.color.neu_operator_shadow),
                shadowScale = shadowScale
            )
        }

        fun createEqualsKey(
            context: Context,
            cornerRadiusDp: Float = 18f,
            shadowScale: Float = 1f
        ): NeuDrawable {
            return NeuDrawable(
                fillColor = ContextCompat.getColor(context, R.color.accent_equals),
                cornerRadiusPx = UiUtils.dpToPxF(context, cornerRadiusDp),
                elevationPx = UiUtils.dpToPxF(context, 4f),
                highlightColor = ContextCompat.getColor(context, R.color.neu_equals_highlight),
                shadowColor = ContextCompat.getColor(context, R.color.neu_equals_shadow),
                shadowScale = shadowScale
            )
        }

        fun createCardSurface(context: Context, cornerRadiusDp: Float = 20f): NeuDrawable {
            return NeuDrawable(
                fillColor = ContextCompat.getColor(context, R.color.surface_card),
                cornerRadiusPx = UiUtils.dpToPxF(context, cornerRadiusDp),
                elevationPx = UiUtils.dpToPxF(context, 5f),
                highlightColor = ContextCompat.getColor(context, R.color.neu_highlight),
                shadowColor = ContextCompat.getColor(context, R.color.neu_shadow),
                strokeColor = ContextCompat.getColor(context, R.color.neu_stroke_subtle),
                strokeWidthPx = UiUtils.dpToPxF(context, 0.75f)
            )
        }

        private fun withAlpha(color: Int, alpha: Int): Int {
            return (color and 0x00FFFFFF) or ((alpha.coerceIn(0, 255)) shl 24)
        }

        private fun darkenColor(color: Int, factor: Float): Int {
            val a = Color.alpha(color)
            val scale = (1f - factor).coerceIn(0f, 1f)
            val r = (Color.red(color) * scale).roundToInt().coerceIn(0, 255)
            val g = (Color.green(color) * scale).roundToInt().coerceIn(0, 255)
            val b = (Color.blue(color) * scale).roundToInt().coerceIn(0, 255)
            return Color.argb(a, r, g, b)
        }
    }
}
