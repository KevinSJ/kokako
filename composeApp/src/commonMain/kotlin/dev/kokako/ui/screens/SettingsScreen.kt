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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kokako.filter.HostExclusionMatcher
import dev.kokako.model.HeaderOperation
import dev.kokako.model.HeaderRule
import dev.kokako.model.HeaderTarget
import dev.kokako.model.ShortcutAction
import dev.kokako.model.ThemeMode
import dev.kokako.ui.components.CodeLanguage
import dev.kokako.ui.components.CompactActionButton
import dev.kokako.ui.components.CompactIconButton
import dev.kokako.ui.components.HorizontalSplitPane
import dev.kokako.ui.components.QrCodeCard
import dev.kokako.ui.components.SourcePill
import dev.kokako.ui.components.SyntaxCodeEditor
import dev.kokako.ui.state.KokakoActions
import dev.kokako.ui.state.KokakoUiState
import dev.kokako.ui.state.SettingsCategory
import dev.kokako.ui.theme.KokakoTheme

@Composable
fun SettingsScreen(
    state: KokakoUiState,
    actions: KokakoActions,
) {
    val c = KokakoTheme.colors
    HorizontalSplitPane(
        initialFraction = 0.28f,
        minLeftDp = 240.dp,
        minRightDp = 440.dp,
        leftContent = {
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(c.surface)
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("Settings", color = c.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                SettingsCategory.entries.forEach { cat ->
                    val sel = state.activeSettingsCategory == cat
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (sel) c.surfaceSelected else Color.Transparent)
                                .border(1.dp, if (sel) c.primary.copy(alpha = 0.55f) else Color.Transparent, RoundedCornerShape(9.dp))
                                .clickable { actions.selectSettingsCategory(cat) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Text(cat.title, color = if (sel) c.primary else c.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(cat.subtitle, color = c.textMuted, fontSize = 11.sp)
                    }
                }
            }
        },
        rightContent = {
            Box(modifier = Modifier.fillMaxSize().background(c.background).padding(18.dp)) {
                when (state.activeSettingsCategory) {
                    SettingsCategory.PROXY -> ProxySettingsPane(state, actions)
                    SettingsCategory.EXCLUSIONS -> HostExclusionSettingsPane(state, actions)
                    SettingsCategory.BROWSER_EXTENSION -> BrowserAndHeadersSettingsPane(state, actions)
                    SettingsCategory.CERTIFICATES -> CertificateSettingsPane(state, actions)
                    SettingsCategory.MOCK -> MockBehaviorSettingsPane(state, actions)
                    SettingsCategory.APPEARANCE -> AppearanceSettingsPane(state, actions)
                    SettingsCategory.SHORTCUTS -> KeyboardShortcutsSettingsPane(state, actions)
                    SettingsCategory.RAW_CONFIG -> RawConfigSettingsPane(state, actions)
                }
            }
        },
    )
}

