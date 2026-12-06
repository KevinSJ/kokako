package dev.kokako.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.kokako.ui.state.QrMatrixUi
import dev.kokako.ui.theme.KokakoTheme

@Composable
fun QrCodeCard(
    qr: QrMatrixUi,
    modifier: Modifier = Modifier,
    sizeDp: Dp = 180.dp,
) {
    val c = KokakoTheme.colors
    Box(
        modifier =
            modifier
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White)
                .border(1.dp, c.border, RoundedCornerShape(12.dp))
                .padding(10.dp),
    ) {
        Canvas(modifier = Modifier.size(sizeDp)) {
            val grid = qr.size
            if (grid <= 0 || qr.modules.size < grid * grid) return@Canvas
            val cell = size.width / grid.toFloat()
            val dark = Color(0xFF0F172A)
            for (y in 0 until grid) {
                for (x in 0 until grid) {
                    if (qr.modules[y * grid + x]) {
                        drawRect(
                            color = dark,
                            topLeft = Offset(x * cell, y * cell),
                            size = Size(cell + 0.4f, cell + 0.4f),
                        )
                    }
                }
            }
        }
    }
}
