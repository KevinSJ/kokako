package dev.kokako.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kokako.ui.components.CompactActionButton
import dev.kokako.ui.components.EmptyStatePanel
import dev.kokako.ui.components.MethodBadge
import dev.kokako.ui.components.QrCodeCard
import dev.kokako.ui.components.SourcePill
import dev.kokako.ui.components.StatusCodeBadge
import dev.kokako.ui.state.KokakoActions
import dev.kokako.ui.state.KokakoUiState
import dev.kokako.ui.state.PluginTab
import dev.kokako.ui.theme.KokakoTheme

@Composable
fun PluginsScreen(
    state: KokakoUiState,
    actions: KokakoActions,
) {
    val c = KokakoTheme.colors

    Column(modifier = Modifier.fillMaxSize().background(c.background).padding(16.dp)) {
        // Header + Sub-tabs
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text("Workbench Plugins", color = c.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Built-in API Coverage Tracker, Mobile Onboarding Portal, and local plugin SPI",
                    color = c.textSecondary,
                    fontSize = 12.sp,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PluginTab.entries.forEach { tab ->
                    val sel = state.activePluginTab == tab
                    Box(
                        modifier =
                            Modifier
                                .height(30.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (sel) c.primarySoft else c.surface)
                                .border(1.dp, if (sel) c.primary.copy(alpha = 0.6f) else c.border, RoundedCornerShape(8.dp))
                                .clickable { actions.selectPluginTab(tab) }
                                .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(tab.title, color = if (sel) c.primary else c.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        when (state.activePluginTab) {
            PluginTab.COVERAGE -> CoveragePluginView(state, actions)
            PluginTab.MOBILE_CONNECT -> MobileConnectPluginView(state, actions)
            PluginTab.EXTERNAL -> ExternalPluginsView(state)
        }
    }
}

@Composable
private fun CoveragePluginView(
    state: KokakoUiState,
    actions: KokakoActions,
) {
    val c = KokakoTheme.colors
    val endpoints = state.coverageEndpoints
    val totalHits = endpoints.sumOf { it.hitCount }
    val mockedHits = endpoints.sumOf { it.mockedCount }
    val errorHits = endpoints.sumOf { it.errorCount }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatCard("Unique Endpoints", endpoints.size.toString(), Modifier.weight(1f))
            StatCard("Total Requests", totalHits.toString(), Modifier.weight(1f))
            StatCard("Mocked Hits", mockedHits.toString(), Modifier.weight(1f))
            StatCard("4xx/5xx Errors", errorHits.toString(), Modifier.weight(1f))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CompactActionButton("Export Report", Icons.Rounded.Download) { actions.exportApiCoverage() }
                CompactActionButton("Reset Counters", Icons.Rounded.DeleteSweep) { actions.resetApiCoverage() }
            }
        }

        Spacer(Modifier.height(14.dp))

        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(10.dp))
                    .background(c.surface)
                    .border(1.dp, c.border, RoundedCornerShape(10.dp)),
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .background(c.surfaceElevated)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("METHOD", color = c.textMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(72.dp))
                Text(
                    "HOST & PATH TEMPLATE",
                    color = c.textMuted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Text("HITS", color = c.textMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(64.dp))
                Text("MOCKED", color = c.textMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(64.dp))
                Text("AVG MS", color = c.textMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(72.dp))
                Text("STATUS", color = c.textMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(60.dp))
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))

            if (endpoints.isEmpty()) {
                EmptyStatePanel(
                    icon = Icons.Rounded.Analytics,
                    title = "No Endpoints Captured Yet",
                    subtitle = "Proxy traffic automatically builds normalized endpoint coverage metrics.",
                )
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(endpoints) { ep ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.width(72.dp)) { MethodBadge(ep.method) }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    ep.pathTemplate,
                                    color = c.textPrimary,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = FontFamily.Monospace,
                                )
                                Text(ep.host, color = c.textMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                            }
                            Text(
                                ep.hitCount.toString(),
                                color = c.textPrimary,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.width(64.dp),
                            )
                            Text(
                                ep.mockedCount.toString(),
                                color = c.mockFg,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.width(64.dp),
                            )
                            Text(
                                "${ep.avgDurationMs}ms",
                                color = c.textSecondary,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.width(72.dp),
                            )
                            Box(Modifier.width(60.dp)) { StatusCodeBadge(ep.lastStatusCode) }
                        }
                        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border.copy(alpha = 0.45f)))
                    }
                }
            }
        }
    }
}

