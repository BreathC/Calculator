package com.calc.pvt.engine

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.WindowManager
import com.calc.pvt.core.HapticEngine
import com.calc.pvt.core.HapticEngine.HapticAction
import com.calc.pvt.core.ScreenWakeHelper
import com.calc.pvt.ui.NotchedDisplayDrawable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HapticAndWakeAndNotchTest {

    @Test
    fun notchedDisplayGeometry_clampsSafelyForPortraitNarrowFreeformAndZeroCutout() {
        // 1. Standard Portrait (1080px wide, 660px tall, cutout 280x150px)
        val portrait = NotchedDisplayDrawable.computeClampedGeometry(
            boundsLeft = 0f,
            boundsTop = 0f,
            boundsRight = 1080f,
            boundsBottom = 660f,
            cutoutWidthPx = 280f,
            cutoutHeightPx = 150f,
            outerRadiusPx = 66f,
            tabRadiusPx = 60f,
            innerFilletRadiusPx = 54f,
            strokeWidthPx = 3f
        )!!
        assertTrue(portrait.isNotched)
        assertEquals(280f, portrait.cutoutW, 0.01f)
        assertEquals(150f, portrait.cutoutH, 0.01f)
        assertEquals(66f, portrait.rTopLeft, 0.01f)
        assertEquals(60f, portrait.rTab, 0.01f)
        assertEquals(54f, portrait.rInner, 0.01f)
        assertEquals(66f, portrait.rShoulder, 0.01f)
        assertEdgeConstraintsHold(portrait)

        // 2. Narrow Freeform / oversized cutout & huge radii -> strictly clamped with zero self-intersection
        val narrow = NotchedDisplayDrawable.computeClampedGeometry(
            boundsLeft = 0f,
            boundsTop = 0f,
            boundsRight = 300f,
            boundsBottom = 180f,
            cutoutWidthPx = 260f,
            cutoutHeightPx = 140f,
            outerRadiusPx = 90f,
            tabRadiusPx = 90f,
            innerFilletRadiusPx = 90f,
            strokeWidthPx = 2f
        )!!
        assertTrue(narrow.isNotched)
        val w = narrow.right - narrow.left
        val h = narrow.bottom - narrow.top
        assertTrue(narrow.cutoutW <= w * 0.60f + 0.01f)
        assertTrue(narrow.cutoutH <= h * 0.45f + 0.01f)
        assertEdgeConstraintsHold(narrow)

        // 2b. Extreme-short split / mini freeform where h <= cutoutH + minShoulderRoom -> safe shoulder cap <= 52%
        val extremeShort = NotchedDisplayDrawable.computeClampedGeometry(
            boundsLeft = 0f,
            boundsTop = 0f,
            boundsRight = 560f,
            boundsBottom = 100f,
            cutoutWidthPx = 180f,
            cutoutHeightPx = 92f,
            outerRadiusPx = 44f,
            tabRadiusPx = 40f,
            innerFilletRadiusPx = 36f,
            strokeWidthPx = 2f
        )!!
        assertTrue(extremeShort.isNotched)
        assertTrue(extremeShort.cutoutH <= (extremeShort.bottom - extremeShort.top) * 0.52f + 0.01f)
        assertEdgeConstraintsHold(extremeShort)

        // 3. Zero / sub-threshold cutout fallback -> crisp rounded rectangle
        val zeroFallback = NotchedDisplayDrawable.computeClampedGeometry(
            boundsLeft = 0f,
            boundsTop = 0f,
            boundsRight = 600f,
            boundsBottom = 300f,
            cutoutWidthPx = 2f,
            cutoutHeightPx = 100f,
            outerRadiusPx = 66f,
            tabRadiusPx = 60f,
            innerFilletRadiusPx = 54f,
            strokeWidthPx = 3f
        )!!
        assertFalse(zeroFallback.isNotched)
        assertEquals(0f, zeroFallback.cutoutW, 0.001f)
        assertEquals(66f, zeroFallback.rTopLeft, 0.001f)

        // 4. Degenerate / empty bounds -> null cleanly
        assertNull(
            NotchedDisplayDrawable.computeClampedGeometry(
                0f, 0f, 0f, 0f, 100f, 50f, 20f, 20f, 16f, 2f
            )
        )
    }

    private fun assertEdgeConstraintsHold(g: NotchedDisplayDrawable.ClampedGeometry) {
        val w = g.right - g.left
        val h = g.bottom - g.top
        val raisedW = w - g.cutoutW
        val rightEdgeH = h - g.cutoutH

        assertTrue(g.rTopLeft >= 0f && g.rTab >= 0f && g.rInner >= 0f)
        assertTrue(g.rShoulder >= 0f && g.rBottomRight >= 0f && g.rBottomLeft >= 0f)
        assertTrue(g.rTopLeft + g.rTab <= raisedW + 0.01f)
        assertTrue(g.rTab + g.rInner <= g.cutoutH + 0.01f)
        assertTrue(g.rInner + g.rShoulder <= g.cutoutW + 0.01f)
        assertTrue(g.rShoulder + g.rBottomRight <= rightEdgeH + 0.01f)
        assertTrue(g.rBottomRight + g.rBottomLeft <= w + 0.01f)
        assertTrue(g.rBottomLeft + g.rTopLeft <= h + 0.01f)
    }

    @Test
    fun hapticEngine_mapsDistinctConstantsAcrossApi29AndApi30Plus() {
        // API 30+ rich linear-motor constants
        assertEquals(
            HapticFeedbackConstants.CONTEXT_CLICK,
            HapticEngine.resolveFeedbackConstant(HapticAction.DIGIT, Build.VERSION_CODES.R)
        )
        assertEquals(
            HapticFeedbackConstants.VIRTUAL_KEY,
            HapticEngine.resolveFeedbackConstant(HapticAction.OPERATOR, Build.VERSION_CODES.R)
        )
        assertEquals(
            HapticFeedbackConstants.CONFIRM,
            HapticEngine.resolveFeedbackConstant(HapticAction.CONFIRM, Build.VERSION_CODES.R)
        )
        assertEquals(
            HapticFeedbackConstants.GESTURE_END,
            HapticEngine.resolveFeedbackConstant(HapticAction.CLEAR_DELETE, Build.VERSION_CODES.R)
        )
        assertEquals(
            HapticFeedbackConstants.REJECT,
            HapticEngine.resolveFeedbackConstant(HapticAction.REJECT, Build.VERSION_CODES.R)
        )
        assertEquals(
            HapticFeedbackConstants.CLOCK_TICK,
            HapticEngine.resolveFeedbackConstant(HapticAction.TICK, Build.VERSION_CODES.R)
        )

        // API 29 clean fallbacks
        assertEquals(
            HapticFeedbackConstants.CONTEXT_CLICK,
            HapticEngine.resolveFeedbackConstant(HapticAction.CONFIRM, Build.VERSION_CODES.Q)
        )
        assertEquals(
            HapticFeedbackConstants.LONG_PRESS,
            HapticEngine.resolveFeedbackConstant(HapticAction.CLEAR_DELETE, Build.VERSION_CODES.Q)
        )
        assertEquals(
            HapticFeedbackConstants.LONG_PRESS,
            HapticEngine.resolveFeedbackConstant(HapticAction.REJECT, Build.VERSION_CODES.Q)
        )
    }

    @Test
    fun screenWakeHelper_togglesOverlayKeepScreenOnPreservingOtherFlags() {
        val params = WindowManager.LayoutParams().apply {
            flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }

        val added = ScreenWakeHelper.applyToOverlayParams(params, keepScreenOn = true)
        assertTrue(added)
        assertTrue((params.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0)
        assertTrue((params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) != 0)

        // Idempotent second call returns false
        assertFalse(ScreenWakeHelper.applyToOverlayParams(params, keepScreenOn = true))

        val cleared = ScreenWakeHelper.applyToOverlayParams(params, keepScreenOn = false)
        assertTrue(cleared)
        assertEquals(0, params.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        assertTrue((params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) != 0)
    }
}
