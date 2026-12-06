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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import dev.kokako.model.NoticeItem
import dev.kokako.model.NoticeLevel
import dev.kokako.ui.state.KokakoActions
import dev.kokako.ui.state.KokakoUiState
import dev.kokako.ui.theme.KokakoTheme

@Composable
fun NoticeCenterDrawer(
    state: KokakoUiState,
    actions: KokakoActions,
) {
    val c = KokakoTheme.colors
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Notifications, 1 = NotRemind/Muted

    val activeNotices = state.notices.filter { it.alert }
    val mutedNotices = state.notices.filter { !it.alert }
    val shown = if (selectedTab == 0) activeNotices else mutedNotices

    Column(
        modifier =
            Modifier
                .width(380.dp)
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
            Text("Notice Center", color = c.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                CompactActionButton("Clear", Icons.Rounded.DeleteOutline) { actions.clearNotices() }
                CompactIconButton(Icons.Rounded.Close, "Close") { actions.toggleNoticeDrawer(false) }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))

        Row(
            modifier = Modifier.fillMaxWidth().padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TabChip(
                label = "Notifications (${activeNotices.size})",
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                modifier = Modifier.weight(1f),
            )
            TabChip(
                label = "Not Remind (${mutedNotices.size})",
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                modifier = Modifier.weight(1f),
            )
        }

        if (shown.isEmpty()) {
            EmptyStatePanel(
                icon = if (selectedTab == 0) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsOff,
                title = if (selectedTab == 0) "No Active Alerts" else "No Muted Rules",
                subtitle = "Checker scripts and diagnostics issue alerts here.",
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(shown, key = { it.id }) { notice ->
                    NoticeCard(notice = notice, actions = actions)
                }
            }
        }
    }
}

@Composable
private fun TabChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = KokakoTheme.colors
    Box(
        modifier =
            modifier
                .height(30.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(if (selected) c.primarySoft else c.surfaceElevated)
                .border(1.dp, if (selected) c.primary.copy(alpha = 0.55f) else c.border, RoundedCornerShape(7.dp))
                .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) c.primary else c.textSecondary,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun NoticeCard(
    notice: NoticeItem,
    actions: KokakoActions,
) {
    val c = KokakoTheme.colors
    val accent =
        when (notice.level) {
            NoticeLevel.ERROR -> c.error
            NoticeLevel.WARNING -> c.warning
            NoticeLevel.INFO -> c.accentCyan
        }
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(9.dp))
                .background(c.surfaceElevated)
                .border(1.dp, c.border, RoundedCornerShape(9.dp))
                .padding(11.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = accent, modifier = Modifier.size(15.dp))
                Text(notice.title, color = c.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
            }
            if (notice.count > 1) {
                SourcePill("×${notice.count}", c.primarySoft, c.primary)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(notice.message, color = c.textSecondary, fontSize = 11.5.sp, lineHeight = 16.sp)
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(notice.sender, color = c.textMuted, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (notice.alert) "Mute" else "Restore",
                    color = c.primary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable { actions.muteNotice(notice.id, mute = notice.alert) },
                )
                Text(
                    text = "Dismiss",
                    color = c.textMuted,
                    fontSize = 11.sp,
                    modifier = Modifier.clickable { actions.deleteNotice(notice.id) },
                )
            }
        }
    }
}
