package com.calc.pvt.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResponsiveMetricsCalculatorTest {

    @Test
    fun tierClassification_coversAllFourHeightBoundaries() {
        assertEquals(WindowHeightTier.TIER_1_FULL, ResponsiveMetricsCalculator.classifyTier(800f))
        assertEquals(WindowHeightTier.TIER_1_FULL, ResponsiveMetricsCalculator.classifyTier(600f))

        assertEquals(WindowHeightTier.TIER_2_MEDIUM_SPLIT, ResponsiveMetricsCalculator.classifyTier(599.9f))
        assertEquals(WindowHeightTier.TIER_2_MEDIUM_SPLIT, ResponsiveMetricsCalculator.classifyTier(420f))

        assertEquals(WindowHeightTier.TIER_3_COMPACT_SPLIT, ResponsiveMetricsCalculator.classifyTier(419.9f))
        assertEquals(WindowHeightTier.TIER_3_COMPACT_SPLIT, ResponsiveMetricsCalculator.classifyTier(300f))

        assertEquals(WindowHeightTier.TIER_4_ULTRA_COMPACT, ResponsiveMetricsCalculator.classifyTier(299.9f))
        assertEquals(WindowHeightTier.TIER_4_ULTRA_COMPACT, ResponsiveMetricsCalculator.classifyTier(240f))
    }

    @Test
    fun fontScaleClamping_capsAbove115ForFixedKeys() {
        val normal = ResponsiveMetricsCalculator.calculate(
            usableWidthDp = 412f,
            usableHeightDp = 820f,
            isScientificExpanded = false,
            systemFontScale = 1.0f
        )
        assertEquals(1.0f, normal.effectiveFontScale, 0.0001f)
        assertEquals(26f, normal.basicKeyNumberTextSp, 0.0001f)

        val largeScale = ResponsiveMetricsCalculator.calculate(
            usableWidthDp = 412f,
            usableHeightDp = 820f,
            isScientificExpanded = false,
            systemFontScale = 1.3f
        )
        assertEquals(1.15f, largeScale.effectiveFontScale, 0.0001f)
        // Android multiplies SP by systemFontScale (1.3f), so rendered SP equals base * 1.15f
        val renderedNumberSp = largeScale.basicKeyNumberTextSp * 1.3f
        assertEquals(26f * 1.15f, renderedNumberSp, 0.01f)

        val hugeScale = ResponsiveMetricsCalculator.calculate(
            usableWidthDp = 300f,
            usableHeightDp = 290f,
            isScientificExpanded = true,
            systemFontScale = 1.8f
        )
        assertEquals(1.15f, hugeScale.effectiveFontScale, 0.0001f)
        assertEquals(10f * 1.15f, hugeScale.sciKeyTextSp * 1.8f, 0.01f)
    }

    @Test
    fun scientificTrayCompression_scalesDownCleanlyInTiers3And4() {
        val tier1Sci = ResponsiveMetricsCalculator.calculate(412f, 820f, isScientificExpanded = true)
        val tier3Sci = ResponsiveMetricsCalculator.calculate(412f, 380f, isScientificExpanded = true)
        val tier4Sci = ResponsiveMetricsCalculator.calculate(300f, 290f, isScientificExpanded = true)

        assertTrue(tier3Sci.sciKeyTextSp < tier1Sci.sciKeyTextSp)
        assertTrue(tier4Sci.sciKeyTextSp < tier3Sci.sciKeyTextSp)
        assertTrue(tier3Sci.sciKeyMarginDp < tier1Sci.sciKeyMarginDp)
        assertTrue(tier4Sci.sciKeyMarginDp < tier3Sci.sciKeyMarginDp)
        assertTrue(tier3Sci.displayMinHeightDp < tier1Sci.displayMinHeightDp)
        assertTrue(tier4Sci.displayMinHeightDp < tier3Sci.displayMinHeightDp)
        assertTrue(tier4Sci.basicKeyCornerRadiusDp < tier1Sci.basicKeyCornerRadiusDp)

        // Verify fixed non-weighted vertical overhead + display min height fits well inside Tier 3 & 4 bounds
        val tier3FixedDp = tier3Sci.topBarHeightDp +
            tier3Sci.memoryBarHeightDp + tier3Sci.memoryBarMarginTopDp + tier3Sci.memoryBarMarginBottomDp +
            tier3Sci.displayMinHeightDp + tier3Sci.containerPaddingBottomDp
        assertTrue("Tier 3 fixed overhead ($tier3FixedDp) leaves plenty of room for 8 rows", tier3FixedDp <= 120f)

        val tier4FixedDp = tier4Sci.topBarHeightDp +
            tier4Sci.memoryBarHeightDp + tier4Sci.memoryBarMarginTopDp + tier4Sci.memoryBarMarginBottomDp +
            tier4Sci.displayMinHeightDp + tier4Sci.containerPaddingBottomDp
        assertTrue("Tier 4 fixed overhead ($tier4FixedDp) leaves plenty of room for 8 rows", tier4FixedDp <= 105f)
    }

    @Test
    fun narrowWindowGuard_rejectsBottomSplitAndFreeformForWideLandscape() {
        // 412x380dp Bottom Split-Screen: width > height, but width < 580dp -> MUST stay 4-column Basic/Sci
        val bottomSplit = ResponsiveMetricsCalculator.calculate(
            usableWidthDp = 412f,
            usableHeightDp = 380f,
            isScientificExpanded = false
        )
        assertEquals(WindowHeightTier.TIER_3_COMPACT_SPLIT, bottomSplit.tier)
        assertFalse(bottomSplit.wideLandscapeAllowed)

        // 300x290dp Freeform Floating Window: width > height, but width < 580dp -> MUST stay 4-column
        val freeform = ResponsiveMetricsCalculator.calculate(
            usableWidthDp = 300f,
            usableHeightDp = 290f,
            isScientificExpanded = true
        )
        assertEquals(WindowHeightTier.TIER_4_ULTRA_COMPACT, freeform.tier)
        assertFalse(freeform.wideLandscapeAllowed)

        // 600x600dp square window -> width == height, NOT landscape -> MUST stay 4-column
        val square = ResponsiveMetricsCalculator.calculate(
            usableWidthDp = 600f,
            usableHeightDp = 600f,
            isScientificExpanded = false
        )
        assertFalse(square.wideLandscapeAllowed)

        // 800x412dp true wide landscape -> wide 7-column layout allowed
        val trueWide = ResponsiveMetricsCalculator.calculate(
            usableWidthDp = 800f,
            usableHeightDp = 412f,
            isScientificExpanded = false
        )
        assertEquals(WindowHeightTier.TIER_3_COMPACT_SPLIT, trueWide.tier)
        assertTrue(trueWide.wideLandscapeAllowed)
    }

    @Test
    fun upgradePack1_wideZeroWidthAndDisplayMemoryBackspaceMetrics() {
        // 1. Margin-based row (412dp -> 400px row, 4px margin each side): single key = (400 - 32)/4 = 92, wide0 = 2*92 + 8 = 192
        val rowW = 400
        val m = 4
        val wideZero = ResponsiveMetricsCalculator.computeWideZeroWidthPx(rowW, m)
        assertEquals(192, wideZero)
        // Remaining 2 keys (. and =) share (400 - 6*4 - 192) = 184 -> 92 each (flush!)
        assertEquals(92, (rowW - 6 * m - wideZero) / 2)

        // Gap-only row (FloatingOverlayService): 400px row, 8px gap -> single key = (400 - 24)/4 = 94, wide0 = 188 + 8 = 196
        val overlayWideZero = ResponsiveMetricsCalculator.computeWideZeroGapOnlyWidthPx(400, 8)
        assertEquals(196, overlayWideZero)
        assertEquals(94, (400 - 2 * 8 - overlayWideZero) / 2)

        // 2. All 4 tiers: tightened display padding, sleeker MC pills, larger Backspace & stepped text size
        val t1 = ResponsiveMetricsCalculator.calculate(412f, 820f, isScientificExpanded = false)
        val t2 = ResponsiveMetricsCalculator.calculate(412f, 500f, isScientificExpanded = false)
        val t3 = ResponsiveMetricsCalculator.calculate(412f, 380f, isScientificExpanded = false)
        val t4 = ResponsiveMetricsCalculator.calculate(300f, 290f, isScientificExpanded = false)

        assertTrue(t1.displayMarginHDp <= 4f && t1.displayPadHDp in 11f..16f)
        assertTrue(t1.memoryPillHeightDp in 30f..32f)

        // Master 1: Refined Backspace (44x34dp Tier 1) & Copy (40x34dp Tier 1) scaling smoothly across Tiers 1-4
        assertEquals(44f, t1.backspaceWidthDp, 0.001f)
        assertEquals(34f, t1.backspaceHeightDp, 0.001f)
        assertEquals(40f, t1.copyButtonWidthDp, 0.001f)
        assertEquals(34f, t1.copyButtonHeightDp, 0.001f)
        assertTrue(t1.backspaceWidthDp > t1.copyButtonWidthDp)

        assertTrue(t2.backspaceWidthDp < t1.backspaceWidthDp && t3.backspaceWidthDp < t2.backspaceWidthDp && t4.backspaceWidthDp < t3.backspaceWidthDp)
        assertTrue(t2.backspaceHeightDp < t1.backspaceHeightDp && t3.backspaceHeightDp < t2.backspaceHeightDp && t4.backspaceHeightDp < t3.backspaceHeightDp)
        assertTrue(t2.copyButtonWidthDp < t1.copyButtonWidthDp && t3.copyButtonWidthDp < t2.copyButtonWidthDp && t4.copyButtonWidthDp < t3.copyButtonWidthDp)

        assertTrue(t2.memoryPillHeightDp < t1.memoryPillHeightDp)
        assertTrue(t3.memoryPillHeightDp < t2.memoryPillHeightDp)
        assertTrue(t4.memoryPillHeightDp <= t3.memoryPillHeightDp)

        // Master 1: Prev: <result> text sizes across all 4 tiers (12.5 / 11.5 / 10.5 / 9.5sp) + fontScale clamp
        assertEquals(12.5f, t1.lastCalcTextSp, 0.001f)
        assertEquals(11.5f, t2.lastCalcTextSp, 0.001f)
        assertEquals(10.5f, t3.lastCalcTextSp, 0.001f)
        assertEquals(9.5f, t4.lastCalcTextSp, 0.001f)
        val t1LargeFont = ResponsiveMetricsCalculator.calculate(412f, 820f, isScientificExpanded = false, systemFontScale = 1.3f)
        assertEquals(12.5f * 1.15f, t1LargeFont.lastCalcTextSp * 1.3f, 0.01f)

        // Final UX Polish: Top-left Undo/Redo pill sizing across Tiers 1-4 (36dp T1-2, 32dp T3-4)
        assertEquals(36f, t1.undoRedoPillHeightDp, 0.001f)
        assertEquals(38f, t1.undoRedoButtonWidthDp, 0.001f)
        assertEquals(16f, t1.undoRedoIconSizeDp, 0.001f)
        assertEquals(36f, t2.undoRedoPillHeightDp, 0.001f)
        assertEquals(32f, t3.undoRedoPillHeightDp, 0.001f)
        assertEquals(34f, t3.undoRedoButtonWidthDp, 0.001f)
        assertEquals(14.5f, t3.undoRedoIconSizeDp, 0.001f)
        assertEquals(32f, t4.undoRedoPillHeightDp, 0.001f)

        // Stepped expression reduction steps down cleanly for 18+ digit expressions
        val shortSp = ResponsiveMetricsCalculator.computeSteppedExpressionTextSp(5, t1)
        val longSp = ResponsiveMetricsCalculator.computeSteppedExpressionTextSp(20, t1)
        assertEquals(t1.expressionTextSp, shortSp, 0.001f)
        assertTrue(longSp < shortSp && longSp >= t1.expressionMinTextSp)
    }

    @Test
    fun master1_prevResultLabelFormatting_andExclusionGuards() {
        assertEquals("Prev: 170", com.calc.pvt.MainActivity.formatPrevResultLabel("170"))
        assertEquals("Prev: 12,500", com.calc.pvt.MainActivity.formatPrevResultLabel(" 12,500 "))
        assertEquals("Prev: 1,25,000.5", com.calc.pvt.MainActivity.formatPrevResultLabel("1,25,000.5"))

        assertEquals(null, com.calc.pvt.MainActivity.formatPrevResultLabel(null))
        assertEquals(null, com.calc.pvt.MainActivity.formatPrevResultLabel(""))
        assertEquals(null, com.calc.pvt.MainActivity.formatPrevResultLabel("   "))
        assertEquals(null, com.calc.pvt.MainActivity.formatPrevResultLabel("Error"))
        assertEquals(null, com.calc.pvt.MainActivity.formatPrevResultLabel("Division Error"))
        assertEquals(null, com.calc.pvt.MainActivity.formatPrevResultLabel("NaN"))
        assertEquals(null, com.calc.pvt.MainActivity.formatPrevResultLabel("Infinity"))
        assertEquals(null, com.calc.pvt.MainActivity.formatPrevResultLabel("2732842"))
        assertEquals(null, com.calc.pvt.MainActivity.formatPrevResultLabel("Powered by BreathC"))
    }
}
