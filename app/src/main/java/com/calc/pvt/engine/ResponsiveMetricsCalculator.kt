package com.calc.pvt.engine

import kotlin.math.roundToInt

/**
 * Pure-Kotlin 4-tier responsive metrics calculator driven by live usable root container
 * dimensions (never physical screen dimensions).
 */
enum class WindowHeightTier {
    TIER_1_FULL,
    TIER_2_MEDIUM_SPLIT,
    TIER_3_COMPACT_SPLIT,
    TIER_4_ULTRA_COMPACT
}

data class ResponsiveMetrics(
    val tier: WindowHeightTier,
    val usableWidthDp: Float,
    val usableHeightDp: Float,
    val wideLandscapeAllowed: Boolean,
    val effectiveFontScale: Float,
    val containerPaddingHDp: Float,
    val containerPaddingBottomDp: Float,
    val topBarHeightDp: Float,
    val topBarIconPaddingDp: Float,
    val topBarButtonWidthDp: Float,
    val topBarButtonGapDp: Float,
    val undoRedoPillHeightDp: Float,
    val undoRedoButtonWidthDp: Float,
    val undoRedoIconSizeDp: Float,
    val undoRedoCornerRadiusDp: Float,
    val displayMinHeightDp: Float,
    val displayWeight: Float,
    val displayMarginHDp: Float,
    val displayPadHDp: Float,
    val displayPadVDp: Float,
    val lastCalcTextSp: Float,
    val lastCalcMarginBottomDp: Float,
    val expressionTextSp: Float,
    val expressionMinTextSp: Float,
    val previewTextSp: Float,
    val previewMarginTopDp: Float,
    val memoryBarHeightDp: Float,
    val memoryPillHeightDp: Float,
    val memoryPillWidthDp: Float,
    val memoryPillMarginEndDp: Float,
    val memoryTextSp: Float,
    val memoryBarMarginTopDp: Float,
    val memoryBarMarginBottomDp: Float,
    val copyButtonWidthDp: Float,
    val copyButtonHeightDp: Float,
    val copyButtonPaddingDp: Float,
    val backspaceWidthDp: Float,
    val backspaceHeightDp: Float,
    val backspacePadHDp: Float,
    val backspacePadVDp: Float,
    val sciTrayWeight: Float,
    val sciKeyMarginDp: Float,
    val sciKeyTextSp: Float,
    val sciKeyCornerRadiusDp: Float,
    val basicKeypadWeight: Float,
    val basicKeyMarginDp: Float,
    val basicKeyNumberTextSp: Float,
    val basicKeyFunctionTextSp: Float,
    val basicKeyOperatorTextSp: Float,
    val basicKeyEqualsTextSp: Float,
    val basicKeyCornerRadiusDp: Float
)

object ResponsiveMetricsCalculator {

    const val MIN_WIDE_LANDSCAPE_DP = 580f
    const val MAX_KEY_FONT_SCALE = 1.15f
    const val MIN_KEY_FONT_SCALE = 0.85f

    fun classifyTier(usableHeightDp: Float): WindowHeightTier {
        return when {
            usableHeightDp >= 600f -> WindowHeightTier.TIER_1_FULL
            usableHeightDp >= 420f -> WindowHeightTier.TIER_2_MEDIUM_SPLIT
            usableHeightDp >= 300f -> WindowHeightTier.TIER_3_COMPACT_SPLIT
            else -> WindowHeightTier.TIER_4_ULTRA_COMPACT
        }
    }

    fun isWideLandscapePermitted(usableWidthDp: Float, usableHeightDp: Float): Boolean {
        return usableWidthDp >= MIN_WIDE_LANDSCAPE_DP && usableWidthDp > usableHeightDp
    }

    fun clampFontScale(systemFontScale: Float): Float {
        if (!systemFontScale.isFinite() || systemFontScale <= 0f) return 1.0f
        return systemFontScale.coerceIn(MIN_KEY_FONT_SCALE, MAX_KEY_FONT_SCALE)
    }

    /**
     * Computes exact pixel width for the merged spacebar-style `0` key spanning columns 1 + 2
     * plus the horizontal gap (`2 * keyHorizontalMarginPx`) between them, compensating for Row 5
     * having 3 keys (6 horizontal margins) instead of 4 keys (8 horizontal margins).
     */
    fun computeWideZeroWidthPx(rowWidthPx: Int, keyHorizontalMarginPx: Int): Int {
        if (rowWidthPx <= 0) return 1
        val safeMargin = keyHorizontalMarginPx.coerceAtLeast(0)
        val singleKeyWidth = ((rowWidthPx - 8 * safeMargin) / 4f).coerceAtLeast(1f)
        return (2f * singleKeyWidth + 2f * safeMargin).roundToInt().coerceAtLeast(1)
    }

