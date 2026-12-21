package com.calc.pvt.engine

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.WindowManager
import com.calc.pvt.core.HapticEngine
import com.calc.pvt.core.HapticEngine.HapticAction
import com.calc.pvt.core.ScreenWakeHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HapticAndWakeAndUndoTest {

    @Test
    fun expressionHistoryStack_supportsAcRecoveryRedoClearAndCap() {
        val stack = ExpressionHistoryStack(maxSteps = 25)
        assertFalse(stack.canUndo)
        assertFalse(stack.canRedo)

        // Build "125+75" step-by-step then press AC
        stack.recordTransition(
            ExpressionHistoryStack.Snapshot("", false),
            ExpressionHistoryStack.Snapshot("125", false)
        )
        stack.recordTransition(
            ExpressionHistoryStack.Snapshot("125", false),
            ExpressionHistoryStack.Snapshot("125+", false)
        )
        stack.recordTransition(
            ExpressionHistoryStack.Snapshot("125+", false),
            ExpressionHistoryStack.Snapshot("125+75", false)
        )
        // AC clears expression
        stack.recordTransition(
            ExpressionHistoryStack.Snapshot("125+75", false),
            ExpressionHistoryStack.Snapshot("", false)
        )

        assertTrue(stack.canUndo)
        assertFalse(stack.canRedo)

        // Undo recovers full "125+75" after AC
        val recovered = stack.undo(ExpressionHistoryStack.Snapshot("", false))
        assertEquals(ExpressionHistoryStack.Snapshot("125+75", false), recovered)
        assertTrue(stack.canRedo)

        // Redo puts back empty after AC
        val redone = stack.redo(recovered!!)
        assertEquals(ExpressionHistoryStack.Snapshot("", false), redone)

        // New edit after Undo clears Redo stack
        val backAgain = stack.undo(redone!!)!!
        assertTrue(stack.canRedo)
        stack.recordTransition(
            backAgain,
            ExpressionHistoryStack.Snapshot("125+75×2", false)
        )
        assertFalse(stack.canRedo)

        // No-op transition ignored
        val beforeSize = stack.undoSize
        stack.recordTransition(
            ExpressionHistoryStack.Snapshot("125+75×2", false),
            ExpressionHistoryStack.Snapshot("125+75×2", false)
        )
        assertEquals(beforeSize, stack.undoSize)

        // Test 25-step bounded cap
        val capped = ExpressionHistoryStack(maxSteps = 25)
        for (i in 0 until 30) {
            capped.recordTransition(
                ExpressionHistoryStack.Snapshot("e$i", false),
                ExpressionHistoryStack.Snapshot("e${i + 1}", false)
            )
        }
        assertEquals(25, capped.undoSize)
        var cur = ExpressionHistoryStack.Snapshot("e30", false)
        var count = 0
        while (capped.canUndo) {
            cur = capped.undo(cur)!!
            count++
        }
        assertEquals(25, count)
        assertEquals("e5", cur.expression)
        assertNull(capped.undo(cur))
    }

    @Test
    fun expressionHistoryStack_exportAndRestorePreservesSnapshots() {
        val original = ExpressionHistoryStack()
        original.recordTransition(
            ExpressionHistoryStack.Snapshot("", false),
            ExpressionHistoryStack.Snapshot("42", true)
        )
        original.recordTransition(
            ExpressionHistoryStack.Snapshot("42", true),
            ExpressionHistoryStack.Snapshot("42+8", false)
        )
        val undone = original.undo(ExpressionHistoryStack.Snapshot("42+8", false))!!

        val restored = ExpressionHistoryStack()
        restored.restore(
            undoExpressions = original.exportUndoExpressions(),
            undoCommitted = original.exportUndoCommitted(),
            redoExpressions = original.exportRedoExpressions(),
            redoCommitted = original.exportRedoCommitted()
        )
        assertEquals(1, restored.undoSize)
        assertEquals(1, restored.redoSize)
        val afterRedo = restored.redo(undone)!!
        assertEquals(ExpressionHistoryStack.Snapshot("42+8", false), afterRedo)
        val afterUndo1 = restored.undo(afterRedo)!!
        assertEquals(ExpressionHistoryStack.Snapshot("42", true), afterUndo1)
        assertEquals(
            ExpressionHistoryStack.Snapshot("", false),
            restored.undo(afterUndo1)
        )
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
