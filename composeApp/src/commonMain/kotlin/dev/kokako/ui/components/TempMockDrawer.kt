package dev.kokako.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kokako.ui.state.KokakoActions
import dev.kokako.ui.state.KokakoUiState
import dev.kokako.ui.theme.KokakoTheme

@Composable
fun TempMockDrawer(
    state: KokakoUiState,
    actions: KokakoActions,
) {
    val c = KokakoTheme.colors
    Column(
        modifier =
            Modifier
                .width(420.dp)
                .fillMaxHeight()
                .background(c.surface)
                .border(1.dp, c.border),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(c.headerBackground)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text("Temporary Mocks", color = c.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text("Priority overrides evaluated before active groups", color = c.textMuted, fontSize = 11.sp)
            }
            CompactIconButton(Icons.Rounded.Close, "Close") { actions.toggleTempMockDrawer(false) }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))

        if (state.tempMocks.isEmpty()) {
            EmptyStatePanel(
                icon = Icons.Rounded.Bolt,
                title = "No Temporary Mocks",
                subtitle = "Click the 'M' button on any flow in Inspector to create an instant override.",
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(state.tempMocks, key = { it.id }) { item ->
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(9.dp))
                                .background(c.surfaceElevated)
                                .border(1.dp, if (item.enabled) c.mockFg.copy(alpha = 0.45f) else c.border, RoundedCornerShape(9.dp))
                                .padding(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.name, color = c.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "Status ${item.data.response.code} • ${item.data.request.url}",
                                    color = c.textMuted,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Switch(
                                    checked = item.enabled,
                                    onCheckedChange = { actions.toggleTempMockEnabled(item.id) },
                                )
                                CompactIconButton(Icons.Rounded.DeleteOutline, "Remove", tint = c.error) {
                                    actions.deleteTempMock(item.id)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
