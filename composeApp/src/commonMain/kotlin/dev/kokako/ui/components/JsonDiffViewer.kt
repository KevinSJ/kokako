package dev.kokako.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kokako.model.FlowResponse
import dev.kokako.ui.theme.KokakoTheme

private enum class DiffLineKind { SAME, REMOVED, ADDED }

private data class SideBySideDiffRow(
    val leftLineNum: Int?,
    val leftText: String,
    val leftKind: DiffLineKind,
    val rightLineNum: Int?,
    val rightText: String,
    val rightKind: DiffLineKind,
)

@Composable
fun JsonDiffViewer(
    mockResponse: FlowResponse,
    realResponse: FlowResponse,
    modifier: Modifier = Modifier,
) {
    val c = KokakoTheme.colors
    val rows =
        remember(mockResponse.data, realResponse.data) {
            val leftLines = prettyPrintJsonIfValid(mockResponse.data).lines()
            val rightLines = prettyPrintJsonIfValid(realResponse.data).lines()
            buildDiffRows(leftLines, rightLines)
        }

    val diffCount = remember(rows) { rows.count { it.leftKind != DiffLineKind.SAME || it.rightKind != DiffLineKind.SAME } }

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(8.dp))
                .background(c.codeBackground)
                .border(1.dp, c.border, RoundedCornerShape(8.dp)),
    ) {
        // Header strip showing Mock vs Upstream status & diff summary
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(c.surface)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SourcePill("MOCK", c.mockBg, c.mockFg)
                StatusCodeBadge(mockResponse.code)
                Text("vs", color = c.textMuted, fontSize = 11.sp)
                SourcePill("REAL UPSTREAM", c.proxyBg, c.proxyFg)
                StatusCodeBadge(realResponse.code)
            }
            SourcePill(
                text = if (diffCount == 0) "Identical Bodies" else "$diffCount differing lines",
                bg = if (diffCount == 0) c.successSoft else c.diffBg,
                fg = if (diffCount == 0) c.success else c.diffFg,
            )
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))

        Row(modifier = Modifier.fillMaxWidth().background(c.surfaceElevated).padding(vertical = 4.dp)) {
            Text(
                "Mocked Response",
                color = c.mockFg,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
            )
            Box(Modifier.width(1.dp).height(16.dp).background(c.border))
            Text(
                "Live Upstream Response",
                color = c.proxyFg,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
            )
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))

        val vScroll = rememberScrollState()
        Column(modifier = Modifier.fillMaxSize().verticalScroll(vScroll).padding(vertical = 4.dp)) {
            for (row in rows) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    DiffCell(
                        lineNum = row.leftLineNum,
                        text = row.leftText,
                        bg =
                            when (row.leftKind) {
                                DiffLineKind.REMOVED -> c.diffRemovedBg
                                else -> Color.Transparent
                            },
                        marker = if (row.leftKind == DiffLineKind.REMOVED) "-" else " ",
                        markerColor = c.error,
                        modifier = Modifier.weight(1f),
                    )
                    Box(Modifier.width(1.dp).height(20.dp).background(c.border))
                    DiffCell(
                        lineNum = row.rightLineNum,
                        text = row.rightText,
                        bg =
                            when (row.rightKind) {
                                DiffLineKind.ADDED -> c.diffAddedBg
                                else -> Color.Transparent
                            },
                        marker = if (row.rightKind == DiffLineKind.ADDED) "+" else " ",
                        markerColor = c.success,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun DiffCell(
    lineNum: Int?,
    text: String,
    bg: Color,
    marker: String,
    markerColor: Color,
    modifier: Modifier = Modifier,
) {
    val c = KokakoTheme.colors
    Row(
        modifier =
            modifier
                .background(bg)
                .padding(horizontal = 8.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = lineNum?.toString()?.padStart(3) ?: "   ",
            color = c.textMuted.copy(alpha = 0.55f),
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = marker,
            color = markerColor,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = text,
            color = c.textPrimary,
            fontSize = 11.5.sp,
            lineHeight = 17.sp,
            fontFamily = FontFamily.Monospace,
        )
    }
}

private fun buildDiffRows(
    left: List<String>,
    right: List<String>,
): List<SideBySideDiffRow> {
    // Simple LCS-backed line alignment capped safely for huge payloads
    if (left.size > 600 || right.size > 600) {
        val max = maxOf(left.size, right.size)
        return (0 until max).map { i ->
            val l = left.getOrNull(i)
            val r = right.getOrNull(i)
            val same = l == r
            SideBySideDiffRow(
                leftLineNum = if (l != null) i + 1 else null,
                leftText = l.orEmpty(),
                leftKind = if (same || l == null) DiffLineKind.SAME else DiffLineKind.REMOVED,
                rightLineNum = if (r != null) i + 1 else null,
                rightText = r.orEmpty(),
                rightKind = if (same || r == null) DiffLineKind.SAME else DiffLineKind.ADDED,
            )
        }
    }

    val n = left.size
    val m = right.size
    val dp = Array(n + 1) { IntArray(m + 1) }
    for (i in n - 1 downTo 0) {
        for (j in m - 1 downTo 0) {
            dp[i][j] =
                if (left[i] == right[j]) {
                    dp[i + 1][j + 1] + 1
                } else {
                    maxOf(dp[i + 1][j], dp[i][j + 1])
                }
        }
    }

    val rows = mutableListOf<SideBySideDiffRow>()
    var i = 0
    var j = 0
    while (i < n || j < m) {
        when {
            i < n && j < m && left[i] == right[j] -> {
                rows += SideBySideDiffRow(i + 1, left[i], DiffLineKind.SAME, j + 1, right[j], DiffLineKind.SAME)
                i++
                j++
            }

            i < n && j < m && dp[i + 1][j] == dp[i][j + 1] -> {
                rows += SideBySideDiffRow(i + 1, left[i], DiffLineKind.REMOVED, j + 1, right[j], DiffLineKind.ADDED)
                i++
                j++
            }

            j < m && (i == n || dp[i][j + 1] >= dp[i + 1][j]) -> {
                rows += SideBySideDiffRow(null, "", DiffLineKind.SAME, j + 1, right[j], DiffLineKind.ADDED)
                j++
            }

            else -> {
                rows += SideBySideDiffRow(i + 1, left[i], DiffLineKind.REMOVED, null, "", DiffLineKind.SAME)
                i++
            }
        }
    }
    return rows
}
