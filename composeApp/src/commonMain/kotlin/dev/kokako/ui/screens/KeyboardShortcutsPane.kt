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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.RestartAlt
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kokako.model.ShortcutAction
import dev.kokako.model.ShortcutBinding
import dev.kokako.model.ShortcutCatalog
import dev.kokako.model.ShortcutCategory
import dev.kokako.ui.components.CompactActionButton
import dev.kokako.ui.components.CompactIconButton
import dev.kokako.ui.components.CompactSearchField
import dev.kokako.ui.components.SourcePill
import dev.kokako.ui.state.KokakoActions
import dev.kokako.ui.state.KokakoUiState
import dev.kokako.ui.state.NavSection
import dev.kokako.ui.state.SettingsCategory
import dev.kokako.ui.theme.KokakoTheme

private enum class ShortcutFilterTab(
    val label: String,
    val category: ShortcutCategory? = null,
    val customOnly: Boolean = false,
) {
    ALL("All"),
    NAVIGATION("Navigation", ShortcutCategory.NAVIGATION),
    PROXY("Proxy & Traffic", ShortcutCategory.PROXY),
    INSPECTOR("Inspector & Search", ShortcutCategory.INSPECTOR),
    INTERFACE("Interface & Tools", ShortcutCategory.INTERFACE),
    CUSTOM("Custom", customOnly = true),
}

