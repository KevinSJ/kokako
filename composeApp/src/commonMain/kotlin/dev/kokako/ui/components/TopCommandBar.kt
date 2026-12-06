package dev.kokako.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kokako.model.BandwidthPreset
import dev.kokako.model.ShortcutAction
import dev.kokako.model.WorkMode
import dev.kokako.ui.state.KokakoActions
import dev.kokako.ui.state.KokakoUiState
import dev.kokako.ui.state.NavSection
import dev.kokako.ui.state.SettingsCategory
import dev.kokako.ui.theme.KokakoTheme

@Composable
fun TopCommandBar(
    state: KokakoUiState,
    actions: KokakoActions,
    appIcon: ImageBitmap? = null,
) {
    val c = KokakoTheme.colors
    var showBandwidthMenu by remember { mutableStateOf(false) }

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(48.dp)
                .background(c.headerBackground)
                .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Brand Identity
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            if (appIcon != null) {
                Image(
                    bitmap = appIcon,
                    contentDescription = "Kokako",
                    modifier = Modifier.size(28.dp).clip(RoundedCornerShape(7.dp)),
                )
            } else {
                Box(
                    modifier =
                        Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(c.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("K", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            }
            Text(
                text = "Kokako",
                color = c.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
            )
            Box(
                modifier =
                    Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(c.primarySoft)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    text = "v${state.status.version}",
                    color = c.primary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }

        Spacer(Modifier.width(16.dp))

        // Live Proxy Pill
        Surface(
            modifier =
                Modifier
                    .height(28.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .clickable { actions.toggleProxyServer() },
            color = if (state.status.proxyRunning) c.successSoft else c.errorSoft,
            shape = RoundedCornerShape(7.dp),
            border =
                BorderStroke(
                    1.dp,
                    if (state.status.proxyRunning) c.success.copy(alpha = 0.45f) else c.error.copy(alpha = 0.45f),
                ),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (state.status.proxyRunning) c.success else c.error),
                )
                Text(
                    text = if (state.status.proxyRunning) "Proxy :${state.status.proxyPort}" else "Proxy Stopped",
                    color = if (state.status.proxyRunning) c.success else c.error,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }

        Spacer(Modifier.width(10.dp))

        // Normal / Record segmented mode switcher
        Row(
            modifier =
                Modifier
                    .height(28.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(c.background)
                    .border(1.dp, c.border, RoundedCornerShape(7.dp))
                    .padding(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            WorkMode.entries.forEach { mode ->
                val selected = state.status.workMode == mode
                val isRec = mode == WorkMode.RECORD
                val pillBg =
                    when {
                        selected && isRec -> c.errorSoft
                        selected -> c.primarySoft
                        else -> Color.Transparent
                    }
                val pillFg =
                    when {
                        selected && isRec -> c.error
                        selected -> c.primary
                        else -> c.textSecondary
                    }
                Row(
                    modifier =
                        Modifier
                            .height(24.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(pillBg)
                            .clickable { actions.setWorkMode(mode) }
                            .padding(horizontal = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (isRec) {
                        Icon(
                            Icons.Rounded.FiberManualRecord,
                            contentDescription = null,
                            tint = if (selected) c.error else c.textMuted,
                            modifier = Modifier.size(10.dp),
                        )
                    }
                    Text(
                        text = mode.displayName,
                        color = pillFg,
                        fontSize = 11.5.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    )
                }
            }
        }

        Spacer(Modifier.weight(1f))

        // Diff Mode Toggle
        CompactActionButton(
            label = "Diff",
            icon = Icons.AutoMirrored.Rounded.CompareArrows,
            active = state.status.diffMode,
            tint = if (state.status.diffMode) c.diffFg else null,
            onClick = { actions.toggleDiffMode() },
        )

        Spacer(Modifier.width(8.dp))

        // Excluded Hosts Quick Indicator
        CompactActionButton(
            label = "Excluded (${state.status.excludedCount})",
            icon = Icons.Rounded.Block,
            active = state.status.excludedCount > 0,
            onClick = {
                actions.selectSection(NavSection.SETTINGS)
                actions.selectSettingsCategory(SettingsCategory.EXCLUSIONS)
            },
        )

        Spacer(Modifier.width(8.dp))

        // Bandwidth Throttling Selector
        Box {
            CompactActionButton(
                label = state.status.bandwidth.display,
                icon = Icons.Rounded.Speed,
                active = state.status.bandwidth.bandwidthKbps > 0,
                onClick = { showBandwidthMenu = true },
            )
            DropdownMenu(
                expanded = showBandwidthMenu,
                onDismissRequest = { showBandwidthMenu = false },
                modifier = Modifier.background(c.surfaceElevated),
            ) {
                BandwidthPreset.PRESETS.forEach { preset ->
                    val isSelected = state.status.bandwidth.templateName == preset.templateName
                    DropdownMenuItem(
                        text = {
                            Text(
                                preset.display,
                                color = if (isSelected) c.primary else c.textPrimary,
                                fontSize = 12.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        },
                        onClick = {
                            actions.setBandwidth(preset)
                            showBandwidthMenu = false
                        },
                    )
                }
            }
        }

        Spacer(Modifier.width(8.dp))

        // Mobile QR Portal
        CompactIconButton(
            icon = Icons.Rounded.QrCode2,
            tooltip = "Mobile Connect & CA Certificate (${state.shortcutLabel(ShortcutAction.OPEN_QR_MODAL)})",
            onClick = { actions.setShowQrModal(true) },
        )

        Spacer(Modifier.width(4.dp))

        // Keyboard Shortcuts Cheatsheet
        CompactIconButton(
            icon = Icons.Rounded.Keyboard,
            tooltip = "Keyboard Shortcuts (${state.shortcutLabel(ShortcutAction.SHOW_SHORTCUTS_OVERLAY)})",
            active = state.showShortcutsModal,
            onClick = { actions.setShowShortcutsModal(!state.showShortcutsModal) },
        )

        Spacer(Modifier.width(4.dp))

        // Theme Toggle
        CompactIconButton(
            icon = if (c.isDark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
            tooltip =
                (if (c.isDark) "Switch to Light Mode" else "Switch to Dark Mode") +
                    " (${state.shortcutLabel(ShortcutAction.TOGGLE_THEME)})",
            onClick = { actions.toggleThemeMode() },
        )

        Spacer(Modifier.width(4.dp))

        // Notice Center Bell with unread badge
        Box {
            CompactIconButton(
                icon = Icons.Rounded.Notifications,
                tooltip = "Notice Center (${state.shortcutLabel(ShortcutAction.TOGGLE_NOTICE_CENTER)})",
                active = state.showNoticeDrawer,
                onClick = { actions.toggleNoticeDrawer() },
            )
            if (state.unreadNoticeCount > 0) {
                Box(
                    modifier =
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 2.dp, end = 2.dp)
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(c.error),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = state.unreadNoticeCount.coerceAtMost(99).toString(),
                        color = Color.White,
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}
