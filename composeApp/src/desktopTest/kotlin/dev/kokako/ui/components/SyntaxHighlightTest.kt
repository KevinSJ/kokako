package dev.kokako.ui.components

import androidx.compose.ui.text.AnnotatedString
import dev.kokako.ui.theme.ObsidianDarkColors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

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
}
