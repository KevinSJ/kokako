package dev.kokako

import androidx.compose.ui.geometry.Size
import dev.kokako.engine.KokakoRuntime
import dev.kokako.model.StatusSnapshot
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TraySupportTest {
    @Test
    fun trayLabelsAndTooltipReflectProxyState() {
        val running =
            StatusSnapshot(
                version = "0.1.0",
                ip = "192.168.1.42",
                proxyPort = 4272,
                mockPort = 9090,
                proxyRunning = true,
            )
        assertEquals("Kokako v0.1.0 — Proxy ON (:4272)", buildTrayStatusLabel(running))
        assertEquals("Kokako — Proxy ON (192.168.1.42:4272) | API :9090", buildTrayTooltip(running))

        val stopped = running.copy(proxyRunning = false)
        assertEquals("Kokako v0.1.0 — Proxy OFF", buildTrayStatusLabel(stopped))
        assertEquals("Kokako — Proxy OFF | API :9090", buildTrayTooltip(stopped))

        val onPainter = createTrayIconPainter(appIcon = null, proxyRunning = true)
        val offPainter = createTrayIconPainter(appIcon = null, proxyRunning = false)
        assertEquals(Size(64f, 64f), onPainter.intrinsicSize)
        assertEquals(Size(64f, 64f), offPainter.intrinsicSize)
    }

    @Test
    fun controllerPersistsTrayPreferencesAndTogglesProxyCleanly() {
        val tmpHome = Files.createTempDirectory("kokako-tray-test-")
        val runtime = KokakoRuntime(homeDir = tmpHome, seedSampleMockData = false)
        val (proxyPort, _) = runtime.start(proxyPortOverride = 0, mockPortOverride = 0)
        // Store the ephemeral port so restarting proxy from setProxyServerRunning(true) rebinds cleanly
        runtime.configManager.update { it.copy(proxyPort = proxyPort) }
        val controller = KokakoController(runtime, headlessDialogs = true)

        try {
            assertTrue(controller.uiState.value.config.showSystemTray)
            assertFalse(controller.uiState.value.config.closeToTray)

            // Enabling closeToTray keeps tray visible
            controller.setCloseToTray(true)
            assertTrue(controller.uiState.value.config.showSystemTray)
            assertTrue(controller.uiState.value.config.closeToTray)

            // Disabling showSystemTray also disables closeToTray so user cannot be locked out
            controller.setShowSystemTray(false)
            assertFalse(controller.uiState.value.config.showSystemTray)
            assertFalse(controller.uiState.value.config.closeToTray)

            // Re-enabling closeToTray automatically re-enables showSystemTray
            controller.setCloseToTray(true)
            assertTrue(controller.uiState.value.config.showSystemTray)
            assertTrue(controller.uiState.value.config.closeToTray)

            // Quick proxy OFF and back ON (as invoked by the tray CheckboxItem)
            assertTrue(runtime.proxyServer.isRunning.value)
            controller.setProxyServerRunning(false)
            waitUntil { !runtime.proxyServer.isRunning.value && !controller.uiState.value.status.proxyRunning }
            assertFalse(runtime.proxyServer.isRunning.value)

            controller.setProxyServerRunning(true)
            waitUntil { runtime.proxyServer.isRunning.value && controller.uiState.value.status.proxyRunning }
            assertTrue(runtime.proxyServer.isRunning.value)
        } finally {
            controller.shutdown()
            runtime.shutdown()
            tmpHome.toFile().deleteRecursively()
        }
    }

    private fun waitUntil(
        timeoutMs: Long = 5_000L,
        condition: () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(25)
        }
        assertTrue(condition(), "Condition was not met within ${timeoutMs}ms")
    }
}