@Composable
fun KeyboardShortcutsSettingsPane(
    state: KokakoUiState,
    actions: KokakoActions,
) {
    val c = KokakoTheme.colors
    var searchQuery by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf(ShortcutFilterTab.ALL) }
    val searchFocusRequester = remember { FocusRequester() }

    LaunchedEffect(state.searchFocusToken, state.searchFocusTarget, state.activeSettingsCategory) {
        if (
            state.searchFocusToken > 0 &&
            state.searchFocusTarget == NavSection.SETTINGS &&
            state.activeSettingsCategory == SettingsCategory.SHORTCUTS
        ) {
            runCatching { searchFocusRequester.requestFocus() }
            actions.consumeSearchFocus()
        }
    }

    val resolved = state.resolvedShortcuts
    val conflicts = remember(resolved) { ShortcutCatalog.findConflicts(resolved) }
    val conflictingActions = remember(conflicts) { conflicts.values.flatten().toSet() }
    val activeCount = remember(resolved) { resolved.values.count { it.isBound } }
    val customCount =
        remember(state.config.keyboardShortcuts, state.isMacOs) {
            ShortcutAction.entries.count { ShortcutCatalog.isCustomized(it, state.config.keyboardShortcuts, state.isMacOs) }
        }

    val visibleActions =
        remember(searchQuery, activeFilter, state.config.keyboardShortcuts, state.isMacOs, resolved) {
            val q = searchQuery.trim().lowercase()
            ShortcutAction.entries.filter { action ->
                val matchesTab =
                    when {
                        activeFilter.customOnly -> {
                            ShortcutCatalog.isCustomized(action, state.config.keyboardShortcuts, state.isMacOs)
                        }

                        activeFilter.category != null -> {
                            action.category == activeFilter.category
                        }

                        else -> {
                            true
                        }
                    }
                val bindingLabel = (resolved[action] ?: ShortcutBinding.UNBOUND).formatDisplay(state.isMacOs).lowercase()
                val matchesQuery =
                    q.isEmpty() ||
                        action.title.lowercase().contains(q) ||
                        action.description.lowercase().contains(q) ||
                        bindingLabel.contains(q)
                matchesTab && matchesQuery
            }
        }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Header Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Keyboard Shortcuts", color = c.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                SourcePill("$activeCount active", c.primarySoft, c.primary)
                if (customCount > 0) {
                    SourcePill("$customCount custom", c.mockBg, c.mockFg)
                }
                if (conflicts.isNotEmpty()) {
                    SourcePill("${conflicts.size} conflict(s)", c.errorSoft, c.error)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                CompactActionButton("Cheatsheet", Icons.Rounded.Keyboard) {
                    actions.setShowShortcutsModal(true)
                }
                CompactActionButton(
                    label = "Reset All",
                    icon = Icons.Rounded.RestartAlt,
                    enabled = state.config.keyboardShortcuts.isNotEmpty(),
                ) {
                    actions.resetAllShortcuts()
                }
            }
        }

        // Master Enable Toggle
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(c.surface)
                    .border(1.dp, c.border, RoundedCornerShape(10.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Enable Keyboard Shortcuts", color = c.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "Capture global window shortcuts & MenuBar accelerators (${state.platformLabel}: ${state.shortcutModifier}).",
                    color = c.textSecondary,
                    fontSize = 11.5.sp,
                )
            }
            Switch(
                checked = state.config.keyboardShortcutsEnabled,
                onCheckedChange = { actions.setKeyboardShortcutsEnabled(it) },
            )
        }

        // Active Recording Banner
        val recordingAction = state.recordingShortcutAction
        if (recordingAction != null) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(c.primarySoft)
                        .border(1.dp, c.primary.copy(alpha = 0.65f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Rounded.FiberManualRecord, contentDescription = null, tint = c.primary, modifier = Modifier.size(14.dp))
                    Column {
                        Text(
                            "Recording shortcut for \"${recordingAction.title}\"",
                            color = c.textPrimary,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            state.shortcutRecorderHint
                                ?: "Press your desired key combination (e.g. ${state.shortcutModifier}B), or Esc to cancel.",
                            color = if (state.shortcutRecorderHint != null) c.error else c.textSecondary,
                            fontSize = 11.5.sp,
                        )
                    }
                }
                CompactActionButton("Cancel") { actions.cancelRecordingShortcut() }
            }
        }

        // Conflict Warning Banner (if conf.json had duplicate bindings)
        if (conflicts.isNotEmpty()) {
            val summary =
                conflicts.entries.joinToString("; ") { (binding, list) ->
                    "${binding.formatDisplay(state.isMacOs)} → ${list.joinToString(" / ") { it.title }}"
                }
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(9.dp))
                        .background(c.errorSoft)
                        .border(1.dp, c.error.copy(alpha = 0.55f), RoundedCornerShape(9.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text(
                    "Shortcut conflict detected: $summary. Re-record either action or Reset All.",
                    color = c.error,
                    fontSize = 11.5.sp,
                )
            }
        }

        // Search + Filter Chips
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CompactSearchField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = "Filter actions or keys...",
                modifier = Modifier.width(230.dp),
                focusRequester = searchFocusRequester,
            )
            ShortcutFilterTab.entries.forEach { tab ->
                if (!tab.customOnly || customCount > 0) {
                    val selected = activeFilter == tab
                    Box(
                        modifier =
                            Modifier
                                .height(26.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (selected) c.primarySoft else c.surface)
                                .border(1.dp, if (selected) c.primary.copy(alpha = 0.55f) else c.border, RoundedCornerShape(6.dp))
                                .clickable { activeFilter = tab }
                                .padding(horizontal = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (tab.customOnly) "${tab.label} ($customCount)" else tab.label,
                            color = if (selected) c.primary else c.textSecondary,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        )
                    }
                }
            }
        }

        // Shortcut Table
        val grouped =
            remember(visibleActions) {
                ShortcutCategory.entries
                    .map { cat -> cat to visibleActions.filter { it.category == cat } }
                    .filter { (_, items) -> items.isNotEmpty() }
            }

        LazyColumn(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(c.surface)
                    .border(1.dp, c.border, RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (grouped.isEmpty()) {
                item(key = "empty") {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(28.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("No shortcuts match \"$searchQuery\"", color = c.textMuted, fontSize = 12.5.sp)
                    }
                }
            } else {
                grouped.forEach { (category, catActions) ->
                    item(key = "cat-${category.name}") {
                        Text(
                            text = category.title.uppercase(),
                            color = c.textMuted,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
                        )
                    }
                    items(catActions, key = { it.id }) { action ->
                        val binding = resolved[action] ?: ShortcutBinding.UNBOUND
                        val isRecording = state.recordingShortcutAction == action
                        val isCustomized = ShortcutCatalog.isCustomized(action, state.config.keyboardShortcuts, state.isMacOs)
                        val isConflict = action in conflictingActions
                        ShortcutBindingRow(
                            action = action,
                            binding = binding,
                            isMacOs = state.isMacOs,
                            isRecording = isRecording,
                            isCustomized = isCustomized,
                            isConflict = isConflict,
                            enabled = state.config.keyboardShortcutsEnabled,
                            onRecordClick = { actions.startRecordingShortcut(action) },
                            onUnbindClick = { actions.unbindShortcut(action) },
                            onResetClick = { actions.resetShortcut(action) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ShortcutBindingRow(
    action: ShortcutAction,
    binding: ShortcutBinding,
    isMacOs: Boolean,
    isRecording: Boolean,
    isCustomized: Boolean,
    isConflict: Boolean,
    enabled: Boolean,
    onRecordClick: () -> Unit,
    onUnbindClick: () -> Unit,
    onResetClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = KokakoTheme.colors
    val rowBg =
        when {
            isRecording -> c.primarySoft.copy(alpha = 0.55f)
            isConflict -> c.errorSoft.copy(alpha = 0.45f)
            else -> c.background
        }
    val rowBorder =
        when {
            isRecording -> c.primary
            isConflict -> c.error.copy(alpha = 0.65f)
            else -> c.border
        }

    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(rowBg)
                .border(1.dp, rowBorder, RoundedCornerShape(8.dp))
                .padding(horizontal = 12.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = action.title,
                    color = if (enabled) c.textPrimary else c.textMuted,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (isCustomized) {
                    SourcePill("Custom", c.mockBg, c.mockFg)
                }
                if (isConflict) {
                    SourcePill("Conflict", c.errorSoft, c.error)
                }
            }
            Text(
                text = action.description,
                color = c.textSecondary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Spacer(Modifier.width(12.dp))

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(
                modifier =
                    Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (isRecording) c.primary else c.surfaceElevated)
                        .border(1.dp, if (isRecording) c.primary else c.border, RoundedCornerShape(6.dp))
                        .clickable(onClick = onRecordClick)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                val chipLabel = if (isRecording) "Press keys…" else binding.formatDisplay(isMacOs)
                Text(
                    text = chipLabel,
                    color =
                        when {
                            isRecording -> c.background
                            !binding.isBound -> c.textMuted
                            !enabled -> c.textMuted
                            else -> c.accentCyan
                        },
                    fontSize = 11.5.sp,
                    fontFamily = if (binding.isBound && !isRecording) FontFamily.Monospace else FontFamily.SansSerif,
                    fontStyle = if (!binding.isBound && !isRecording) FontStyle.Italic else FontStyle.Normal,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            CompactIconButton(
                icon = Icons.Rounded.Close,
                tooltip = "Unbind shortcut",
                enabled = binding.isBound,
                onClick = onUnbindClick,
            )

            CompactIconButton(
                icon = Icons.Rounded.RestartAlt,
                tooltip = "Reset to default",
                enabled = isCustomized,
                onClick = onResetClick,
            )
        }
    }
}
