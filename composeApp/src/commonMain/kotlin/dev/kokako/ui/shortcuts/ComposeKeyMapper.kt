package dev.kokako.ui.shortcuts

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import dev.kokako.model.ShortcutBinding

object ComposeKeyMapper {
    val MODIFIER_ONLY_KEYS: Set<Key> =
        setOf(
            Key.CtrlLeft,
            Key.CtrlRight,
            Key.ShiftLeft,
            Key.ShiftRight,
            Key.AltLeft,
            Key.AltRight,
            Key.MetaLeft,
            Key.MetaRight,
            Key.CapsLock,
        )

    private val canonicalToCompose: Map<String, Key> =
        buildMap {
            val letters =
                listOf(
                    "A" to Key.A,
                    "B" to Key.B,
                    "C" to Key.C,
                    "D" to Key.D,
                    "E" to Key.E,
                    "F" to Key.F,
                    "G" to Key.G,
                    "H" to Key.H,
                    "I" to Key.I,
                    "J" to Key.J,
                    "K" to Key.K,
                    "L" to Key.L,
                    "M" to Key.M,
                    "N" to Key.N,
                    "O" to Key.O,
                    "P" to Key.P,
                    "Q" to Key.Q,
                    "R" to Key.R,
                    "S" to Key.S,
                    "T" to Key.T,
                    "U" to Key.U,
                    "V" to Key.V,
                    "W" to Key.W,
                    "X" to Key.X,
                    "Y" to Key.Y,
                    "Z" to Key.Z,
                )
            letters.forEach { (name, k) -> put(name, k) }

            val digits =
                listOf(
                    "0" to Key.Zero,
                    "1" to Key.One,
                    "2" to Key.Two,
                    "3" to Key.Three,
                    "4" to Key.Four,
                    "5" to Key.Five,
                    "6" to Key.Six,
                    "7" to Key.Seven,
                    "8" to Key.Eight,
                    "9" to Key.Nine,
                )
            digits.forEach { (name, k) -> put(name, k) }

            val functionKeys =
                listOf(
                    "F1" to Key.F1,
                    "F2" to Key.F2,
                    "F3" to Key.F3,
                    "F4" to Key.F4,
                    "F5" to Key.F5,
                    "F6" to Key.F6,
                    "F7" to Key.F7,
                    "F8" to Key.F8,
                    "F9" to Key.F9,
                    "F10" to Key.F10,
                    "F11" to Key.F11,
                    "F12" to Key.F12,
                )
            functionKeys.forEach { (name, k) -> put(name, k) }

            val punctuationAndNav =
                listOf(
                    "SLASH" to Key.Slash,
                    "BACKSLASH" to Key.Backslash,
                    "COMMA" to Key.Comma,
                    "PERIOD" to Key.Period,
                    "SEMICOLON" to Key.Semicolon,
                    "APOSTROPHE" to Key.Apostrophe,
                    "MINUS" to Key.Minus,
                    "EQUALS" to Key.Equals,
                    "PLUS" to Key.Plus,
                    "LEFT_BRACKET" to Key.LeftBracket,
                    "RIGHT_BRACKET" to Key.RightBracket,
                    "GRAVE" to Key.Grave,
                    "UP" to Key.DirectionUp,
                    "DOWN" to Key.DirectionDown,
                    "LEFT" to Key.DirectionLeft,
                    "RIGHT" to Key.DirectionRight,
                    "SPACE" to Key.Spacebar,
                    "ENTER" to Key.Enter,
                    "TAB" to Key.Tab,
                    "BACKSPACE" to Key.Backspace,
                    "DELETE" to Key.Delete,
                    "HOME" to Key.MoveHome,
                    "END" to Key.MoveEnd,
                    "PAGE_UP" to Key.PageUp,
                    "PAGE_DOWN" to Key.PageDown,
                )
            punctuationAndNav.forEach { (name, k) -> put(name, k) }
        }

    private val composeToCanonical: Map<Key, String> =
        canonicalToCompose.entries.associate { (canonical, composeKey) -> composeKey to canonical }

    fun isModifierOnlyKey(key: Key): Boolean = key in MODIFIER_ONLY_KEYS

    fun toCanonicalKey(key: Key): String? = composeToCanonical[key]

    fun fromCanonicalKey(canonicalKey: String): Key? = canonicalToCompose[canonicalKey.trim().uppercase()]

    fun fromKeyAndModifiers(
        key: Key,
        ctrl: Boolean,
        meta: Boolean,
        alt: Boolean,
        shift: Boolean,
    ): ShortcutBinding? {
        val canonical = toCanonicalKey(key) ?: return null
        return ShortcutBinding(
            key = canonical,
            ctrl = ctrl,
            meta = meta,
            alt = alt,
            shift = shift,
        )
    }

    fun fromKeyEvent(event: KeyEvent): ShortcutBinding? =
        fromKeyAndModifiers(
            key = event.key,
            ctrl = event.isCtrlPressed,
            meta = event.isMetaPressed,
            alt = event.isAltPressed,
            shift = event.isShiftPressed,
        )
}