    /**
     * Computes exact pixel width for the merged spacebar-style `0` key in rows that use
     * inter-item `marginEnd` gaps (`FloatingOverlayService`) where Rows 1–4 have 3 gaps
     * and Row 5 has 2 gaps.
     */
    fun computeWideZeroGapOnlyWidthPx(rowWidthPx: Int, gapPx: Int): Int {
        if (rowWidthPx <= 0) return 1
        val safeGap = gapPx.coerceAtLeast(0)
        val singleKeyWidth = ((rowWidthPx - 3 * safeGap) / 4f).coerceAtLeast(1f)
        return (2f * singleKeyWidth + safeGap).roundToInt().coerceAtLeast(1)
    }

    /**
     * Computes clean stepped expression font size in SP so long numbers shrink gracefully
     * before horizontal scrolling kicks in, preventing start-glyph clipping.
     */
    fun computeSteppedExpressionTextSp(charCount: Int, metrics: ResponsiveMetrics): Float {
        val maxSp = metrics.expressionTextSp
        val minSp = metrics.expressionMinTextSp
        val factor = when {
            charCount <= 8 -> 1.0f
            charCount <= 11 -> 0.86f
            charCount <= 14 -> 0.74f
            charCount <= 18 -> 0.64f
            else -> 0.56f
        }
        return (maxSp * factor).coerceIn(minSp, maxSp)
    }

