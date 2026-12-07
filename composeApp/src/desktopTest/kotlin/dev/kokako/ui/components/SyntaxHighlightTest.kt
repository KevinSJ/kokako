package dev.kokako.ui.components

import androidx.compose.ui.text.AnnotatedString
import dev.kokako.ui.theme.ObsidianDarkColors
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.Base64
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SyntaxHighlightTest {
    private val c = ObsidianDarkColors

    /** Runs on a small stack (like a constrained UI thread) and returns any thrown error. */
    private fun runOnSmallStack(block: () -> Unit): Throwable? {
        var err: Throwable? = null
        val t =
            Thread(null, {
                try {
                    block()
                } catch (e: Throwable) {
                    err = e
                }
            }, "small-stack", 512L * 1024)
        t.start()
        t.join()
        return err
    }

    private fun AnnotatedString.colorOf(token: String): Any? {
        val start = text.indexOf(token)
        return spanStyles.firstOrNull { it.start == start && it.end == start + token.length }?.item?.color
    }

    @Test
    fun longStringValuesDoNotOverflowStack() {
        // Regression: regex-based highlighting threw StackOverflowError (shown as "Unknown error")
        // when selecting events whose JSON contained long strings such as response bodies.
        val body = "<div class=\\\"row\\\">hello world</div>".repeat(1500)
        val json = """{"response":{"code":200,"data":"$body"},"items":["${"a".repeat(8000)}",1,true,null]}"""
        assertNull(runOnSmallStack { highlightJson(prettyPrintJsonIfValid(json)) })
        assertNull(runOnSmallStack { highlightCode("const s = \"${"x".repeat(20000)}\";", CodeLanguage.JAVASCRIPT, c) })
        val hugeHtml = "<html><body>${"<div class=\"item\" data-x=\"${"a".repeat(200)}\">hi</div>".repeat(200)}</body></html>"
        assertNull(runOnSmallStack { highlightCode(prettyPrintXmlIfValid(hugeHtml), CodeLanguage.HTML, c) })
    }

    private fun highlightJson(text: String) = highlightCode(text, CodeLanguage.JSON, c)

    @Test
    fun jsonTokensAreColored() {
        val out = highlightJson("""{"key": "va\"lue", "n": -1.5e3, "arr": ["s", 2], "b": true, "z": null}""")
        assertEquals(c.codeKey, out.colorOf("\"key\""))
        assertEquals(c.codeString, out.colorOf("\"va\\\"lue\""))
        assertEquals(c.codeNumber, out.colorOf("-1.5e3"))
        assertEquals(c.codeString, out.colorOf("\"s\""))
        assertEquals(c.codeNumber, out.colorOf("2"))
        assertEquals(c.codeBoolean, out.colorOf("true"))
        assertEquals(c.codeBoolean, out.colorOf("null"))
    }

    @Test
    fun jsTokensAreColored() {
        val out = highlightCode("function onRequest(f) { // note \"x\"\n  log('hi'); }", CodeLanguage.JAVASCRIPT, c)
        assertEquals(c.codeBoolean, out.colorOf("function"))
        assertEquals(c.codeKey, out.colorOf("onRequest"))
        assertEquals(c.codeComment, out.colorOf("// note \"x\""))
        assertEquals(c.codeString, out.colorOf("'hi'"))
    }

    @Test
    fun xmlHtmlCssYamlSqlAndFormTokensAreColored() {
        val html = "<!DOCTYPE html><html lang=\"en\"><!-- hi --><body class=\"main\">A &amp; B</body></html>"
        val htmlOut = highlightCode(html, CodeLanguage.HTML, c)
        assertEquals(c.codeBoolean, htmlOut.colorOf("<!DOCTYPE html>"))
        assertEquals(c.codeKey, htmlOut.colorOf("body"))
        assertEquals(c.codeBoolean, htmlOut.colorOf("lang"))
        assertEquals(c.codeString, htmlOut.colorOf("\"en\""))
        assertEquals(c.codeComment, htmlOut.colorOf("<!-- hi -->"))
        assertEquals(c.codeNumber, htmlOut.colorOf("&amp;"))

        val formattedXml = prettyPrintXmlIfValid("<root><item id=\"1\">hello</item></root>")
        assertTrue(formattedXml.contains("\n  <item id=\"1\">hello</item>"))

        val cssOut = highlightCode("@media screen { .card { color: #ff00aa; width: 120px; } }", CodeLanguage.CSS, c)
        assertEquals(c.codeBoolean, cssOut.colorOf("@media"))
        assertEquals(c.codeKey, cssOut.colorOf("color"))
        assertEquals(c.codeNumber, cssOut.colorOf("#ff00aa"))
        assertEquals(c.codeNumber, cssOut.colorOf("120px"))

        val yamlOut = highlightCode("# cfg\nport: 4272\nenabled: true\nname: \"kokako\"", CodeLanguage.YAML, c)
        assertEquals(c.codeComment, yamlOut.colorOf("# cfg"))
        assertEquals(c.codeKey, yamlOut.colorOf("port"))
        assertEquals(c.codeNumber, yamlOut.colorOf("4272"))
        assertEquals(c.codeBoolean, yamlOut.colorOf("true"))
        assertEquals(c.codeString, yamlOut.colorOf("\"kokako\""))

        val sqlOut = highlightCode("SELECT id FROM users WHERE active = 1 -- filter", CodeLanguage.SQL, c)
        assertEquals(c.codeBoolean, sqlOut.colorOf("SELECT"))
        assertEquals(c.codeNumber, sqlOut.colorOf("1"))
        assertEquals(c.codeComment, sqlOut.colorOf("-- filter"))

        val formOut = highlightCode("user=alice&role=admin", CodeLanguage.FORM, c)
        assertEquals(c.codeKey, formOut.colorOf("user"))
        assertEquals(c.codeString, formOut.colorOf("alice"))
    }

    @Test
    fun detectCodeLanguageHandlesHeadersUrlsAndContentSniffing() {
        assertEquals(CodeLanguage.JSON, detectCodeLanguage("application/json; charset=utf-8", "{}"))
        assertEquals(CodeLanguage.HTML, detectCodeLanguage("text/html", "<html></html>"))
        assertEquals(CodeLanguage.XML, detectCodeLanguage("application/xml", "<root/>"))
        assertEquals(CodeLanguage.XML, detectCodeLanguage("image/svg+xml", "<svg></svg>"))
        assertEquals(CodeLanguage.CSS, detectCodeLanguage("text/css", "body{}"))
        assertEquals(CodeLanguage.JAVASCRIPT, detectCodeLanguage("application/javascript", "const a = 1;"))
        assertEquals(CodeLanguage.YAML, detectCodeLanguage("application/x-yaml", "a: 1"))
        assertEquals(CodeLanguage.FORM, detectCodeLanguage("application/x-www-form-urlencoded", "a=1&b=2"))
        assertEquals(CodeLanguage.HTML, detectCodeLanguage(null, "<!doctype html><html><body>hi</body></html>"))
        assertEquals(CodeLanguage.XML, detectCodeLanguage(null, "<?xml version=\"1.0\"?><note/>"))
        assertEquals(CodeLanguage.JSON, detectCodeLanguage(null, """{"ok":true}"""))
        assertEquals(CodeLanguage.CSS, detectCodeLanguage(null, "body { margin: 0; }", "https://cdn.test/app.css"))
        assertEquals(CodeLanguage.PLAIN, detectCodeLanguage("text/plain", "pong"))
    }

    @Test
    fun decodeBase64ImageSupportsPngAndJpeg() {
        val img = BufferedImage(24, 16, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.color = Color(0x63, 0x66, 0xF1)
        g.fillRect(0, 0, 24, 16)
        g.dispose()

        val pngBytes = ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()
        val pngBase64 = Base64.getEncoder().encodeToString(pngBytes)
        assertTrue(isPreviewableImagePayload("image/png", isBinary = true, rawBase64 = pngBase64))
        assertTrue(isPreviewableImagePayload(null, isBinary = true, rawBase64 = pngBase64))
        assertFalse(isPreviewableImagePayload("image/svg+xml", isBinary = false, rawBase64 = pngBase64))

        val decodedPng = decodeBase64Image(pngBase64, "image/png")
        assertNotNull(decodedPng)
        assertEquals("PNG", decodedPng.formatLabel)
        assertEquals(24, decodedPng.width)
        assertEquals(16, decodedPng.height)
        assertEquals(pngBytes.size, decodedPng.byteSize)

        val jpgBytes = ByteArrayOutputStream().also { ImageIO.write(img, "jpg", it) }.toByteArray()
        val jpgBase64 = Base64.getEncoder().encodeToString(jpgBytes)
        assertTrue(isPreviewableImagePayload("image/jpeg", isBinary = true, rawBase64 = jpgBase64))

        val decodedJpg = decodeBase64Image(jpgBase64, "image/jpeg")
        assertNotNull(decodedJpg)
        assertEquals("JPEG", decodedJpg.formatLabel)
        assertEquals(24, decodedJpg.width)
        assertEquals(16, decodedJpg.height)
    }
}
