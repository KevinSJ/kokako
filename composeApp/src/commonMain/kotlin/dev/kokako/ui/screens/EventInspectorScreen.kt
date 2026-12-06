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
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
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
import dev.kokako.har.HarExporter
import dev.kokako.ui.components.CodeLanguage
import dev.kokako.ui.components.CompactActionButton
import dev.kokako.ui.components.CompactIconButton
import dev.kokako.ui.components.CompactSearchField
import dev.kokako.ui.components.EmptyStatePanel
import dev.kokako.ui.components.HorizontalSplitPane
import dev.kokako.ui.components.SourcePill
import dev.kokako.ui.components.SyntaxCodeViewer
import dev.kokako.ui.components.formatBytes
import dev.kokako.ui.state.KokakoActions
import dev.kokako.ui.state.KokakoUiState
import dev.kokako.ui.state.NavSection
import dev.kokako.ui.theme.KokakoTheme

@Composable
fun EventInspectorScreen(
    state: KokakoUiState,
    actions: KokakoActions,
) {
    val c = KokakoTheme.colors
    val searchFocusRequester = remember { FocusRequester() }
    LaunchedEffect(state.searchFocusToken, state.searchFocusTarget) {
        if (state.searchFocusToken > 0 && state.searchFocusTarget == NavSection.EVENTS) {
            runCatching { searchFocusRequester.requestFocus() }
            actions.consumeSearchFocus()
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(c.background)) {
        // Toolbar
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(c.surface)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CompactActionButton("Clear DB", Icons.Rounded.DeleteSweep) { actions.clearEvents() }
            CompactActionButton("Export JSON", Icons.Rounded.Download) { actions.exportEvents() }

            SourcePill(
                text = "SQLite: ${formatBytes(state.eventDbInfo.sizeBytes)} (${state.eventDbInfo.totalEvents} events)",
                bg = if (state.eventDbInfo.isOversized) c.warningSoft else c.surfaceElevated,
                fg = if (state.eventDbInfo.isOversized) c.warning else c.textSecondary,
            )

            Spacer(Modifier.width(4.dp))

            state.eventChannels.forEach { ch ->
                val active = ch in state.activeEventChannels
                Box(
                    modifier =
                        Modifier
                            .height(26.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (active) c.primarySoft else c.surfaceElevated)
                            .border(1.dp, if (active) c.primary.copy(alpha = 0.55f) else c.border, RoundedCornerShape(6.dp))
                            .clickable { actions.toggleEventChannel(ch) }
                            .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(ch, color = if (active) c.primary else c.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            Spacer(Modifier.weight(1f))

            CompactSearchField(
                value = state.eventSearchQuery,
                onValueChange = { actions.setEventSearch(it) },
                placeholder = "Search events by space-separated keywords...",
                modifier = Modifier.width(260.dp),
                focusRequester = searchFocusRequester,
            )
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))

        HorizontalSplitPane(
            initialFraction = 0.52f,
            leftContent = {
                Column(modifier = Modifier.fillMaxSize().background(c.background)) {
                    if (state.events.isEmpty()) {
                        EmptyStatePanel(
                            icon = Icons.Rounded.Timeline,
                            title = "No Events Recorded",
                            subtitle = "All EventBus messages (flow, notice, system) persist automatically to SQLite.",
                        )
                    } else {
                        LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f)) {
                            items(state.events, key = { it.eventId }) { evt ->
                                val selected = evt.eventId == state.selectedEventId
                                Row(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .background(if (selected) c.surfaceSelected else Color.Transparent)
                                            .clickable { actions.selectEvent(evt.eventId) }
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = HarExporter.formatEpochSecondsIsoUtc(evt.timestamp).substringAfter('T').removeSuffix("Z"),
                                        color = c.textMuted,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        modifier = Modifier.width(86.dp),
                                    )
                                    Box(modifier = Modifier.width(72.dp)) {
                                        SourcePill(evt.channel, c.primarySoft, c.primary)
                                    }
                                    Text(
                                        text = evt.summary.ifBlank { evt.content },
                                        color = c.textPrimary,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                Box(Modifier.fillMaxWidth().height(1.dp).background(c.border.copy(alpha = 0.45f)))
                            }
                        }

                        // Pagination footer
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .background(c.surface)
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "Page ${state.eventPage + 1} of ${state.eventPageCount.coerceAtLeast(1)} (${state.eventTotalCount} total)",
                                color = c.textMuted,
                                fontSize = 11.sp,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                CompactIconButton(
                                    Icons.Rounded.ChevronLeft,
                                    "Previous page",
                                    enabled = state.eventPage > 0,
                                ) { actions.setEventPage(state.eventPage - 1) }
                                CompactIconButton(
                                    Icons.Rounded.ChevronRight,
                                    "Next page",
                                    enabled = state.eventPage + 1 < state.eventPageCount,
                                ) { actions.setEventPage(state.eventPage + 1) }
                            }
                        }
                    }
                }
            },
            rightContent = {
                val evt = state.selectedEvent
                if (evt == null) {
                    EmptyStatePanel(
                        icon = Icons.Rounded.Storage,
                        title = "Select an Event",
                        subtitle = "Inspect raw EventBus payloads, sender metadata, and event IDs.",
                    )
                } else {
                    Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SourcePill(evt.channel, c.primarySoft, c.primary)
                                Text(evt.eventId, color = c.textMuted, fontSize = 11.5.sp, fontFamily = FontFamily.Monospace)
                            }
                            Text(
                                HarExporter.formatEpochSecondsIsoUtc(evt.timestamp),
                                color = c.textSecondary,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        val lang = if (evt.content.trimStart().startsWith("{")) CodeLanguage.JSON else CodeLanguage.PLAIN
                        SyntaxCodeViewer(
                            text = evt.content,
                            language = lang,
                            onCopy = { actions.copyToClipboard(it) },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            },
        )
    }
}
