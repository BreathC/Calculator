package com.calc.pvt.engine

import android.view.KeyEvent
import com.calc.pvt.engine.HardwareKeyboardMapper.KeyboardAction
import org.junit.Assert.assertEquals
import org.junit.Test

class HardwareKeyboardMapperTest {

    @Test
    fun digitsAndNumpadDigits_mapCleanly() {
        for (i in 0..9) {
            assertEquals(
                KeyboardAction.Digit(i.toString()),
                HardwareKeyboardMapper.mapRaw(KeyEvent.KEYCODE_0 + i)
            )
            assertEquals(
                KeyboardAction.Digit(i.toString()),
                HardwareKeyboardMapper.mapRaw(KeyEvent.KEYCODE_NUMPAD_0 + i)
            )
        }
        assertEquals(KeyboardAction.Decimal, HardwareKeyboardMapper.mapRaw(KeyEvent.KEYCODE_PERIOD))
        assertEquals(KeyboardAction.Decimal, HardwareKeyboardMapper.mapRaw(KeyEvent.KEYCODE_NUMPAD_DOT))
    }

    @Test
    fun operatorsParenthesesAndPower_mapFromKeyCodesAndShiftedKeys() {
        assertEquals(KeyboardAction.Operator("+"), HardwareKeyboardMapper.mapRaw(KeyEvent.KEYCODE_NUMPAD_ADD))
        assertEquals(KeyboardAction.Operator("+"), HardwareKeyboardMapper.mapRaw(KeyEvent.KEYCODE_EQUALS, isShiftPressed = true))
        assertEquals(KeyboardAction.Operator("−"), HardwareKeyboardMapper.mapRaw(KeyEvent.KEYCODE_MINUS))
        assertEquals(KeyboardAction.Operator("−"), HardwareKeyboardMapper.mapRaw(KeyEvent.KEYCODE_NUMPAD_SUBTRACT))
        assertEquals(KeyboardAction.Operator("×"), HardwareKeyboardMapper.mapRaw(KeyEvent.KEYCODE_STAR))
        assertEquals(KeyboardAction.Operator("×"), HardwareKeyboardMapper.mapRaw(KeyEvent.KEYCODE_NUMPAD_MULTIPLY))
        assertEquals(KeyboardAction.Operator("×"), HardwareKeyboardMapper.mapRaw(KeyEvent.KEYCODE_8, isShiftPressed = true))
        assertEquals(KeyboardAction.Operator("÷"), HardwareKeyboardMapper.mapRaw(KeyEvent.KEYCODE_SLASH))
        assertEquals(KeyboardAction.Operator("÷"), HardwareKeyboardMapper.mapRaw(KeyEvent.KEYCODE_NUMPAD_DIVIDE))

        assertEquals(KeyboardAction.Percent, HardwareKeyboardMapper.mapRaw(KeyEvent.KEYCODE_5, isShiftPressed = true))
        assertEquals(KeyboardAction.PowerY, HardwareKeyboardMapper.mapRaw(KeyEvent.KEYCODE_6, isShiftPressed = true))
        assertEquals(KeyboardAction.OpenParen, HardwareKeyboardMapper.mapRaw(KeyEvent.KEYCODE_9, isShiftPressed = true))
        assertEquals(KeyboardAction.CloseParen, HardwareKeyboardMapper.mapRaw(KeyEvent.KEYCODE_0, isShiftPressed = true))
        assertEquals(KeyboardAction.OpenParen, HardwareKeyboardMapper.mapRaw(KeyEvent.KEYCODE_NUMPAD_LEFT_PAREN))
        assertEquals(KeyboardAction.CloseParen, HardwareKeyboardMapper.mapRaw(KeyEvent.KEYCODE_NUMPAD_RIGHT_PAREN))
    }

    @Test
    fun controlsEqualsAndCtrlClipboardShortcuts_mapCleanly() {
        assertEquals(KeyboardAction.Equals, HardwareKeyboardMapper.mapRaw(KeyEvent.KEYCODE_ENTER))
        assertEquals(KeyboardAction.Equals, HardwareKeyboardMapper.mapRaw(KeyEvent.KEYCODE_NUMPAD_ENTER))
        assertEquals(KeyboardAction.Equals, HardwareKeyboardMapper.mapRaw(KeyEvent.KEYCODE_EQUALS))
        assertEquals(KeyboardAction.Backspace, HardwareKeyboardMapper.mapRaw(KeyEvent.KEYCODE_DEL))
        assertEquals(KeyboardAction.ClearAll, HardwareKeyboardMapper.mapRaw(KeyEvent.KEYCODE_ESCAPE))

        assertEquals(KeyboardAction.Copy, HardwareKeyboardMapper.mapRaw(KeyEvent.KEYCODE_C, isCtrlPressed = true))
        assertEquals(KeyboardAction.Paste, HardwareKeyboardMapper.mapRaw(KeyEvent.KEYCODE_V, isCtrlPressed = true))
        assertEquals(KeyboardAction.None, HardwareKeyboardMapper.mapRaw(KeyEvent.KEYCODE_VOLUME_UP))
    }
}
