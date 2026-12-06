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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DataObject
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FileCopy
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kokako.model.MockDataItem
import dev.kokako.model.MockLabel
import dev.kokako.model.MockNode
import dev.kokako.ui.components.CodeLanguage
import dev.kokako.ui.components.CompactActionButton
import dev.kokako.ui.components.CompactIconButton
import dev.kokako.ui.components.CompactSearchField
import dev.kokako.ui.components.EmptyStatePanel
import dev.kokako.ui.components.HorizontalSplitPane
import dev.kokako.ui.components.SourcePill
import dev.kokako.ui.components.SyntaxCodeEditor
import dev.kokako.ui.components.SyntaxCodeViewer
import dev.kokako.ui.components.prettyPrintJsonIfValid
import dev.kokako.ui.state.DataDetailTab
import dev.kokako.ui.state.KokakoActions
import dev.kokako.ui.state.KokakoUiState
import dev.kokako.ui.state.NavSection
import dev.kokako.ui.theme.KokakoTheme
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

private val dmJson =
    Json {
        prettyPrint = true
        isLenient = true
        ignoreUnknownKeys = true
    }

private data class FlatTreeRow(
    val node: MockNode,
    val depth: Int,
)

@Composable
fun DataManagerScreen(
    state: KokakoUiState,
    actions: KokakoActions,
) {
    val c = KokakoTheme.colors
    val selectedNode = findNode(state.mockRoot, state.selectedNodeId) ?: state.mockRoot

    HorizontalSplitPane(
        initialFraction = 0.36f,
        minLeftDp = 290.dp,
        minRightDp = 420.dp,
        leftContent = {
            DataTreePane(state = state, selectedNode = selectedNode, actions = actions)
        },
        rightContent = {
            DataDetailPane(state = state, selectedNode = selectedNode, actions = actions)
        },
    )
}

