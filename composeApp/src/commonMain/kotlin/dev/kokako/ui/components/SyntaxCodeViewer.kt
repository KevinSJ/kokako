package dev.kokako.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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

enum class CodeLanguage(
    val displayName: String,
) {
    JSON("JSON"),
    XML("XML"),
    HTML("HTML"),
    JAVASCRIPT("JavaScript"),
    CSS("CSS"),
    YAML("YAML"),
    SQL("SQL"),
    FORM("Form"),
    HEADERS("Headers"),
    PLAIN("Plain"),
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

/**
 * Stack-safe, lightweight XML/HTML formatter for compact or single-line payloads.
 */
fun prettyPrintXmlIfValid(raw: String): String {
    val trimmed = raw.trim()
    if (!trimmed.startsWith("<") || !trimmed.endsWith(">")) return raw
    if (trimmed.contains('\n') && trimmed.length > 200) return raw
    if (trimmed.length > 100_000) return raw

    val out = StringBuilder(trimmed.length + 64)
    var indent = 0
    var i = 0
    val n = trimmed.length

    fun appendIndent(level: Int) {
        repeat(level.coerceAtLeast(0)) { out.append("  ") }
    }

    while (i < n) {
        if (trimmed[i] == '<') {
            val end =
                when {
                    trimmed.startsWith("<!--", i) -> {
                        val close = trimmed.indexOf("-->", i + 4)
                        if (close < 0) n else close + 3
                    }

                    trimmed.startsWith("<![CDATA[", i) -> {
                        val close = trimmed.indexOf("]]>", i + 9)
                        if (close < 0) n else close + 3
                    }

                    else -> {
                        val close = trimmed.indexOf('>', i + 1)
                        if (close < 0) n else close + 1
                    }
                }
            val token = trimmed.substring(i, end)
            val isClosing = token.startsWith("</")
            val isSelfClosing = token.endsWith("/>") || token.startsWith("<?") || token.startsWith("<!")

            if (isClosing) indent = (indent - 1).coerceAtLeast(0)
            if (out.isNotEmpty() && out.last() != '\n') out.append('\n')
            appendIndent(indent)
            out.append(token)
            if (!isClosing && !isSelfClosing) {
                // Keep short inline text like <tag>value</tag> on one line
                val nextLt = trimmed.indexOf('<', end)
                if (nextLt > end && nextLt < n && trimmed.startsWith("</", nextLt)) {
                    val innerText = trimmed.substring(end, nextLt).trim()
                    val closeEnd = trimmed.indexOf('>', nextLt)
                    if (closeEnd > nextLt && innerText.length <= 80 && !innerText.contains('\n')) {
                        out.append(innerText)
                        out.append(trimmed.substring(nextLt, closeEnd + 1))
                        i = closeEnd + 1
                        continue
                    }
                }
                indent++
            }
            i = end
        } else {
            val nextLt = trimmed.indexOf('<', i).let { if (it < 0) n else it }
            val textChunk = trimmed.substring(i, nextLt).trim()
            if (textChunk.isNotEmpty()) {
                if (out.isNotEmpty() && out.last() != '\n') out.append('\n')
                appendIndent(indent)
                out.append(textChunk)
            }
            i = nextLt
        }
    }
    return out.toString()
}

fun formatFormPayload(raw: String): String {
    val trimmed = raw.trim()
    if (!trimmed.contains('=')) return raw
    return trimmed
        .split('&')
        .filter { it.isNotEmpty() }
        .joinToString("\n")
}

fun formatCodeIfSupported(
    raw: String,
    language: CodeLanguage,
): String =
    when (language) {
        CodeLanguage.JSON -> prettyPrintJsonIfValid(raw)
        CodeLanguage.XML, CodeLanguage.HTML -> prettyPrintXmlIfValid(raw)
        CodeLanguage.FORM -> formatFormPayload(raw)
        else -> raw
    }

fun detectCodeLanguage(
    contentType: String?,
    body: String,
    url: String = "",
): CodeLanguage {
    val ct =
        contentType
            ?.substringBefore(';')
            ?.trim()
            ?.lowercase()
            .orEmpty()
    when {
        ct.contains("json") -> return CodeLanguage.JSON
        ct.contains("html") || ct.contains("xhtml") -> return CodeLanguage.HTML
        ct.contains("xml") || ct.contains("svg") -> return CodeLanguage.XML
        ct.contains("javascript") || ct.contains("ecmascript") || ct.contains("typescript") -> return CodeLanguage.JAVASCRIPT
        ct.contains("css") -> return CodeLanguage.CSS
        ct.contains("yaml") || ct.contains("yml") -> return CodeLanguage.YAML
        ct.contains("sql") -> return CodeLanguage.SQL
        ct.contains("x-www-form-urlencoded") -> return CodeLanguage.FORM
    }

    val cleanPath = url.substringBefore('?').substringBefore('#').lowercase()
    when {
        cleanPath.endsWith(".json") -> return CodeLanguage.JSON
        cleanPath.endsWith(".html") || cleanPath.endsWith(".htm") -> return CodeLanguage.HTML
        cleanPath.endsWith(".xml") || cleanPath.endsWith(".svg") || cleanPath.endsWith(".plist") -> return CodeLanguage.XML
        cleanPath.endsWith(".js") || cleanPath.endsWith(".mjs") || cleanPath.endsWith(".ts") -> return CodeLanguage.JAVASCRIPT
        cleanPath.endsWith(".css") -> return CodeLanguage.CSS
        cleanPath.endsWith(".yaml") || cleanPath.endsWith(".yml") -> return CodeLanguage.YAML
        cleanPath.endsWith(".sql") -> return CodeLanguage.SQL
    }

    val trimmed = body.trim()
    if (trimmed.isEmpty()) return CodeLanguage.PLAIN
    if ((trimmed.startsWith("{") && trimmed.endsWith("}")) || (trimmed.startsWith("[") && trimmed.endsWith("]"))) {
        return CodeLanguage.JSON
    }
    val lowerStart = trimmed.take(64).lowercase()
    if (
        lowerStart.startsWith("<!doctype html") ||
        lowerStart.startsWith("<html") ||
        lowerStart.startsWith("<head") ||
        lowerStart.startsWith("<body") ||
        lowerStart.startsWith("<div")
    ) {
        return CodeLanguage.HTML
    }
    if (lowerStart.startsWith("<?xml") || lowerStart.startsWith("<svg")) {
        return CodeLanguage.XML
    }
    if (trimmed.startsWith("<") && trimmed.endsWith(">") && trimmed.length >= 4 && trimmed[1].isLetter()) {
        return CodeLanguage.XML
    }
    if (
        !trimmed.contains('\n') &&
        !trimmed.contains(' ') &&
        trimmed.contains('=') &&
        trimmed.contains('&')
    ) {
        return CodeLanguage.FORM
    }
    return CodeLanguage.PLAIN
}

@Composable
fun SyntaxCodeViewer(
    text: String,
    modifier: Modifier = Modifier,
    language: CodeLanguage = CodeLanguage.JSON,
    autoFormatJson: Boolean = true,
    allowLanguageSwitch: Boolean = false,
    onCopy: ((String) -> Unit)? = null,
) {
    val c = KokakoTheme.colors
    var activeLang by remember(language, text) { mutableStateOf(language) }
    var prettyFormat by remember(language, autoFormatJson) { mutableStateOf(autoFormatJson) }
    var showLangMenu by remember { mutableStateOf(false) }

    val canFormat = activeLang in setOf(CodeLanguage.JSON, CodeLanguage.XML, CodeLanguage.HTML, CodeLanguage.FORM)
    val displayText =
        remember(text, activeLang, prettyFormat) {
            if (prettyFormat && canFormat) formatCodeIfSupported(text, activeLang) else text
        }
    val highlighted =
        remember(displayText, activeLang, c) {
            highlightCode(displayText, activeLang, c)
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
        if (onCopy != null || allowLanguageSwitch) {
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
                    if (allowLanguageSwitch) {
                        Box {
                            Box(
                                modifier =
                                    Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(c.primarySoft)
                                        .border(1.dp, c.primary.copy(alpha = 0.45f), RoundedCornerShape(5.dp))
                                        .clickable { showLangMenu = true }
                                        .padding(horizontal = 7.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = "${activeLang.displayName} ▾",
                                    color = c.primary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = FontFamily.Monospace,
                                )
                            }
                            DropdownMenu(
                                expanded = showLangMenu,
                                onDismissRequest = { showLangMenu = false },
                                modifier = Modifier.background(c.surfaceElevated),
                            ) {
                                CodeLanguage.entries
                                    .filterNot { it == CodeLanguage.HEADERS }
                                    .forEach { option ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = option.displayName,
                                                    color = if (option == activeLang) c.primary else c.textPrimary,
                                                    fontSize = 12.sp,
                                                    fontWeight = if (option == activeLang) FontWeight.SemiBold else FontWeight.Normal,
                                                )
                                            },
                                            onClick = {
                                                activeLang = option
                                                showLangMenu = false
                                            },
                                        )
                                    }
                            }
                        }
                        Text(
                            text = "$lineCount lines",
                            color = c.textMuted,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                        )
                    } else {
                        Text(
                            text = "${activeLang.displayName}  •  $lineCount lines",
                            color = c.textMuted,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (allowLanguageSwitch && canFormat) {
                        CompactActionButton(
                            label = if (prettyFormat) "Pretty" else "Raw",
                            icon = Icons.Rounded.AutoFixHigh,
                            active = prettyFormat,
                        ) {
                            prettyFormat = !prettyFormat
                        }
                    }
                    if (onCopy != null) {
                        CompactActionButton("Copy", Icons.Rounded.ContentCopy) {
                            onCopy(displayText)
                        }
                    }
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
                text = "${language.displayName}  •  $lines lines",
                color = c.textMuted,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
            )
            if (showFormatButton && language in setOf(CodeLanguage.JSON, CodeLanguage.XML, CodeLanguage.HTML)) {
                CompactActionButton("Format ${language.displayName}", Icons.Rounded.AutoFixHigh) {
                    onValueChange(formatCodeIfSupported(value, language))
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

internal fun highlightCode(
    source: String,
    lang: CodeLanguage,
    c: KokakoColors,
): AnnotatedString {
    if (source.length > 100_000) return AnnotatedString(source)
    // Highlighting is purely cosmetic: never let it take down the UI (falls back to plain text).
    return runCatching {
        when (lang) {
            CodeLanguage.JSON -> highlightJson(source, c)
            CodeLanguage.XML, CodeLanguage.HTML -> highlightMarkup(source, c)
            CodeLanguage.JAVASCRIPT -> highlightJs(source, c)
            CodeLanguage.CSS -> highlightCss(source, c)
            CodeLanguage.YAML -> highlightYaml(source, c)
            CodeLanguage.SQL -> highlightSql(source, c)
            CodeLanguage.FORM -> highlightForm(source, c)
            CodeLanguage.HEADERS -> highlightHeaders(source, c)
            CodeLanguage.PLAIN -> AnnotatedString(source)
        }
    }.getOrElse { AnnotatedString(source) }
}

/**
 * Returns the index just past the closing [quote] of a string literal starting at [start]
 * (which must point at the opening quote), honoring backslash escapes. Unterminated strings
 * end at [stopAtNewline] line breaks (JS) or end of text.
 *
 * Implemented as a plain loop on purpose: regexes like `"([^"\\]|\\.)*"` recurse once per
 * character in java.util.regex and throw StackOverflowError on long values (e.g. response bodies).
 */
private fun scanStringLiteral(
    text: String,
    start: Int,
    quote: Char,
    stopAtNewline: Boolean,
): Int {
    var i = start + 1
    while (i < text.length) {
        val ch = text[i]
        when {
            ch == '\\' -> i += 2
            ch == quote -> return i + 1
            stopAtNewline && ch == '\n' -> return i
            else -> i++
        }
    }
    return text.length
}

private fun highlightJson(
    text: String,
    c: KokakoColors,
): AnnotatedString =
    buildAnnotatedString {
        append(text)
        val keyStyle = SpanStyle(color = c.codeKey, fontWeight = FontWeight.Medium)
        val stringStyle = SpanStyle(color = c.codeString)
        val numberStyle = SpanStyle(color = c.codeNumber)
        val boolStyle = SpanStyle(color = c.codeBoolean, fontWeight = FontWeight.SemiBold)

        var i = 0
        val n = text.length
        while (i < n) {
            val ch = text[i]
            when {
                ch == '"' -> {
                    val end = scanStringLiteral(text, i, '"', stopAtNewline = false)
                    var j = end
                    while (j < n && text[j].isWhitespace()) j++
                    addStyle(if (j < n && text[j] == ':') keyStyle else stringStyle, i, end)
                    i = end
                }

                ch == '-' || ch.isDigit() -> {
                    val prev = if (i > 0) text[i - 1] else ' '
                    var j = i + 1
                    while (j < n && (text[j].isLetterOrDigit() || text[j] in ".+-")) j++
                    val isNumberToken = (prev in ":[," || prev.isWhitespace()) && text.substring(i, j).let { JSON_NUMBER.matches(it) }
                    if (isNumberToken) addStyle(numberStyle, i, j)
                    i = j
                }

                ch.isLetter() -> {
                    var j = i + 1
                    while (j < n && text[j].isLetterOrDigit()) j++
                    when (text.substring(i, j)) {
                        "true", "false", "null" -> addStyle(boolStyle, i, j)
                    }
                    i = j
                }

                else -> {
                    i++
                }
            }
        }
    }

private fun highlightMarkup(
    text: String,
    c: KokakoColors,
): AnnotatedString =
    buildAnnotatedString {
        append(text)
        val tagStyle = SpanStyle(color = c.codeKey, fontWeight = FontWeight.SemiBold)
        val attrNameStyle = SpanStyle(color = c.codeBoolean)
        val attrValStyle = SpanStyle(color = c.codeString)
        val punctStyle = SpanStyle(color = c.codePunctuation)
        val commentStyle = SpanStyle(color = c.codeComment)
        val declStyle = SpanStyle(color = c.codeBoolean, fontWeight = FontWeight.SemiBold)
        val entityStyle = SpanStyle(color = c.codeNumber)

        var i = 0
        val n = text.length
        while (i < n) {
            when {
                text.startsWith("<!--", i) -> {
                    val end = text.indexOf("-->", i + 4).let { if (it < 0) n else it + 3 }
                    addStyle(commentStyle, i, end)
                    i = end
                }

                text.startsWith("<![CDATA[", i) -> {
                    val end = text.indexOf("]]>", i + 9).let { if (it < 0) n else it + 3 }
                    addStyle(attrValStyle, i, end)
                    i = end
                }

                text.startsWith("<?", i) -> {
                    val end = text.indexOf("?>", i + 2).let { if (it < 0) n else it + 2 }
                    addStyle(declStyle, i, end)
                    i = end
                }

                text.startsWith("<!", i) -> {
                    val end = text.indexOf('>', i + 2).let { if (it < 0) n else it + 1 }
                    addStyle(declStyle, i, end)
                    i = end
                }

                text[i] == '<' -> {
                    var j = i + 1
                    if (j < n && text[j] == '/') j++
                    addStyle(punctStyle, i, j)
                    val nameStart = j
                    while (j < n && (text[j].isLetterOrDigit() || text[j] in ":-_.")) j++
                    if (j > nameStart) {
                        addStyle(tagStyle, nameStart, j)
                    }
                    // Scan attributes until '>'
                    while (j < n && text[j] != '>') {
                        when {
                            text[j].isWhitespace() -> {
                                j++
                            }

                            text[j] == '/' -> {
                                addStyle(punctStyle, j, j + 1)
                                j++
                            }

                            text[j] == '"' || text[j] == '\'' -> {
                                val quoteEnd = scanStringLiteral(text, j, text[j], stopAtNewline = false)
                                addStyle(attrValStyle, j, quoteEnd)
                                j = quoteEnd
                            }

                            text[j] == '=' -> {
                                addStyle(punctStyle, j, j + 1)
                                j++
                            }

                            else -> {
                                val attrStart = j
                                while (j < n && !text[j].isWhitespace() && text[j] !in "=>/\"'") j++
                                if (j > attrStart) {
                                    addStyle(attrNameStyle, attrStart, j)
                                } else {
                                    j++
                                }
                            }
                        }
                    }
                    if (j < n && text[j] == '>') {
                        addStyle(punctStyle, j, j + 1)
                        j++
                    }
                    i = j
                }

                text[i] == '&' -> {
                    var j = i + 1
                    while (j < n && j - i <= 12 && (text[j].isLetterOrDigit() || text[j] == '#')) j++
                    if (j < n && text[j] == ';' && j > i + 1) {
                        addStyle(entityStyle, i, j + 1)
                        i = j + 1
                    } else {
                        i++
                    }
                }

                else -> {
                    i++
                }
            }
        }
    }

private val JSON_NUMBER = Regex("""-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?""")

private val JS_KEYWORDS =
    setOf(
        "function",
        "var",
        "let",
        "const",
        "if",
        "else",
        "return",
        "for",
        "while",
        "true",
        "false",
        "null",
        "undefined",
        "new",
        "typeof",
        "async",
        "await",
        "try",
        "catch",
        "throw",
        "class",
        "import",
        "export",
        "from",
    )
private val JS_API =
    setOf("onRequest", "onRequestUpstream", "onResponseUpstream", "onResponse", "onEvent", "encoder", "decoder", "killFlow", "issue", "log")

private fun highlightJs(
    text: String,
    c: KokakoColors,
): AnnotatedString =
    buildAnnotatedString {
        append(text)
        val kwStyle = SpanStyle(color = c.codeBoolean, fontWeight = FontWeight.SemiBold)
        val apiStyle = SpanStyle(color = c.codeKey, fontWeight = FontWeight.SemiBold)
        val stringStyle = SpanStyle(color = c.codeString)
        val numberStyle = SpanStyle(color = c.codeNumber)
        val commentStyle = SpanStyle(color = c.codeComment)

        var i = 0
        val n = text.length
        while (i < n) {
            val ch = text[i]
            when {
                ch == '/' && i + 1 < n && text[i + 1] == '/' -> {
                    val end = text.indexOf('\n', i).let { if (it < 0) n else it }
                    addStyle(commentStyle, i, end)
                    i = end
                }

                ch == '/' && i + 1 < n && text[i + 1] == '*' -> {
                    val end = text.indexOf("*/", i + 2).let { if (it < 0) n else it + 2 }
                    addStyle(commentStyle, i, end)
                    i = end
                }

                ch == '"' || ch == '\'' || ch == '`' -> {
                    val end = scanStringLiteral(text, i, ch, stopAtNewline = ch != '`')
                    addStyle(stringStyle, i, end)
                    i = end
                }

                ch.isDigit() -> {
                    var j = i + 1
                    while (j < n && (text[j].isLetterOrDigit() || text[j] == '.')) j++
                    addStyle(numberStyle, i, j)
                    i = j
                }

                ch.isLetter() || ch == '_' || ch == '$' -> {
                    var j = i + 1
                    while (j < n && (text[j].isLetterOrDigit() || text[j] == '_' || text[j] == '$')) j++
                    val word = text.substring(i, j)
                    when (word) {
                        in JS_KEYWORDS -> addStyle(kwStyle, i, j)
                        in JS_API -> addStyle(apiStyle, i, j)
                    }
                    i = j
                }

                else -> {
                    i++
                }
            }
        }
    }

private fun highlightCss(
    text: String,
    c: KokakoColors,
): AnnotatedString =
    buildAnnotatedString {
        append(text)
        val commentStyle = SpanStyle(color = c.codeComment)
        val atRuleStyle = SpanStyle(color = c.codeBoolean, fontWeight = FontWeight.SemiBold)
        val propStyle = SpanStyle(color = c.codeKey, fontWeight = FontWeight.Medium)
        val selectorStyle = SpanStyle(color = c.codeKey, fontWeight = FontWeight.SemiBold)
        val stringStyle = SpanStyle(color = c.codeString)
        val numberStyle = SpanStyle(color = c.codeNumber)

        var i = 0
        var braceDepth = 0
        val n = text.length
        while (i < n) {
            val ch = text[i]
            when {
                ch == '/' && i + 1 < n && text[i + 1] == '*' -> {
                    val end = text.indexOf("*/", i + 2).let { if (it < 0) n else it + 2 }
                    addStyle(commentStyle, i, end)
                    i = end
                }

                ch == '"' || ch == '\'' -> {
                    val end = scanStringLiteral(text, i, ch, stopAtNewline = true)
                    addStyle(stringStyle, i, end)
                    i = end
                }

                ch == '{' -> {
                    braceDepth++
                    i++
                }

                ch == '}' -> {
                    braceDepth = (braceDepth - 1).coerceAtLeast(0)
                    i++
                }

                ch == '@' -> {
                    var j = i + 1
                    while (j < n && (text[j].isLetterOrDigit() || text[j] == '-')) j++
                    addStyle(atRuleStyle, i, j)
                    i = j
                }

                ch == '#' && braceDepth > 0 -> {
                    var j = i + 1
                    while (j < n && text[j] in "0123456789abcdefABCDEF") j++
                    if (j > i + 1) addStyle(numberStyle, i, j)
                    i = j
                }

                (ch == '.' || ch == '#') && braceDepth == 0 -> {
                    var j = i + 1
                    while (j < n && (text[j].isLetterOrDigit() || text[j] in "-_")) j++
                    if (j > i + 1) addStyle(selectorStyle, i, j)
                    i = j
                }

                ch.isDigit() -> {
                    var j = i + 1
                    while (j < n && (text[j].isLetterOrDigit() || text[j] in ".%")) j++
                    addStyle(numberStyle, i, j)
                    i = j
                }

                braceDepth > 0 && (ch.isLetter() || ch == '-') -> {
                    var j = i + 1
                    while (j < n && (text[j].isLetterOrDigit() || text[j] == '-')) j++
                    var k = j
                    while (k < n && text[k] == ' ') k++
                    if (k < n && text[k] == ':') {
                        addStyle(propStyle, i, j)
                    }
                    i = j
                }

                else -> {
                    i++
                }
            }
        }
    }

private fun highlightYaml(
    text: String,
    c: KokakoColors,
): AnnotatedString =
    buildAnnotatedString {
        append(text)
        val commentStyle = SpanStyle(color = c.codeComment)
        val keyStyle = SpanStyle(color = c.codeKey, fontWeight = FontWeight.Medium)
        val stringStyle = SpanStyle(color = c.codeString)
        val numberStyle = SpanStyle(color = c.codeNumber)
        val boolStyle = SpanStyle(color = c.codeBoolean, fontWeight = FontWeight.SemiBold)

        var offset = 0
        for (line in text.split('\n')) {
            val trimmed = line.trimStart()
            val lead = line.length - trimmed.length
            if (trimmed.startsWith("#")) {
                addStyle(commentStyle, offset + lead, offset + line.length)
            } else {
                val colon = line.indexOf(':')
                if (colon > lead && (colon + 1 == line.length || line[colon + 1].isWhitespace())) {
                    val keyStart = if (trimmed.startsWith("- ")) lead + 2 else lead
                    if (colon > keyStart) {
                        addStyle(keyStyle, offset + keyStart, offset + colon)
                    }
                    val valPart = line.substring(colon + 1)
                    val valTrim = valPart.trim()
                    if (valTrim.isNotEmpty()) {
                        val valStart = offset + colon + 1 + valPart.indexOf(valTrim)
                        val valEnd = valStart + valTrim.length
                        when {
                            valTrim.startsWith("#") -> addStyle(commentStyle, valStart, valEnd)
                            valTrim.startsWith("\"") || valTrim.startsWith("'") -> addStyle(stringStyle, valStart, valEnd)
                            valTrim.lowercase() in setOf("true", "false", "null", "~", "yes", "no") -> addStyle(boolStyle, valStart, valEnd)
                            JSON_NUMBER.matches(valTrim) -> addStyle(numberStyle, valStart, valEnd)
                            else -> addStyle(stringStyle, valStart, valEnd)
                        }
                    }
                }
            }
            offset += line.length + 1
        }
    }

private val SQL_KEYWORDS =
    setOf(
        "SELECT",
        "FROM",
        "WHERE",
        "JOIN",
        "LEFT",
        "RIGHT",
        "INNER",
        "OUTER",
        "ON",
        "AS",
        "AND",
        "OR",
        "NOT",
        "IN",
        "IS",
        "NULL",
        "INSERT",
        "INTO",
        "VALUES",
        "UPDATE",
        "SET",
        "DELETE",
        "CREATE",
        "TABLE",
        "DROP",
        "ALTER",
        "ORDER",
        "GROUP",
        "BY",
        "LIMIT",
        "OFFSET",
        "HAVING",
        "DISTINCT",
        "UNION",
    )

private fun highlightSql(
    text: String,
    c: KokakoColors,
): AnnotatedString =
    buildAnnotatedString {
        append(text)
        val kwStyle = SpanStyle(color = c.codeBoolean, fontWeight = FontWeight.SemiBold)
        val stringStyle = SpanStyle(color = c.codeString)
        val numberStyle = SpanStyle(color = c.codeNumber)
        val commentStyle = SpanStyle(color = c.codeComment)

        var i = 0
        val n = text.length
        while (i < n) {
            val ch = text[i]
            when {
                ch == '-' && i + 1 < n && text[i + 1] == '-' -> {
                    val end = text.indexOf('\n', i).let { if (it < 0) n else it }
                    addStyle(commentStyle, i, end)
                    i = end
                }

                ch == '/' && i + 1 < n && text[i + 1] == '*' -> {
                    val end = text.indexOf("*/", i + 2).let { if (it < 0) n else it + 2 }
                    addStyle(commentStyle, i, end)
                    i = end
                }

                ch == '\'' -> {
                    val end = scanStringLiteral(text, i, '\'', stopAtNewline = false)
                    addStyle(stringStyle, i, end)
                    i = end
                }

                ch.isDigit() -> {
                    var j = i + 1
                    while (j < n && (text[j].isDigit() || text[j] == '.')) j++
                    addStyle(numberStyle, i, j)
                    i = j
                }

                ch.isLetter() || ch == '_' -> {
                    var j = i + 1
                    while (j < n && (text[j].isLetterOrDigit() || text[j] == '_')) j++
                    if (text.substring(i, j).uppercase() in SQL_KEYWORDS) {
                        addStyle(kwStyle, i, j)
                    }
                    i = j
                }

                else -> {
                    i++
                }
            }
        }
    }

private fun highlightForm(
    text: String,
    c: KokakoColors,
): AnnotatedString =
    buildAnnotatedString {
        append(text)
        val keyStyle = SpanStyle(color = c.codeKey, fontWeight = FontWeight.Medium)
        val valueStyle = SpanStyle(color = c.codeString)
        val punctStyle = SpanStyle(color = c.codePunctuation)

        var i = 0
        val n = text.length
        while (i < n) {
            val segEnd =
                text.indexOfAny(charArrayOf('&', '\n'), i).let { if (it < 0) n else it }
            val eq = text.indexOf('=', i)
            if (eq in i until segEnd) {
                addStyle(keyStyle, i, eq)
                addStyle(punctStyle, eq, eq + 1)
                if (eq + 1 < segEnd) addStyle(valueStyle, eq + 1, segEnd)
            } else if (segEnd > i) {
                addStyle(keyStyle, i, segEnd)
            }
            if (segEnd < n && text[segEnd] == '&') {
                addStyle(punctStyle, segEnd, segEnd + 1)
            }
            i = segEnd + 1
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