@Composable
private fun MobileConnectPluginView(
    state: KokakoUiState,
    actions: KokakoActions,
) {
    val c = KokakoTheme.colors
    Row(
        modifier =
            Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(12.dp))
                .background(c.surface)
                .border(1.dp, c.border, RoundedCornerShape(12.dp))
                .padding(24.dp),
        horizontalArrangement = Arrangement.spacedBy(28.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            QrCodeCard(qr = state.qrCode, sizeDp = 210.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CompactActionButton("Export .crt", Icons.Rounded.Download) { actions.exportCaCert(der = false) }
                CompactActionButton("Export .der", Icons.Rounded.Download) { actions.exportCaCert(der = true) }
            }
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Device Setup Guide", color = c.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            InfoLine("1. Wi-Fi HTTP Proxy", "${state.status.ip} : ${state.status.proxyPort}")
            InfoLine("2. Direct-Connect Base URL", "http://${state.status.ip}:${state.status.mockPort}/mock/")
            InfoLine("3. Browser Cert Portal", "http://mitm.it   or   http://kokako.ca   or   ${state.qrCode.targetUrl}")
            InfoLine("4. Root CA SHA-256", state.caFingerprint)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CompactActionButton("Copy macOS Trust Command", Icons.Rounded.ContentCopy) {
                    actions.copyToClipboard(state.macOsTrustCmd, "Copied macOS trust command")
                }
                CompactActionButton("Copy Linux Trust Command", Icons.Rounded.ContentCopy) {
                    actions.copyToClipboard(state.linuxTrustCmd, "Copied Linux trust command")
                }
            }
        }
    }
}

@Composable
private fun ExternalPluginsView(state: KokakoUiState) {
    val c = KokakoTheme.colors
    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        state.plugins.forEach { plugin ->
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(c.surface)
                        .border(1.dp, c.border, RoundedCornerShape(10.dp))
                        .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(plugin.name, color = c.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        SourcePill("v${plugin.version}", c.primarySoft, c.primary)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(plugin.description, color = c.textSecondary, fontSize = 12.sp)
                }
                if (plugin.statusText.isNotEmpty()) {
                    SourcePill(plugin.statusText, c.successSoft, c.success)
                }
            }
        }

        if (state.externalPluginFiles.isEmpty()) {
            EmptyStatePanel(
                icon = Icons.Rounded.Extension,
                title = "External Plugin Directory Ready (~/.kokako/plugins)",
                subtitle = "Drop custom plugin bundles into ~/.kokako/plugins or write live scripts in the Extensions view.",
            )
        }
    }
}

@Composable
private fun StatCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    val c = KokakoTheme.colors
    Column(
        modifier =
            modifier
                .clip(RoundedCornerShape(10.dp))
                .background(c.surface)
                .border(1.dp, c.border, RoundedCornerShape(10.dp))
                .padding(14.dp),
    ) {
        Text(label, color = c.textMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(value, color = c.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun InfoLine(
    title: String,
    value: String,
) {
    val c = KokakoTheme.colors
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(c.surfaceElevated)
                .border(1.dp, c.border, RoundedCornerShape(8.dp))
                .padding(10.dp),
    ) {
        Text(title, color = c.textMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(2.dp))
        Text(value, color = c.accentCyan, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
    }
}
