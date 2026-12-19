package com.calc.pvt.engine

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
    val displayMinHeightDp: Float,
    val displayWeight: Float,
    val displayPadHDp: Float,
    val displayPadVDp: Float,
    val expressionTextSp: Float,
    val previewTextSp: Float,
    val previewMarginTopDp: Float,
    val memoryBarHeightDp: Float,
    val memoryPillHeightDp: Float,
    val memoryPillWidthDp: Float,
    val memoryPillMarginEndDp: Float,
    val memoryTextSp: Float,
    val memoryBarMarginTopDp: Float,
    val memoryBarMarginBottomDp: Float,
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

        return when (tier) {
            WindowHeightTier.TIER_1_FULL -> ResponsiveMetrics(
                tier = tier,
                usableWidthDp = safeW,
                usableHeightDp = safeH,
                wideLandscapeAllowed = wideAllowed,
                effectiveFontScale = effectiveFontScale,
                containerPaddingHDp = 12f,
                containerPaddingBottomDp = 10f,
                topBarHeightDp = 44f,
                topBarIconPaddingDp = 10f,
                displayMinHeightDp = if (compactSci) 88f else 112f,
                displayWeight = if (compactSci) 0.80f else 1.15f,
                displayPadHDp = 20f,
                displayPadVDp = if (compactSci) 10f else 14f,
                expressionTextSp = (if (compactSci) 33f else 40f) * keyFontRatio,
                previewTextSp = (if (compactSci) 18f else 21f) * keyFontRatio,
                previewMarginTopDp = if (compactSci) 6f else 10f,
                memoryBarHeightDp = 46f,
                memoryPillHeightDp = 38f,
                memoryPillWidthDp = 44f,
                memoryPillMarginEndDp = 6f,
                memoryTextSp = 13f * keyFontRatio,
                memoryBarMarginTopDp = 8f,
                memoryBarMarginBottomDp = 6f,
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
                containerPaddingHDp = 10f,
                containerPaddingBottomDp = 6f,
                topBarHeightDp = 36f,
                topBarIconPaddingDp = 8f,
                displayMinHeightDp = if (compactSci) 60f else 76f,
                displayWeight = if (compactSci) 0.68f else 0.90f,
                displayPadHDp = 16f,
                displayPadVDp = if (compactSci) 7f else 10f,
                expressionTextSp = (if (compactSci) 25f else 31f) * keyFontRatio,
                previewTextSp = (if (compactSci) 14f else 17f) * keyFontRatio,
                previewMarginTopDp = if (compactSci) 4f else 6f,
                memoryBarHeightDp = 38f,
                memoryPillHeightDp = 32f,
                memoryPillWidthDp = 42f,
                memoryPillMarginEndDp = 5f,
                memoryTextSp = 12f * keyFontRatio,
                memoryBarMarginTopDp = 4f,
                memoryBarMarginBottomDp = 4f,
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
                containerPaddingHDp = if (wideAllowed) 14f else 8f,
                containerPaddingBottomDp = 4f,
                topBarHeightDp = if (compactSci) 30f else 34f,
                topBarIconPaddingDp = 6f,
                displayMinHeightDp = if (compactSci) 44f else 56f,
                displayWeight = if (compactSci) 0.65f else 0.85f,
                displayPadHDp = 14f,
                displayPadVDp = if (compactSci) 4f else 7f,
                expressionTextSp = (if (compactSci) 20f else 26f) * keyFontRatio,
                previewTextSp = (if (compactSci) 12f else 14.5f) * keyFontRatio,
                previewMarginTopDp = if (compactSci) 2f else 3f,
                memoryBarHeightDp = if (compactSci) 30f else 34f,
                memoryPillHeightDp = if (compactSci) 25f else 28f,
                memoryPillWidthDp = if (safeW < 340f) 36f else 40f,
                memoryPillMarginEndDp = 4f,
                memoryTextSp = 11f * keyFontRatio,
                memoryBarMarginTopDp = 3f,
                memoryBarMarginBottomDp = 3f,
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
                containerPaddingHDp = 6f,
                containerPaddingBottomDp = 2f,
                topBarHeightDp = 28f,
                topBarIconPaddingDp = 5f,
                displayMinHeightDp = if (compactSci) 36f else 44f,
                displayWeight = if (compactSci) 0.58f else 0.78f,
                displayPadHDp = 12f,
                displayPadVDp = if (compactSci) 3f else 4f,
                expressionTextSp = (if (compactSci) 16.5f else 20f) * keyFontRatio,
                previewTextSp = (if (compactSci) 10.5f else 12f) * keyFontRatio,
                previewMarginTopDp = 1f,
                memoryBarHeightDp = 28f,
                memoryPillHeightDp = 22f,
                memoryPillWidthDp = if (safeW < 340f) 34f else 38f,
                memoryPillMarginEndDp = 4f,
                memoryTextSp = 10f * keyFontRatio,
                memoryBarMarginTopDp = 2f,
                memoryBarMarginBottomDp = 2f,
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
