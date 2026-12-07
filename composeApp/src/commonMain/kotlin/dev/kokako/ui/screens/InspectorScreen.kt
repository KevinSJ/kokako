package dev.kokako.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kokako.curl.CurlGenerator
import dev.kokako.filter.FlowSearchFilter
import dev.kokako.filter.QuickFlowFilter
import dev.kokako.matching.JsonPathEngine
import dev.kokako.model.FlowRecord
import dev.kokako.ui.components.CodeLanguage
import dev.kokako.ui.components.CompactActionButton
import dev.kokako.ui.components.CompactIconButton
import dev.kokako.ui.components.CompactSearchField
import dev.kokako.ui.components.EmptyStatePanel
import dev.kokako.ui.components.FlowSourceBadge
import dev.kokako.ui.components.HorizontalSplitPane
import dev.kokako.ui.components.ImagePreviewPanel
import dev.kokako.ui.components.JsonDiffViewer
import dev.kokako.ui.components.MethodBadge
import dev.kokako.ui.components.SourcePill
import dev.kokako.ui.components.StatusCodeBadge
import dev.kokako.ui.components.SyntaxCodeViewer
import dev.kokako.ui.components.detectCodeLanguage
import dev.kokako.ui.components.formatBytes
import dev.kokako.ui.components.isPreviewableImagePayload
import dev.kokako.ui.state.InspectorDetailTab
import dev.kokako.ui.state.KokakoActions
import dev.kokako.ui.state.KokakoUiState
import dev.kokako.ui.state.NavSection
import dev.kokako.ui.theme.KokakoTheme
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

private val inspectorJson =
    Json {
        prettyPrint = true
        isLenient = true
    }

@Composable
fun InspectorScreen(
    state: KokakoUiState,
    actions: KokakoActions,
) {
    val c = KokakoTheme.colors
    val visibleFlows =
        remember(state.flows, state.inspectorSearch, state.quickFlowFilter) {
            state.flows.filter { FlowSearchFilter.matches(it, state.inspectorSearch, state.quickFlowFilter) }
        }
    var showHarMenu by remember { mutableStateOf(false) }
    val searchFocusRequester = remember { FocusRequester() }
    LaunchedEffect(state.searchFocusToken, state.searchFocusTarget) {
        if (state.searchFocusToken > 0 && state.searchFocusTarget == NavSection.INSPECTOR) {
            runCatching { searchFocusRequester.requestFocus() }
            actions.consumeSearchFocus()
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(c.background)) {
        // Inspector Action Toolbar
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(c.surface)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CompactActionButton("Clear", Icons.Rounded.DeleteSweep, enabled = state.flows.isNotEmpty()) {
                actions.clearFlows()
            }
            CompactActionButton(
                label = "Save Mock (${state.checkedFlowIds.size})",
                icon = Icons.Rounded.BookmarkAdd,
                enabled = state.checkedFlowIds.isNotEmpty(),
            ) {
                actions.saveCheckedFlowsToActiveGroup()
            }
            Box {
                CompactActionButton(
                    label = "Export HAR",
                    icon = Icons.Rounded.Download,
                    enabled = state.flows.isNotEmpty(),
                ) {
                    showHarMenu = true
                }
                DropdownMenu(
                    expanded = showHarMenu,
                    onDismissRequest = { showHarMenu = false },
                    modifier = Modifier.background(c.surfaceElevated),
                ) {
                    DropdownMenuItem(
                        text = { Text("Export All Flows (${state.flows.size}) as .har", color = c.textPrimary, fontSize = 12.sp) },
                        onClick = {
                            showHarMenu = false
                            actions.exportHar(onlyChecked = false)
                        },
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                "Export Checked (${state.checkedFlowIds.size}) as .har",
                                color = if (state.checkedFlowIds.isNotEmpty()) c.textPrimary else c.textMuted,
                                fontSize = 12.sp,
                            )
                        },
                        enabled = state.checkedFlowIds.isNotEmpty(),
                        onClick = {
                            showHarMenu = false
                            actions.exportHar(onlyChecked = true)
                        },
                    )
                }
            }

            Spacer(Modifier.width(4.dp))

            // Quick Filter Chips
            QuickFlowFilter.entries.forEach { filter ->
                val selected = state.quickFlowFilter == filter
                Box(
                    modifier =
                        Modifier
                            .height(26.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (selected) c.primarySoft else c.surfaceElevated)
                            .border(1.dp, if (selected) c.primary.copy(alpha = 0.55f) else c.border, RoundedCornerShape(6.dp))
                            .clickable { actions.setQuickFlowFilter(filter) }
                            .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = filter.label,
                        color = if (selected) c.primary else c.textSecondary,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    )
                }
            }

            Spacer(Modifier.weight(1f))

            CompactSearchField(
                value = state.inspectorSearch,
                onValueChange = { actions.setInspectorSearch(it) },
                placeholder = "Search URL, method, body...",
                modifier = Modifier.width(280.dp),
                focusRequester = searchFocusRequester,
            )

            CompactActionButton(
                label = "Temp Mocks (${state.tempMocks.size})",
                icon = Icons.Rounded.Bolt,
                active = state.showTempMockDrawer,
            ) {
                actions.toggleTempMockDrawer()
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))

        // Main Split View: Flow List (Left) | Flow Detail Inspector (Right)
        HorizontalSplitPane(
            initialFraction = 0.50f,
            minLeftDp = 360.dp,
            minRightDp = 360.dp,
            leftContent = {
                FlowListPane(
                    flows = visibleFlows,
                    allChecked = visibleFlows.isNotEmpty() && visibleFlows.all { it.id in state.checkedFlowIds },
                    checkedIds = state.checkedFlowIds,
                    selectedFlowId = state.selectedFlowId,
                    actions = actions,
                )
            },
            rightContent = {
                FlowDetailPane(
                    flow = state.selectedFlow,
                    activeTab = state.inspectorDetailTab,
                    jsonPathQuery = state.jsonPathQuery,
                    actions = actions,
                )
            },
        )
    }
}

