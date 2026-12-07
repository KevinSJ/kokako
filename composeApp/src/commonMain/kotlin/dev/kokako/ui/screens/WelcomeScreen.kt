package dev.kokako.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.AltRoute
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kokako.model.ShortcutAction
import dev.kokako.ui.components.CompactActionButton
import dev.kokako.ui.components.SourcePill
import dev.kokako.ui.state.KokakoActions
import dev.kokako.ui.state.KokakoUiState
import dev.kokako.ui.state.NavSection
import dev.kokako.ui.state.SettingsCategory
import dev.kokako.ui.theme.KokakoTheme

@Composable
fun WelcomeScreen(
    state: KokakoUiState,
    actions: KokakoActions,
    appIcon: ImageBitmap? = null,
) {
    val c = KokakoTheme.colors
    val status = state.status

    val directUrlExample =
        "curl http://${status.ip}:${status.mockPort}/mock/https://httpbin.org/get\n" +
            "curl -H \"MKScheme: https\" -H \"MKOriginHost: httpbin.org\" \\\n" +
            "  http://${status.ip}:${status.mockPort}/mock/get"
    val proxyExample =
        "curl -x http://127.0.0.1:${status.proxyPort} \\\n" +
            "  --cacert ~/.kokako/ca/kokako-ca.crt https://httpbin.org/get"

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize().background(c.background),
    ) {
        val viewportHeight = maxHeight
        val isWide = maxWidth >= 1200.dp
        val isTall = maxHeight >= 860.dp
        val hPad = if (isWide) 24.dp else 18.dp
        val vPad = if (isTall) 16.dp else 10.dp
        val sectionGap = if (isTall) 14.dp else 9.dp

        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = viewportHeight)
                        .padding(horizontal = hPad, vertical = vPad),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(sectionGap),
                ) {
                    // 1. Hero Banner Card
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(c.surface)
                                .border(1.dp, c.border, RoundedCornerShape(14.dp))
                                .padding(horizontal = 16.dp, vertical = 11.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                if (appIcon != null) {
                                    Image(
                                        bitmap = appIcon,
                                        contentDescription = "Kokako",
                                        modifier = Modifier.size(50.dp).clip(RoundedCornerShape(12.dp)),
                                    )
                                } else {
                                    Box(
                                        modifier =
                                            Modifier
                                                .size(50.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(c.primary),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text("K", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 22.sp)
                                    }
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = "Welcome to Kokako",
                                            color = c.textPrimary,
                                            fontSize = 19.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        SourcePill("v${status.version}", c.primarySoft, c.primary)
                                    }
                                    Text(
                                        text = "Cross-platform HTTP/HTTPS proxy, direct-connect mock workbench & mobile testing studio.",
                                        color = c.textSecondary,
                                        fontSize = 12.5.sp,
                                    )
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CompactActionButton("Open Inspector", Icons.Rounded.Radar, active = true) {
                                    actions.selectSection(NavSection.INSPECTOR)
                                }
                                CompactActionButton("Mobile QR & CA", Icons.Rounded.QrCode2) {
                                    actions.setShowQrModal(true)
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(start = 4.dp),
                                ) {
                                    Text("Show on startup", color = c.textMuted, fontSize = 11.5.sp)
                                    Switch(
                                        checked = state.config.showWelcomeOnStartup,
                                        onCheckedChange = { actions.setShowWelcomeOnStartup(it) },
                                    )
                                }
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SourcePill("Proxy :${status.proxyPort}", c.proxyBg, c.proxyFg)
                            SourcePill("API & Direct Mock :${status.mockPort}", c.mockBg, c.mockFg)
                            SourcePill("LAN ${status.ip}", c.surfaceElevated, c.accentCyan)
                        }
                    }

                    // 2. Two Ways to Connect Traffic
                    Text(
                        text = "Two Ways to Connect Traffic",
                        color = c.textPrimary,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        ConnectionMethodCard(
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            badge = "NO SYSTEM PROXY",
                            badgeBg = c.mockBg,
                            badgeFg = c.mockFg,
                            icon = Icons.AutoMirrored.Rounded.AltRoute,
                            title = "Direct-Connect Routing",
                            description =
                                "Route app traffic straight to :${status.mockPort} via URL path (/mock/https://...) or " +
                                    "${state.config.proxyHeaders.host} / ${state.config.proxyHeaders.scheme} headers — no system or device proxy required.",
                            snippet = directUrlExample,
                            primaryLabel = "Copy Direct cURL",
                            primaryIcon = Icons.Rounded.ContentCopy,
                            onPrimary = { actions.copyToClipboard(directUrlExample, "Copied Direct-Connect cURL") },
                            secondaryLabel = "Routing Settings",
                            onSecondary = {
                                actions.selectSection(NavSection.SETTINGS)
                                actions.selectSettingsCategory(SettingsCategory.PROXY)
                            },
                        )

                        ConnectionMethodCard(
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            badge = "ZERO-DEPENDENCY MITM",
                            badgeBg = c.proxyBg,
                            badgeFg = c.proxyFg,
                            icon = Icons.Rounded.Security,
                            title = "HTTP/HTTPS MITM Proxy",
                            description =
                                "Point Chrome, mobile devices, or CLI tools to ${status.ip}:${status.proxyPort} and " +
                                    "trust the embedded Root CA at http://mitm.it or http://kokako.ca.",
                            snippet = proxyExample,
                            primaryLabel = "Copy Proxy cURL",
                            primaryIcon = Icons.Rounded.ContentCopy,
                            onPrimary = { actions.copyToClipboard(proxyExample, "Copied MITM Proxy cURL") },
                            secondaryLabel = "Open CA & QR",
                            onSecondary = { actions.setShowQrModal(true) },
                        )
                    }

                    // 3. Core Functionalities Grid
                    Text(
                        text = "Core Capabilities",
                        color = c.textPrimary,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold,
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CapabilityCard(
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                                icon = Icons.Rounded.Radar,
                                tint = c.primary,
                                title = "Inspector, Diff & HAR Export",
                                description =
                                    "Inspect live HTTP/HTTPS flows, query payloads with JSONPath, compare Mock vs Real Upstream " +
                                        "in Diff Mode, replay requests, and export HAR 1.2.",
                                onClick = { actions.selectSection(NavSection.INSPECTOR) },
                            )
                            CapabilityCard(
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                                icon = Icons.Rounded.AccountTree,
                                tint = c.mockFg,
                                title = "Mock Data Manager",
                                description =
                                    "Organize .lyrebird_prop groups with 3-level super_id inheritance, v1/v2 match rules, " +
                                        "{{uuid}}/{{now}} templates, Record Mode, and .lb snapshots.",
                                onClick = { actions.selectSection(NavSection.DATA_MANAGER) },
                            )
                            CapabilityCard(
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                                icon = Icons.Rounded.Code,
                                tint = c.accentCyan,
                                title = "JS Extensions & Checkers",
                                description =
                                    "Hot-reload JavaScript hooks (onRequest, onResponse, killFlow, issue) to modify traffic " +
                                        "inline and raise alerts in Notice Center.",
                                onClick = { actions.selectSection(NavSection.EXTENSIONS) },
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CapabilityCard(
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                                icon = Icons.Rounded.Block,
                                tint = c.warning,
                                title = "Host Exclusion (TCP Passthrough)",
                                description =
                                    "Bypass TLS MITM, recording, and mocking for certificate-pinned or noisy hosts using " +
                                        "wildcards (*.apple.com), host:port, or regex: rules.",
                                onClick = {
                                    actions.selectSection(NavSection.SETTINGS)
                                    actions.selectSettingsCategory(SettingsCategory.EXCLUSIONS)
                                },
                            )
                            CapabilityCard(
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                                icon = Icons.Rounded.Extension,
                                tint = c.primary,
                                title = "Chrome Companion & Headers",
                                description =
                                    "Create mocks and modify Request/Response headers directly inside Chrome over Native " +
                                        "Messaging (dev.kokako.native_host) or JSON-RPC 2.0.",
                                onClick = {
                                    actions.selectSection(NavSection.SETTINGS)
                                    actions.selectSettingsCategory(SettingsCategory.BROWSER_EXTENSION)
                                },
                            )
                            CapabilityCard(
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                                icon = Icons.Rounded.Timeline,
                                tint = c.proxyFg,
                                title = "Events, Coverage & Throttling",
                                description =
                                    "Query persisted SQLite EventBus logs, measure API endpoint coverage, and simulate 2G–4G " +
                                        "network bandwidth directly from the command bar.",
                                onClick = { actions.selectSection(NavSection.EVENTS) },
                            )
                        }
                    }
                }

                // 4. Compact Keyboard Shortcuts Bar
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(top = sectionGap)
                            .clip(RoundedCornerShape(10.dp))
                            .background(c.surface)
                            .border(1.dp, c.border, RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Shortcuts",
                        color = c.textMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                    )
                    ShortcutHint(state.shortcutLabel(ShortcutAction.TOGGLE_SIDEBAR), "Sidebar")
                    ShortcutHint(state.shortcutLabel(ShortcutAction.TOGGLE_THEME), "Theme")
                    ShortcutHint(state.shortcutLabel(ShortcutAction.TOGGLE_RECORD_MODE), "Record")
                    ShortcutHint(state.shortcutLabel(ShortcutAction.TOGGLE_DIFF_MODE), "Diff")
                    ShortcutHint(state.shortcutLabel(ShortcutAction.ZOOM_IN), "Zoom")
                    ShortcutHint(state.shortcutLabel(ShortcutAction.EXPORT_HAR), "Export HAR")
                    ShortcutHint(state.shortcutLabel(ShortcutAction.CLEAR_FLOWS), "Clear")
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = "Customize…",
                        color = c.primary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                        modifier =
                            Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    actions.selectSection(NavSection.SETTINGS)
                                    actions.selectSettingsCategory(SettingsCategory.SHORTCUTS)
                                }.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ConnectionMethodCard(
    badge: String,
    badgeBg: Color,
    badgeFg: Color,
    icon: ImageVector,
    title: String,
    description: String,
    snippet: String,
    primaryLabel: String,
    primaryIcon: ImageVector,
    onPrimary: () -> Unit,
    secondaryLabel: String,
    onSecondary: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = KokakoTheme.colors
    Column(
        modifier =
            modifier
                .clip(RoundedCornerShape(12.dp))
                .background(c.surface)
                .border(1.dp, c.border, RoundedCornerShape(12.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(icon, contentDescription = null, tint = badgeFg, modifier = Modifier.size(18.dp))
                Text(title, color = c.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
            SourcePill(badge, badgeBg, badgeFg)
        }
        Text(description, color = c.textSecondary, fontSize = 12.sp, lineHeight = 17.sp)
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(c.background)
                    .border(1.dp, c.border, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
        ) {
            Text(
                text = snippet,
                color = c.accentCyan,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                lineHeight = 16.sp,
            )
        }
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CompactActionButton(primaryLabel, primaryIcon, active = true, onClick = onPrimary)
            CompactActionButton(secondaryLabel, onClick = onSecondary)
        }
    }
}

@Composable
private fun CapabilityCard(
    icon: ImageVector,
    tint: Color,
    title: String,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = KokakoTheme.colors
    Column(
        modifier =
            modifier
                .clip(RoundedCornerShape(12.dp))
                .background(c.surface)
                .border(1.dp, c.border, RoundedCornerShape(12.dp))
                .clickable(onClick = onClick)
                .padding(horizontal = 13.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Box(
                modifier =
                    Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(tint.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(17.dp))
            }
            Text(
                text = title,
                color = c.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = description,
            color = c.textSecondary,
            fontSize = 11.5.sp,
            lineHeight = 16.5.sp,
        )
    }
}

@Composable
private fun ShortcutHint(
    keys: String,
    label: String,
) {
    val c = KokakoTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(
            modifier =
                Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(c.surfaceElevated)
                    .border(1.dp, c.border, RoundedCornerShape(5.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
        ) {
            Text(keys, color = c.textPrimary, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
        }
        Text(label, color = c.textSecondary, fontSize = 11.sp)
    }
}
