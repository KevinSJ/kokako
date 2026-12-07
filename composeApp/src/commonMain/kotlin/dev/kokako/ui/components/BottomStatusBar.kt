package dev.kokako.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
fun BottomStatusBar(
    state: KokakoUiState,
    actions: KokakoActions,
) {
    val c = KokakoTheme.colors
    var showIpMenu by remember { mutableStateOf(false) }

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(28.dp)
                .background(c.headerBackground)
                .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Active Mock Group indicator (click to deactivate, matching Lyrebird)
        val groupName = state.status.activatedGroupName
        if (groupName != null) {
            Row(
                modifier =
                    Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(c.mockBg)
                        .clickable { actions.deactivateGroup() }
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(Icons.Rounded.Layers, contentDescription = null, tint = c.mockFg, modifier = Modifier.size(12.dp))
                Text(
                    text = "Mock group: $groupName",
                    color = c.mockFg,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Icon(Icons.Rounded.Close, contentDescription = "Deactivate", tint = c.mockFg, modifier = Modifier.size(11.dp))
            }
        } else {
            Text(
                text = "No Mock Group Active",
                color = c.textMuted,
                fontSize = 11.sp,
            )
        }

        Text(
            text = "Flows: ${state.status.totalFlows} (${state.status.mockHits} mocked)",
            color = c.textSecondary,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
        )

        if (state.status.apiRunning) {
            Text(
                text = "API :${state.status.mockPort}",
                color = c.textSecondary,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
            )
        }

        Spacer(Modifier.weight(1f))

        if (state.config.uiZoomPercent != 100) {
            Box(
                modifier =
                    Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(c.primarySoft)
                        .clickable { actions.resetZoom() }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    text = "Zoom ${state.config.uiZoomPercent}%",
                    color = c.primary,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }

        // LAN IP selector
        Box {
            Row(
                modifier =
                    Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .clickable { showIpMenu = true }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(Icons.Rounded.Lan, contentDescription = null, tint = c.accentCyan, modifier = Modifier.size(12.dp))
                Text(
                    text = "${state.status.ip}:${state.status.proxyPort}",
                    color = c.textPrimary,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                )
            }
            DropdownMenu(
                expanded = showIpMenu,
                onDismissRequest = { showIpMenu = false },
                modifier = Modifier.background(c.surfaceElevated),
            ) {
                state.status.availableIps.forEach { ip ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                ip,
                                color = if (ip == state.status.ip) c.primary else c.textPrimary,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                            )
                        },
                        onClick = {
                            actions.selectIp(ip)
                            showIpMenu = false
                        },
                    )
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(
                modifier =
                    Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (state.status.proxyRunning) c.success else c.warning),
            )
            Text(
                text = "${state.platformLabel} • Kokako ${state.status.version}",
                color = c.textMuted,
                fontSize = 11.sp,
            )
        }
    }
}
