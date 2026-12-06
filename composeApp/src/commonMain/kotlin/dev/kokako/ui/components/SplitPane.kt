package dev.kokako.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.kokako.ui.theme.KokakoTheme

/**
 * Draggable horizontal split pane tailored for desktop workbench layouts.
 */
@Composable
fun HorizontalSplitPane(
    leftContent: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    initialFraction: Float = 0.48f,
    minLeftDp: Dp = 240.dp,
    minRightDp: Dp = 280.dp,
    rightContent: @Composable () -> Unit,
) {
    var fraction by remember { mutableFloatStateOf(initialFraction) }
    val colors = KokakoTheme.colors
    val density = LocalDensity.current

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val totalWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val minLeftFrac = with(density) { minLeftDp.toPx() / totalWidthPx }.coerceIn(0.15f, 0.7f)
        val maxLeftFrac = (1f - with(density) { minRightDp.toPx() / totalWidthPx }).coerceIn(minLeftFrac, 0.85f)
        val clamped = fraction.coerceIn(minLeftFrac, maxLeftFrac)

        Row(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.weight(clamped).fillMaxHeight()) {
                leftContent()
            }

            val interaction = remember { MutableInteractionSource() }
            val hovered by interaction.collectIsHoveredAsState()

            Box(
                modifier =
                    Modifier
                        .width(6.dp)
                        .fillMaxHeight()
                        .hoverable(interaction)
                        .pointerHoverIcon(PointerIcon.Hand)
                        .pointerInput(totalWidthPx, minLeftFrac, maxLeftFrac) {
                            detectHorizontalDragGestures { change, dragAmount ->
                                change.consume()
                                val delta = dragAmount / totalWidthPx
                                fraction = (fraction + delta).coerceIn(minLeftFrac, maxLeftFrac)
                            }
                        }.background(if (hovered) colors.primary.copy(alpha = 0.35f) else colors.background),
            ) {
                Box(
                    modifier =
                        Modifier
                            .width(1.dp)
                            .fillMaxHeight()
                            .background(if (hovered) colors.primary else colors.border),
                )
            }

            Box(modifier = Modifier.weight(1f - clamped).fillMaxHeight()) {
                rightContent()
            }
        }
    }
}
