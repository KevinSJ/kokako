package dev.kokako

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.KeyShortcut
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import dev.kokako.model.ShortcutAction
import dev.kokako.model.ShortcutBinding
import dev.kokako.model.ShortcutCatalog
import dev.kokako.ui.shortcuts.ComposeKeyMapper

fun ShortcutBinding.toKeyShortcutOrNull(): KeyShortcut? {
    val norm = normalized()
    if (!norm.isBound) return null
    val composeKey = ComposeKeyMapper.fromCanonicalKey(norm.key) ?: return null
    return KeyShortcut(
        key = composeKey,
        ctrl = norm.ctrl,
        meta = norm.meta,
        alt = norm.alt,
        shift = norm.shift,
    )
}

class ShortcutDispatcher(
    private val controller: KokakoController,
    private val isMacOs: Boolean,
) {
    private enum class TriggerSource {
        KEY_EVENT,
        MENU_BAR,
    }

    private var lastAction: ShortcutAction? = null
    private var lastSource: TriggerSource? = null
    private var lastTriggerNanos: Long = 0L

    fun triggerFromMenu(action: ShortcutAction) {
        dispatch(action, TriggerSource.MENU_BAR)
    }

    fun onPreviewKeyEvent(event: KeyEvent): Boolean {
        if (event.type != KeyEventType.KeyDown) return false
        return handleKeyDown(
            key = event.key,
            ctrl = event.isCtrlPressed,
            meta = event.isMetaPressed,
            alt = event.isAltPressed,
            shift = event.isShiftPressed,
        )
    }

    internal fun handleKeyDown(
        key: Key,
        ctrl: Boolean,
        meta: Boolean,
        alt: Boolean,
        shift: Boolean,
    ): Boolean {
        val state = controller.uiState.value
        val recordingAction = state.recordingShortcutAction

        if (recordingAction != null) {
            if (key == Key.Escape && !ctrl && !meta && !alt && !shift) {
                controller.cancelRecordingShortcut()
                return true
            }
            if (ComposeKeyMapper.isModifierOnlyKey(key)) {
                return true
            }
            val binding = ComposeKeyMapper.fromKeyAndModifiers(key, ctrl, meta, alt, shift)
            if (binding == null) {
                controller.setShortcutRecorderHint(
                    "Unsupported key — use letters, digits, arrows, punctuation, or F1–F12",
                )
                return true
            }
            controller.applyRecordedShortcut(recordingAction, binding)
            return true
        }

        if (key == Key.Escape && !ctrl && !meta && !alt && !shift) {
            return controller.handleEscapeKey()
        }

        if (!state.config.keyboardShortcutsEnabled) return false
        if (ComposeKeyMapper.isModifierOnlyKey(key)) return false

        val resolved = ShortcutCatalog.resolveAll(state.config.keyboardShortcuts, isMacOs)
        val binding = ComposeKeyMapper.fromKeyAndModifiers(key, ctrl, meta, alt, shift)
        val exactMatch = binding?.let { ShortcutCatalog.matchAction(it, resolved) }
        val matched = exactMatch ?: matchZoomAlias(key, ctrl, meta, alt, shift, resolved) ?: return false
        dispatch(matched, TriggerSource.KEY_EVENT)
        return true
    }

    /**
     * Chrome-style zoom aliases: when [ShortcutAction.ZOOM_IN] is bound to `Primary+=`,
     * also accept `Primary+Shift+=` (`+` on US keyboards), `Primary+Plus`, `Primary+NumPadAdd`,
     * and `Primary+NumPadEquals`; similarly accept `Primary+NumPadSubtract` for [ShortcutAction.ZOOM_OUT].
     */
    private fun matchZoomAlias(
        key: Key,
        ctrl: Boolean,
        meta: Boolean,
        alt: Boolean,
        shift: Boolean,
        resolved: Map<ShortcutAction, ShortcutBinding>,
    ): ShortcutAction? {
        val zoomInBinding = resolved[ShortcutAction.ZOOM_IN]
        if (
            zoomInBinding != null &&
            zoomInBinding.isBound &&
            zoomInBinding.key == "EQUALS" &&
            zoomInBinding.ctrl == ctrl &&
            zoomInBinding.meta == meta &&
            zoomInBinding.alt == alt
        ) {
            val isZoomInAlias =
                (key == Key.Equals && shift) ||
                    key == Key.Plus ||
                    key == Key.NumPadAdd ||
                    key == Key.NumPadEquals
            if (isZoomInAlias) return ShortcutAction.ZOOM_IN
        }

        val zoomOutBinding = resolved[ShortcutAction.ZOOM_OUT]
        if (
            zoomOutBinding != null &&
            zoomOutBinding.isBound &&
            zoomOutBinding.key == "MINUS" &&
            zoomOutBinding.ctrl == ctrl &&
            zoomOutBinding.meta == meta &&
            zoomOutBinding.alt == alt &&
            !shift &&
            key == Key.NumPadSubtract
        ) {
            return ShortcutAction.ZOOM_OUT
        }

        return null
    }

    private fun dispatch(
        action: ShortcutAction,
        source: TriggerSource,
    ) {
        val now = System.nanoTime()
        if (
            lastAction == action &&
            lastSource != null &&
            lastSource != source &&
            now - lastTriggerNanos < DEDUPE_WINDOW_NS
        ) {
            return
        }
        lastAction = action
        lastSource = source
        lastTriggerNanos = now
        controller.executeShortcutAction(action)
    }

    private companion object {
        const val DEDUPE_WINDOW_NS = 80_000_000L
    }
}
