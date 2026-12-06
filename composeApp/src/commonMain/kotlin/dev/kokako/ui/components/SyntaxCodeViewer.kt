package dev.kokako.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kokako.ui.theme.KokakoColors
import dev.kokako.ui.theme.KokakoTheme
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

enum class CodeLanguage {
    JSON,
    JAVASCRIPT,
    HEADERS,
    PLAIN,
}

private val prettyJson =
    Json {
        prettyPrint = true
        isLenient = true
    }

fun prettyPrintJsonIfValid(raw: String): String {
    val trimmed = raw.trim()
    if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) return raw
    return runCatching {
        val elem: JsonElement = prettyJson.parseToJsonElement(trimmed)
        prettyJson.encodeToString(JsonElement.serializer(), elem)
    }.getOrDefault(raw)
}

@Composable
fun SyntaxCodeViewer(
    text: String,
    modifier: Modifier = Modifier,
    language: CodeLanguage = CodeLanguage.JSON,
    autoFormatJson: Boolean = true,
    onCopy: ((String) -> Unit)? = null,
) {
    val c = KokakoTheme.colors
    val displayText =
        remember(text, language, autoFormatJson) {
            if (language == CodeLanguage.JSON && autoFormatJson) prettyPrintJsonIfValid(text) else text
        }
    val highlighted =
        remember(displayText, language, c) {
            highlightCode(displayText, language, c)
        }
    val lineCount = remember(displayText) { displayText.count { it == '\n' } + 1 }

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(8.dp))
                .background(c.codeBackground)
                .border(1.dp, c.border, RoundedCornerShape(8.dp)),
    ) {
        if (onCopy != null) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .background(c.surface)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${language.name}  •  $lineCount lines",
                    color = c.textMuted,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                )
                CompactActionButton("Copy", Icons.Rounded.ContentCopy) {
                    onCopy(displayText)
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
        }

        val vScroll = rememberScrollState()
        val hScroll = rememberScrollState()
        Row(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(vScroll)
                    .padding(vertical = 8.dp),
        ) {
            // Line numbers gutter
            Column(
                modifier = Modifier.padding(horizontal = 10.dp),
                horizontalAlignment = Alignment.End,
            ) {
                for (ln in 1..lineCount) {
                    Text(
                        text = ln.toString(),
                        color = c.textMuted.copy(alpha = 0.55f),
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .horizontalScroll(hScroll)
                        .padding(end = 12.dp),
            ) {
                SelectionContainer {
                    Text(
                        text = highlighted,
                        style =
                            TextStyle(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                color = c.textPrimary,
                            ),
                    )
                }
            }
        }
    }
}