@Composable
private fun DataTreePane(
    state: KokakoUiState,
    selectedNode: MockNode,
    actions: KokakoActions,
) {
    val c = KokakoTheme.colors
    val parentGroupId = if (selectedNode.isGroup) selectedNode.id else (selectedNode.parentId ?: state.mockRoot.id)
    var showNewDialog by remember { mutableStateOf<String?>(null) } // "group" | "data"
    var draftName by remember { mutableStateOf("") }
    val searchFocusRequester = remember { FocusRequester() }
    LaunchedEffect(state.searchFocusToken, state.searchFocusTarget) {
        if (state.searchFocusToken > 0 && state.searchFocusTarget == NavSection.DATA_MANAGER) {
            runCatching { searchFocusRequester.requestFocus() }
            actions.consumeSearchFocus()
        }
    }

    val flatRows =
        remember(state.mockRoot, state.expandedGroupIds, state.dataSearchQuery, state.selectedLabelFilter) {
            flattenTree(
                root = state.mockRoot,
                expandedIds = state.expandedGroupIds + state.mockRoot.id,
                searchQuery = state.dataSearchQuery,
                labelFilter = state.selectedLabelFilter,
            )
        }

    Column(modifier = Modifier.fillMaxSize().background(c.surface)) {
        // Tree Toolbar
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            CompactActionButton("Group", Icons.Rounded.CreateNewFolder) {
                draftName = "New Mock Group"
                showNewDialog = "group"
            }
            CompactActionButton("Data", Icons.Rounded.Add) {
                draftName = "GET /api/v1/endpoint"
                showNewDialog = "data"
            }
            CompactIconButton(Icons.Rounded.UploadFile, "Import Snapshot (.lb)") {
                actions.importSnapshot(parentGroupId)
            }
            CompactIconButton(Icons.Rounded.Refresh, "Reload Tree") {
                actions.reloadDataManager()
            }
            Spacer(Modifier.weight(1f))
            if (state.clipboardLabel != null) {
                CompactActionButton("Paste", Icons.Rounded.ContentPaste, active = true) {
                    actions.pasteNode(parentGroupId)
                }
            }
        }

        // Inline New Group / Mock Data prompt
        if (showNewDialog != null) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .background(c.surfaceElevated)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CompactSearchField(
                    value = draftName,
                    onValueChange = { draftName = it },
                    placeholder = if (showNewDialog == "group") "Group name" else "Endpoint title",
                    modifier = Modifier.weight(1f),
                )
                CompactActionButton("Create", Icons.Rounded.Add, active = true) {
                    if (draftName.isNotBlank()) {
                        if (showNewDialog == "group") {
                            actions.createGroup(parentGroupId, draftName.trim())
                        } else {
                            actions.createMockData(parentGroupId, draftName.trim())
                        }
                        showNewDialog = null
                    }
                }
                CompactActionButton("Cancel") { showNewDialog = null }
            }
        }

        // Search + Label filter
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp)) {
            CompactSearchField(
                value = state.dataSearchQuery,
                onValueChange = { actions.setDataSearchQuery(it) },
                placeholder = "Search groups, mock items, URLs...",
                modifier = Modifier.fillMaxWidth(),
                focusRequester = searchFocusRequester,
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                val allSelected = state.selectedLabelFilter == null
                LabelPill("All", allSelected, c.primary) { actions.setLabelFilter(null) }
                state.labels.take(4).forEach { lbl ->
                    LabelPill(
                        text = lbl.name,
                        selected = state.selectedLabelFilter == lbl.name,
                        accent = parseHexColor(lbl.color, c.primary),
                    ) {
                        actions.setLabelFilter(if (state.selectedLabelFilter == lbl.name) null else lbl.name)
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))

        // Tree Nodes
        LazyColumn(modifier = Modifier.fillMaxSize().padding(vertical = 4.dp)) {
            items(flatRows, key = { it.node.id }) { row ->
                val node = row.node
                val isSelected = node.id == state.selectedNodeId
                val isActivated = node.id == state.status.activatedGroupId
                val isExpanded = node.id in state.expandedGroupIds || node.id == state.mockRoot.id || state.dataSearchQuery.isNotBlank()

                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .background(if (isSelected) c.surfaceSelected else Color.Transparent)
                            .clickable { actions.selectNode(node.id) }
                            .padding(start = (10 + row.depth * 16).dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (node.isGroup) {
                        Icon(
                            imageVector = if (isExpanded) Icons.Rounded.ExpandMore else Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = c.textMuted,
                            modifier = Modifier.size(16.dp).clickable { actions.toggleGroupExpanded(node.id) },
                        )
                        Icon(
                            imageVector = Icons.Rounded.Folder,
                            contentDescription = null,
                            tint = if (isActivated) c.mockFg else c.accentGold,
                            modifier = Modifier.size(16.dp),
                        )
                    } else {
                        Spacer(Modifier.width(16.dp))
                        Icon(
                            imageVector = Icons.Rounded.DataObject,
                            contentDescription = null,
                            tint = c.accentCyan,
                            modifier = Modifier.size(15.dp),
                        )
                    }

                    Text(
                        text = if (node.id == state.mockRoot.id) "Mock Root ($)" else node.name,
                        color = if (isActivated) c.mockFg else c.textPrimary,
                        fontSize = 12.5.sp,
                        fontWeight = if (node.isGroup || isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )

                    if (isActivated) {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(c.mockFg))
                    }

                    if (node.isGroup && node.id != state.mockRoot.id) {
                        CompactIconButton(
                            icon = if (isActivated) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                            tooltip = if (isActivated) "Deactivate" else "Activate Group",
                            tint = if (isActivated) c.error else c.mockFg,
                        ) {
                            if (isActivated) actions.deactivateGroup() else actions.activateGroup(node.id)
                        }
                    }

                    if (node.id != state.mockRoot.id) {
                        CompactIconButton(Icons.Rounded.ContentCopy, "Copy") { actions.copyNode(node.id) }
                        CompactIconButton(Icons.Rounded.FileCopy, "Duplicate") { actions.duplicateNode(node.id) }
                        CompactIconButton(Icons.Rounded.DeleteOutline, "Delete", tint = c.error) { actions.deleteNode(node.id) }
                    }
                }
            }
        }
    }
}

@Composable
private fun DataDetailPane(
    state: KokakoUiState,
    selectedNode: MockNode,
    actions: KokakoActions,
) {
    val c = KokakoTheme.colors
    if (selectedNode.isGroup) {
        GroupDetailEditor(state = state, group = selectedNode, actions = actions)
    } else {
        val dataItem = state.selectedMockData
        if (dataItem == null) {
            EmptyStatePanel(
                icon = Icons.Rounded.AccountTree,
                title = "Select a Group or Mock Item",
                subtitle = "Edit v1/v2 Match Rules, dynamic {{template}} responses, or run Conflict Checks.",
            )
        } else {
            MockItemDetailEditor(state = state, item = dataItem, actions = actions)
        }
    }
}

