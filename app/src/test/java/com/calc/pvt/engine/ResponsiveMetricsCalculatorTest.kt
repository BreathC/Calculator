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
}