@Composable
private fun FlowListPane(
    flows: List<FlowRecord>,
    allChecked: Boolean,
    checkedIds: Set<String>,
    selectedFlowId: String?,
    actions: KokakoActions,
) {
    val c = KokakoTheme.colors
    Column(modifier = Modifier.fillMaxSize().background(c.background)) {
        // Table Header
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(30.dp)
                    .background(c.surfaceElevated)
                    .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = if (allChecked) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
                contentDescription = "Select all",
                tint = if (allChecked) c.primary else c.textMuted,
                modifier =
                    Modifier.size(16.dp).clickable {
                        actions.setAllFlowsChecked(!allChecked, flows.map { it.id })
                    },
            )
            Text("SRC", color = c.textMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(86.dp))
            Text("METHOD", color = c.textMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(56.dp))
            Text("CODE", color = c.textMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(38.dp))
            Text("ENDPOINT", color = c.textMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text(
                "TIME",
                color = c.textMuted,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.width(50.dp),
                maxLines = 1,
            )
            Text(
                "SIZE",
                color = c.textMuted,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.width(68.dp),
                maxLines = 1,
            )
            Spacer(Modifier.width(52.dp))
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))

        if (flows.isEmpty()) {
            EmptyStatePanel(
                icon = Icons.Rounded.Radar,
                title = "Waiting for HTTP / HTTPS Traffic",
                subtitle = "Point a device or curl to proxy :4272 or /mock on :9090",
            )
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(flows, key = { it.id }) { flow ->
                    val isSelected = flow.id == selectedFlowId
                    val isChecked = flow.id in checkedIds
                    val rowBg =
                        when {
                            isSelected -> c.surfaceSelected
                            else -> Color.Transparent
                        }

                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .background(rowBg)
                                .clickable { actions.selectFlow(flow.id) }
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = if (isChecked) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
                            contentDescription = null,
                            tint = if (isChecked) c.primary else c.textMuted,
                            modifier = Modifier.size(16.dp).clickable { actions.toggleFlowChecked(flow.id) },
                        )

                        Row(
                            modifier = Modifier.width(86.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            FlowSourceBadge(flow.source, isDiff = flow.isDiff)
                            if (flow.isModified) {
                                Icon(
                                    Icons.Rounded.Build,
                                    contentDescription = "Modified",
                                    tint = c.accentCyan,
                                    modifier = Modifier.size(11.dp),
                                )
                            }
                        }

                        Box(modifier = Modifier.width(56.dp)) {
                            MethodBadge(flow.request.method)
                        }

                        Box(modifier = Modifier.width(38.dp)) {
                            StatusCodeBadge(flow.response.code)
                        }

                        Text(
                            text =
                                buildAnnotatedString {
                                    withStyle(SpanStyle(color = c.textMuted)) {
                                        append("${flow.request.scheme}://")
                                    }
                                    withStyle(SpanStyle(color = c.textPrimary, fontWeight = FontWeight.Medium)) {
                                        append(flow.request.host)
                                        if (flow.request.port.isNotEmpty()) append(":${flow.request.port}")
                                    }
                                    withStyle(SpanStyle(color = c.accentCyan)) {
                                        append(flow.request.path)
                                    }
                                    if (flow.request.params.isNotEmpty()) {
                                        withStyle(SpanStyle(color = c.textMuted)) {
                                            append("?${flow.request.params}")
                                        }
                                    }
                                },
                            fontSize = 11.5.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )

                        Text(
                            text = "${flow.durationMs}ms",
                            color = c.textSecondary,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            modifier = Modifier.width(50.dp),
                        )
                        Text(
                            text = formatBytes(flow.size),
                            color = c.textSecondary,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            modifier = Modifier.width(68.dp),
                        )

                        Row(modifier = Modifier.width(52.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            CompactIconButton(Icons.Rounded.Terminal, "Copy cURL") {
                                actions.copyToClipboard(CurlGenerator.generate(flow), "Copied cURL command")
                            }
                            CompactIconButton(Icons.Rounded.Block, "Exclude host ${flow.request.host}") {
                                actions.openExcludeHostPrompt(flow.request.host)
                            }
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(c.border.copy(alpha = 0.45f)))
                }
            }
        }
    }
}