@Composable
private fun GroupDetailEditor(
    state: KokakoUiState,
    group: MockNode,
    actions: KokakoActions,
) {
    val c = KokakoTheme.colors
    val isRoot = group.id == state.mockRoot.id
    val isActivated = group.id == state.status.activatedGroupId
    var name by remember(group.id) { mutableStateOf(group.name) }
    var superId by remember(group.id) { mutableStateOf(group.superId) }
    var labels by remember(group.id) { mutableStateOf(group.labels) }
    var showSuperMenu by remember { mutableStateOf(false) }

    val availableGroups =
        remember(state.mockRoot, group.id) {
            collectAllGroups(state.mockRoot).filter { it.id != group.id && it.id != state.mockRoot.id }
        }

    Column(modifier = Modifier.fillMaxSize().background(c.background).padding(14.dp)) {
        // Header bar
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(c.surface)
                    .border(1.dp, c.border, RoundedCornerShape(10.dp))
                    .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isRoot) "Workspace Root ($)" else group.name,
                    color = c.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "ID: ${group.id} • ${group.children.size} items",
                    color = c.textMuted,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                )
            }
            if (!isRoot) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CompactActionButton(
                        label = if (isActivated) "Deactivate" else "Activate",
                        icon = if (isActivated) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                        active = isActivated,
                        tint = if (isActivated) c.error else c.mockFg,
                    ) {
                        if (isActivated) actions.deactivateGroup() else actions.activateGroup(group.id)
                    }
                    CompactActionButton("Export .lb", Icons.Rounded.Download) { actions.exportSnapshot(group.id) }
                    CompactActionButton("Cut", Icons.Rounded.ContentCut) { actions.cutNode(group.id) }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(DataDetailTab.INFO, DataDetailTab.CONFLICTS).forEach { tab ->
                val sel =
                    state.dataDetailTab == tab ||
                        (state.dataDetailTab !in listOf(DataDetailTab.INFO, DataDetailTab.CONFLICTS) && tab == DataDetailTab.INFO)
                Box(
                    modifier =
                        Modifier
                            .height(28.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (sel) c.primarySoft else c.surface)
                            .border(1.dp, if (sel) c.primary.copy(alpha = 0.6f) else c.border, RoundedCornerShape(7.dp))
                            .clickable { actions.setDataDetailTab(tab) }
                            .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(tab.title, color = if (sel) c.primary else c.textSecondary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        if (state.dataDetailTab == DataDetailTab.CONFLICTS) {
            Column(modifier = Modifier.fillMaxWidth().weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${state.groupConflicts.size} rule conflicts detected in ${group.name}",
                        color = c.textSecondary,
                        fontSize = 12.5.sp,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CompactActionButton("Run Conflict Check", Icons.Rounded.WarningAmber, active = true) {
                            actions.runConflictCheck(group.id)
                        }
                        CompactActionButton("Clear") { actions.clearConflictCheck() }
                    }
                }
                Spacer(Modifier.height(10.dp))
                if (state.groupConflicts.isEmpty()) {
                    EmptyStatePanel(
                        icon = Icons.Rounded.AccountTree,
                        title = "No Overlapping Rules Found",
                        subtitle = "Run conflict check to audit duplicate or subsuming rules across this group and its super_id chain.",
                    )
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(state.groupConflicts) { conflict ->
                            Column(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(c.surface)
                                        .border(1.dp, c.warning.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                                        .padding(12.dp),
                            ) {
                                Text(conflict.reason, color = c.warning, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "1) ${conflict.firstName} -> ${conflict.firstRule}",
                                    color = c.textPrimary,
                                    fontSize = 11.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                )
                                Text(
                                    "2) ${conflict.secondName} -> ${conflict.secondRule}",
                                    color = c.textPrimary,
                                    fontSize = 11.5.sp,
                                    fontFamily = FontFamily.Monospace,
                                )
                            }
                        }
                    }
                }
            }
        } else {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(c.surface)
                        .border(1.dp, c.border, RoundedCornerShape(10.dp))
                        .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    enabled = !isRoot,
                    label = { Text("Group Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                // Parent inheritance (`super_id` up to 3 levels)
                Box {
                    val parentName = superId?.let { sid -> availableGroups.firstOrNull { it.id == sid }?.name ?: sid } ?: "None"
                    CompactActionButton("Inherit from (super_id): $parentName", enabled = !isRoot) {
                        showSuperMenu = true
                    }
                    DropdownMenu(
                        expanded = showSuperMenu,
                        onDismissRequest = { showSuperMenu = false },
                        modifier = Modifier.background(c.surfaceElevated),
                    ) {
                        DropdownMenuItem(
                            text = { Text("None", color = c.textPrimary, fontSize = 12.sp) },
                            onClick = {
                                superId = null
                                showSuperMenu = false
                            },
                        )
                        availableGroups.forEach { candidate ->
                            DropdownMenuItem(
                                text = { Text(candidate.name, color = c.textPrimary, fontSize = 12.sp) },
                                onClick = {
                                    superId = candidate.id
                                    showSuperMenu = false
                                },
                            )
                        }
                    }
                }

                // Labels toggle row
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Labels", color = c.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        state.labels.forEach { lbl ->
                            val has = labels.any { it.name.equals(lbl.name, ignoreCase = true) }
                            LabelPill(
                                text = lbl.name,
                                selected = has,
                                accent = parseHexColor(lbl.color, c.primary),
                            ) {
                                labels = if (has) labels.filterNot { it.name.equals(lbl.name, ignoreCase = true) } else labels + lbl
                            }
                        }
                    }
                }

                if (!isRoot) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        CompactActionButton("Save Group", Icons.Rounded.Save, active = true) {
                            actions.updateGroupDetails(group.id, name.trim(), superId, labels)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MockItemDetailEditor(
    state: KokakoUiState,
    item: MockDataItem,
    actions: KokakoActions,
) {
    val c = KokakoTheme.colors
    var name by remember(item.id) { mutableStateOf(item.name) }
    var ruleJson by remember(item.id) { mutableStateOf(dmJson.encodeToString(JsonObject.serializer(), item.rule)) }
    var reqUrl by remember(item.id) { mutableStateOf(item.request.url) }
    var reqMethod by remember(item.id) { mutableStateOf(item.request.method) }
    var reqBody by remember(item.id) { mutableStateOf(item.request.data) }
    var respCode by remember(item.id) { mutableStateOf(item.response.code.toString()) }
    var respHeadersText by remember(item.id) {
        mutableStateOf(
            item.response.headers.entries
                .joinToString("\n") { "${it.key}: ${it.value}" },
        )
    }
    var respBody by remember(item.id) { mutableStateOf(prettyPrintJsonIfValid(item.response.data)) }
    var renderedPreview by remember(item.id) { mutableStateOf<String?>(null) }

    val activeTab =
        if (state.dataDetailTab in listOf(DataDetailTab.RULE, DataDetailTab.REQUEST, DataDetailTab.RESPONSE)) {
            state.dataDetailTab
        } else {
            DataDetailTab.RESPONSE
        }

    Column(modifier = Modifier.fillMaxSize().background(c.background).padding(14.dp)) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(c.surface)
                    .border(1.dp, c.border, RoundedCornerShape(10.dp))
                    .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(item.name, color = c.textPrimary, fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
                Text("Mock ID: ${item.id}", color = c.textMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
            }
            CompactActionButton("Save Changes", Icons.Rounded.Save, active = true) {
                val parsedRule = runCatching { dmJson.parseToJsonElement(ruleJson).jsonObject }.getOrDefault(item.rule)
                val parsedHeaders =
                    respHeadersText
                        .lines()
                        .mapNotNull { line ->
                            val idx = line.indexOf(':')
                            if (idx > 0) line.substring(0, idx).trim() to line.substring(idx + 1).trim() else null
                        }.toMap()
                actions.saveMockDataItem(
                    item.copy(
                        name = name.ifBlank { item.name },
                        rule = parsedRule,
                        request = item.request.copy(url = reqUrl, method = reqMethod.uppercase(), data = reqBody),
                        response =
                            item.response.copy(
                                code = respCode.toIntOrNull() ?: 200,
                                headers = parsedHeaders,
                                data = respBody,
                            ),
                    ),
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(DataDetailTab.RULE, DataDetailTab.REQUEST, DataDetailTab.RESPONSE).forEach { tab ->
                val sel = activeTab == tab
                Box(
                    modifier =
                        Modifier
                            .height(28.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (sel) c.primarySoft else c.surface)
                            .border(1.dp, if (sel) c.primary.copy(alpha = 0.6f) else c.border, RoundedCornerShape(7.dp))
                            .clickable { actions.setDataDetailTab(tab) }
                            .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(tab.title, color = if (sel) c.primary else c.textSecondary, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
            when (activeTab) {
                DataDetailTab.RULE -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text("Mock Item Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            "Supports Lyrebird v1 simple rules ({\"request.url\": \"regex\"}) and v2 boolean rules (must / must_not + match / exists).",
                            color = c.textMuted,
                            fontSize = 11.5.sp,
                        )
                        SyntaxCodeEditor(
                            value = ruleJson,
                            onValueChange = { ruleJson = it },
                            language = CodeLanguage.JSON,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                DataDetailTab.REQUEST -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(
                                value = reqMethod,
                                onValueChange = { reqMethod = it },
                                label = { Text("Method") },
                                singleLine = true,
                                modifier = Modifier.width(120.dp),
                            )
                            OutlinedTextField(
                                value = reqUrl,
                                onValueChange = { reqUrl = it },
                                label = { Text("Sample Request URL") },
                                singleLine = true,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        SyntaxCodeEditor(
                            value = reqBody,
                            onValueChange = { reqBody = it },
                            language = CodeLanguage.JSON,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                else -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = respCode,
                                onValueChange = { respCode = it },
                                label = { Text("Status Code") },
                                singleLine = true,
                                modifier = Modifier.width(130.dp),
                            )
                            CompactActionButton("Preview Templates ({{now}}, {{uuid}})") {
                                renderedPreview = actions.previewRenderedTemplate(respBody)
                            }
                            if (renderedPreview != null) {
                                CompactActionButton("Close Preview") { renderedPreview = null }
                            }
                        }
                        OutlinedTextField(
                            value = respHeadersText,
                            onValueChange = { respHeadersText = it },
                            label = { Text("Response Headers (Key: Value per line)") },
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (renderedPreview != null) {
                            SyntaxCodeViewer(
                                text = renderedPreview!!,
                                language = CodeLanguage.JSON,
                                onCopy = { actions.copyToClipboard(it) },
                                modifier = Modifier.weight(1f),
                            )
                        } else {
                            SyntaxCodeEditor(
                                value = respBody,
                                onValueChange = { respBody = it },
                                language = CodeLanguage.JSON,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LabelPill(
    text: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
) {
    val c = KokakoTheme.colors
    Box(
        modifier =
            Modifier
                .clip(RoundedCornerShape(5.dp))
                .background(if (selected) accent.copy(alpha = 0.22f) else c.surfaceElevated)
                .border(1.dp, if (selected) accent else c.border, RoundedCornerShape(5.dp))
                .clickable(onClick = onClick)
                .padding(horizontal = 7.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            color = if (selected) accent else c.textSecondary,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

private fun flattenTree(
    root: MockNode,
    expandedIds: Set<String>,
    searchQuery: String,
    labelFilter: String?,
): List<FlatTreeRow> {
    val q = searchQuery.trim().lowercase()
    val lbl = labelFilter?.trim()?.lowercase()
    val out = mutableListOf<FlatTreeRow>()

    fun matchesFilter(node: MockNode): Boolean {
        val labelOk = lbl == null || node.labels.any { it.name.lowercase() == lbl }
        val textOk = q.isEmpty() || node.name.lowercase().contains(q) || node.id.lowercase().contains(q)
        return labelOk && textOk
    }

    fun hasMatchingDescendant(node: MockNode): Boolean = matchesFilter(node) || node.children.any { hasMatchingDescendant(it) }

    fun walk(
        node: MockNode,
        depth: Int,
    ) {
        if (q.isNotEmpty() || lbl != null) {
            if (!hasMatchingDescendant(node) && node.id != root.id) return
        }
        out += FlatTreeRow(node, depth)
        val expanded = node.id in expandedIds || q.isNotEmpty() || lbl != null
        if (node.isGroup && expanded) {
            node.children.forEach { walk(it, depth + 1) }
        }
    }
    walk(root, 0)
    return out
}

private fun findNode(
    root: MockNode,
    id: String?,
): MockNode? {
    if (id == null) return null
    if (root.id == id) return root
    for (child in root.children) {
        findNode(child, id)?.let { return it }
    }
    return null
}

private fun collectAllGroups(node: MockNode): List<MockNode> {
    val list = mutableListOf<MockNode>()
    if (node.isGroup) {
        list += node
        node.children.forEach { list += collectAllGroups(it) }
    }
    return list
}

private fun parseHexColor(
    hex: String,
    fallback: Color,
): Color {
    val clean = hex.removePrefix("#")
    val num = clean.toLongOrNull(16) ?: return fallback
    return when (clean.length) {
        6 -> Color(0xFF000000L or num)
        8 -> Color(num)
        else -> fallback
    }
}
