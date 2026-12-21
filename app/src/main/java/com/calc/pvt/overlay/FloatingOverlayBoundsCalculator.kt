package com.calc.pvt.overlay

import kotlin.math.roundToInt

/**
 * Computed geometry, typography, proportional icon sizes, and screen-clamped bounds
 * for [FloatingOverlayService].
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
    val containerPadHPx: Int,
    val containerPadTopPx: Int,
    val containerPadBottomPx: Int,
    val keypadPadBottomPx: Int,
    val dragPillWidthPx: Int,
    val dragPillHeightPx: Int,
    val headerHeightPx: Int,
    val displayPaddingHPx: Int,
    val displayPaddingVPx: Int,
    val utilityHeightPx: Int,
    val angleBadgeHeightPx: Int,
    val angleBadgePadHPx: Int,
    val angleBadgeTextSp: Float,
    val sciRowHeightPx: Int,
    val keyGapPx: Int,
    val keyCornerRadiusDp: Float,
    val sciCornerRadiusDp: Float,
    val sciToggleCornerRadiusDp: Float,
    val exprTextSp: Float,
    val exprMinTextSp: Float,
    val lastCalcTextSp: Float,
    val previewTextSp: Float,
    val opacityTextSp: Float,
    val basicTextSp: Float,
    val opTextSp: Float,
    val sciTextSp: Float,
    val headerIconSizePx: Int,
    val topBarIconVisualPx: Int,
    val sciToggleWidthPx: Int,
    val sciToggleHeightPx: Int,
    val sciToggleTextSp: Float,
    val copyIconVisualPx: Int,
    val copyBtnWidthPx: Int,
    val copyBtnHeightPx: Int,
    val backspaceWidthPx: Int,
    val backspaceHeightPx: Int,
    val backspacePadHPx: Int,
    val backspacePadVPx: Int,
    val resizeIconVisualPx: Int,
    val resizeTouchWidthPx: Int,
    val resizeTouchHeightPx: Int,
    val sliderThumbSizePx: Int,
    val sliderTrackHeightPx: Int
)

/**
 * Pure-Kotlin anti-squish resize and screen bounds clamping engine for the floating calculator.
 * Guarantees aspect-ratio safety (never pancake-flat and never skinny vertical pills),
 * proportional icon/font scaling, fontScale clamping, and rotation re-clamping.
 */
object FloatingOverlayBoundsCalculator {

    private const val MIN_WIDTH_DP = 248f
    private const val MAX_WIDTH_DP = 440f
    private const val DEFAULT_WIDTH_DP = 276f

    private const val MIN_HEIGHT_BASIC_DP = 352f
    private const val MIN_HEIGHT_SCI_DP = 446f
    private const val DEFAULT_HEIGHT_BASIC_DP = 440f
    private const val DEFAULT_HEIGHT_SCI_DP = 548f

    private const val FONT_SCALE_CAP = 1.15f

    fun defaultSizePx(density: Float, isScientificMode: Boolean): Pair<Int, Int> {
        val d = density.coerceAtLeast(1f)
        val w = (DEFAULT_WIDTH_DP * d).roundToInt()
        val hDp = if (isScientificMode) DEFAULT_HEIGHT_SCI_DP else DEFAULT_HEIGHT_BASIC_DP
        val h = (hDp * d).roundToInt()
        return w to h
    }

    fun scientificHeightDeltaPx(density: Float, widthPx: Int): Int {
        val d = density.coerceAtLeast(1f)
        val widthDp = (widthPx / d).coerceIn(MIN_WIDTH_DP, MAX_WIDTH_DP)
        val deltaDp = (103f + (widthDp - MIN_WIDTH_DP) * 0.18f).coerceIn(100f, 134f)
        return (deltaDp * d).roundToInt()
    }

