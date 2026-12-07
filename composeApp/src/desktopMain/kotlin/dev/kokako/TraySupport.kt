package dev.kokako

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.window.ApplicationScope
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.TrayState
import androidx.compose.ui.window.isTraySupported
import dev.kokako.model.BandwidthPreset
import dev.kokako.model.StatusSnapshot
import dev.kokako.model.WorkMode
import dev.kokako.ui.state.KokakoActions
import dev.kokako.ui.state.KokakoUiState
import dev.kokako.ui.state.NavSection
import kotlin.math.roundToInt

fun isSystemTrayAvailable(): Boolean = runCatching { isTraySupported }.getOrDefault(false)

fun buildTrayStatusLabel(status: StatusSnapshot): String =
    if (status.proxyRunning) {
        "Kokako v${status.version} — Proxy ON (:${status.proxyPort})"
    } else {
        "Kokako v${status.version} — Proxy OFF"
    }

fun buildTrayTooltip(status: StatusSnapshot): String =
    if (status.proxyRunning) {
        "Kokako — Proxy ON (${status.ip}:${status.proxyPort}) | API :${status.mockPort}"
    } else {
        "Kokako — Proxy OFF | API :${status.mockPort}"
    }

fun createTrayIconPainter(
    appIcon: ImageBitmap?,
    proxyRunning: Boolean,
): Painter = KokakoTrayIconPainter(appIcon = appIcon, proxyRunning = proxyRunning)

private class KokakoTrayIconPainter(
    private val appIcon: ImageBitmap?,
    private val proxyRunning: Boolean,
) : Painter() {
    override val intrinsicSize: Size = Size(64f, 64f)

    override fun DrawScope.onDraw() {
        val w = size.width.roundToInt().coerceAtLeast(1)
        val h = size.height.roundToInt().coerceAtLeast(1)
        if (appIcon != null) {
            drawImage(
                image = appIcon,
                dstOffset = IntOffset.Zero,
                dstSize = IntSize(w, h),
                alpha = if (proxyRunning) 1f else 0.62f,
            )
        } else {
            drawCircle(
                color = if (proxyRunning) Color(0xFF4F46E5) else Color(0xFF475569),
                radius = size.minDimension * 0.44f,
                center = Offset(size.width / 2f, size.height / 2f),
            )
        }

        // Crisp status badge in bottom-right corner so proxy ON/OFF is visible at a glance
        val dotRadius = size.minDimension * 0.17f
        val dotCenter =
            Offset(
                x = size.width - dotRadius - size.minDimension * 0.05f,
                y = size.height - dotRadius - size.minDimension * 0.05f,
            )
        drawCircle(
            color = Color(0xFF0F172A),
            radius = dotRadius * 1.32f,
            center = dotCenter,
        )
        drawCircle(
            color = if (proxyRunning) Color(0xFF10B981) else Color(0xFFEF4444),
            radius = dotRadius,
            center = dotCenter,
        )
    }
}

@Composable
fun ApplicationScope.KokakoSystemTray(
    state: KokakoUiState,
    actions: KokakoActions,
    trayState: TrayState,
    appIcon: ImageBitmap?,
    windowVisible: Boolean,
    onShowWindow: () -> Unit,
    onHideWindow: () -> Unit,
    onOpenSection: (NavSection) -> Unit,
    onOpenQrModal: () -> Unit,
    onQuit: () -> Unit,
) {
    val status = state.status
    val trayPainter =
        remember(appIcon, status.proxyRunning) {
            createTrayIconPainter(appIcon = appIcon, proxyRunning = status.proxyRunning)
        }
    val topGroups =
        remember(state.mockRoot) {
            state.mockRoot.children.filter { it.isGroup }
        }

    Tray(
        icon = trayPainter,
        state = trayState,
        tooltip = buildTrayTooltip(status),
        onAction = onShowWindow,
        menu = {
            Item(text = buildTrayStatusLabel(status), enabled = false, onClick = {})
            val activeGroupName = status.activatedGroupName
            if (!activeGroupName.isNullOrBlank()) {
                Item(text = "Mock Group: $activeGroupName", enabled = false, onClick = {})
            }
            Separator()

            CheckboxItem(
                text = "MITM Proxy Server (:${status.proxyPort})",
                checked = status.proxyRunning,
                onCheckedChange = { enabled -> actions.setProxyServerRunning(enabled) },
            )
            CheckboxItem(
                text = "Record Mode",
                checked = status.workMode == WorkMode.RECORD,
                onCheckedChange = { record ->
                    actions.setWorkMode(if (record) WorkMode.RECORD else WorkMode.NORMAL)
                },
            )
            CheckboxItem(
                text = "Diff Mode (Mock vs Upstream)",
                checked = status.diffMode,
                onCheckedChange = { enabled ->
                    if (enabled != status.diffMode) actions.toggleDiffMode()
                },
            )
            CheckboxItem(
                text = "Inject Response Headers",
                checked = state.config.injectResponseHeaders,
                onCheckedChange = { enabled -> actions.setInjectResponseHeaders(enabled) },
            )

            Menu("Bandwidth (${status.bandwidth.templateName})") {
                BandwidthPreset.PRESETS.forEach { preset ->
                    CheckboxItem(
                        text = preset.display,
                        checked = status.bandwidth.templateName == preset.templateName,
                        onCheckedChange = { actions.setBandwidth(preset) },
                    )
                }
            }

            Menu("Mock Group") {
                CheckboxItem(
                    text = "None (Direct Passthrough)",
                    checked = status.activatedGroupId == null,
                    onCheckedChange = { actions.deactivateGroup() },
                )
                if (topGroups.isNotEmpty()) {
                    Separator()
                    topGroups.forEach { group ->
                        CheckboxItem(
                            text = group.name,
                            checked = status.activatedGroupId == group.id,
                            onCheckedChange = { selected ->
                                if (selected) {
                                    actions.activateGroup(group.id)
                                } else {
                                    actions.deactivateGroup()
                                }
                            },
                        )
                    }
                }
            }

            Separator()
            Item("Copy Proxy Address (${status.ip}:${status.proxyPort})") {
                actions.copyToClipboard("${status.ip}:${status.proxyPort}", "Copied proxy address")
            }
            Item("Copy Direct-Connect URL (:${status.mockPort})") {
                actions.copyToClipboard(
                    "http://${status.ip}:${status.mockPort}/mock/",
                    "Copied Direct-Connect URL prefix",
                )
            }
            Item(
                text = "Clear Captured Flows (${status.totalFlows})",
                enabled = status.totalFlows > 0,
            ) {
                actions.clearFlows()
            }

            Separator()
            Item(if (windowVisible) "Hide Kokako Window" else "Show Kokako Window") {
                if (windowVisible) onHideWindow() else onShowWindow()
            }
            Menu("Open View") {
                Item("Inspector") { onOpenSection(NavSection.INSPECTOR) }
                Item("Data Manager") { onOpenSection(NavSection.DATA_MANAGER) }
                Item("Extensions") { onOpenSection(NavSection.EXTENSIONS) }
                Item("Events") { onOpenSection(NavSection.EVENTS) }
                Item("Plugins") { onOpenSection(NavSection.PLUGINS) }
                Item("Settings") { onOpenSection(NavSection.SETTINGS) }
                Separator()
                Item("Mobile Connect & CA QR Code", onClick = onOpenQrModal)
            }

            Separator()
            Item("Quit Kokako", onClick = onQuit)
        },
    )
}