@Composable
private fun ProxySettingsPane(
    state: KokakoUiState,
    actions: KokakoActions,
) {
    val c = KokakoTheme.colors
    var proxyPort by remember(state.config.proxyPort) { mutableStateOf(state.config.proxyPort.toString()) }
    var mockPort by remember(state.config.mockPort) { mutableStateOf(state.config.mockPort.toString()) }
    var whitelistText by remember(state.config.proxyFilters) {
        mutableStateOf(state.config.proxyFilters.joinToString("\n"))
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Proxy & Network Configuration", color = c.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = proxyPort,
                onValueChange = { proxyPort = it },
                label = { Text("MITM Proxy Port (default 4272)") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = mockPort,
                onValueChange = { mockPort = it },
                label = { Text("REST API & Direct Mock Port (default 9090)") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
        }
        CompactActionButton("Apply Ports & Restart Servers", Icons.Rounded.Refresh, active = true) {
            val p = proxyPort.toIntOrNull() ?: state.config.proxyPort
            val m = mockPort.toIntOrNull() ?: state.config.mockPort
            actions.restartServers(p, m)
        }

        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(c.surface)
                    .border(1.dp, c.border, RoundedCornerShape(10.dp))
                    .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Proxy Whitelist Filters (`proxy.filters`)", color = c.textPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "Leave empty to intercept all traffic (except Excluded Hosts). When populated, only matching URLs enter the mock pipeline.",
                color = c.textSecondary,
                fontSize = 12.sp,
            )
            OutlinedTextField(
                value = whitelistText,
                onValueChange = { whitelistText = it },
                label = { Text("One substring or regex: per line") },
                minLines = 4,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                CompactActionButton("Save Whitelist", Icons.Rounded.Save, active = true) {
                    val filters = whitelistText.lines().map { it.trim() }.filter { it.isNotEmpty() }
                    actions.updateProxyWhitelist(filters)
                }
            }
        }

        // Direct-Connect Routing (No System Proxy)
        var schemeHeader by remember(state.config.proxyHeaders) { mutableStateOf(state.config.proxyHeaders.scheme) }
        var hostHeader by remember(state.config.proxyHeaders) { mutableStateOf(state.config.proxyHeaders.host) }
        var portHeader by remember(state.config.proxyHeaders) { mutableStateOf(state.config.proxyHeaders.port) }
        val directBaseUrl = "http://${state.status.ip}:${state.status.mockPort}/mock/"

        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(c.surface)
                    .border(1.dp, c.border, RoundedCornerShape(10.dp))
                    .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Direct-Connect Routing (No System Proxy)",
                    color = c.textPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                CompactActionButton("Copy /mock/ URL", Icons.Rounded.ContentCopy) {
                    actions.copyToClipboard(directBaseUrl, "Copied direct-connect /mock/ URL")
                }
            }
            Text(
                "Route app traffic directly to $directBaseUrl without setting a system/device proxy:\n" +
                    "• URL Path mode: ${directBaseUrl}https://api.example.com/v1/items\n" +
                    "• Header mode: ${directBaseUrl}v1/items with ${hostHeader.ifBlank {
                        "MKOriginHost"
                    }} (+ ${schemeHeader.ifBlank { "MKScheme" }} / ${portHeader.ifBlank { "MKOriginPort" }})",
                color = c.textSecondary,
                fontSize = 11.5.sp,
                fontFamily = FontFamily.Monospace,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = schemeHeader,
                    onValueChange = { schemeHeader = it },
                    label = { Text("Scheme Header") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = hostHeader,
                    onValueChange = { hostHeader = it },
                    label = { Text("Origin Host Header") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = portHeader,
                    onValueChange = { portHeader = it },
                    label = { Text("Origin Port Header") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                CompactActionButton("Save Routing Headers", Icons.Rounded.Save, active = true) {
                    actions.updateProxyHeaders(schemeHeader, hostHeader, portHeader)
                }
            }
        }

        SettingToggleRow(
            title = "Inject Response Headers (lyrebird, isMocked & response rules)",
            subtitle =
                "Add diagnostic headers (lyrebird, isMocked) and response header rules to responses. " +
                    "Toggle off if extra response headers interfere with strict endpoints (e.g. ping / health checks).",
            checked = state.config.injectResponseHeaders,
        ) { enabled ->
            actions.setInjectResponseHeaders(enabled)
        }
    }
}

