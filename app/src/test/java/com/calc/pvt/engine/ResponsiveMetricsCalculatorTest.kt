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

        // Verify fixed non-weighted vertical overhead + display min height fits comfortably inside Tier 3 & 4 bounds
        val tier3FixedDp = tier3Sci.memoryBarHeightDp +
            tier3Sci.memoryBarMarginTopDp + tier3Sci.memoryBarMarginBottomDp +
            tier3Sci.displayMinHeightDp + tier3Sci.containerPaddingBottomDp
        assertTrue("Tier 3 fixed overhead ($tier3FixedDp) leaves plenty of room for strip + 5 rows", tier3FixedDp <= 135f)

        val tier4FixedDp = tier4Sci.memoryBarHeightDp +
            tier4Sci.memoryBarMarginTopDp + tier4Sci.memoryBarMarginBottomDp +
            tier4Sci.displayMinHeightDp + tier4Sci.containerPaddingBottomDp
        assertTrue("Tier 4 fixed overhead ($tier4FixedDp) leaves plenty of room for strip + 5 rows", tier4FixedDp <= 115f)
    }

    @Test
    fun universalDeviceProfiles_guaranteeZeroCutoffAndCompactNotchSafety() {
        val profiles = listOf(
            Triple("Compact Phone 360x640", 360f, 640f),
            Triple("Small Android 320x533", 320f, 533f),
            Triple("Standard 412x915", 412f, 915f),
            Triple("Foldable Inner 680x840", 680f, 840f),
            Triple("Landscape Phone 840x412", 840f, 412f),
            Triple("Half Split 412x390", 412f, 390f),
            Triple("Bottom 40% Split 412x285", 412f, 285f),
            Triple("Mini Freeform 290x260", 290f, 260f)
        )

        for ((name, w, h) in profiles) {
            for (sci in listOf(false, true)) {
                val multiWindow = name.contains("Split") || name.contains("Freeform")
                val topInset = if (name.contains("Bottom") || name.contains("Freeform")) 0f else 24f
                val m = ResponsiveMetricsCalculator.calculate(
                    usableWidthDp = w,
                    usableHeightDp = h,
                    isScientificExpanded = sci,
                    systemFontScale = 2.0f,
                    isInMultiWindowMode = multiWindow,
                    insetTopDp = topInset
                )
                assertTrue(
                    "$name (sci=$sci) totalAllocatedHeightDp (${m.totalAllocatedHeightDp}) exceeds usableHeightDp ($h)",
                    m.totalAllocatedHeightDp <= h + 0.5f
                )
                assertTrue(
                    "$name (sci=$sci) basicRowHeightDp (${m.basicRowHeightDp}) too small",
                    m.basicRowHeightDp >= 22f
                )
                assertTrue(
                    "$name (sci=$sci) corner radius must never exceed 0.35 * rowHeight",
                    m.basicKeyCornerRadiusDp <= m.basicRowHeightDp * 0.35f + 0.01f
                )
                // Verify pixel font-size lock under 2.0x system fontScale
                assertEquals(1.15f, m.effectiveFontScale, 0.0001f)
                assertTrue(m.basicKeyNumberTextSp * 2.0f <= 28f * 1.15f + 0.01f)
            }
        }

        // Full-Screen Portrait Phone preservation lock
        val fullScreen = ResponsiveMetricsCalculator.calculate(
            usableWidthDp = 412f,
            usableHeightDp = 915f,
            isScientificExpanded = false,
            isInMultiWindowMode = false
        )
        assertTrue(fullScreen.isFullScreenPortraitPhone)
        assertFalse(fullScreen.useExplicitDisplayHeight)
        assertFalse(fullScreen.isCompactNotchMode)
        assertFalse(fullScreen.useCompactSciStrip)
        assertEquals(26f, fullScreen.basicKeyNumberTextSp, 0.001f)
        assertEquals(18f, fullScreen.basicKeyCornerRadiusDp, 0.001f)
        assertEquals(1.0f, fullScreen.basicKeyShadowScale, 0.001f)

        // Sci boundary: 1-row strip below 430dp, 3-row grid at >= 430dp
        val splitShortSci = ResponsiveMetricsCalculator.calculate(
            usableWidthDp = 412f,
            usableHeightDp = 420f,
            isScientificExpanded = true,
            isInMultiWindowMode = true
        )
        assertTrue(splitShortSci.useCompactSciStrip)
        assertFalse(splitShortSci.useSciGrid)

        val tallSci = ResponsiveMetricsCalculator.calculate(
            usableWidthDp = 412f,
            usableHeightDp = 460f,
            isScientificExpanded = true,
            isInMultiWindowMode = true
        )
        assertFalse(tallSci.useCompactSciStrip)
        assertTrue(tallSci.useSciGrid)

        // OEM bottom-split top handle padding only when top inset == 0 inside multi-window
        val oemBottomSplit = ResponsiveMetricsCalculator.calculate(
            usableWidthDp = 412f,
            usableHeightDp = 390f,
            isScientificExpanded = false,
            isInMultiWindowMode = true,
            insetTopDp = 0f
        )
        assertEquals(14f, oemBottomSplit.topSplitHandlePaddingDp, 0.001f)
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

        // Prev: <result> text sizes scale down cleanly in compact display tiers + fontScale clamp
        assertEquals(12.5f, t1.lastCalcTextSp, 0.001f)
        assertEquals(11.5f, t2.lastCalcTextSp, 0.001f)
        assertTrue(t3.lastCalcTextSp <= t2.lastCalcTextSp && t4.lastCalcTextSp <= t3.lastCalcTextSp)
        assertTrue(t4.lastCalcTextSp in 9.5f..11.5f)
        val t1LargeFont = ResponsiveMetricsCalculator.calculate(412f, 820f, isScientificExpanded = false, systemFontScale = 1.3f)
        assertEquals(12.5f * 1.15f, t1LargeFont.lastCalcTextSp * 1.3f, 0.01f)

        // Sculpted notched display scaling across all 4 tiers
        assertEquals(1.0f, t1.displayCornerScale, 0.001f)
        assertTrue(t2.displayCornerScale < t1.displayCornerScale)
        assertTrue(t3.displayCornerScale < t2.displayCornerScale)
        assertTrue(t4.displayCornerScale < t3.displayCornerScale)
        assertTrue(t1.topBarButtonWidthDp >= 40f)
        assertTrue(t1.displayMinHeightDp > t2.displayMinHeightDp)
        assertTrue(t2.displayMinHeightDp > t3.displayMinHeightDp)
        assertTrue(t3.displayMinHeightDp > t4.displayMinHeightDp)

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

    @Test
    fun portraitSquareKeypadHeight_matchesSquareAspectAndClampsCleanly() {
        // 412dp phone -> 400px inner keypad, 4px margin -> singleColWidth = (400 - 32)/4 = 92
        // keyH = round(92 * 0.98) = 90, rowH = 90 + 8 = 98, keypadH = 5 * 98 = 490 < 635 budget
        val fullPhoneH = ResponsiveMetricsCalculator.computePortraitSquareKeypadHeightPx(
            innerKeypadWidthPx = 400,
            basicKeyMarginPx = 4,
            availKeypadBudgetPx = 635
        )
        assertEquals(490, fullPhoneH)

        // Short compact phone / split-screen: clamps smoothly to available budget
        val splitH = ResponsiveMetricsCalculator.computePortraitSquareKeypadHeightPx(
            innerKeypadWidthPx = 400,
            basicKeyMarginPx = 2,
            availKeypadBudgetPx = 240
        )
        assertEquals(240, splitH)
    }

    @Test
    fun sciExpandedDisplayHeight_includesStatusInsetAndHeaderClearance() {
        // 3.0x phone (738dp usable -> 144dp base display + 38dp status bar)
        val total360 = ResponsiveMetricsCalculator.computeSciDisplayTotalHeightPx(
            baseDisplayHeightPx = 432,
            topExtensionPx = 114,
            headerBottomRelExtPx = 138,
            minClearanceBelowHeaderPx = 48,
            activeGroupHeightPx = 226,
            displayPadBottomPx = 36
        )
        // Must guarantee status bar inset + 16dp header clearance + active expression/preview height
        assertEquals(448 + 114, total360)

        // Tall 412x915 phone (169dp base display > 150dp clearance floor -> preserves full base + status inset)
        val total412 = ResponsiveMetricsCalculator.computeSciDisplayTotalHeightPx(
            baseDisplayHeightPx = 507,
            topExtensionPx = 108,
            headerBottomRelExtPx = 138,
            minClearanceBelowHeaderPx = 48,
            activeGroupHeightPx = 226,
            displayPadBottomPx = 36
        )
        assertEquals(507 + 108, total412)
    }
}
