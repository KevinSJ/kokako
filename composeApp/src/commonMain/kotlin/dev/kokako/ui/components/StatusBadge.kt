package dev.kokako.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kokako.model.FlowSource
import dev.kokako.ui.theme.KokakoTheme

@Composable
fun SourcePill(
    text: String,
    bg: Color,
    fg: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .clip(RoundedCornerShape(5.dp))
                .background(bg)
                .padding(horizontal = 6.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = fg,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.2.sp,
            maxLines = 1,
        )
    }
}

@Composable
fun FlowSourceBadge(
    source: FlowSource,
    isDiff: Boolean = false,
) {
    val c = KokakoTheme.colors
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        when (source) {
            FlowSource.MOCK -> SourcePill("mock", c.mockBg, c.mockFg)
            FlowSource.PROXY -> SourcePill("proxy", c.proxyBg, c.proxyFg)
            FlowSource.KILL -> SourcePill("kill", c.killBg, c.killFg)
            FlowSource.PENDING -> SourcePill("pending", c.surfaceElevated, c.textMuted)
        }
        if (isDiff) {
            SourcePill("diff", c.diffBg, c.diffFg)
        }
    }
}

@Composable
fun MethodBadge(method: String) {
    val c = KokakoTheme.colors
    val upper = method.uppercase()
    val (bg, fg) =
        when (upper) {
            "GET" -> Color(0x2210B981) to if (c.isDark) Color(0xFF34D399) else Color(0xFF047857)
            "POST" -> Color(0x226366F1) to if (c.isDark) Color(0xFFA5B4FC) else Color(0xFF4338CA)
            "PUT", "PATCH" -> Color(0x22F59E0B) to if (c.isDark) Color(0xFFFBBF24) else Color(0xFFB45309)
            "DELETE" -> Color(0x22F43F5E) to if (c.isDark) Color(0xFFFB7185) else Color(0xFFBE123C)
            else -> c.surfaceElevated to c.textSecondary
        }
    SourcePill(upper, bg, fg)
}

@Composable
fun StatusCodeBadge(code: Int) {
    val c = KokakoTheme.colors
    val fg =
        when {
            code == 0 -> c.textMuted
            code < 300 -> c.success
            code < 400 -> c.accentCyan
            code < 500 -> c.warning
            else -> c.error
        }
    Text(
        text = if (code > 0) code.toString() else "—",
        color = fg,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        fontFamily = FontFamily.Monospace,
    )
}

@Composable
fun CompactActionButton(
    label: String,
    icon: ImageVector? = null,
    active: Boolean = false,
    tint: Color? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val c = KokakoTheme.colors
    val bg =
        when {
            !enabled -> c.surfaceElevated.copy(alpha = 0.45f)
            active -> c.primarySoft
            else -> c.surfaceElevated
        }
    val fg =
        when {
            !enabled -> c.textMuted.copy(alpha = 0.5f)
            tint != null -> tint
            active -> c.primary
            else -> c.textPrimary
        }
    val borderCol = if (active) c.primary.copy(alpha = 0.6f) else c.border

    Surface(
        modifier =
            Modifier
                .height(28.dp)
                .clip(RoundedCornerShape(7.dp))
                .clickable(enabled = enabled, onClick = onClick),
        color = bg,
        shape = RoundedCornerShape(7.dp),
        border = BorderStroke(1.dp, borderCol),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = label, tint = fg, modifier = Modifier.size(14.dp))
            }
            if (label.isNotEmpty()) {
                Text(
                    text = label,
                    color = fg,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun CompactIconButton(
    icon: ImageVector,
    tooltip: String,
    tint: Color? = null,
    active: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val c = KokakoTheme.colors
    val fg =
        when {
            !enabled -> c.textMuted.copy(alpha = 0.4f)
            tint != null -> tint
            active -> c.primary
            else -> c.textSecondary
        }
    Box(
        modifier =
            Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(if (active) c.primarySoft else Color.Transparent)
                .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = tooltip, tint = fg, modifier = Modifier.size(16.dp))
    }
}

@Composable
fun CompactSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
) {
    val c = KokakoTheme.colors
    Row(
        modifier =
            modifier
                .height(28.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(c.background)
                .border(1.dp, c.border, RoundedCornerShape(7.dp))
                .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Rounded.Search,
            contentDescription = null,
            tint = c.textMuted,
            modifier = Modifier.size(14.dp),
        )
        Spacer(Modifier.width(6.dp))
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    color = c.textMuted,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle =
                    TextStyle(
                        color = c.textPrimary,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.SansSerif,
                    ),
                cursorBrush = SolidColor(c.primary),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier),
            )
        }
        if (value.isNotEmpty()) {
            Icon(
                Icons.Rounded.Close,
                contentDescription = "Clear",
                tint = c.textMuted,
                modifier =
                    Modifier
                        .size(14.dp)
                        .clickable { onValueChange("") },
            )
        }
    }
}

@Composable
fun EmptyStatePanel(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
) {
    val c = KokakoTheme.colors
    Column(
        modifier = modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier =
                Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(c.surfaceElevated)
                    .border(1.dp, c.border, RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = c.primary, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.height(12.dp))
        Text(title, color = c.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(4.dp))
        Text(subtitle, color = c.textSecondary, fontSize = 12.sp)
    }
}

fun formatBytes(bytes: Long): String =
    when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "${((bytes / 102.4).toInt()) / 10.0} KB"
        else -> "${((bytes / (1024.0 * 102.4)).toInt()) / 10.0} MB"
    }
