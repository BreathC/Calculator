package com.calc.pvt.engine

import android.view.KeyEvent

/**
 * Pure-Kotlin hardware / Bluetooth keyboard mapper translating key codes, modifiers,
 * and printable unicode chars into calculator actions.
 */
object HardwareKeyboardMapper {

    sealed class KeyboardAction {
        data class Digit(val digit: String) : KeyboardAction()
        data object Decimal : KeyboardAction()
        data class Operator(val op: String) : KeyboardAction()
        data object OpenParen : KeyboardAction()
        data object CloseParen : KeyboardAction()
        data object Percent : KeyboardAction()
        data object PowerY : KeyboardAction()
        data object Equals : KeyboardAction()
        data object Backspace : KeyboardAction()
        data object ClearAll : KeyboardAction()
        data object Copy : KeyboardAction()
        data object Paste : KeyboardAction()
        data object None : KeyboardAction()
    }

    fun map(event: KeyEvent): KeyboardAction {
        return mapRaw(
            keyCode = event.keyCode,
            unicodeChar = event.unicodeChar,
            isCtrlPressed = event.isCtrlPressed,
            isShiftPressed = event.isShiftPressed
        )
    }

    fun mapRaw(
        keyCode: Int,
        unicodeChar: Int = 0,
        isCtrlPressed: Boolean = false,
        isShiftPressed: Boolean = false
    ): KeyboardAction {
        if (isCtrlPressed) {
            return when (keyCode) {
                KeyEvent.KEYCODE_C -> KeyboardAction.Copy
                KeyEvent.KEYCODE_V -> KeyboardAction.Paste
                else -> KeyboardAction.None
            }
        }

        when (keyCode) {
            KeyEvent.KEYCODE_DEL -> return KeyboardAction.Backspace
            KeyEvent.KEYCODE_ESCAPE,
            KeyEvent.KEYCODE_CLEAR -> return KeyboardAction.ClearAll
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_NUMPAD_EQUALS -> return KeyboardAction.Equals
            KeyEvent.KEYCODE_NUMPAD_LEFT_PAREN -> return KeyboardAction.OpenParen
            KeyEvent.KEYCODE_NUMPAD_RIGHT_PAREN -> return KeyboardAction.CloseParen
            KeyEvent.KEYCODE_NUMPAD_DOT -> return KeyboardAction.Decimal
            KeyEvent.KEYCODE_NUMPAD_ADD,
            KeyEvent.KEYCODE_PLUS -> return KeyboardAction.Operator("+")
            KeyEvent.KEYCODE_NUMPAD_SUBTRACT -> return KeyboardAction.Operator("−")
            KeyEvent.KEYCODE_NUMPAD_MULTIPLY -> return KeyboardAction.Operator("×")
            KeyEvent.KEYCODE_NUMPAD_DIVIDE -> return KeyboardAction.Operator("÷")
        }

        if (keyCode in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9) {
            return KeyboardAction.Digit((keyCode - KeyEvent.KEYCODE_NUMPAD_0).toString())
        }

        if (unicodeChar > 0) {
            when (val ch = unicodeChar.toChar()) {
                in '0'..'9' -> return KeyboardAction.Digit(ch.toString())
                '.' -> return KeyboardAction.Decimal
                '+' -> return KeyboardAction.Operator("+")
                '-', '−' -> return KeyboardAction.Operator("−")
                '*', '×' -> return KeyboardAction.Operator("×")
                '/', '÷' -> return KeyboardAction.Operator("÷")
                '(' -> return KeyboardAction.OpenParen
                ')' -> return KeyboardAction.CloseParen
                '%' -> return KeyboardAction.Percent
                '^' -> return KeyboardAction.PowerY
                '=' -> return KeyboardAction.Equals
            }
        }

        return when (keyCode) {
            KeyEvent.KEYCODE_0 -> if (isShiftPressed) KeyboardAction.CloseParen else KeyboardAction.Digit("0")
            KeyEvent.KEYCODE_1 -> KeyboardAction.Digit("1")
            KeyEvent.KEYCODE_2 -> KeyboardAction.Digit("2")
            KeyEvent.KEYCODE_3 -> KeyboardAction.Digit("3")
            KeyEvent.KEYCODE_4 -> KeyboardAction.Digit("4")
            KeyEvent.KEYCODE_5 -> if (isShiftPressed) KeyboardAction.Percent else KeyboardAction.Digit("5")
            KeyEvent.KEYCODE_6 -> if (isShiftPressed) KeyboardAction.PowerY else KeyboardAction.Digit("6")
            KeyEvent.KEYCODE_7 -> KeyboardAction.Digit("7")
            KeyEvent.KEYCODE_8 -> if (isShiftPressed) KeyboardAction.Operator("×") else KeyboardAction.Digit("8")
            KeyEvent.KEYCODE_9 -> if (isShiftPressed) KeyboardAction.OpenParen else KeyboardAction.Digit("9")
            KeyEvent.KEYCODE_PERIOD -> KeyboardAction.Decimal
            KeyEvent.KEYCODE_MINUS -> KeyboardAction.Operator("−")
            KeyEvent.KEYCODE_STAR -> KeyboardAction.Operator("×")
            KeyEvent.KEYCODE_SLASH -> KeyboardAction.Operator("÷")
            KeyEvent.KEYCODE_EQUALS -> if (isShiftPressed) KeyboardAction.Operator("+") else KeyboardAction.Equals
            else -> KeyboardAction.None
        }
    }
}