@Composable
fun SyntaxCodeEditor(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    language: CodeLanguage = CodeLanguage.JSON,
    showFormatButton: Boolean = true,
) {
    val c = KokakoTheme.colors
    val vScroll = rememberScrollState()
    val hScroll = rememberScrollState()
    val lines = remember(value) { value.count { it == '\n' } + 1 }

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(8.dp))
                .background(c.codeBackground)
                .border(1.dp, c.border, RoundedCornerShape(8.dp)),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(c.surface)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${language.name}  •  $lines lines",
                color = c.textMuted,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
            )
            if (showFormatButton && language == CodeLanguage.JSON) {
                CompactActionButton("Format JSON", Icons.Rounded.AutoFixHigh) {
                    onValueChange(prettyPrintJsonIfValid(value))
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))

        Row(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(vScroll)
                    .padding(vertical = 8.dp),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 10.dp),
                horizontalAlignment = Alignment.End,
            ) {
                for (ln in 1..lines) {
                    Text(
                        text = ln.toString(),
                        color = c.textMuted.copy(alpha = 0.5f),
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
            val editorVisual =
                remember(language, c) {
                    VisualTransformation { text ->
                        TransformedText(highlightCode(text.text, language, c), OffsetMapping.Identity)
                    }
                }
            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .horizontalScroll(hScroll)
                        .padding(end = 12.dp),
            ) {
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    textStyle =
                        TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = c.textPrimary,
                        ),
                    visualTransformation = editorVisual,
                    cursorBrush = SolidColor(c.primary),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

private fun highlightCode(
    source: String,
    lang: CodeLanguage,
    c: KokakoColors,
): AnnotatedString {
    if (source.length > 100_000) return AnnotatedString(source)
    return when (lang) {
        CodeLanguage.JSON -> highlightJson(source, c)
        CodeLanguage.JAVASCRIPT -> highlightJs(source, c)
        CodeLanguage.HEADERS -> highlightHeaders(source, c)
        CodeLanguage.PLAIN -> AnnotatedString(source)
    }
}

private fun highlightJson(
    text: String,
    c: KokakoColors,
): AnnotatedString =
    buildAnnotatedString {
        append(text)
        val keyRegex = Regex("\"([^\"\\\\]|\\\\.)*\"(?=\\s*:)")
        val stringRegex = Regex(":\\s*(\"([^\"\\\\]|\\\\.)*\")")
        val arrayStringRegex = Regex("""(?<=[\[,]\s{0,16})("([^"\\]|\\.)*")""")
        val numberRegex = Regex("""(?<=[:\[,\s])(-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?)(?=[,\]\}\s]|$)""")
        val boolRegex = Regex("""\b(true|false|null)\b""")

        for (m in stringRegex.findAll(text)) {
            val g = m.groups[1] ?: continue
            addStyle(SpanStyle(color = c.codeString), g.range.first, g.range.last + 1)
        }
        for (m in arrayStringRegex.findAll(text)) {
            val g = m.groups[1] ?: continue
            addStyle(SpanStyle(color = c.codeString), g.range.first, g.range.last + 1)
        }
        for (m in keyRegex.findAll(text)) {
            addStyle(SpanStyle(color = c.codeKey, fontWeight = FontWeight.Medium), m.range.first, m.range.last + 1)
        }
        for (m in numberRegex.findAll(text)) {
            addStyle(SpanStyle(color = c.codeNumber), m.range.first, m.range.last + 1)
        }
        for (m in boolRegex.findAll(text)) {
            addStyle(SpanStyle(color = c.codeBoolean, fontWeight = FontWeight.SemiBold), m.range.first, m.range.last + 1)
        }
    }

private fun highlightJs(
    text: String,
    c: KokakoColors,
): AnnotatedString =
    buildAnnotatedString {
        append(text)
        val kwRegex = Regex("""\b(function|var|let|const|if|else|return|for|while|true|false|null|new|typeof)\b""")
        val fnApiRegex =
            Regex("""\b(onRequest|onRequestUpstream|onResponseUpstream|onResponse|onEvent|encoder|decoder|killFlow|issue|log)\b""")
        val strRegex = Regex("""("([^"\\]|\\.)*"|'([^'\\]|\\.)*')""")
        val commentRegex = Regex("""//.*""", RegexOption.MULTILINE)

        for (m in kwRegex.findAll(text)) {
            addStyle(SpanStyle(color = c.codeBoolean, fontWeight = FontWeight.SemiBold), m.range.first, m.range.last + 1)
        }
        for (m in fnApiRegex.findAll(text)) {
            addStyle(SpanStyle(color = c.codeKey, fontWeight = FontWeight.SemiBold), m.range.first, m.range.last + 1)
        }
        for (m in strRegex.findAll(text)) {
            addStyle(SpanStyle(color = c.codeString), m.range.first, m.range.last + 1)
        }
        for (m in commentRegex.findAll(text)) {
            addStyle(SpanStyle(color = c.codeComment), m.range.first, m.range.last + 1)
        }
    }

private fun highlightHeaders(
    text: String,
    c: KokakoColors,
): AnnotatedString =
    buildAnnotatedString {
        append(text)
        var offset = 0
        for (line in text.split('\n')) {
            val colon = line.indexOf(':')
            if (colon > 0) {
                addStyle(SpanStyle(color = c.codeKey, fontWeight = FontWeight.Medium), offset, offset + colon + 1)
                addStyle(SpanStyle(color = c.codeString), offset + colon + 1, offset + line.length)
            }
            offset += line.length + 1
        }
    }
