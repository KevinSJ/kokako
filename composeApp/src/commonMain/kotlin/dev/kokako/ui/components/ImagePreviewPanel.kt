package dev.kokako.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kokako.ui.theme.KokakoTheme

data class DecodedImage(
    val bitmap: ImageBitmap,
    val width: Int,
    val height: Int,
    val byteSize: Int,
    val formatLabel: String,
)

expect fun decodeBase64Image(
    base64: String,
    contentType: String? = null,
): DecodedImage?

fun isPreviewableImagePayload(
    contentType: String?,
    isBinary: Boolean,
    rawBase64: String?,
): Boolean {
    if (rawBase64.isNullOrBlank()) return false
    val ct =
        contentType
            ?.substringBefore(';')
            ?.trim()
            ?.lowercase()
            .orEmpty()
    if (ct.contains("svg")) return false
    if (ct.startsWith("image/")) return true
    if (!isBinary) return false
    // Magic-byte prefixes in Base64: PNG (iVBOR), JPEG (/9j/), GIF (R0lGOD), WebP (UklGR), BMP (Qk)
    val prefix = rawBase64.trimStart()
    return prefix.startsWith("iVBOR") ||
        prefix.startsWith("/9j/") ||
        prefix.startsWith("R0lGOD") ||
        prefix.startsWith("UklGR")
}

@Composable
fun ImagePreviewPanel(
    base64: String,
    contentType: String?,
    onCopyBase64: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = KokakoTheme.colors
    val decoded = remember(base64, contentType) { decodeBase64Image(base64, contentType) }
    var showRawBase64 by remember(base64) { mutableStateOf(false) }
    var fitToView by remember(base64) { mutableStateOf(true) }
    var zoomFactor by remember(base64) { mutableFloatStateOf(1f) }

    if (decoded == null) {
        SyntaxCodeViewer(
            text = base64,
            language = CodeLanguage.PLAIN,
            autoFormatJson = false,
            onCopy = onCopyBase64,
            modifier = modifier,
        )
        return
    }

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(8.dp))
                .background(c.codeBackground)
                .border(1.dp, c.border, RoundedCornerShape(8.dp)),
    ) {
        // Preview Header Toolbar
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(c.surface)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SourcePill(decoded.formatLabel, c.primarySoft, c.primary)
                Text(
                    text = "${decoded.width} × ${decoded.height} px  •  ${formatBytes(decoded.byteSize.toLong())}",
                    color = c.textSecondary,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!showRawBase64) {
                    CompactIconButton(
                        icon = Icons.Rounded.ZoomOut,
                        tooltip = "Zoom out image",
                        enabled = fitToView || zoomFactor > 0.25f,
                    ) {
                        fitToView = false
                        zoomFactor = (zoomFactor - 0.25f).coerceAtLeast(0.25f)
                    }
                    CompactActionButton(
                        label = if (fitToView) "Fit" else "${(zoomFactor * 100).toInt()}%",
                        icon = Icons.Rounded.FitScreen,
                        active = fitToView,
                    ) {
                        fitToView = !fitToView
                        if (!fitToView) zoomFactor = 1f
                    }
                    CompactIconButton(
                        icon = Icons.Rounded.ZoomIn,
                        tooltip = "Zoom in image",
                        enabled = fitToView || zoomFactor < 4f,
                    ) {
                        fitToView = false
                        zoomFactor = (zoomFactor + 0.25f).coerceAtMost(4f)
                    }
                }
                CompactActionButton(
                    label = if (showRawBase64) "Preview" else "Base64",
                    icon = if (showRawBase64) Icons.Rounded.Image else Icons.Rounded.Code,
                    active = showRawBase64,
                ) {
                    showRawBase64 = !showRawBase64
                }
                CompactActionButton("Copy Base64", Icons.Rounded.ContentCopy) {
                    onCopyBase64(base64)
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))

        if (showRawBase64) {
            SyntaxCodeViewer(
                text = base64,
                language = CodeLanguage.PLAIN,
                autoFormatJson = false,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            val checkLight = if (c.isDark) Color(0xFF1E2534) else Color(0xFFE2E8F0)
            val checkDark = if (c.isDark) Color(0xFF141925) else Color(0xFFF8FAFC)
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                // Checkerboard backdrop for transparent PNG/WebP previews
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val tile = 14.dp.toPx()
                    val cols = (size.width / tile).toInt() + 1
                    val rows = (size.height / tile).toInt() + 1
                    for (r in 0 until rows) {
                        for (col in 0 until cols) {
                            drawRect(
                                color = if ((r + col) % 2 == 0) checkLight else checkDark,
                                topLeft = Offset(col * tile, r * tile),
                                size = Size(tile, tile),
                            )
                        }
                    }
                }

                if (fitToView) {
                    Image(
                        bitmap = decoded.bitmap,
                        contentDescription = "${decoded.formatLabel} preview",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().padding(16.dp),
                    )
                } else {
                    val displayWidthDp = (decoded.width * zoomFactor).coerceAtLeast(16f).dp
                    val displayHeightDp = (decoded.height * zoomFactor).coerceAtLeast(16f).dp
                    Box(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .horizontalScroll(rememberScrollState())
                                .padding(16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            bitmap = decoded.bitmap,
                            contentDescription = "${decoded.formatLabel} preview",
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier.size(width = displayWidthDp, height = displayHeightDp),
                        )
                    }
                }
            }
        }
    }
}
