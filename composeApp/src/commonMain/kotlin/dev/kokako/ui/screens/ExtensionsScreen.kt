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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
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
import dev.kokako.model.ExtensionCategory
import dev.kokako.model.ExtensionScript
import dev.kokako.ui.components.CodeLanguage
import dev.kokako.ui.components.CompactActionButton
import dev.kokako.ui.components.CompactIconButton
import dev.kokako.ui.components.CompactSearchField
import dev.kokako.ui.components.EmptyStatePanel
import dev.kokako.ui.components.HorizontalSplitPane
import dev.kokako.ui.components.SourcePill
import dev.kokako.ui.components.SyntaxCodeEditor
import dev.kokako.ui.state.KokakoActions
import dev.kokako.ui.state.KokakoUiState
import dev.kokako.ui.state.NavSection
import dev.kokako.ui.theme.KokakoTheme

@Composable
fun ExtensionsScreen(
    state: KokakoUiState,
    actions: KokakoActions,
) {
    HorizontalSplitPane(
        initialFraction = 0.34f,
        minLeftDp = 280.dp,
        minRightDp = 420.dp,
        leftContent = { ExtensionsListPane(state, actions) },
        rightContent = { ExtensionEditorPane(state.selectedScript, actions) },
    )
}

@Composable
private fun ExtensionsListPane(
    state: KokakoUiState,
    actions: KokakoActions,
) {
    val c = KokakoTheme.colors
    var showNewInput by remember { mutableStateOf(false) }
    var newFileName by remember { mutableStateOf("custom_checker.js") }
    val searchFocusRequester = remember { FocusRequester() }
    LaunchedEffect(state.searchFocusToken, state.searchFocusTarget) {
        if (state.searchFocusToken > 0 && state.searchFocusTarget == NavSection.EXTENSIONS) {
            runCatching { searchFocusRequester.requestFocus() }
            actions.consumeSearchFocus()
        }
    }

    val filtered =
        remember(state.scripts, state.scriptSearchQuery) {
            val q = state.scriptSearchQuery.trim().lowercase()
            if (q.isEmpty()) {
                state.scripts
            } else {
                state.scripts.filter {
                    it.title.lowercase().contains(q) ||
                        it.fileName.lowercase().contains(q) ||
                        it.category.displayName
                            .lowercase()
                            .contains(q)
                }
            }
        }
    val grouped =
        remember(filtered) {
            ExtensionCategory.entries.mapNotNull { cat ->
                val list = filtered.filter { it.category == cat }
                if (list.isEmpty()) null else cat to list
            }
        }

    Column(modifier = Modifier.fillMaxSize().background(c.surface)) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            CompactActionButton("New Script", Icons.Rounded.Add) { showNewInput = !showNewInput }
            CompactActionButton("Reload", Icons.Rounded.Refresh) { actions.reloadScripts() }
            Spacer(Modifier.weight(1f))
            SourcePill("${state.scripts.count { it.enabled }} active", c.primarySoft, c.primary)
        }

        if (showNewInput) {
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
                    value = newFileName,
                    onValueChange = { newFileName = it },
                    placeholder = "script_name.js",
                    modifier = Modifier.weight(1f),
                )
                CompactActionButton("Create", active = true) {
                    if (newFileName.isNotBlank()) {
                        actions.createNewScript(newFileName.trim())
                        showNewInput = false
                    }
                }
            }
        }

        CompactSearchField(
            value = state.scriptSearchQuery,
            onValueChange = { actions.setScriptSearch(it) },
            placeholder = "Search checkers & modifiers...",
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
            focusRequester = searchFocusRequester,
        )
        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))

        LazyColumn(modifier = Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            grouped.forEach { (category, scripts) ->
                item(key = "cat-${category.name}") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = category.displayName.uppercase(),
                                color = c.textMuted,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.6.sp,
                            )
                            Text(
                                text = category.description,
                                color = c.textMuted,
                                fontSize = 10.sp,
                            )
                        }

                        scripts.forEach { script ->
                            val selected = script.id == state.selectedScriptId
                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (selected) c.surfaceSelected else c.surfaceElevated)
                                        .border(
                                            1.dp,
                                            when {
                                                script.lastError != null -> c.error.copy(alpha = 0.6f)
                                                selected -> c.primary.copy(alpha = 0.6f)
                                                else -> c.border
                                            },
                                            RoundedCornerShape(8.dp),
                                        ).clickable { actions.selectScript(script.id) }
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = script.title,
                                        color = c.textPrimary,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = script.fileName,
                                        color = c.textMuted,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                    )
                                    script.lastError?.let { err ->
                                        Text(
                                            text = err,
                                            color = c.error,
                                            fontSize = 10.5.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                Switch(
                                    checked = script.enabled,
                                    onCheckedChange = { actions.toggleScript(script.id) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExtensionEditorPane(
    script: ExtensionScript?,
    actions: KokakoActions,
) {
    val c = KokakoTheme.colors
    if (script == null) {
        EmptyStatePanel(
            icon = Icons.Rounded.Code,
            title = "Select an Extension Script",
            subtitle = "Write JavaScript Modifiers (onRequest/onResponse/killFlow) and Checkers (onEvent/issue) with live hot-reload.",
        )
        return
    }

    var code by remember(script.id, script.content) { mutableStateOf(script.content) }

    Column(modifier = Modifier.fillMaxSize().background(c.background).padding(14.dp)) {
        // Metadata & Actions Header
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
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(script.title, color = c.textPrimary, fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
                    SourcePill(script.category.displayName, c.primarySoft, c.primary)
                }
                Text(
                    text =
                        "${script.fileName}  •  API: onRequest, onRequestUpstream, " +
                            "onResponseUpstream, onResponse, onEvent, killFlow, issue, log",
                    color = c.textMuted,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                CompactActionButton("Save & Reload", Icons.Rounded.Save, active = true) {
                    actions.saveScript(script.fileName, code)
                }
                CompactIconButton(Icons.Rounded.DeleteOutline, "Delete script", tint = c.error) {
                    actions.deleteScript(script.id)
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Live Editor
        SyntaxCodeEditor(
            value = code,
            onValueChange = { code = it },
            language = CodeLanguage.JAVASCRIPT,
            showFormatButton = false,
            modifier = Modifier.fillMaxWidth().weight(1f),
        )

        Spacer(Modifier.height(10.dp))

        // Script Output / Logs Strip
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(110.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(c.codeBackground)
                    .border(1.dp, c.border, RoundedCornerShape(8.dp))
                    .padding(10.dp),
        ) {
            Text("Extension Console & Errors", color = c.textMuted, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            script.lastError?.let { err ->
                Text(err, color = c.error, fontSize = 11.5.sp, fontFamily = FontFamily.Monospace)
            }
            if (script.recentLogs.isEmpty() && script.lastError == null) {
                Text(
                    "No logs captured yet. Call log(\"message\") or issue(title, desc) inside your script.",
                    color = c.textMuted,
                    fontSize = 11.5.sp,
                )
            } else {
                LazyColumn {
                    items(script.recentLogs.asReversed()) { line ->
                        Text(line, color = c.textSecondary, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
    }
}