@Composable
private fun HostExclusionSettingsPane(
    state: KokakoUiState,
    actions: KokakoActions,
) {
    val c = KokakoTheme.colors
    var pattern by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var testInput by remember { mutableStateOf("gateway.icloud.com:443") }

    val testMatchedRule =
        remember(testInput, state.config.excludeHosts) {
            val parts = testInput.trim().split(':')
            val host = parts.firstOrNull().orEmpty()
            val port = parts.getOrNull(1)?.toIntOrNull()
            HostExclusionMatcher.findMatchingRule(host, port, state.config.excludeHosts)
        }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Host Exclusion Rules (Raw TCP Passthrough)", color = c.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Text(
            "Excluded hosts bypass TLS MITM, recording, and mocking using transparent raw TCP tunneling — ideal for pinned banking/Apple hosts or noisy telemetry.",
            color = c.textSecondary,
            fontSize = 12.sp,
        )

        // Add New Rule Card
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(c.surface)
                    .border(1.dp, c.border, RoundedCornerShape(10.dp))
                    .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = pattern,
                onValueChange = { pattern = it },
                label = { Text("Pattern (e.g. *.apple.com, host:8443, regex:^api\\.)") },
                singleLine = true,
                modifier = Modifier.weight(1.4f),
            )
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("Note") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            CompactActionButton("Add Rule", Icons.Rounded.Add, active = true) {
                if (pattern.isNotBlank()) {
                    actions.addExcludeHost(pattern.trim(), note.trim())
                    pattern = ""
                    note = ""
                }
            }
        }

        // Quick Preset Packs + Live Tester
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Presets:", color = c.textMuted, fontSize = 11.5.sp)
                CompactActionButton("+ Apple Services") { actions.addExcludePresets(HostExclusionMatcher.PRESET_APPLE) }
                CompactActionButton("+ Google / GMS") { actions.addExcludePresets(HostExclusionMatcher.PRESET_GOOGLE) }
                CompactActionButton("+ Localhost") { actions.addExcludePresets(HostExclusionMatcher.PRESET_LOCAL) }
            }
        }

        // Live Pattern Tester
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(c.surfaceElevated)
                    .border(1.dp, c.border, RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedTextField(
                value = testInput,
                onValueChange = { testInput = it },
                label = { Text("Live Host Tester (host or host:port)") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            if (testMatchedRule != null) {
                SourcePill("EXCLUDED by ${testMatchedRule.pattern}", c.warningSoft, c.warning)
            } else {
                SourcePill("INTERCEPTED (MITM)", c.mockBg, c.mockFg)
            }
        }

        // Rule List
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(c.surface)
                    .border(1.dp, c.border, RoundedCornerShape(10.dp)),
        ) {
            if (state.config.excludeHosts.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("No excluded host rules configured.", color = c.textMuted, fontSize = 12.5.sp)
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(state.config.excludeHosts, key = { it.id }) { rule ->
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Icon(Icons.Rounded.Block, contentDescription = null, tint = if (rule.enabled) c.warning else c.textMuted)
                                Column {
                                    Text(
                                        rule.pattern,
                                        color = c.textPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        fontFamily = FontFamily.Monospace,
                                    )
                                    if (rule.note.isNotEmpty()) {
                                        Text(rule.note, color = c.textMuted, fontSize = 11.sp)
                                    }
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Switch(checked = rule.enabled, onCheckedChange = { actions.toggleExcludeHost(rule.id) })
                                CompactIconButton(Icons.Rounded.DeleteOutline, "Remove", tint = c.error) {
                                    actions.removeExcludeHost(rule.id)
                                }
                            }
                        }
                        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border.copy(alpha = 0.45f)))
                    }
                }
            }
        }
    }
}