    fun calculate(
        usableWidthDp: Float,
        usableHeightDp: Float,
        isScientificExpanded: Boolean,
        systemFontScale: Float = 1.0f
    ): ResponsiveMetrics {
        val safeW = usableWidthDp.coerceAtLeast(200f)
        val safeH = usableHeightDp.coerceAtLeast(180f)
        val safeSystemScale = if (systemFontScale.isFinite() && systemFontScale > 0f) systemFontScale else 1.0f
        val effectiveFontScale = clampFontScale(safeSystemScale)
        val keyFontRatio = effectiveFontScale / safeSystemScale

        val tier = classifyTier(safeH)
        val wideAllowed = isWideLandscapePermitted(safeW, safeH)
        val compactSci = isScientificExpanded && !wideAllowed
        val narrowWidth = safeW < 340f

        return when (tier) {
            WindowHeightTier.TIER_1_FULL -> ResponsiveMetrics(
                tier = tier,
                usableWidthDp = safeW,
                usableHeightDp = safeH,
                wideLandscapeAllowed = wideAllowed,
                effectiveFontScale = effectiveFontScale,
                containerPaddingHDp = 6f,
                containerPaddingBottomDp = 10f,
                topBarHeightDp = 44f,
                topBarIconPaddingDp = 10f,
                topBarButtonWidthDp = 38f,
                topBarButtonGapDp = 0f,
                undoRedoPillHeightDp = 36f,
                undoRedoButtonWidthDp = 38f,
                undoRedoIconSizeDp = 16f,
                undoRedoCornerRadiusDp = 18f,
                displayMinHeightDp = if (compactSci) 92f else 118f,
                displayWeight = if (compactSci) 0.80f else 1.15f,
                displayMarginHDp = 3f,
                displayPadHDp = 14f,
                displayPadVDp = if (compactSci) 10f else 12f,
                lastCalcTextSp = 12.5f * keyFontRatio,
                lastCalcMarginBottomDp = if (compactSci) 3f else 4f,
                expressionTextSp = (if (compactSci) 36f else 44f) * keyFontRatio,
                expressionMinTextSp = (if (compactSci) 22f else 25f) * keyFontRatio,
                previewTextSp = (if (compactSci) 18f else 21f) * keyFontRatio,
                previewMarginTopDp = if (compactSci) 6f else 8f,
                memoryBarHeightDp = 42f,
                memoryPillHeightDp = 31f,
                memoryPillWidthDp = if (narrowWidth) 42f else 46f,
                memoryPillMarginEndDp = 6f,
                memoryTextSp = 11.5f * keyFontRatio,
                memoryBarMarginTopDp = 8f,
                memoryBarMarginBottomDp = 6f,
                copyButtonWidthDp = 40f,
                copyButtonHeightDp = 34f,
                copyButtonPaddingDp = 7.5f,
                backspaceWidthDp = 44f,
                backspaceHeightDp = 34f,
                backspacePadHDp = 4f,
                backspacePadVDp = 4f,
                sciTrayWeight = 1.15f,
                sciKeyMarginDp = 3f,
                sciKeyTextSp = 15f * keyFontRatio,
                sciKeyCornerRadiusDp = 14f,
                basicKeypadWeight = if (compactSci) 2.20f else 2.55f,
                basicKeyMarginDp = if (compactSci) 3.5f else 4f,
                basicKeyNumberTextSp = (if (compactSci) 23f else 26f) * keyFontRatio,
                basicKeyFunctionTextSp = (if (compactSci) 18f else 20f) * keyFontRatio,
                basicKeyOperatorTextSp = (if (compactSci) 25f else 28f) * keyFontRatio,
                basicKeyEqualsTextSp = (if (compactSci) 27f else 30f) * keyFontRatio,
                basicKeyCornerRadiusDp = if (compactSci) 16f else 18f
            )

            WindowHeightTier.TIER_2_MEDIUM_SPLIT -> ResponsiveMetrics(
                tier = tier,
                usableWidthDp = safeW,
                usableHeightDp = safeH,
                wideLandscapeAllowed = wideAllowed,
                effectiveFontScale = effectiveFontScale,
                containerPaddingHDp = 6f,
                containerPaddingBottomDp = 6f,
                topBarHeightDp = 36f,
                topBarIconPaddingDp = 8f,
                topBarButtonWidthDp = 36f,
                topBarButtonGapDp = 0f,
                undoRedoPillHeightDp = 36f,
                undoRedoButtonWidthDp = 38f,
                undoRedoIconSizeDp = 16f,
                undoRedoCornerRadiusDp = 18f,
                displayMinHeightDp = if (compactSci) 64f else 82f,
                displayWeight = if (compactSci) 0.68f else 0.90f,
                displayMarginHDp = 3f,
                displayPadHDp = 12f,
                displayPadVDp = if (compactSci) 7f else 9f,
                lastCalcTextSp = 11.5f * keyFontRatio,
                lastCalcMarginBottomDp = 2.5f,
                expressionTextSp = (if (compactSci) 27f else 34f) * keyFontRatio,
                expressionMinTextSp = (if (compactSci) 18f else 21f) * keyFontRatio,
                previewTextSp = (if (compactSci) 14f else 17f) * keyFontRatio,
                previewMarginTopDp = if (compactSci) 4f else 6f,
                memoryBarHeightDp = 36f,
                memoryPillHeightDp = 28f,
                memoryPillWidthDp = if (narrowWidth) 38f else 43f,
                memoryPillMarginEndDp = 5f,
                memoryTextSp = 11f * keyFontRatio,
                memoryBarMarginTopDp = 4f,
                memoryBarMarginBottomDp = 4f,
                copyButtonWidthDp = 36f,
                copyButtonHeightDp = 31f,
                copyButtonPaddingDp = 7f,
                backspaceWidthDp = 40f,
                backspaceHeightDp = 31f,
                backspacePadHDp = 3.5f,
                backspacePadVDp = 3.5f,
                sciTrayWeight = 1.05f,
                sciKeyMarginDp = 2f,
                sciKeyTextSp = 13f * keyFontRatio,
                sciKeyCornerRadiusDp = 11f,
                basicKeypadWeight = if (compactSci) 1.90f else 2.55f,
                basicKeyMarginDp = if (compactSci) 2.5f else 3f,
                basicKeyNumberTextSp = (if (compactSci) 18f else 22f) * keyFontRatio,
                basicKeyFunctionTextSp = (if (compactSci) 15f else 17f) * keyFontRatio,
                basicKeyOperatorTextSp = (if (compactSci) 20f else 24f) * keyFontRatio,
                basicKeyEqualsTextSp = (if (compactSci) 22f else 26f) * keyFontRatio,
                basicKeyCornerRadiusDp = if (compactSci) 13f else 14f
            )

            WindowHeightTier.TIER_3_COMPACT_SPLIT -> ResponsiveMetrics(
                tier = tier,
                usableWidthDp = safeW,
                usableHeightDp = safeH,
                wideLandscapeAllowed = wideAllowed,
                effectiveFontScale = effectiveFontScale,
                containerPaddingHDp = if (wideAllowed) 12f else 6f,
                containerPaddingBottomDp = 4f,
                topBarHeightDp = if (compactSci) 32f else 34f,
                topBarIconPaddingDp = 6f,
                topBarButtonWidthDp = if (compactSci) 32f else 34f,
                topBarButtonGapDp = 0f,
                undoRedoPillHeightDp = 32f,
                undoRedoButtonWidthDp = 34f,
                undoRedoIconSizeDp = 14.5f,
                undoRedoCornerRadiusDp = 16f,
                displayMinHeightDp = if (compactSci) 48f else 60f,
                displayWeight = if (compactSci) 0.65f else 0.85f,
                displayMarginHDp = 2f,
                displayPadHDp = 10f,
                displayPadVDp = if (compactSci) 4f else 6f,
                lastCalcTextSp = 10.5f * keyFontRatio,
                lastCalcMarginBottomDp = 2f,
                expressionTextSp = (if (compactSci) 21f else 27f) * keyFontRatio,
                expressionMinTextSp = (if (compactSci) 14.5f else 17f) * keyFontRatio,
                previewTextSp = (if (compactSci) 12f else 14.5f) * keyFontRatio,
                previewMarginTopDp = if (compactSci) 2f else 3f,
                memoryBarHeightDp = if (compactSci) 29f else 33f,
                memoryPillHeightDp = if (compactSci) 24f else 25f,
                memoryPillWidthDp = if (narrowWidth) 35f else 39f,
                memoryPillMarginEndDp = 4f,
                memoryTextSp = 10f * keyFontRatio,
                memoryBarMarginTopDp = 3f,
                memoryBarMarginBottomDp = 3f,
                copyButtonWidthDp = 33f,
                copyButtonHeightDp = 28f,
                copyButtonPaddingDp = 6.5f,
                backspaceWidthDp = 36f,
                backspaceHeightDp = 28f,
                backspacePadHDp = 3.5f,
                backspacePadVDp = 3f,
                sciTrayWeight = 0.95f,
                sciKeyMarginDp = 1.5f,
                sciKeyTextSp = 11.5f * keyFontRatio,
                sciKeyCornerRadiusDp = 9f,
                basicKeypadWeight = if (compactSci) 1.85f else 2.45f,
                basicKeyMarginDp = if (compactSci) 1.5f else 2f,
                basicKeyNumberTextSp = (if (compactSci) 14.5f else 19f) * keyFontRatio,
                basicKeyFunctionTextSp = (if (compactSci) 12f else 15f) * keyFontRatio,
                basicKeyOperatorTextSp = (if (compactSci) 16f else 21f) * keyFontRatio,
                basicKeyEqualsTextSp = (if (compactSci) 17f else 22f) * keyFontRatio,
                basicKeyCornerRadiusDp = if (compactSci) 10f else 12f
            )

            WindowHeightTier.TIER_4_ULTRA_COMPACT -> ResponsiveMetrics(
                tier = tier,
                usableWidthDp = safeW,
                usableHeightDp = safeH,
                wideLandscapeAllowed = wideAllowed,
                effectiveFontScale = effectiveFontScale,
                containerPaddingHDp = 5f,
                containerPaddingBottomDp = 2f,
                topBarHeightDp = 32f,
                topBarIconPaddingDp = 5f,
                topBarButtonWidthDp = 32f,
                topBarButtonGapDp = 0f,
                undoRedoPillHeightDp = 32f,
                undoRedoButtonWidthDp = 34f,
                undoRedoIconSizeDp = 14.5f,
                undoRedoCornerRadiusDp = 16f,
                displayMinHeightDp = if (compactSci) 34f else 44f,
                displayWeight = if (compactSci) 0.58f else 0.78f,
                displayMarginHDp = 1f,
                displayPadHDp = 8f,
                displayPadVDp = if (compactSci) 3f else 4f,
                lastCalcTextSp = 9.5f * keyFontRatio,
                lastCalcMarginBottomDp = 1.5f,
                expressionTextSp = (if (compactSci) 17f else 21f) * keyFontRatio,
                expressionMinTextSp = (if (compactSci) 13f else 14.5f) * keyFontRatio,
                previewTextSp = (if (compactSci) 10.5f else 12f) * keyFontRatio,
                previewMarginTopDp = 1f,
                memoryBarHeightDp = 28f,
                memoryPillHeightDp = 22f,
                memoryPillWidthDp = if (narrowWidth) 32f else 35f,
                memoryPillMarginEndDp = 3.5f,
                memoryTextSp = 9.5f * keyFontRatio,
                memoryBarMarginTopDp = 2f,
                memoryBarMarginBottomDp = 2f,
                copyButtonWidthDp = 30f,
                copyButtonHeightDp = 25f,
                copyButtonPaddingDp = 5.5f,
                backspaceWidthDp = 33f,
                backspaceHeightDp = 25f,
                backspacePadHDp = 3f,
                backspacePadVDp = 2.5f,
                sciTrayWeight = 0.90f,
                sciKeyMarginDp = 1f,
                sciKeyTextSp = 10f * keyFontRatio,
                sciKeyCornerRadiusDp = 7f,
                basicKeypadWeight = if (compactSci) 1.80f else 2.40f,
                basicKeyMarginDp = 1.5f,
                basicKeyNumberTextSp = (if (compactSci) 12.5f else 15.5f) * keyFontRatio,
                basicKeyFunctionTextSp = (if (compactSci) 10.5f else 12.5f) * keyFontRatio,
                basicKeyOperatorTextSp = (if (compactSci) 13.5f else 16.5f) * keyFontRatio,
                basicKeyEqualsTextSp = (if (compactSci) 14.5f else 17.5f) * keyFontRatio,
                basicKeyCornerRadiusDp = if (compactSci) 8f else 9f
            )
        }
    }
}
