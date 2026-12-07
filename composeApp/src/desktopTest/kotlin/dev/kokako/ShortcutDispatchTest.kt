package dev.kokako

import androidx.compose.ui.input.key.Key
import dev.kokako.engine.KokakoRuntime
import dev.kokako.model.FlowRecord
import dev.kokako.model.FlowRequest
import dev.kokako.model.ShortcutAction
import dev.kokako.model.ShortcutBinding
import dev.kokako.ui.shortcuts.ComposeKeyMapper
import dev.kokako.ui.state.NavSection
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ShortcutDispatchTest {
    @Test
    fun composeKeyMapperRoundTripsSupportedKeysAndIgnoresBareModifiers() {
        val roundTripKeys =
            listOf(
                Key.A,
                Key.Z,
                Key.Zero,
                Key.Nine,
                Key.F1,
                Key.F12,
                Key.Slash,
                Key.DirectionUp,
                Key.DirectionDown,
                Key.Spacebar,
                Key.MoveEnd,
            )
        roundTripKeys.forEach { key ->
            val canonical = ComposeKeyMapper.toCanonicalKey(key)
            assertNotNull(canonical, "Expected canonical key for $key")
            assertEquals(key, ComposeKeyMapper.fromCanonicalKey(canonical))
            assertFalse(ComposeKeyMapper.isModifierOnlyKey(key))
        }

        assertTrue(ComposeKeyMapper.isModifierOnlyKey(Key.CtrlLeft))
        assertTrue(ComposeKeyMapper.isModifierOnlyKey(Key.MetaRight))
        assertTrue(ComposeKeyMapper.isModifierOnlyKey(Key.ShiftLeft))
        assertTrue(ComposeKeyMapper.isModifierOnlyKey(Key.AltRight))
        assertNull(ComposeKeyMapper.toCanonicalKey(Key.CtrlLeft))

        val binding =
            ComposeKeyMapper.fromKeyAndModifiers(
                key = Key.Slash,
                ctrl = true,
                meta = false,
                alt = false,
                shift = true,
            )
        assertEquals(ShortcutBinding(key = "SLASH", ctrl = true, shift = true), binding)
        assertEquals(
            androidx.compose.ui.input.key
                .KeyShortcut(key = Key.Slash, ctrl = true, shift = true),
            binding?.toKeyShortcutOrNull(),
        )
        assertNull(ShortcutBinding.UNBOUND.toKeyShortcutOrNull())
    }

    @Test
    fun dispatcherExecutesRecordsValidatesRebindsAndRespectsEnableToggle() {
        val tmpHome = Files.createTempDirectory("kokako-shortcut-test-")
        val runtime = KokakoRuntime(homeDir = tmpHome, seedSampleMockData = false)
        runtime.start(proxyPortOverride = 0, mockPortOverride = 0)
        val controller = KokakoController(runtime, headlessDialogs = true)

        try {
            val isMac = controller.uiState.value.isMacOs
            val dispatcher = ShortcutDispatcher(controller, isMacOs = isMac)

            // Default Primary+D toggles Diff Mode
            assertFalse(controller.uiState.value.status.diffMode)
            assertTrue(dispatcher.handleKeyDown(Key.D, ctrl = !isMac, meta = isMac, alt = false, shift = false))
            assertTrue(controller.uiState.value.status.diffMode)

            // Default Primary+2 navigates to Data Manager
            assertTrue(dispatcher.handleKeyDown(Key.Two, ctrl = !isMac, meta = isMac, alt = false, shift = false))
            assertEquals(NavSection.DATA_MANAGER, controller.uiState.value.activeSection)

            // Disable shortcuts -> keystrokes must pass through without triggering actions
            controller.setKeyboardShortcutsEnabled(false)
            assertFalse(dispatcher.handleKeyDown(Key.One, ctrl = !isMac, meta = isMac, alt = false, shift = false))
            assertEquals(NavSection.DATA_MANAGER, controller.uiState.value.activeSection)

            // Re-enable and enter recording mode for TOGGLE_DIFF_MODE
            controller.setKeyboardShortcutsEnabled(true)
            controller.startRecordingShortcut(ShortcutAction.TOGGLE_DIFF_MODE)
            assertEquals(ShortcutAction.TOGGLE_DIFF_MODE, controller.uiState.value.recordingShortcutAction)

            // Modifier-only press stays in recording mode without error
            assertTrue(dispatcher.handleKeyDown(Key.CtrlLeft, ctrl = true, meta = false, alt = false, shift = false))
            assertEquals(ShortcutAction.TOGGLE_DIFF_MODE, controller.uiState.value.recordingShortcutAction)

            // Unmodified letter key is rejected with validation hint
            assertTrue(dispatcher.handleKeyDown(Key.K, ctrl = false, meta = false, alt = false, shift = false))
            assertEquals(ShortcutAction.TOGGLE_DIFF_MODE, controller.uiState.value.recordingShortcutAction)
            assertNotNull(controller.uiState.value.shortcutRecorderHint)

            // Valid custom chord Alt+D records cleanly
            assertTrue(dispatcher.handleKeyDown(Key.D, ctrl = false, meta = false, alt = true, shift = false))
            assertNull(controller.uiState.value.recordingShortcutAction)
            assertEquals(
                ShortcutBinding(key = "D", alt = true),
                controller.uiState.value.config.keyboardShortcuts[ShortcutAction.TOGGLE_DIFF_MODE.id],
            )

            // Old Primary+D no longer matches; new Alt+D toggles Diff Mode
            assertFalse(dispatcher.handleKeyDown(Key.D, ctrl = !isMac, meta = isMac, alt = false, shift = false))
            assertTrue(controller.uiState.value.status.diffMode)
            assertTrue(dispatcher.handleKeyDown(Key.D, ctrl = false, meta = false, alt = true, shift = false))
            assertFalse(controller.uiState.value.status.diffMode)

            // Adjacent flow stepping via Alt+Down / Alt+Up
            val f1 = FlowRecord(id = "flow-1", request = FlowRequest(url = "https://a.test/1", method = "GET"))
            val f2 = FlowRecord(id = "flow-2", request = FlowRequest(url = "https://a.test/2", method = "POST"))
            runtime.flowStore.add(f1)
            runtime.flowStore.add(f2)
            // FlowStore prepends newest first -> [f2, f1]
            controller.selectFlow(f2.id)
            assertTrue(dispatcher.handleKeyDown(Key.DirectionDown, ctrl = false, meta = false, alt = true, shift = false))
            assertEquals(NavSection.INSPECTOR, controller.uiState.value.activeSection)
            assertEquals(f1.id, controller.uiState.value.selectedFlowId)
            assertTrue(dispatcher.handleKeyDown(Key.DirectionUp, ctrl = false, meta = false, alt = true, shift = false))
            assertEquals(f2.id, controller.uiState.value.selectedFlowId)

            // Recording cancelled cleanly by Escape, and Escape dismisses open overlays
            controller.startRecordingShortcut(ShortcutAction.EXPORT_HAR)
            assertTrue(dispatcher.handleKeyDown(Key.Escape, ctrl = false, meta = false, alt = false, shift = false))
            assertNull(controller.uiState.value.recordingShortcutAction)

            controller.setShowShortcutsModal(true)
            assertTrue(dispatcher.handleKeyDown(Key.Escape, ctrl = false, meta = false, alt = false, shift = false))
            assertFalse(controller.uiState.value.showShortcutsModal)
            assertFalse(dispatcher.handleKeyDown(Key.Escape, ctrl = false, meta = false, alt = false, shift = false))

            // Chrome-style zoom shortcuts: Primary+=, Primary+Shift+=, NumPadAdd, Primary+-, Primary+0
            assertEquals(100, controller.uiState.value.config.uiZoomPercent)
            assertTrue(dispatcher.handleKeyDown(Key.Equals, ctrl = !isMac, meta = isMac, alt = false, shift = false))
            assertEquals(110, controller.uiState.value.config.uiZoomPercent)
            assertTrue(dispatcher.handleKeyDown(Key.Equals, ctrl = !isMac, meta = isMac, alt = false, shift = true))
            assertEquals(120, controller.uiState.value.config.uiZoomPercent)
            assertTrue(dispatcher.handleKeyDown(Key.NumPadAdd, ctrl = !isMac, meta = isMac, alt = false, shift = false))
            assertEquals(130, controller.uiState.value.config.uiZoomPercent)
            assertTrue(dispatcher.handleKeyDown(Key.Minus, ctrl = !isMac, meta = isMac, alt = false, shift = false))
            assertEquals(120, controller.uiState.value.config.uiZoomPercent)
            assertTrue(dispatcher.handleKeyDown(Key.NumPadSubtract, ctrl = !isMac, meta = isMac, alt = false, shift = false))
            assertEquals(110, controller.uiState.value.config.uiZoomPercent)
            assertTrue(dispatcher.handleKeyDown(Key.Zero, ctrl = !isMac, meta = isMac, alt = false, shift = false))
            assertEquals(100, controller.uiState.value.config.uiZoomPercent)

            // Font size clamping & persistence
            controller.setFontSizeSp(15)
            assertEquals(15, controller.uiState.value.config.fontSizeSp)
            controller.setFontSizeSp(99)
            assertEquals(20, controller.uiState.value.config.fontSizeSp)
        } finally {
            controller.shutdown()
            runtime.shutdown()
            tmpHome.toFile().deleteRecursively()
        }
    }
}