@Composable
private fun BrowserAndHeadersSettingsPane(
    state: KokakoUiState,
    actions: KokakoActions,
) {
    val c = KokakoTheme.colors
    var extId by remember { mutableStateOf("") }
    var target by remember { mutableStateOf(HeaderTarget.REQUEST) }
    var operation by remember { mutableStateOf(HeaderOperation.SET) }
    var urlPattern by remember { mutableStateOf("*") }
    var headerName by remember { mutableStateOf("") }
    var headerValue by remember { mutableStateOf("") }
    val rpcUrl = "http://127.0.0.1:${state.status.mockPort}/api/rpc"

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Chrome Companion & Header Rules", color = c.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Text(
            "Manage request/response header transforms synced live with the Kokako Companion Chrome extension " +
                "via Chrome Native Messaging (dev.kokako.native_host) or JSON-RPC 2.0.",
            color = c.textSecondary,
            fontSize = 12.sp,
        )

        SettingToggleRow(
            title = "Inject Response Headers (lyrebird, isMocked & RESPONSE rules)",
            subtitle =
                "Disable to stop Kokako from injecting diagnostic or rule-based response headers " +
                    "(useful for strict ping/health endpoints).",
            checked = state.config.injectResponseHeaders,
        ) { enabled ->
            actions.setInjectResponseHeaders(enabled)
        }

        // Chrome Native Messaging & RPC Card
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(c.surface)
                    .border(1.dp, c.border, RoundedCornerShape(10.dp))
                    .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "JSON-RPC Endpoint: $rpcUrl",
                    color = c.accentCyan,
                    fontSize = 11.5.sp,
                    fontFamily = FontFamily.Monospace,
                )
                CompactActionButton("Copy RPC URL", Icons.Rounded.ContentCopy) {
                    actions.copyToClipboard(rpcUrl, "Copied JSON-RPC URL")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = extId,
                    onValueChange = { extId = it },
                    label = { Text("Chrome Extension ID (from chrome://extensions)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                CompactActionButton("Install Native Host", Icons.Rounded.Download, active = true) {
                    actions.installNativeMessagingHost(extId)
                }
            }
        }

        // Add Header Rule Composer
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            HeaderTarget.entries.forEach { t ->
                CompactActionButton(t.name, active = target == t) { target = t }
            }
            HeaderOperation.entries.forEach { op ->
                CompactActionButton(op.name, active = operation == op) { operation = op }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = urlPattern,
                onValueChange = { urlPattern = it },
                label = { Text("URL Filter (* or regex:...)") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = headerName,
                onValueChange = { headerName = it },
                label = { Text("Header Name") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = headerValue,
                onValueChange = { headerValue = it },
                label = { Text("Header Value") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            CompactActionButton("Add Header Rule", Icons.Rounded.Add, active = true) {
                if (headerName.isNotBlank()) {
                    actions.upsertHeaderRule(
                        HeaderRule(
                            id = "",
                            name = "${target.name} ${operation.name} ${headerName.trim()}",
                            urlPattern = urlPattern.trim().ifEmpty { "*" },
                            target = target,
                            operation = operation,
                            headerName = headerName.trim(),
                            headerValue = headerValue,
                            enabled = true,
                        ),
                    )
                    headerName = ""
                    headerValue = ""
                }
            }
        }

        // Rules List
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(c.surface)
                    .border(1.dp, c.border, RoundedCornerShape(10.dp)),
        ) {
            if (state.config.headerRules.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        "No header modification rules yet. Add one here or directly from Chrome.",
                        color = c.textMuted,
                        fontSize = 12.5.sp,
                    )
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(state.config.headerRules, key = { it.id }) { rule ->
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SourcePill(
                                    text = rule.target.name,
                                    bg = if (rule.target == HeaderTarget.REQUEST) c.primarySoft else c.proxyBg,
                                    fg = if (rule.target == HeaderTarget.REQUEST) c.primary else c.proxyFg,
                                )
                                SourcePill(rule.operation.name, c.surfaceElevated, c.accentCyan)
                                Column {
                                    Text(
                                        text =
                                            if (rule.operation == HeaderOperation.REMOVE) {
                                                rule.headerName
                                            } else {
                                                "${rule.headerName}: ${rule.headerValue}"
                                            },
                                        color = c.textPrimary,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        fontFamily = FontFamily.Monospace,
                                    )
                                    Text(
                                        "URL: ${rule.urlPattern}",
                                        color = c.textMuted,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                    )
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Switch(checked = rule.enabled, onCheckedChange = { actions.toggleHeaderRule(rule.id) })
                                CompactIconButton(Icons.Rounded.DeleteOutline, "Remove", tint = c.error) {
                                    actions.deleteHeaderRule(rule.id)
                                }
                            }
                        }
                        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border.copy(alpha = 0.45f)))
                    }
                }
            }
        }
    }
}

@Composable
private fun CertificateSettingsPane(
    state: KokakoUiState,
    actions: KokakoActions,
) {
    val c = KokakoTheme.colors
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("HTTPS Interception & Root CA", color = c.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)

        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(c.surface)
                    .border(1.dp, c.border, RoundedCornerShape(10.dp))
                    .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            QrCodeCard(qr = state.qrCode, sizeDp = 148.dp)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.Security, contentDescription = null, tint = c.success)
                    Text("Kokako Proxy Root CA Active", color = c.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
                Text("PEM Path: ${state.caPemPath}", color = c.textSecondary, fontSize = 11.5.sp, fontFamily = FontFamily.Monospace)
                Text("SHA-256: ${state.caFingerprint}", color = c.accentCyan, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CompactActionButton("Export .crt", Icons.Rounded.Download) { actions.exportCaCert(der = false) }
                    CompactActionButton("Export .der", Icons.Rounded.Download) { actions.exportCaCert(der = true) }
                    CompactActionButton("Regenerate CA", Icons.Rounded.Refresh) { actions.regenerateRootCa() }
                }
            }
        }

        TrustCommandBox("macOS System Keychain Trust", state.macOsTrustCmd) {
            actions.copyToClipboard(state.macOsTrustCmd, "Copied macOS command")
        }
        TrustCommandBox("Linux CA Certificates Trust", state.linuxTrustCmd) {
            actions.copyToClipboard(state.linuxTrustCmd, "Copied Linux command")
        }
    }
}

