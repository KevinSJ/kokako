package dev.kokako.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.KeyboardDoubleArrowLeft
import androidx.compose.material.icons.rounded.KeyboardDoubleArrowRight
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kokako.ui.state.NavSection
import dev.kokako.ui.theme.KokakoTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KokakoNavigationRail(
    activeSection: NavSection,
    iconOnly: Boolean,
    onSelect: (NavSection) -> Unit,
    onToggleIconOnly: () -> Unit,
    modifier: Modifier = Modifier,
    shortcutHintFor: (NavSection) -> String? = { null },
) {
    val c = KokakoTheme.colors
    val railWidth by animateDpAsState(
        targetValue = if (iconOnly) 58.dp else 106.dp,
        label = "railWidth",
    )

    Column(
        modifier =
            modifier
                .width(railWidth)
                .fillMaxHeight()
                .background(c.railBackground)
                .padding(vertical = 10.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        NavSection.entries.forEach { section ->
            val selected = activeSection == section
            val icon = iconForSection(section)
            val fg = if (selected) c.primary else c.textSecondary
            val bg = if (selected) c.primarySoft else Color.Transparent
            val hint = shortcutHintFor(section)?.takeIf { it.isNotBlank() }

            if (iconOnly) {
                TooltipBox(
                    positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.End, 8.dp),
                    tooltip = {
                        PlainTooltip(containerColor = c.surfaceElevated, contentColor = c.textPrimary) {
                            Text(
                                text = if (hint != null) "${section.title}  $hint" else section.title,
                                fontSize = 11.5.sp,
                            )
                        }
                    },
                    state = rememberTooltipState(),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(bg)
                                .clickable { onSelect(section) }
                                .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = section.title,
                            tint = fg,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                }
            } else {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(bg)
                            .clickable { onSelect(section) }
                            .padding(vertical = 9.dp, horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = section.title,
                        tint = fg,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = section.title,
                        color = fg,
                        fontSize = 10.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.weight(1f))

        TooltipBox(
            positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.End, 8.dp),
            tooltip = {
                PlainTooltip(containerColor = c.surfaceElevated, contentColor = c.textPrimary) {
                    Text(if (iconOnly) "Show labels" else "Icon-only mode", fontSize = 11.5.sp)
                }
            },
            state = rememberTooltipState(),
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onToggleIconOnly() }
                        .padding(vertical = 8.dp, horizontal = 6.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = if (iconOnly) Icons.Rounded.KeyboardDoubleArrowRight else Icons.Rounded.KeyboardDoubleArrowLeft,
                    contentDescription = if (iconOnly) "Show navigation labels" else "Switch to icon-only navigation rail",
                    tint = c.textMuted,
                    modifier = Modifier.size(16.dp),
                )
                if (!iconOnly) {
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "Collapse",
                        color = c.textMuted,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

private fun iconForSection(section: NavSection): ImageVector =
    when (section) {
        NavSection.WELCOME -> Icons.Rounded.RocketLaunch
        NavSection.INSPECTOR -> Icons.Rounded.Radar
        NavSection.DATA_MANAGER -> Icons.Rounded.AccountTree
        NavSection.EXTENSIONS -> Icons.Rounded.Code
        NavSection.EVENTS -> Icons.Rounded.Timeline
        NavSection.PLUGINS -> Icons.Rounded.Extension
        NavSection.SETTINGS -> Icons.Rounded.Settings
    }
