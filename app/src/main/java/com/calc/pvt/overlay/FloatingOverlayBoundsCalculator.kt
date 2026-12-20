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
    val headerHeightPx: Int,
    val displayPaddingHPx: Int,
    val displayPaddingVPx: Int,
    val utilityHeightPx: Int,
    val footerHeightPx: Int,
    val sciRowHeightPx: Int,
    val keyGapPx: Int,
    val keyCornerRadiusDp: Float,
    val sciCornerRadiusDp: Float,
    val exprTextSp: Float,
    val exprMinTextSp: Float,
    val previewTextSp: Float,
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
    val resizeBtnWidthPx: Int,
    val sliderThumbSizePx: Int,
    val sliderTrackHeightPx: Int
)

/**
 * Pure-Kotlin anti-squish resize and screen bounds clamping engine for the floating calculator.
 * Guarantees aspect-ratio safety, proportional icon scaling, readable typography with
 * fontScale clamping, and automatic re-clamping across screen rotation.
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

        val compactFactor = ((heightDp - 240f) / 220f).coerceIn(0f, 1f)
        val widthFactor = ((widthDp - 248f) / 170f).coerceIn(0f, 1f)
        val scaleRefDp = minOf(widthDp, heightDp)

        val topIconVisualDp = (scaleRefDp * 0.080f).coerceIn(15f, 24f)
        val copyIconVisualDp = (scaleRefDp * 0.078f).coerceIn(15f, 23f)
        val backspaceIconVisualDp = (scaleRefDp * 0.095f).coerceIn(19f, 29f)
        val resizeIconVisualDp = (scaleRefDp * 0.068f).coerceIn(13f, 20f)

        val topBarIconVisualPx = (topIconVisualDp * d).roundToInt()
        val headerIconSizePx = ((topIconVisualDp + 10f).coerceIn(26f, 36f) * d).roundToInt()
        val headerHeightPx = maxOf(
            ((30f + 7f * compactFactor) * d).roundToInt(),
            headerIconSizePx
        )
        val sciToggleWidthPx = ((topIconVisualDp * 1.65f).coerceIn(28f, 40f) * d).roundToInt()
        val sciToggleHeightPx = ((topIconVisualDp + 9f).coerceIn(25f, 33f) * d).roundToInt()

        val displayPaddingHPx = ((8f + 3f * widthFactor) * d).roundToInt()
        val displayPaddingVPx = ((5f + 4f * compactFactor) * d).roundToInt()
        val copyIconVisualPx = (copyIconVisualDp * d).roundToInt()
        val copyBtnWidthPx = ((copyIconVisualDp + 10f).coerceIn(28f, 36f) * d).roundToInt()
        val copyBtnHeightPx = ((copyIconVisualDp + 9f).coerceIn(26f, 34f) * d).roundToInt()

        val backspacePadHPx = (4f * d).roundToInt()
        val backspacePadVPx = (3f * d).roundToInt()
        // BackspaceKeyDrawable renders iconW = min(w * 0.64, h * 0.88), so target bounds match visual width
        val bsDrawableTargetW = (backspaceIconVisualDp / 0.64f) * d
        val backspaceWidthPx = (bsDrawableTargetW + backspacePadHPx * 2).roundToInt()
            .coerceIn((36f * d).roundToInt(), (56f * d).roundToInt())
        val backspaceHeightPx = ((backspaceIconVisualDp * 0.72f / 0.88f) * d + backspacePadVPx * 2)
            .roundToInt()
            .coerceIn((26f * d).roundToInt(), (38f * d).roundToInt())

        val utilityHeightPx = maxOf(
            ((28f + 7f * compactFactor) * d).roundToInt(),
            backspaceHeightPx
        )
        val resizeIconVisualPx = (resizeIconVisualDp * d).roundToInt()
        val resizeBtnWidthPx = maxOf(resizeIconVisualPx + (10f * d).roundToInt(), (24f * d).roundToInt())
        val footerHeightPx = maxOf(
            ((18f + 4f * compactFactor) * d).roundToInt(),
            resizeIconVisualPx + (4f * d).roundToInt()
        )
        val keyGapPx = ((3f + 2f * compactFactor) * d).roundToInt()

        val sciRowHeightPx = if (isScientificMode) {
            val usableSciDp = (heightDp * 0.20f).coerceIn(66f, 108f)
            (((usableSciDp - 8f) / 3f) * d).roundToInt().coerceAtLeast((21f * d).roundToInt())
        } else {
            (26f * d).roundToInt()
        }

        val keyCornerRadiusDp = (8f + 5f * compactFactor).coerceIn(7f, 13f)
        val sciCornerRadiusDp = (6f + 3f * compactFactor).coerceIn(6f, 10f)

        val effectiveFontScale = fontScale.coerceAtLeast(0.85f)
        val keyScaleDivisor = if (effectiveFontScale > FONT_SCALE_CAP) {
            FONT_SCALE_CAP / effectiveFontScale
        } else {
            1f
        }

        val exprTextSp = ((20f + 7f * compactFactor + 2f * widthFactor) * keyScaleDivisor)
            .coerceIn(15f, 29f)
        val exprMinTextSp = ((13f + 2.5f * compactFactor) * keyScaleDivisor)
            .coerceIn(11f, 16f)
        val previewTextSp = ((11f + 3f * compactFactor) * keyScaleDivisor)
            .coerceIn(9.5f, 14.5f)
        val basicTextSp = ((14f + 4f * compactFactor + 1.5f * widthFactor) * keyScaleDivisor)
            .coerceIn(12f, 21f)
        val opTextSp = (basicTextSp + 1.5f).coerceIn(13f, 23f)
        val sciTextSp = ((9.5f + 2.5f * compactFactor + 1f * widthFactor) * keyScaleDivisor)
            .coerceIn(8.5f, 13f)
        val sciToggleTextSp = ((topIconVisualDp * 0.62f) * keyScaleDivisor).coerceIn(10f, 15f)

        val sliderThumbSizePx = ((scaleRefDp * 0.048f).coerceIn(11f, 16f) * d).roundToInt()
        val sliderTrackHeightPx = ((scaleRefDp * 0.012f).coerceIn(2.5f, 4f) * d).roundToInt()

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
            displayPaddingHPx = displayPaddingHPx,
            displayPaddingVPx = displayPaddingVPx,
            utilityHeightPx = utilityHeightPx,
            footerHeightPx = footerHeightPx,
            sciRowHeightPx = sciRowHeightPx,
            keyGapPx = keyGapPx,
            keyCornerRadiusDp = keyCornerRadiusDp,
            sciCornerRadiusDp = sciCornerRadiusDp,
            exprTextSp = exprTextSp,
            exprMinTextSp = exprMinTextSp,
            previewTextSp = previewTextSp,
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
            resizeBtnWidthPx = resizeBtnWidthPx,
            sliderThumbSizePx = sliderThumbSizePx,
            sliderTrackHeightPx = sliderTrackHeightPx
        )
    }
}