@Composable
private fun TrustCommandBox(
    title: String,
    cmd: String,
    onCopy: () -> Unit,
) {
    val c = KokakoTheme.colors
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(c.surface)
                .border(1.dp, c.border, RoundedCornerShape(10.dp))
                .padding(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, color = c.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
            CompactActionButton("Copy", Icons.Rounded.ContentCopy, onClick = onCopy)
        }
        Spacer(Modifier.height(6.dp))
        Text(cmd, color = c.codeString, fontSize = 11.5.sp, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun MockBehaviorSettingsPane(
    state: KokakoUiState,
    actions: KokakoActions,
) {
    val c = KokakoTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Mock Engine & Storage", color = c.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        SettingToggleRow(
            title = "Strict AND Logic for Multi-Value Match Rules",
            subtitle = "When enabled (Lyrebird default), wildcard JSONPath arrays must satisfy all matches.",
            checked = state.config.strictAndMatching,
        ) { next ->
            actions.updateMockBehavior(next, state.config.enableTemplateRendering, state.config.verifyUpstreamSsl)
        }
        SettingToggleRow(
            title = "Dynamic Response Template Rendering",
            subtitle = "Expands {{now}}, {{timestamp}}, {{uuid}}, and {{request.*}} placeholders in mocked responses.",
            checked = state.config.enableTemplateRendering,
        ) { next ->
            actions.updateMockBehavior(state.config.strictAndMatching, next, state.config.verifyUpstreamSsl)
        }
        SettingToggleRow(
            title = "Verify Upstream TLS Certificates",
            subtitle = "Disable when testing staging/self-signed backend servers.",
            checked = state.config.verifyUpstreamSsl,
        ) { next ->
            actions.updateMockBehavior(state.config.strictAndMatching, state.config.enableTemplateRendering, next)
        }
    }
}