@Composable
private fun FlowDetailPane(
    flow: FlowRecord?,
    activeTab: InspectorDetailTab,
    jsonPathQuery: String,
    actions: KokakoActions,
) {
    val c = KokakoTheme.colors
    if (flow == null) {
        EmptyStatePanel(
            icon = Icons.Rounded.Radar,
            title = "Select a Flow to Inspect",
            subtitle = "View headers, formatted JSON bodies, JSONPath extraction, Diff comparison, and Temp Mocks.",
        )
        return
    }

    Box(modifier = Modifier.fillMaxSize().background(c.background)) {
        Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
            // Flow Summary Header Card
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
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MethodBadge(flow.request.method)
                    StatusCodeBadge(flow.response.code)
                    FlowSourceBadge(flow.source, isDiff = flow.isDiff)
                    Spacer(Modifier.weight(1f))
                    Text(
                        "${flow.durationMs} ms  •  ${formatBytes(flow.size)}  •  ${flow.clientAddress}",
                        color = c.textMuted,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = flow.request.url,
                    color = c.textPrimary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CompactActionButton("Replay", Icons.Rounded.Replay) { actions.replayFlow(flow.id) }
                    CompactActionButton("Copy cURL", Icons.Rounded.Terminal) {
                        actions.copyToClipboard(CurlGenerator.generate(flow), "Copied cURL command")
                    }
                    CompactActionButton("Exclude Host", Icons.Rounded.Block) {
                        actions.openExcludeHostPrompt(flow.request.host)
                    }
                    flow.mockGroupName?.let { g ->
                        SourcePill("Mock: $g", c.mockBg, c.mockFg)
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Detail Tabs
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                InspectorDetailTab.entries.forEach { tab ->
                    val selected = activeTab == tab
                    val enabled = tab != InspectorDetailTab.DIFF || flow.proxyResponse != null
                    Box(
                        modifier =
                            Modifier
                                .height(28.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(if (selected) c.primarySoft else c.surface)
                                .border(
                                    1.dp,
                                    if (selected) c.primary.copy(alpha = 0.6f) else c.border,
                                    RoundedCornerShape(7.dp),
                                ).clickable(enabled = enabled) { actions.setInspectorDetailTab(tab) }
                                .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text =
                                if (tab == InspectorDetailTab.ACTIONS && flow.actions.isNotEmpty()) {
                                    "${tab.title} (${flow.actions.size})"
                                } else {
                                    tab.title
                                },
                            color =
                                when {
                                    !enabled -> c.textMuted.copy(alpha = 0.4f)
                                    selected -> c.primary
                                    else -> c.textSecondary
                                },
                            fontSize = 11.5.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            val reqContentType =
                remember(flow.request.headers) {
                    flow.request.headers.entries
                        .firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
                        ?.value
                }
            val respContentType =
                remember(flow.response.headers) {
                    flow.response.headers.entries
                        .firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
                        ?.value
                }
            val reqIsImage =
                remember(reqContentType, flow.request.isBinary, flow.request.rawBase64) {
                    isPreviewableImagePayload(reqContentType, flow.request.isBinary, flow.request.rawBase64)
                }
            val respIsImage =
                remember(respContentType, flow.response.isBinary, flow.response.rawBase64) {
                    isPreviewableImagePayload(respContentType, flow.response.isBinary, flow.response.rawBase64)
                }

            // JSONPath Extractor Bar for non-image Body Tabs
            val showJsonPathBar =
                (activeTab == InspectorDetailTab.RESP_BODY && !respIsImage) ||
                    (activeTab == InspectorDetailTab.REQ_BODY && !reqIsImage)
            if (showJsonPathBar) {
                val targetJsonText = if (activeTab == InspectorDetailTab.RESP_BODY) flow.response.data else flow.request.data
                val jsonPathMatches =
                    remember(jsonPathQuery, targetJsonText) {
                        if (jsonPathQuery.isBlank()) {
                            null
                        } else {
                            runCatching {
                                val root = inspectorJson.parseToJsonElement(targetJsonText)
                                val found = JsonPathEngine.search(root, jsonPathQuery)
                                if (found.isEmpty()) {
                                    "(no match)"
                                } else if (found.size == 1) {
                                    inspectorJson.encodeToString(JsonElement.serializer(), found.first().value)
                                } else {
                                    found.joinToString("\n") { inspectorJson.encodeToString(JsonElement.serializer(), it.value) }
                                }
                            }.getOrNull() ?: "(not JSON)"
                        }
                    }

                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CompactSearchField(
                            value = jsonPathQuery,
                            onValueChange = { actions.setJsonPathQuery(it) },
                            placeholder = "JSONPath query e.g. $.items[*].title",
                            modifier = Modifier.weight(1f),
                        )
                        if (jsonPathMatches != null) {
                            CompactActionButton("Copy Match", Icons.Rounded.ContentCopy) {
                                actions.copyToClipboard(jsonPathMatches, "Copied JSONPath result")
                            }
                        }
                    }
                    if (jsonPathMatches != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "JSONPath Match: $jsonPathMatches",
                            color = c.accentCyan,
                            fontSize = 11.5.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(c.codeBackground)
                                    .border(1.dp, c.border, RoundedCornerShape(6.dp))
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }

            // Tab Body
            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                when (activeTab) {
                    InspectorDetailTab.REQ_HEADERS -> {
                        val formatted =
                            buildString {
                                appendLine(
                                    "${flow.request.method} ${flow.request.path}${if (flow.request.params.isNotEmpty()) "?${flow.request.params}" else ""}",
                                )
                                appendLine("URL: ${flow.request.url}")
                                appendLine()
                                flow.request.allHeaders().forEach { (k, v) -> appendLine("$k: $v") }
                            }
                        SyntaxCodeViewer(
                            text = formatted,
                            language = CodeLanguage.HEADERS,
                            autoFormatJson = false,
                            onCopy = { actions.copyToClipboard(it) },
                        )
                    }

                    InspectorDetailTab.REQ_BODY -> {
                        val reqBase64 = flow.request.rawBase64
                        if (reqIsImage && !reqBase64.isNullOrBlank()) {
                            ImagePreviewPanel(
                                base64 = reqBase64,
                                contentType = reqContentType,
                                onCopyBase64 = { actions.copyToClipboard(it, "Copied image Base64") },
                            )
                        } else {
                            val content = flow.request.data.ifBlank { "(empty request body)" }
                            val lang =
                                remember(reqContentType, content, flow.request.url) {
                                    detectCodeLanguage(reqContentType, content, flow.request.url)
                                }
                            SyntaxCodeViewer(
                                text = content,
                                language = lang,
                                allowLanguageSwitch = true,
                                onCopy = { actions.copyToClipboard(it) },
                            )
                        }
                    }

                    InspectorDetailTab.RESP_HEADERS -> {
                        val formatted =
                            buildString {
                                appendLine("HTTP ${flow.response.code} ${flow.response.reason}")
                                appendLine("Source: ${flow.source.label}")
                                appendLine()
                                flow.response.allHeaders().forEach { (k, v) -> appendLine("$k: $v") }
                            }
                        SyntaxCodeViewer(
                            text = formatted,
                            language = CodeLanguage.HEADERS,
                            autoFormatJson = false,
                            onCopy = { actions.copyToClipboard(it) },
                        )
                    }

                    InspectorDetailTab.RESP_BODY -> {
                        val respBase64 = flow.response.rawBase64
                        if (respIsImage && !respBase64.isNullOrBlank()) {
                            ImagePreviewPanel(
                                base64 = respBase64,
                                contentType = respContentType,
                                onCopyBase64 = { actions.copyToClipboard(it, "Copied image Base64") },
                            )
                        } else {
                            val content = flow.response.data.ifBlank { "(empty response body)" }
                            val lang =
                                remember(respContentType, content, flow.request.url) {
                                    detectCodeLanguage(respContentType, content, flow.request.url)
                                }
                            SyntaxCodeViewer(
                                text = content,
                                language = lang,
                                allowLanguageSwitch = true,
                                onCopy = { actions.copyToClipboard(it) },
                            )
                        }
                    }

                    InspectorDetailTab.DIFF -> {
                        val real = flow.proxyResponse
                        if (real == null) {
                            EmptyStatePanel(
                                icon = Icons.Rounded.Bolt,
                                title = "No Upstream Diff Available",
                                subtitle = "Enable Diff mode in the top toolbar to compare mocked vs real server responses.",
                            )
                        } else {
                            JsonDiffViewer(mockResponse = flow.response, realResponse = real)
                        }
                    }

                    InspectorDetailTab.ACTIONS -> {
                        if (flow.actions.isEmpty()) {
                            EmptyStatePanel(
                                icon = Icons.Rounded.Build,
                                title = "No Pipeline Actions",
                                subtitle = "This flow passed through directly without mock rules or script modifiers.",
                            )
                        } else {
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(flow.actions) { act ->
                                    Row(
                                        modifier =
                                            Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(c.surface)
                                                .border(1.dp, c.border, RoundedCornerShape(8.dp))
                                                .padding(10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column {
                                            Text(act.name, color = c.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                            if (act.detail.isNotEmpty()) {
                                                Text(act.detail, color = c.textMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                                            }
                                        }
                                        SourcePill(act.type, c.primarySoft, c.primary)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Signature Lyrebird Floating 'M' Temporary Mock Button
        FloatingActionButton(
            onClick = { actions.createTempMockFromFlow(flow) },
            containerColor = c.primary,
            contentColor = Color.White,
            shape = CircleShape,
            modifier =
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(24.dp)
                    .size(44.dp),
        ) {
            Text("M", fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
        }
    }
}
