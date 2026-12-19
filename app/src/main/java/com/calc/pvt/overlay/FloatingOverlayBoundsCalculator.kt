package com.calc.pvt.overlay

import kotlin.math.roundToInt

/**
 * Computed geometry, typography, and screen-clamped bounds for [FloatingOverlayService].
 */
data class OverlayLayoutMetrics(
    val widthPx: Int,
    val heightPx: Int,
    val clampedX: Int,
    val clampedY: Int,
    val minWidthPx: Int,
    val maxWidthPx: Int,
    val minHeightPx: Int,
    val maxHeightPx: Int,
    val headerHeightPx: Int,
    val displayPaddingV: Int,
    val utilityHeightPx: Int,
    val footerHeightPx: Int,
    val sciRowHeightPx: Int,
    val keyGapPx: Int,
    val keyCornerRadiusDp: Float,
    val sciCornerRadiusDp: Float,
    val exprTextSp: Float,
    val previewTextSp: Float,
    val basicTextSp: Float,
    val opTextSp: Float,
    val sciTextSp: Float,
    val headerIconSizePx: Int
)

/**
 * Pure-Kotlin anti-squish resize and screen bounds clamping engine for the floating calculator.
 * Guarantees aspect-ratio safety, readable typography with fontScale clamping,
 * and automatic re-clamping across screen rotation.
 */
object FloatingOverlayBoundsCalculator {

    private const val MIN_WIDTH_DP = 248f
    private const val MAX_WIDTH_DP = 440f
    private const val DEFAULT_WIDTH_DP = 292f

    private const val MIN_HEIGHT_BASIC_DP = 316f
    private const val MIN_HEIGHT_SCI_DP = 408f
    private const val DEFAULT_HEIGHT_BASIC_DP = 396f
    private const val DEFAULT_HEIGHT_SCI_DP = 492f

    private const val FONT_SCALE_CAP = 1.15f

    fun defaultSizePx(density: Float, isScientificMode: Boolean): Pair<Int, Int> {
        val d = density.coerceAtLeast(1f)
        val w = (DEFAULT_WIDTH_DP * d).roundToInt()
        val hDp = if (isScientificMode) DEFAULT_HEIGHT_SCI_DP else DEFAULT_HEIGHT_BASIC_DP
        val h = (hDp * d).roundToInt()
        return w to h
    }