@Composable
private fun AppearanceSettingsPane(
    state: KokakoUiState,
    actions: KokakoActions,
) {
    val c = KokakoTheme.colors
    val fontPresets = listOf(10, 11, 12, 13, 14, 16, 18)
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Appearance & Desktop Integration", color = c.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ThemeMode.entries.forEach { mode ->
                val sel = state.config.themeMode == mode
                CompactActionButton(mode.label, Icons.Rounded.CheckCircle.takeIf { sel }, active = sel) {
                    if (state.config.themeMode != mode) actions.toggleThemeMode()
                }
            }
        }

        // Font Size Control Card
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(c.surface)
                    .border(1.dp, c.border, RoundedCornerShape(10.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Font Size", color = c.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Scale UI and code viewer typography independently of interface zoom (10sp – 20sp).",
                        color = c.textSecondary,
                        fontSize = 11.5.sp,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    CompactIconButton(
                        icon = Icons.Rounded.Remove,
                        tooltip = "Decrease font size",
                        enabled = state.config.fontSizeSp > 10,
                    ) {
                        actions.setFontSizeSp(state.config.fontSizeSp - 1)
                    }
                    SourcePill("${state.config.fontSizeSp} sp", c.primarySoft, c.primary)
                    CompactIconButton(
                        icon = Icons.Rounded.Add,
                        tooltip = "Increase font size",
                        enabled = state.config.fontSizeSp < 20,
                    ) {
                        actions.setFontSizeSp(state.config.fontSizeSp + 1)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                fontPresets.forEach { preset ->
                    val sel = state.config.fontSizeSp == preset
                    val label = if (preset == 12) "12sp (Default)" else "${preset}sp"
                    CompactActionButton(label, active = sel) {
                        actions.setFontSizeSp(preset)
                    }
                }
            }
        }

        // Interface Zoom Control Card
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(c.surface)
                    .border(1.dp, c.border, RoundedCornerShape(10.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Interface Zoom", color = c.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "Zoom the entire workspace like Chrome (${state.shortcutLabel(ShortcutAction.ZOOM_IN)} in, " +
                        "${state.shortcutLabel(ShortcutAction.ZOOM_OUT)} out, " +
                        "${state.shortcutLabel(ShortcutAction.ZOOM_RESET)} reset).",
                    color = c.textSecondary,
                    fontSize = 11.5.sp,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                CompactIconButton(
                    icon = Icons.Rounded.ZoomOut,
                    tooltip = "Zoom Out (${state.shortcutLabel(ShortcutAction.ZOOM_OUT)})",
                    enabled = state.config.uiZoomPercent > 70,
                ) {
                    actions.zoomOut()
                }
                SourcePill("${state.config.uiZoomPercent}%", c.primarySoft, c.primary)
                CompactIconButton(
                    icon = Icons.Rounded.ZoomIn,
                    tooltip = "Zoom In (${state.shortcutLabel(ShortcutAction.ZOOM_IN)})",
                    enabled = state.config.uiZoomPercent < 180,
                ) {
                    actions.zoomIn()
                }
                CompactActionButton(
                    label = "Reset",
                    icon = Icons.Rounded.RestartAlt,
                    enabled = state.config.uiZoomPercent != 100,
                ) {
                    actions.resetZoom()
                }
            }
        }

        SettingToggleRow(
            title = "Icon-Only Left Navigation Rail",
            subtitle = "Show icons only in the left sidebar to maximize workspace width (hover icons for labels).",
            checked = state.config.compactNavigationRail,
        ) { compact ->
            actions.setCompactNavigationRail(compact)
        }
        SettingToggleRow(
            title = "Show Introduction Screen on Startup",
            subtitle = "Open the Welcome & Quick Start overview whenever Kokako launches.",
            checked = state.config.showWelcomeOnStartup,
        ) { show ->
            actions.setShowWelcomeOnStartup(show)
        }
        SettingToggleRow(
            title = if (state.isMacOs) "Menu Bar Tray Quick Settings" else "System Tray Quick Settings",
            subtitle =
                if (state.traySupported) {
                    "Show Kokako in the system tray to toggle the MITM proxy, Record/Diff modes, bandwidth, and mock groups quickly."
                } else {
                    "System tray is not reported as available in this desktop session; setting will apply when a tray is present."
                },
            checked = state.config.showSystemTray,
        ) { show ->
            actions.setShowSystemTray(show)
        }
        SettingToggleRow(
            title = "Keep Running in Tray When Closing Window",
            subtitle = "Closing the main window hides Kokako to the tray so the proxy stays active (use Quit Kokako to exit).",
            checked = state.config.closeToTray,
        ) { closeToTray ->
            actions.setCloseToTray(closeToTray)
        }
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(c.surface)
                    .border(1.dp, c.border, RoundedCornerShape(10.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Keyboard Shortcuts", color = c.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "Detected Platform: ${state.platformLabel}  •  Primary Modifier: ${state.shortcutModifier}  •  " +
                        if (state.config.keyboardShortcutsEnabled) "Enabled" else "Disabled",
                    color = c.textSecondary,
                    fontSize = 11.5.sp,
                )
            }
            CompactActionButton("Configure Keyboard Shortcuts", Icons.Rounded.Keyboard, active = true) {
                actions.selectSettingsCategory(SettingsCategory.SHORTCUTS)
            }
        }
    }
}

@Composable
private fun RawConfigSettingsPane(
    state: KokakoUiState,
    actions: KokakoActions,
) {
    val c = KokakoTheme.colors
    var raw by remember(state.rawConfigJson) { mutableStateOf(state.rawConfigJson) }
    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Raw Configuration (conf.json)", color = c.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            CompactActionButton("Save JSON", Icons.Rounded.Save, active = true) { actions.saveRawConfig(raw) }
        }
        SyntaxCodeEditor(
            value = raw,
            onValueChange = { raw = it },
            language = CodeLanguage.JSON,
            modifier = Modifier.fillMaxWidth().weight(1f),
        )
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val c = KokakoTheme.colors
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(c.surface)
                .border(1.dp, c.border, RoundedCornerShape(10.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = c.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = c.textSecondary, fontSize = 11.5.sp)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
