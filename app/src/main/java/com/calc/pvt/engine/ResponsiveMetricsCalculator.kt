package com.calc.pvt.engine

import kotlin.math.roundToInt

/**
 * Pure-Kotlin universal responsive metrics calculator driven strictly by live usable
 * container dimensions, multi-window state, and clamped accessibility font scale.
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
    val isFullScreenPortraitPhone: Boolean,
    val isCompactNotchMode: Boolean,
    val useCompactSciStrip: Boolean,
    val useSciGrid: Boolean,
    val useExplicitDisplayHeight: Boolean,
    val effectiveFontScale: Float,
    val containerPaddingHDp: Float,
    val containerPaddingBottomDp: Float,
    val topSplitHandlePaddingDp: Float,
    val topBarHeightDp: Float,
    val topBarIconPaddingDp: Float,
    val topBarButtonWidthDp: Float,
    val topBarButtonGapDp: Float,
    val cutoutWidthDp: Float,
    val cutoutHeightDp: Float,
    val displayCornerScale: Float,
    val displayMarginTopDp: Float,
    val displayHeightDp: Float,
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
    val memoryPillPaddingHDp: Float,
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
    val compactSciStripHeightDp: Float,
    val compactSciStripMarginBottomDp: Float,
    val compactSciStripTextSp: Float,
    val compactSciStripKeyMinWidthDp: Float,
    val compactSciStripKeyGapDp: Float,
    val basicKeypadWeight: Float,
    val basicKeyMarginDp: Float,
    val basicRowHeightDp: Float,
    val basicColWidthDp: Float,
    val basicKeyNumberTextSp: Float,
    val basicKeyFunctionTextSp: Float,
    val basicKeyOperatorTextSp: Float,
    val basicKeyEqualsTextSp: Float,
    val basicKeyCornerRadiusDp: Float,
    val basicKeyShadowScale: Float,
    val totalAllocatedHeightDp: Float
)

object ResponsiveMetricsCalculator {

    const val MIN_WIDE_LANDSCAPE_DP = 580f
    const val COMPACT_SCI_STRIP_THRESHOLD_DP = 430f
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
     * Computes total pixel height of the 5-row basic keypad in Normal Portrait mode so each
     * single-column button renders as a clean 1:1 square (~0.98 * singleColWidth), clamping down
     * smoothly only when [availKeypadBudgetPx] is tighter on short/split/freeform windows.
     */
    fun computePortraitSquareKeypadHeightPx(
        innerKeypadWidthPx: Int,
        basicKeyMarginPx: Int,
        availKeypadBudgetPx: Int
    ): Int {
        if (innerKeypadWidthPx <= 0 || availKeypadBudgetPx <= 0) {
            return availKeypadBudgetPx.coerceAtLeast(1)
        }
        val safeMargin = basicKeyMarginPx.coerceAtLeast(0)
        val singleColWidthPx = ((innerKeypadWidthPx - 8 * safeMargin) / 4f).coerceAtLeast(1f)
        val targetKeyHeightPx = (singleColWidthPx * 0.98f).roundToInt().coerceAtLeast(1)
        val desiredKeypadHeightPx = 5 * (targetKeyHeightPx + 2 * safeMargin)
        return minOf(desiredKeypadHeightPx, availKeypadBudgetPx).coerceAtLeast(1)
    }

    /**
     * Computes total pixel height of [topDisplayCluster] in Portrait Expanded Scientific Mode
     * so adding [topExtensionPx] behind the status bar never shrinks visible display breathing
     * room below v0.01 ([baseDisplayHeightPx]) and guarantees [minClearanceBelowHeaderPx]
     * between the top-right header action cluster and [displayActiveGroup].
     */
    fun computeSciDisplayTotalHeightPx(
        baseDisplayHeightPx: Int,
        topExtensionPx: Int,
        headerBottomRelExtPx: Int,
        minClearanceBelowHeaderPx: Int,
        activeGroupHeightPx: Int,
        displayPadBottomPx: Int
    ): Int {
        val safeBase = baseDisplayHeightPx.coerceAtLeast(1)
        val safeExt = topExtensionPx.coerceAtLeast(0)
        val requiredBelowExt = headerBottomRelExtPx.coerceAtLeast(0) +
            minClearanceBelowHeaderPx.coerceAtLeast(0) +
            activeGroupHeightPx.coerceAtLeast(0) +
            displayPadBottomPx.coerceAtLeast(0)
        return maxOf(safeBase, requiredBelowExt) + safeExt
    }

    /**
     * Computes clean stepped expression font size in DP/SP so long numbers shrink gracefully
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
        systemFontScale: Float = 1.0f,
        isInMultiWindowMode: Boolean = false,
        insetTopDp: Float = 24f,
        headerActionsWidthDp: Float = -1f,
        headerActionsHeightDp: Float = -1f
    ): ResponsiveMetrics {
        val safeW = usableWidthDp.coerceAtLeast(200f)
        val safeH = usableHeightDp.coerceAtLeast(180f)
        val safeSystemScale = if (systemFontScale.isFinite() && systemFontScale > 0f) systemFontScale else 1.0f
        val effectiveFontScale = clampFontScale(safeSystemScale)
        val keyFontRatio = effectiveFontScale / safeSystemScale

        val tier = classifyTier(safeH)
        val wideAllowed = isWideLandscapePermitted(safeW, safeH)
        val compactSci = isScientificExpanded && !wideAllowed
        val isFullScreenPortraitPhone =
            !isInMultiWindowMode && safeH >= 600f && safeW in 360f..579f && !wideAllowed

        val useCompactSciStrip = compactSci && safeH < COMPACT_SCI_STRIP_THRESHOLD_DP
        val useSciGrid = compactSci && !useCompactSciStrip
        val narrowWidth = safeW < 350f

        // OEM bottom split-screen handle clearance (top inset == 0 inside multi-window)
        val topSplitHandlePaddingDp = if (isInMultiWindowMode && insetTopDp <= 0.5f) {
            if (safeH < 360f) 10f else 14f
        } else {
            0f
        }
        val availHeightDp = (safeH - topSplitHandlePaddingDp).coerceAtLeast(160f)

        val containerPaddingHDp = when {
            wideAllowed -> 12f
            isFullScreenPortraitPhone -> 6f
            narrowWidth -> 4f
            safeH < 300f -> 5f
            else -> 6f
        }
        val containerPaddingBottomDp = when {
            isFullScreenPortraitPhone -> 10f
            safeH < 300f -> 2f
            safeH < 420f -> 4f
            else -> 6f
        }
        val displayMarginHDp = when {
            isFullScreenPortraitPhone -> 3f
            safeH < 300f -> 1f
            safeH < 420f -> 2f
            else -> 3f
        }
        val displayMarginTopDp = if (isFullScreenPortraitPhone) 4f else 2f

        // Memory bar vertical + horizontal budget
        val memoryBarHeightDp = when {
            isFullScreenPortraitPhone -> 42f
            safeH < 300f -> 28f
            safeH < 420f -> 32f
            safeH < 520f -> 36f
            else -> 38f
        }
        val memoryBarMarginTopDp = when {
            isFullScreenPortraitPhone -> 8f
            safeH < 300f -> 2f
            safeH < 420f -> 3f
            else -> 4f
        }
        val memoryBarMarginBottomDp = when {
            isFullScreenPortraitPhone -> 6f
            safeH < 300f -> 2f
            safeH < 420f -> 3f
            else -> 4f
        }
        val memoryBarTotalDp = memoryBarHeightDp + memoryBarMarginTopDp + memoryBarMarginBottomDp

        val memoryPillHeightDp = when {
            isFullScreenPortraitPhone -> 31f
            else -> (memoryBarHeightDp - 6f).coerceIn(22f, 29f)
        }
        val memoryPillWidthDp = when {
            narrowWidth -> if (safeW < 300f) 32f else 36f
            isFullScreenPortraitPhone -> 46f
            safeH >= 420f -> 43f
            else -> 38f
        }
        val memoryPillPaddingHDp = if (narrowWidth) 6f else 10f
        val memoryPillMarginEndDp = when {
            narrowWidth -> 4f
            isFullScreenPortraitPhone -> 6f
            else -> 5f
        }
        val memoryTextDp = when {
            narrowWidth -> 10f
            isFullScreenPortraitPhone -> 11.5f
            safeH >= 420f -> 11f
            else -> 10f
        }

        val copyButtonWidthDp = when {
            isFullScreenPortraitPhone -> 40f
            narrowWidth -> 32f
            safeH >= 420f -> 36f
            else -> 33f
        }
        val copyButtonHeightDp = when {
            isFullScreenPortraitPhone -> 34f
            else -> (memoryBarHeightDp - 4f).coerceIn(24f, 32f)
        }
        val copyButtonPaddingDp = when {
            isFullScreenPortraitPhone -> 7.5f
            safeH < 380f -> 5.5f
            else -> 6.5f
        }
        val backspaceWidthDp = when {
            isFullScreenPortraitPhone -> 44f
            narrowWidth -> 33f
            safeH >= 420f -> 40f
            else -> 36f
        }
        val backspaceHeightDp = copyButtonHeightDp
        val backspacePadHDp = if (isFullScreenPortraitPhone) 4f else 3.5f
        val backspacePadVDp = if (isFullScreenPortraitPhone) 4f else 3f

        // Header action cluster size & dynamic cutout geometry
        val useCompactHeaderButtons = !isFullScreenPortraitPhone &&
            (wideAllowed || isInMultiWindowMode || safeH < 580f)
        val topBarHeightDp = when {
            !useCompactHeaderButtons -> 44f
            safeH < 360f -> 34f
            else -> 36f
        }
        val topBarButtonWidthDp = when {
            !useCompactHeaderButtons -> 40f
            safeH < 360f -> 34f
            else -> 36f
        }
        val topBarIconPaddingDp = when {
            !useCompactHeaderButtons -> 10f
            safeH < 360f -> 7.5f
            else -> 8.5f
        }
        val measuredActionsW = if (headerActionsWidthDp > 0f) headerActionsWidthDp else topBarButtonWidthDp * 2f
        val measuredActionsH = if (headerActionsHeightDp > 0f) headerActionsHeightDp else topBarHeightDp
        val displayOuterW = (safeW - 2f * containerPaddingHDp - 2f * displayMarginHDp).coerceAtLeast(120f)
        val cutoutWidthDp = (measuredActionsW + 10f).coerceAtMost(displayOuterW * 0.48f)
        val cutoutHeightDp = measuredActionsH + 6f

        // Scientific Tray / 1-Row Compact Strip budget
        val sciTrayWeight = if (useSciGrid) 0.84f else 0f
        val basicKeypadWeight = when {
            isFullScreenPortraitPhone -> if (useSciGrid) 2.20f else 2.55f
            useSciGrid -> 2.20f
            else -> 2.45f
        }
        val compactSciStripHeightDp = if (safeH < 300f) 28f else 32f
        val compactSciStripMarginBottomDp = if (useCompactSciStrip) 3f else 0f
        val sciGridMarginBottomDp = if (useSciGrid) 4f else 0f

        // Display height & full-screen preservation
        val useExplicitDisplayHeight = !isFullScreenPortraitPhone
        val displayWeight: Float
        val displayMinHeightDp: Float
        val displayHeightDp: Float

        if (!useExplicitDisplayHeight) {
            displayWeight = if (useSciGrid) 0.84f else 1.30f
            displayMinHeightDp = if (useSciGrid) 132f else 154f
            val weightedPool = (availHeightDp - displayMarginTopDp - memoryBarTotalDp - sciGridMarginBottomDp - containerPaddingBottomDp)
                .coerceAtLeast(160f)
            val totalWeight = displayWeight + sciTrayWeight + basicKeypadWeight
            displayHeightDp = (weightedPool * (displayWeight / totalWeight)).coerceAtLeast(displayMinHeightDp)
        } else {
            val fraction = when {
                useCompactSciStrip -> 0.22f
                useSciGrid -> 0.23f
                else -> 0.25f
            }
            val desiredH = (availHeightDp * fraction).coerceAtLeast(50f)
            val reservedStripDp = if (useCompactSciStrip) compactSciStripHeightDp + compactSciStripMarginBottomDp else 0f
            val minKeypadBudget = if (useSciGrid) 160f else 110f
            val maxAllowedDisplayH = (availHeightDp - displayMarginTopDp - memoryBarTotalDp - reservedStripDp - sciGridMarginBottomDp - containerPaddingBottomDp - minKeypadBudget)
                .coerceAtLeast(50f)
            displayHeightDp = minOf(desiredH, maxAllowedDisplayH)
            displayMinHeightDp = displayHeightDp
            displayWeight = 0f
        }

        val isCompactNotchMode =
            (displayHeightDp < cutoutHeightDp + 78f) ||
                (isInMultiWindowMode && safeH < 540f) ||
                (safeH < 580f)

        val displayCornerScale = when {
            isFullScreenPortraitPhone -> 1.0f
            safeH >= 420f -> 0.90f
            safeH >= 300f -> 0.78f
            else -> 0.68f
        }

        // Display Basin Padding & Typography
        val displayPadHDp = when {
            !isCompactNotchMode -> 16f
            safeW < 340f -> 10f
            else -> 12f
        }
        val displayPadVDp = when {
            !isCompactNotchMode -> if (useSciGrid) 12f else 14f
            displayHeightDp < 68f -> 5f
            else -> 6f
        }
        val lastCalcBaseDp = when {
            !isCompactNotchMode -> 12.5f
            displayHeightDp < 68f -> 10.5f
            else -> 11.5f
        }
        val lastCalcMarginBottomDp = when {
            !isCompactNotchMode -> if (useSciGrid) 3f else 4f
            displayHeightDp < 68f -> 1.5f
            else -> 2f
        }
        val exprBaseDp = when {
            !isCompactNotchMode -> if (useSciGrid) 36f else 44f
            displayHeightDp < 65f -> 22f
            displayHeightDp < 105f -> 28f
            else -> 34f
        }
        val exprMinBaseDp = when {
            !isCompactNotchMode -> if (useSciGrid) 22f else 25f
            else -> (exprBaseDp * 0.60f).coerceAtLeast(13f)
        }
        val previewBaseDp = when {
            !isCompactNotchMode -> if (useSciGrid) 18f else 21f
            displayHeightDp < 68f -> 11f
            displayHeightDp < 105f -> 13.5f
            else -> 15.5f
        }
        val previewMarginTopDp = when {
            !isCompactNotchMode -> if (useSciGrid) 6f else 8f
            displayHeightDp < 68f -> 1.5f
            else -> 3f
        }

        // Remaining Keypad Height & 2D Proportional Key Typography
        val reservedForStrip = if (useCompactSciStrip) compactSciStripHeightDp + compactSciStripMarginBottomDp else 0f
        val weightedKeypadsPoolDp = (availHeightDp - displayMarginTopDp - displayHeightDp - memoryBarTotalDp - reservedForStrip - sciGridMarginBottomDp - containerPaddingBottomDp)
            .coerceAtLeast(60f)

        val sciGridAllocatedDp = if (useSciGrid) {
            weightedKeypadsPoolDp * (sciTrayWeight / (sciTrayWeight + basicKeypadWeight))
        } else {
            0f
        }
        val basicKeypadAllocatedDp = weightedKeypadsPoolDp - sciGridAllocatedDp

        val basicKeyMarginDp = when {
            isFullScreenPortraitPhone -> if (useSciGrid) 3.5f else 4f
            safeH < 300f -> 1.5f
            safeH < 420f -> 2f
            else -> 3f
        }
        val basicRowHeightDp = ((basicKeypadAllocatedDp - 10f * basicKeyMarginDp) / 5f).coerceAtLeast(10f)
        val basicPanelWidthDp = if (wideAllowed) {
            ((safeW - 2f * containerPaddingHDp - 6f) * (4f / 7f)).coerceAtLeast(100f)
        } else {
            (safeW - 2f * containerPaddingHDp).coerceAtLeast(100f)
        }
        val basicColWidthDp = ((basicPanelWidthDp - 8f * basicKeyMarginDp) / 4f).coerceAtLeast(24f)

        val numberBaseDp: Float
        val funcBaseDp: Float
        val opBaseDp: Float
        val equalsBaseDp: Float

        if (isFullScreenPortraitPhone) {
            numberBaseDp = if (useSciGrid) 23f else 26f
            funcBaseDp = if (useSciGrid) 18f else 20f
            opBaseDp = if (useSciGrid) 25f else 28f
            equalsBaseDp = if (useSciGrid) 27f else 30f
        } else {
            numberBaseDp = minOf(basicRowHeightDp * 0.45f, basicColWidthDp * 0.42f).coerceIn(12f, 28f)
            funcBaseDp = minOf(basicRowHeightDp * 0.37f, basicColWidthDp * 0.34f).coerceIn(11f, 21f)
            opBaseDp = numberBaseDp
            equalsBaseDp = numberBaseDp
        }

        val targetBasicCornerDp = when {
            isFullScreenPortraitPhone -> if (useSciGrid) 16f else 18f
            safeH < 300f -> 9f
            safeH < 420f -> 12f
            else -> 15f
        }
        val basicKeyCornerRadiusDp = minOf(targetBasicCornerDp, basicRowHeightDp * 0.35f)
        val basicKeyShadowScale = if (basicRowHeightDp < 38f) 0.5f else 1.0f

        val sciKeyMarginDp = when {
            isFullScreenPortraitPhone -> 3f
            safeH >= 420f -> 2f
            safeH >= 300f -> 1.5f
            else -> 1f
        }
        val sciKeyTextBaseDp = when {
            isFullScreenPortraitPhone -> 15f
            safeH >= 420f -> 13f
            safeH >= 300f -> 11.5f
            else -> 10f
        }
        val sciKeyCornerRadiusDp = when {
            isFullScreenPortraitPhone -> 14f
            safeH >= 420f -> 11f
            safeH >= 300f -> 9f
            else -> 7f
        }

        val totalAllocatedHeightDp = topSplitHandlePaddingDp +
            displayMarginTopDp +
            displayHeightDp +
            memoryBarTotalDp +
            reservedForStrip +
            sciGridMarginBottomDp +
            sciGridAllocatedDp +
            basicKeypadAllocatedDp +
            containerPaddingBottomDp

        return ResponsiveMetrics(
            tier = tier,
            usableWidthDp = safeW,
            usableHeightDp = safeH,
            wideLandscapeAllowed = wideAllowed,
            isFullScreenPortraitPhone = isFullScreenPortraitPhone,
            isCompactNotchMode = isCompactNotchMode,
            useCompactSciStrip = useCompactSciStrip,
            useSciGrid = useSciGrid,
            useExplicitDisplayHeight = useExplicitDisplayHeight,
            effectiveFontScale = effectiveFontScale,
            containerPaddingHDp = containerPaddingHDp,
            containerPaddingBottomDp = containerPaddingBottomDp,
            topSplitHandlePaddingDp = topSplitHandlePaddingDp,
            topBarHeightDp = topBarHeightDp,
            topBarIconPaddingDp = topBarIconPaddingDp,
            topBarButtonWidthDp = topBarButtonWidthDp,
            topBarButtonGapDp = 0f,
            cutoutWidthDp = cutoutWidthDp,
            cutoutHeightDp = cutoutHeightDp,
            displayCornerScale = displayCornerScale,
            displayMarginTopDp = displayMarginTopDp,
            displayHeightDp = displayHeightDp,
            displayMinHeightDp = displayMinHeightDp,
            displayWeight = displayWeight,
            displayMarginHDp = displayMarginHDp,
            displayPadHDp = displayPadHDp,
            displayPadVDp = displayPadVDp,
            lastCalcTextSp = lastCalcBaseDp * keyFontRatio,
            lastCalcMarginBottomDp = lastCalcMarginBottomDp,
            expressionTextSp = exprBaseDp * keyFontRatio,
            expressionMinTextSp = exprMinBaseDp * keyFontRatio,
            previewTextSp = previewBaseDp * keyFontRatio,
            previewMarginTopDp = previewMarginTopDp,
            memoryBarHeightDp = memoryBarHeightDp,
            memoryPillHeightDp = memoryPillHeightDp,
            memoryPillWidthDp = memoryPillWidthDp,
            memoryPillPaddingHDp = memoryPillPaddingHDp,
            memoryPillMarginEndDp = memoryPillMarginEndDp,
            memoryTextSp = memoryTextDp * keyFontRatio,
            memoryBarMarginTopDp = memoryBarMarginTopDp,
            memoryBarMarginBottomDp = memoryBarMarginBottomDp,
            copyButtonWidthDp = copyButtonWidthDp,
            copyButtonHeightDp = copyButtonHeightDp,
            copyButtonPaddingDp = copyButtonPaddingDp,
            backspaceWidthDp = backspaceWidthDp,
            backspaceHeightDp = backspaceHeightDp,
            backspacePadHDp = backspacePadHDp,
            backspacePadVDp = backspacePadVDp,
            sciTrayWeight = sciTrayWeight,
            sciKeyMarginDp = sciKeyMarginDp,
            sciKeyTextSp = sciKeyTextBaseDp * keyFontRatio,
            sciKeyCornerRadiusDp = sciKeyCornerRadiusDp,
            compactSciStripHeightDp = compactSciStripHeightDp,
            compactSciStripMarginBottomDp = compactSciStripMarginBottomDp,
            compactSciStripTextSp = 11.5f * keyFontRatio,
            compactSciStripKeyMinWidthDp = 44f,
            compactSciStripKeyGapDp = 4f,
            basicKeypadWeight = basicKeypadWeight,
            basicKeyMarginDp = basicKeyMarginDp,
            basicRowHeightDp = basicRowHeightDp,
            basicColWidthDp = basicColWidthDp,
            basicKeyNumberTextSp = numberBaseDp * keyFontRatio,
            basicKeyFunctionTextSp = funcBaseDp * keyFontRatio,
            basicKeyOperatorTextSp = opBaseDp * keyFontRatio,
            basicKeyEqualsTextSp = equalsBaseDp * keyFontRatio,
            basicKeyCornerRadiusDp = basicKeyCornerRadiusDp,
            basicKeyShadowScale = basicKeyShadowScale,
            totalAllocatedHeightDp = totalAllocatedHeightDp
        )
    }
}
