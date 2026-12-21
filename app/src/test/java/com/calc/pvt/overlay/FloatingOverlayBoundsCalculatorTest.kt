package com.calc.pvt.overlay

import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingOverlayBoundsCalculatorTest {

    @Test
    fun defaultBasicSize_enforcesPortraitAspectRatioAndExpandsForScientific() {
        val density = 3.0f
        val (basicW, basicH) = FloatingOverlayBoundsCalculator.defaultSizePx(density, isScientificMode = false)
        val (sciW, sciH) = FloatingOverlayBoundsCalculator.defaultSizePx(density, isScientificMode = true)

        val basicRatio = basicW.toFloat() / basicH.toFloat()
        assertTrue("Expected portrait aspect ratio 0.60..0.65, got $basicRatio", basicRatio in 0.60f..0.65f)
        assertTrue(sciW == basicW)
        assertTrue(sciH > basicH)

        val delta = FloatingOverlayBoundsCalculator.scientificHeightDeltaPx(density, basicW)
        assertTrue(delta in (100f * density).toInt()..(118f * density).toInt())
    }

    @Test
    fun resizeClamp_preventsPancakeFlatAndSkinnyVerticalPillKeys() {
        val density = 3.0f
        val screenW = 1080 // 360dp
        val screenH = 2200 // ~733dp

        // Try dragging resize handle way too small (100px x 100px) in Basic mode
        val basicMin = FloatingOverlayBoundsCalculator.calculate(
            screenWidthPx = screenW,
            screenHeightPx = screenH,
            density = density,
            fontScale = 1.0f,
            requestedWidthPx = 100,
            requestedHeightPx = 100,
            requestedX = 50,
            requestedY = 50,
            isScientificMode = false
        )
        assertTrue(basicMin.widthPx >= (248f * density).toInt() - 2)
        assertTrue(basicMin.heightPx >= (352f * density).toInt() - 2)
        assertTrue(basicMin.basicTextSp >= 12f)
        assertTrue(basicMin.keyCornerRadiusDp in 9.5f..12.0f)

        // Try dragging wide & flat (1000px x 200px) -> anti-pancake floor lifts height with width
        val wideFlat = FloatingOverlayBoundsCalculator.calculate(
            screenWidthPx = 1440,
            screenHeightPx = 3000,
            density = density,
            fontScale = 1.0f,
            requestedWidthPx = (400f * density).toInt(),
            requestedHeightPx = (200f * density).toInt(),
            requestedX = 0,
            requestedY = 0,
            isScientificMode = false
        )
        assertTrue(wideFlat.heightPx >= (wideFlat.widthPx * 1.37f).toInt())

        // Try dragging narrow & ultra-tall (248dp x 900dp) -> anti-skinny ceiling caps height
        val skinnyTall = FloatingOverlayBoundsCalculator.calculate(
            screenWidthPx = 1440,
            screenHeightPx = 3000,
            density = density,
            fontScale = 1.0f,
            requestedWidthPx = (248f * density).toInt(),
            requestedHeightPx = (900f * density).toInt(),
            requestedX = 0,
            requestedY = 0,
            isScientificMode = false
        )
        assertTrue(skinnyTall.heightPx <= (skinnyTall.widthPx * 1.86f).toInt())

        // Scientific mode enforces taller minimum height so 3 sci + 5 basic rows never clip
        val sciMin = FloatingOverlayBoundsCalculator.calculate(
            screenWidthPx = screenW,
            screenHeightPx = screenH,
            density = density,
            fontScale = 1.0f,
            requestedWidthPx = 100,
            requestedHeightPx = 100,
            requestedX = 50,
            requestedY = 50,
            isScientificMode = true
        )
        assertTrue(sciMin.heightPx > basicMin.heightPx)
        assertTrue(sciMin.sciTextSp >= 8.5f)
    }

    @Test
    fun rotationReclamp_pullsOffscreenOverlayBackInsideVisibleScreen() {
        val density = 3.0f
        // Previously positioned near bottom-right of tall portrait (screenH=2200 -> y=1500)
        // Now rotated to landscape: screenW=2200, screenH=960
        val rotated = FloatingOverlayBoundsCalculator.calculate(
            screenWidthPx = 2200,
            screenHeightPx = 960,
            density = density,
            fontScale = 1.3f, // large accessibility fontScale
            requestedWidthPx = 1200,
            requestedHeightPx = 1600,
            requestedX = 1900,
            requestedY = 1500,
            isScientificMode = false
        )

        assertTrue(rotated.clampedX + rotated.widthPx <= 2200)
        assertTrue(rotated.clampedY + rotated.heightPx <= 960)
        assertTrue(rotated.clampedX >= 0)
        assertTrue(rotated.clampedY >= 0)
        assertTrue(rotated.heightPx <= rotated.maxHeightPx)
        // Font scale capped so keys stay readable & unclipped
        assertTrue(rotated.basicTextSp <= 21f)
    }

    @Test
    fun proportionalIconsAndSliderScaleBetweenMinAndLargeOverlay() {
        val density = 3.0f
        val small = FloatingOverlayBoundsCalculator.calculate(
            screenWidthPx = 1440,
            screenHeightPx = 3000,
            density = density,
            fontScale = 1.0f,
            requestedWidthPx = (248f * density).toInt(),
            requestedHeightPx = (352f * density).toInt(),
            requestedX = 0,
            requestedY = 0,
            isScientificMode = false
        )
        val large = FloatingOverlayBoundsCalculator.calculate(
            screenWidthPx = 1440,
            screenHeightPx = 3000,
            density = density,
            fontScale = 1.0f,
            requestedWidthPx = (420f * density).toInt(),
            requestedHeightPx = (600f * density).toInt(),
            requestedX = 0,
            requestedY = 0,
            isScientificMode = false
        )

        assertTrue(large.topBarIconVisualPx > small.topBarIconVisualPx)
        assertTrue(large.copyIconVisualPx > small.copyIconVisualPx)
        assertTrue(large.backspaceWidthPx > small.backspaceWidthPx)
        assertTrue(large.resizeIconVisualPx > small.resizeIconVisualPx)
        assertTrue(large.dragPillWidthPx > small.dragPillWidthPx)
        assertTrue(large.sliderThumbSizePx >= small.sliderThumbSizePx)
        assertTrue(large.backspaceWidthPx > large.copyBtnWidthPx)
        assertTrue(large.opacityTextSp in 9.0f..10.0f)
        assertTrue(large.lastCalcTextSp in 9.0f..11.0f)
        assertTrue(large.lastCalcTextSp >= small.lastCalcTextSp)
    }
}
