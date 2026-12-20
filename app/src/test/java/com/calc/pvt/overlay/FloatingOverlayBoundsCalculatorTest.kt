package com.calc.pvt.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingOverlayBoundsCalculatorTest {

    @Test
    fun resizeClamp_preventsSquishingBelowAspectSafeMinsAndCapsMax() {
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
        assertTrue(basicMin.heightPx >= (316f * density).toInt() - 2)
        assertTrue(basicMin.basicTextSp >= 12f)

        // Scientific mode enforces taller minimum height so 3 sci + 5 basic rows never clip
        val sciMin = FloatingOverlayBoundsCalculator.calculate(
            screenWidthPx = screenW,
            screenHeightPx = density.let { screenH },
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
            requestedHeightPx = (316f * density).toInt(),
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
            requestedHeightPx = (560f * density).toInt(),
            requestedX = 0,
            requestedY = 0,
            isScientificMode = false
        )

        assertTrue(large.topBarIconVisualPx > small.topBarIconVisualPx)
        assertTrue(large.copyIconVisualPx > small.copyIconVisualPx)
        assertTrue(large.backspaceWidthPx > small.backspaceWidthPx)
        assertTrue(large.resizeIconVisualPx > small.resizeIconVisualPx)
        assertTrue(large.sliderThumbSizePx >= small.sliderThumbSizePx)
        assertTrue(large.backspaceWidthPx > large.copyBtnWidthPx)
    }
}