    fun steppedExpressionTextSp(charCount: Int, metrics: OverlayLayoutMetrics): Float {
        val factor = when {
            charCount <= 8 -> 1.0f
            charCount <= 11 -> 0.86f
            charCount <= 14 -> 0.74f
            charCount <= 18 -> 0.65f
            else -> 0.57f
        }
        return (metrics.exprTextSp * factor).coerceIn(metrics.exprMinTextSp, metrics.exprTextSp)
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

        val screenMaxHeightPx = (safeScreenH - (20f * d).roundToInt())
            .coerceAtLeast((220f * d).roundToInt())

        val baseMinHeightDp = if (isScientificMode) MIN_HEIGHT_SCI_DP else MIN_HEIGHT_BASIC_DP
        val aspectFloorDp = if (isScientificMode) widthDp * 1.68f else widthDp * 1.38f
        val aspectCeilingDp = if (isScientificMode) widthDp * 2.25f else widthDp * 1.85f

        val idealMinHeightPx = (maxOf(baseMinHeightDp, aspectFloorDp) * d).roundToInt()
        val minHeightPx = minOf(idealMinHeightPx, screenMaxHeightPx)

        val idealMaxHeightPx = (aspectCeilingDp * d).roundToInt()
        val maxHeightPx = maxOf(minHeightPx, minOf(idealMaxHeightPx, screenMaxHeightPx))

        val heightPx = requestedHeightPx.coerceIn(minHeightPx, maxHeightPx)
        val heightDp = heightPx / d

        val clampedX = requestedX.coerceIn(0, (safeScreenW - widthPx).coerceAtLeast(0))
        val clampedY = requestedY.coerceIn(0, (safeScreenH - heightPx).coerceAtLeast(0))

        val compactFactor = ((heightDp - 300f) / 220f).coerceIn(0f, 1f)
        val widthFactor = ((widthDp - 248f) / 170f).coerceIn(0f, 1f)
        val scaleRefDp = minOf(widthDp, heightDp)

        val containerPadHPx = ((9f + 2.5f * widthFactor) * d).roundToInt()
        val containerPadTopPx = ((5f + 2f * compactFactor) * d).roundToInt()
        val containerPadBottomPx = (10f * d).roundToInt()
        val keypadPadBottomPx = (4f * d).roundToInt()

        val dragPillWidthPx = ((26f + 6f * widthFactor) * d).roundToInt()
        val dragPillHeightPx = ((3.2f + 0.5f * compactFactor) * d).roundToInt()
            .coerceAtLeast((3f * d).roundToInt())

        val topIconVisualDp = (scaleRefDp * 0.068f).coerceIn(14f, 22f)
        val copyIconVisualDp = (scaleRefDp * 0.070f).coerceIn(15f, 22f)
        val backspaceIconVisualDp = (scaleRefDp * 0.088f).coerceIn(18f, 28f)
        val resizeIconVisualDp = (scaleRefDp * 0.044f).coerceIn(11f, 16f)

        val topBarIconVisualPx = (topIconVisualDp * d).roundToInt()
        val headerIconSizePx = ((topIconVisualDp + 10f).coerceIn(26f, 35f) * d).roundToInt()
        val headerHeightPx = maxOf(
            ((28f + 6f * compactFactor) * d).roundToInt(),
            headerIconSizePx
        )
        val sciToggleWidthPx = ((topIconVisualDp * 1.75f).coerceIn(30f, 42f) * d).roundToInt()
        val sciToggleHeightPx = ((topIconVisualDp + 8f).coerceIn(24f, 31f) * d).roundToInt()

        val displayPaddingHPx = ((8f + 2.5f * widthFactor) * d).roundToInt()
        val displayPaddingVPx = ((5f + 4f * compactFactor) * d).roundToInt()

        val copyIconVisualPx = (copyIconVisualDp * d).roundToInt()
        val copyBtnWidthPx = ((copyIconVisualDp + 10f).coerceIn(28f, 36f) * d).roundToInt()
        val copyBtnHeightPx = ((copyIconVisualDp + 8f).coerceIn(25f, 33f) * d).roundToInt()

        val backspacePadHPx = (4f * d).roundToInt()
        val backspacePadVPx = (3f * d).roundToInt()
        val bsDrawableTargetW = (backspaceIconVisualDp / 0.57f) * d
        val backspaceWidthPx = (bsDrawableTargetW + backspacePadHPx * 2).roundToInt()
            .coerceIn((36f * d).roundToInt(), (54f * d).roundToInt())
        val backspaceHeightPx = ((backspaceIconVisualDp * 0.73f / 0.80f) * d + backspacePadVPx * 2)
            .roundToInt()
            .coerceIn((26f * d).roundToInt(), (37f * d).roundToInt())

        val utilityHeightPx = maxOf(
            ((26f + 6f * compactFactor) * d).roundToInt(),
            backspaceHeightPx
        )
        val angleBadgeHeightPx = ((20f + 4f * compactFactor) * d).roundToInt()
        val angleBadgePadHPx = ((7f + 3f * widthFactor) * d).roundToInt()

        val resizeIconVisualPx = (resizeIconVisualDp * d).roundToInt()
        val resizeTouchWidthPx = (resizeIconVisualPx + (10f * d).roundToInt())
            .coerceAtLeast((20f * d).roundToInt())
        val resizeTouchHeightPx = (resizeIconVisualPx + (8f * d).roundToInt())
            .coerceAtLeast((16f * d).roundToInt())

        val keyGapPx = ((3.5f + 2f * compactFactor) * d).roundToInt()

        val sciRowHeightPx = if (isScientificMode) {
            val usableSciDp = (heightDp * 0.19f).coerceIn(72f, 114f)
            (((usableSciDp - 8f) / 3f) * d).roundToInt().coerceAtLeast((23f * d).roundToInt())
        } else {
            (28f * d).roundToInt()
        }

        val keyCornerRadiusDp = (9.5f + 2.5f * compactFactor).coerceIn(9.5f, 12.0f)
        val sciCornerRadiusDp = (7.5f + 2.0f * compactFactor).coerceIn(7.5f, 9.5f)
        val sciToggleCornerRadiusDp = (7.5f + 1.5f * compactFactor).coerceIn(7.5f, 9.0f)

        val effectiveFontScale = fontScale.coerceAtLeast(0.85f)
        val keyScaleDivisor = if (effectiveFontScale > FONT_SCALE_CAP) {
            FONT_SCALE_CAP / effectiveFontScale
        } else {
            1f
        }

        val exprTextSp = ((21f + 6f * compactFactor + 2f * widthFactor) * keyScaleDivisor)
            .coerceIn(16f, 29f)
        val exprMinTextSp = ((13.5f + 2f * compactFactor) * keyScaleDivisor)
            .coerceIn(11.5f, 16f)
        val lastCalcTextSp = ((9.8f + 1.2f * compactFactor) * keyScaleDivisor)
            .coerceIn(9.0f, 11.0f)
        val previewTextSp = ((11.5f + 2.5f * compactFactor) * keyScaleDivisor)
            .coerceIn(10f, 14.5f)
        val opacityTextSp = ((9.3f + 0.7f * compactFactor) * keyScaleDivisor)
            .coerceIn(9.0f, 10.0f)
        val angleBadgeTextSp = ((9.5f + 1.0f * compactFactor) * keyScaleDivisor)
            .coerceIn(9.0f, 11.0f)
        val basicTextSp = ((15f + 3.5f * compactFactor + 1.5f * widthFactor) * keyScaleDivisor)
            .coerceIn(13f, 21f)
        val opTextSp = (basicTextSp + 1.5f).coerceIn(14f, 23f)
        val sciTextSp = ((10f + 2f * compactFactor + 1f * widthFactor) * keyScaleDivisor)
            .coerceIn(9f, 13.5f)
        val sciToggleTextSp = ((topIconVisualDp * 0.68f) * keyScaleDivisor).coerceIn(10.5f, 14.5f)

        val sliderThumbSizePx = ((scaleRefDp * 0.044f).coerceIn(11f, 15f) * d).roundToInt()
        val sliderTrackHeightPx = ((scaleRefDp * 0.011f).coerceIn(2.5f, 3.5f) * d).roundToInt()

        return OverlayLayoutMetrics(
            widthPx = widthPx,
            heightPx = heightPx,
            clampedX = clampedX,
            clampedY = clampedY,
            minWidthPx = minWidthPx,
            maxWidthPx = maxWidthPx,
            minHeightPx = minHeightPx,
            maxHeightPx = maxHeightPx,
            containerPadHPx = containerPadHPx,
            containerPadTopPx = containerPadTopPx,
            containerPadBottomPx = containerPadBottomPx,
            keypadPadBottomPx = keypadPadBottomPx,
            dragPillWidthPx = dragPillWidthPx,
            dragPillHeightPx = dragPillHeightPx,
            headerHeightPx = headerHeightPx,
            displayPaddingHPx = displayPaddingHPx,
            displayPaddingVPx = displayPaddingVPx,
            utilityHeightPx = utilityHeightPx,
            angleBadgeHeightPx = angleBadgeHeightPx,
            angleBadgePadHPx = angleBadgePadHPx,
            angleBadgeTextSp = angleBadgeTextSp,
            sciRowHeightPx = sciRowHeightPx,
            keyGapPx = keyGapPx,
            keyCornerRadiusDp = keyCornerRadiusDp,
            sciCornerRadiusDp = sciCornerRadiusDp,
            sciToggleCornerRadiusDp = sciToggleCornerRadiusDp,
            exprTextSp = exprTextSp,
            exprMinTextSp = exprMinTextSp,
            lastCalcTextSp = lastCalcTextSp,
            previewTextSp = previewTextSp,
            opacityTextSp = opacityTextSp,
            basicTextSp = basicTextSp,
            opTextSp = opTextSp,
            sciTextSp = sciTextSp,
            headerIconSizePx = headerIconSizePx,
            topBarIconVisualPx = topBarIconVisualPx,
            sciToggleWidthPx = sciToggleWidthPx,
            sciToggleHeightPx = sciToggleHeightPx,
            sciToggleTextSp = sciToggleTextSp,
            copyIconVisualPx = copyIconVisualPx,
            copyBtnWidthPx = copyBtnWidthPx,
            copyBtnHeightPx = copyBtnHeightPx,
            backspaceWidthPx = backspaceWidthPx,
            backspaceHeightPx = backspaceHeightPx,
            backspacePadHPx = backspacePadHPx,
            backspacePadVPx = backspacePadVPx,
            resizeIconVisualPx = resizeIconVisualPx,
            resizeTouchWidthPx = resizeTouchWidthPx,
            resizeTouchHeightPx = resizeTouchHeightPx,
            sliderThumbSizePx = sliderThumbSizePx,
            sliderTrackHeightPx = sliderTrackHeightPx
        )
    }
}