    fun calculate(
        screenWidthPx: Int,
        screenHeightPx: Int,
        density: Float,
        fontScale: Float,
        requestedWidthPx: Int,
        requestedHeightPx: Int,
        requestedX: Int,
        requestedY: Int,
        isScientificMode: Boolean
    ): OverlayLayoutMetrics {
        val d = density.coerceAtLeast(1f)
        val safeScreenW = screenWidthPx.coerceAtLeast((200f * d).roundToInt())
        val safeScreenH = screenHeightPx.coerceAtLeast((240f * d).roundToInt())

        val marginPx = (16f * d).roundToInt()
        val minWidthPx = minOf(
            (MIN_WIDTH_DP * d).roundToInt(),
            (safeScreenW - marginPx).coerceAtLeast((180f * d).roundToInt())
        )
        val maxWidthPx = maxOf(
            minWidthPx,
            minOf((MAX_WIDTH_DP * d).roundToInt(), (safeScreenW * 0.92f).roundToInt())
        )

        val widthPx = requestedWidthPx.coerceIn(minWidthPx, maxWidthPx)
        val widthDp = widthPx / d

        val maxHeightPx = (safeScreenH - (20f * d).roundToInt())
            .coerceAtLeast((220f * d).roundToInt())

        val baseMinHeightDp = if (isScientificMode) MIN_HEIGHT_SCI_DP else MIN_HEIGHT_BASIC_DP
        val aspectFloorDp = if (isScientificMode) widthDp * 1.16f else widthDp * 0.96f
        val idealMinHeightPx = (maxOf(baseMinHeightDp, aspectFloorDp) * d).roundToInt()
        val minHeightPx = minOf(idealMinHeightPx, maxHeightPx)

        val heightPx = requestedHeightPx.coerceIn(minHeightPx, maxHeightPx)
        val heightDp = heightPx / d

        val clampedX = requestedX.coerceIn(0, (safeScreenW - widthPx).coerceAtLeast(0))
        val clampedY = requestedY.coerceIn(0, (safeScreenH - heightPx).coerceAtLeast(0))

        // Scale inner chrome and row dimensions proportionally from clamped height
        val compactFactor = ((heightDp - 240f) / 220f).coerceIn(0f, 1f)
        val widthFactor = ((widthDp - 248f) / 170f).coerceIn(0f, 1f)

        val headerHeightPx = ((30f + 6f * compactFactor) * d).roundToInt()
        val displayPaddingV = ((4f + 4f * compactFactor) * d).roundToInt()
        val utilityHeightPx = ((26f + 6f * compactFactor) * d).roundToInt()
        val footerHeightPx = ((16f + 4f * compactFactor) * d).roundToInt()
        val keyGapPx = ((3f + 2f * compactFactor) * d).roundToInt()

        val sciRowHeightPx = if (isScientificMode) {
            val usableSciDp = (heightDp * 0.20f).coerceIn(66f, 108f)
            (((usableSciDp - 8f) / 3f) * d).roundToInt().coerceAtLeast((21f * d).roundToInt())
        } else {
            (26f * d).roundToInt()
        }

        val keyCornerRadiusDp = (8f + 5f * compactFactor).coerceIn(7f, 13f)
        val sciCornerRadiusDp = (6f + 3f * compactFactor).coerceIn(6f, 10f)

        // Clamp fontScale so large accessibility text sizes don't clip inside bounded keys
        val effectiveFontScale = fontScale.coerceAtLeast(0.85f)
        val keyScaleDivisor = if (effectiveFontScale > FONT_SCALE_CAP) {
            FONT_SCALE_CAP / effectiveFontScale
        } else {
            1f
        }

        val exprTextSp = ((18f + 7f * compactFactor + 2f * widthFactor) * keyScaleDivisor)
            .coerceIn(13f, 27f)
        val previewTextSp = ((11f + 3f * compactFactor) * keyScaleDivisor)
            .coerceIn(9.5f, 14f)
        val basicTextSp = ((14f + 4f * compactFactor + 1.5f * widthFactor) * keyScaleDivisor)
            .coerceIn(12f, 21f)
        val opTextSp = (basicTextSp + 1.5f).coerceIn(13f, 23f)
        val sciTextSp = ((9.5f + 2.5f * compactFactor + 1f * widthFactor) * keyScaleDivisor)
            .coerceIn(8.5f, 13f)

        val headerIconSizePx = ((28f + 4f * compactFactor) * d).roundToInt()

        return OverlayLayoutMetrics(
            widthPx = widthPx,
            heightPx = heightPx,
            clampedX = clampedX,
            clampedY = clampedY,
            minWidthPx = minWidthPx,
            maxWidthPx = maxWidthPx,
            minHeightPx = minHeightPx,
            maxHeightPx = maxHeightPx,
            headerHeightPx = headerHeightPx,
            displayPaddingV = displayPaddingV,
            utilityHeightPx = utilityHeightPx,
            footerHeightPx = footerHeightPx,
            sciRowHeightPx = sciRowHeightPx,
            keyGapPx = keyGapPx,
            keyCornerRadiusDp = keyCornerRadiusDp,
            sciCornerRadiusDp = sciCornerRadiusDp,
            exprTextSp = exprTextSp,
            previewTextSp = previewTextSp,
            basicTextSp = basicTextSp,
            opTextSp = opTextSp,
            sciTextSp = sciTextSp,
            headerIconSizePx = headerIconSizePx
        )
    }
}
