package dev.kokako

import dev.kokako.curl.CurlGenerator
import dev.kokako.filter.FlowSearchFilter
import dev.kokako.filter.HeaderRuleEngine
import dev.kokako.filter.HostExclusionMatcher
import dev.kokako.filter.ProxyWhitelistMatcher
import dev.kokako.filter.QuickFlowFilter
import dev.kokako.har.HarExporter
import dev.kokako.matching.ConflictDetector
import dev.kokako.matching.JsonPathEngine
import dev.kokako.matching.MatchRules
import dev.kokako.model.FlowRecord
import dev.kokako.model.FlowRequest
import dev.kokako.model.FlowResponse
import dev.kokako.model.FlowSource
import dev.kokako.model.HeaderOperation
import dev.kokako.model.HeaderRule
import dev.kokako.model.HeaderTarget
import dev.kokako.model.HostExclusionRule
import dev.kokako.model.KokakoConfig
import dev.kokako.model.MockDataItem
import dev.kokako.model.ShortcutAction
import dev.kokako.model.ShortcutBinding
import dev.kokako.model.ShortcutCatalog
import dev.kokako.template.TemplateRenderer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CommonDomainTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun jsonPathSupportsDotsIndicesAndWildcards() {
        val doc =
            json.parseToJsonElement(
                """
                {
                  "data": {
                    "items": [
                      { "name": "alpha", "score": 10 },
                      { "name": "beta", "score": 25 }
                    ]
                  }
                }
                """.trimIndent(),
            )
        val allNames = JsonPathEngine.search(doc, "$.data.items[*].name").map { it.value.jsonPrimitive.content }
        assertEquals(listOf("alpha", "beta"), allNames)

        val secondScore = JsonPathEngine.searchFirst(doc, "data.items[1].score")
        assertEquals("25", secondScore?.jsonPrimitive?.content)
        assertTrue(JsonPathEngine.search(doc, "$.data.missing").isEmpty())
    }

    @Test
    fun matchRulesEvaluatesV1AndV2AndOrLogic() {
        val flow =
            FlowRecord(
                id = "f-1",
                request =
                    FlowRequest(
                        url = "https://api.example.com/v1/poi/detail?id=42",
                        scheme = "https",
                        host = "api.example.com",
                        path = "/v1/poi/detail",
                        params = "id=42",
                        method = "POST",
                        data = """{"tags":["food","delivery"],"count":3}""",
                    ),
                response = FlowResponse(code = 200),
            )

        val v1 =
            buildJsonObject {
                put("request.url", JsonPrimitive("poi/detail"))
                put("request.method", JsonPrimitive("^POST$"))
            }
        assertTrue(MatchRules.match(flow, v1))

        val v2 =
            buildJsonObject {
                put(
                    "must",
                    buildJsonObject {
                        put(
                            "match",
                            buildJsonObject {
                                put("request.url", JsonPrimitive("poi/detail"))
                                put("request.data.count", JsonPrimitive(3))
                            },
                        )
                        put("exists", buildJsonArray { add(JsonPrimitive("request.data.tags[0]")) })
                    },
                )
                put(
                    "must_not",
                    buildJsonObject {
                        put(
                            "match",
                            buildJsonObject {
                                put("request.url", JsonPrimitive("logout"))
                            },
                        )
                    },
                )
            }
        assertTrue(MatchRules.match(flow, v2))

        val arrayWildcardRule =
            buildJsonObject {
                put("request.data.tags[*]", JsonPrimitive("^food$"))
            }
        assertFalse(MatchRules.match(flow, arrayWildcardRule, andLogic = true))
        assertTrue(MatchRules.match(flow, arrayWildcardRule, andLogic = false))
    }

    @Test
    fun hostExclusionMatchesExactWildcardPortAndRegex() {
        val rules =
            listOf(
                HostExclusionRule("1", "*.apple.com", true),
                HostExclusionRule("2", "internal.corp:8443", true),
                HostExclusionRule("3", "ocsp.*", true),
                HostExclusionRule("4", "regex:^metrics\\..*\\.net$", true),
                HostExclusionRule("5", "disabled.example.com", false),
            )
        assertTrue(HostExclusionMatcher.isExcluded("apple.com", 443, rules))
        assertTrue(HostExclusionMatcher.isExcluded("push.apple.com", 443, rules))
        assertTrue(HostExclusionMatcher.isExcluded("internal.corp", 8443, rules))
        assertFalse(HostExclusionMatcher.isExcluded("internal.corp", 443, rules))
        assertTrue(HostExclusionMatcher.isExcluded("ocsp.digicert.com", 80, rules))
        assertTrue(HostExclusionMatcher.isExcluded("metrics.app.net", 443, rules))
        assertFalse(HostExclusionMatcher.isExcluded("disabled.example.com", 443, rules))
        assertFalse(HostExclusionMatcher.isExcluded("api.shopstream.dev", 443, rules))
    }

    @Test
    fun whitelistAndSearchFilterWork() {
        assertTrue(ProxyWhitelistMatcher.shouldIntercept("https://anything.com/a", emptyList()))
        assertTrue(ProxyWhitelistMatcher.shouldIntercept("https://api.meituan.com/v1", listOf("meituan", "google")))
        assertFalse(ProxyWhitelistMatcher.shouldIntercept("https://ads.tracker.io/p", listOf("meituan", "google")))

        val flow =
            FlowRecord(
                id = "f-search",
                source = FlowSource.MOCK,
                request =
                    FlowRequest(
                        url = "https://api.demo.dev/orders/123",
                        host = "api.demo.dev",
                        path = "/orders/123",
                        method = "PUT",
                    ),
                response = FlowResponse(code = 201, data = """{"ok":true}"""),
            )
        assertTrue(FlowSearchFilter.matches(flow, "orders GET|PUT", QuickFlowFilter.MOCK))
        assertFalse(FlowSearchFilter.matches(flow, "orders", QuickFlowFilter.PROXY))
        assertFalse(FlowSearchFilter.matches(flow, "orders missingword", QuickFlowFilter.ALL))
    }

    @Test
    fun harExporterProducesValidHar12Json() {
        val flows =
            listOf(
                FlowRecord(
                    id = "flow-1",
                    size = 15,
                    durationSeconds = 0.045,
                    startTime = 1_700_000_000.123,
                    source = FlowSource.MOCK,
                    mockGroupName = "Checkout",
                    request =
                        FlowRequest(
                            url = "https://api.demo.dev/items?page=2",
                            scheme = "https",
                            host = "api.demo.dev",
                            path = "/items",
                            params = "page=2",
                            query = mapOf("page" to "2"),
                            method = "POST",
                            headers = mapOf("Content-Type" to "application/json", "Cookie" to "sid=abc"),
                            data = """{"q":"test"}""",
                        ),
                    response =
                        FlowResponse(
                            code = 200,
                            reason = "OK",
                            headers = mapOf("Content-Type" to "application/json", "Set-Cookie" to "pref=1; Path=/; HttpOnly"),
                            data = """{"count":5}""",
                            size = 11,
                        ),
                ),
            )
        val harText = HarExporter.exportToJson(flows)
        val harObj = json.parseToJsonElement(harText).jsonObject
        val logObj = harObj["log"]!!.jsonObject
        assertEquals("1.2", logObj["version"]!!.jsonPrimitive.content)
        assertEquals("Kokako", logObj["creator"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        val entries = logObj["entries"]!!.jsonArray
        assertEquals(1, entries.size)
        val entry = entries[0].jsonObject
        assertEquals("POST", entry["request"]!!.jsonObject["method"]!!.jsonPrimitive.content)
        assertEquals(
            200,
            entry["response"]!!
                .jsonObject["status"]!!
                .jsonPrimitive.content
                .toInt(),
        )
        assertTrue(entry["comment"]!!.jsonPrimitive.content.contains("source=mock"))
    }

    @Test
    fun conflictDetectorTemplateRendererAndCurlGeneratorWork() {
        val d1 = MockDataItem("1", "A", rule = buildJsonObject { put("request.url", JsonPrimitive("/v1/feed")) })
        val d2 = MockDataItem("2", "B", rule = buildJsonObject { put("request.url", JsonPrimitive("/v1/feed/home")) })
        val d3 =
            MockDataItem(
                "3",
                "C",
                rule =
                    buildJsonObject {
                        put("request.url", JsonPrimitive("/v1/feed"))
                        put("request.method", JsonPrimitive("^DELETE$"))
                    },
            )
        val d1WithMethod =
            d1.copy(
                rule =
                    buildJsonObject {
                        put("request.url", JsonPrimitive("/v1/feed"))
                        put("request.method", JsonPrimitive("^GET$"))
                    },
            )
        assertEquals(1, ConflictDetector.detectConflicts(listOf(d1, d2)).size)
        assertEquals(0, ConflictDetector.detectConflicts(listOf(d1WithMethod, d3)).size)

        val flow =
            FlowRecord(
                id = "f-tpl",
                request =
                    FlowRequest(
                        url = "https://api.demo.dev/user",
                        method = "POST",
                        query = mapOf("role" to "admin"),
                        headers = mapOf("X-Req" to "42"),
                        data = """{"id":99}""",
                    ),
            )
        val rendered =
            TemplateRenderer.render(
                """{"ts":{{timestamp}},"id":"{{uuid}}","role":"{{request.query.role}}","hdr":"{{request.headers.x-req}}"}""",
                flow = flow,
                nowMillis = 1_700_000_000_000L,
                uuidProvider = { "fixed-uuid" },
            )
        assertTrue(rendered.contains("1700000000"))
        assertTrue(rendered.contains("fixed-uuid"))
        assertTrue(rendered.contains("\"role\":\"admin\""))
        assertTrue(rendered.contains("\"hdr\":\"42\""))

        val curl = CurlGenerator.generate(flow)
        assertTrue(curl.contains("curl -X 'POST'"))
        assertTrue(curl.contains("https://api.demo.dev/user"))
    }

    @Test
    fun configSerializationSupportsCompactNavigationRail() {
        val defaultCfg = KokakoConfig()
        assertFalse(defaultCfg.compactNavigationRail)
        assertTrue(defaultCfg.showWelcomeOnStartup)
        assertTrue(defaultCfg.showSystemTray)
        assertFalse(defaultCfg.closeToTray)
        assertTrue(defaultCfg.injectResponseHeaders)
        assertEquals(12, defaultCfg.fontSizeSp)
        assertEquals(100, defaultCfg.uiZoomPercent)

        val compactCfg =
            KokakoConfig(
                compactNavigationRail = true,
                showWelcomeOnStartup = false,
                showSystemTray = false,
                closeToTray = true,
                injectResponseHeaders = false,
                fontSizeSp = 15,
                uiZoomPercent = 120,
            )
        val encoded = json.encodeToString(compactCfg)
        assertTrue(encoded.contains("\"compactNavigationRail\":true"))
        assertTrue(encoded.contains("\"showWelcomeOnStartup\":false"))
        assertTrue(encoded.contains("\"showSystemTray\":false"))
        assertTrue(encoded.contains("\"closeToTray\":true"))
        assertTrue(encoded.contains("\"injectResponseHeaders\":false"))
        assertTrue(encoded.contains("\"fontSizeSp\":15"))
        assertTrue(encoded.contains("\"uiZoomPercent\":120"))
        val decoded = json.decodeFromString<KokakoConfig>(encoded)
        assertTrue(decoded.compactNavigationRail)
        assertFalse(decoded.showWelcomeOnStartup)
        assertFalse(decoded.showSystemTray)
        assertTrue(decoded.closeToTray)
        assertFalse(decoded.injectResponseHeaders)
        assertEquals(15, decoded.fontSizeSp)
        assertEquals(120, decoded.uiZoomPercent)

        val legacyDecoded = json.decodeFromString<KokakoConfig>("""{"proxyPort":4272,"mockPort":9090}""")
        assertFalse(legacyDecoded.compactNavigationRail)
        assertTrue(legacyDecoded.showWelcomeOnStartup)
        assertTrue(legacyDecoded.showSystemTray)
        assertFalse(legacyDecoded.closeToTray)
        assertTrue(legacyDecoded.injectResponseHeaders)
        assertEquals(12, legacyDecoded.fontSizeSp)
        assertEquals(100, legacyDecoded.uiZoomPercent)
    }

    @Test
    fun headerRuleEngineSupportsMatchingSetAppendAndRemove() {
        val rules =
            listOf(
                HeaderRule(
                    id = "h1",
                    urlPattern = "*api.demo.dev*",
                    target = HeaderTarget.REQUEST,
                    operation = HeaderOperation.SET,
                    headerName = "Authorization",
                    headerValue = "Bearer token-2",
                ),
                HeaderRule(
                    id = "h2",
                    urlPattern = "regex:^https://api\\.demo\\.dev/v1/",
                    target = HeaderTarget.REQUEST,
                    operation = HeaderOperation.APPEND,
                    headerName = "X-Trace",
                    headerValue = "chrome",
                ),
                HeaderRule(
                    id = "h3",
                    urlPattern = "*",
                    target = HeaderTarget.REQUEST,
                    operation = HeaderOperation.REMOVE,
                    headerName = "X-Remove-Me",
                ),
                HeaderRule(
                    id = "h4",
                    urlPattern = "*",
                    target = HeaderTarget.REQUEST,
                    operation = HeaderOperation.SET,
                    headerName = "X-Disabled",
                    headerValue = "nope",
                    enabled = false,
                ),
                HeaderRule(
                    id = "h5",
                    urlPattern = "*",
                    target = HeaderTarget.RESPONSE,
                    operation = HeaderOperation.SET,
                    headerName = "Access-Control-Allow-Origin",
                    headerValue = "*",
                ),
            )

        val initial =
            mapOf(
                "authorization" to "Bearer old",
                "x-trace" to "desktop",
                "X-Remove-Me" to "secret",
            )
        val (modifiedReq, appliedReq) =
            HeaderRuleEngine.apply(
                url = "https://api.demo.dev/v1/orders",
                target = HeaderTarget.REQUEST,
                headers = initial,
                rules = rules,
            )
        assertEquals(3, appliedReq.size)
        assertEquals("Bearer token-2", modifiedReq["Authorization"])
        assertEquals("desktop, chrome", modifiedReq["x-trace"])
        assertFalse(modifiedReq.containsKey("X-Remove-Me"))
        assertFalse(modifiedReq.containsKey("X-Disabled"))

        val (modifiedResp, appliedResp) =
            HeaderRuleEngine.apply(
                url = "https://api.demo.dev/v1/orders",
                target = HeaderTarget.RESPONSE,
                headers = mapOf("Content-Type" to "application/json"),
                rules = rules,
            )
        assertEquals(1, appliedResp.size)
        assertEquals("*", modifiedResp["Access-Control-Allow-Origin"])
    }

    @Test
    fun defaultShortcutsHaveNoConflictsOnMacAndLinux() {
        listOf(false, true).forEach { isMac ->
            val defaults = ShortcutCatalog.defaultBindings(isMac)
            assertEquals(ShortcutAction.entries.size, defaults.size)
            assertTrue(defaults.values.all { it.isBound })
            assertTrue(defaults.values.all { ShortcutCatalog.validate(it, isMac) == null })
            val conflicts = ShortcutCatalog.findConflicts(defaults)
            assertTrue(conflicts.isEmpty(), "Unexpected default shortcut conflicts for isMac=$isMac: $conflicts")
        }
    }

    @Test
    fun shortcutOverridesApplyConflictReassignmentUnbindAndReset() {
        val isMac = false
        val defaultDiff = ShortcutCatalog.defaultBinding(ShortcutAction.TOGGLE_DIFF_MODE, isMac)
        val defaultRecord = ShortcutCatalog.defaultBinding(ShortcutAction.TOGGLE_RECORD_MODE, isMac)

        assertEquals("Ctrl+D", defaultDiff.formatDisplay(isMac))
        assertEquals("⌘D", ShortcutCatalog.defaultBinding(ShortcutAction.TOGGLE_DIFF_MODE, true).formatDisplay(true))
        assertEquals("Alt+↓", ShortcutCatalog.defaultBinding(ShortcutAction.SELECT_NEXT_FLOW, false).formatDisplay(false))
        assertEquals("⌥↓", ShortcutCatalog.defaultBinding(ShortcutAction.SELECT_NEXT_FLOW, true).formatDisplay(true))

        // Assign TOGGLE_RECORD_MODE's default binding (Ctrl+R) to TOGGLE_DIFF_MODE -> TOGGLE_RECORD_MODE is unbound cleanly
        val (reassigned, displaced) =
            ShortcutCatalog.applyOverride(
                currentOverrides = emptyMap(),
                action = ShortcutAction.TOGGLE_DIFF_MODE,
                newBinding = defaultRecord,
                isMacOs = isMac,
            )
        assertEquals(listOf(ShortcutAction.TOGGLE_RECORD_MODE), displaced)
        assertEquals(defaultRecord, reassigned[ShortcutAction.TOGGLE_DIFF_MODE.id])
        assertEquals(ShortcutBinding.UNBOUND, reassigned[ShortcutAction.TOGGLE_RECORD_MODE.id])
        val resolvedAfterReassign = ShortcutCatalog.resolveAll(reassigned, isMac)
        assertTrue(ShortcutCatalog.findConflicts(resolvedAfterReassign).isEmpty())
        assertEquals(ShortcutBinding.UNBOUND, resolvedAfterReassign[ShortcutAction.TOGGLE_RECORD_MODE])

        // Re-binding back to default removes override map entry instead of storing redundant default
        val (restoredDiff, displacedRestored) =
            ShortcutCatalog.applyOverride(
                currentOverrides = reassigned,
                action = ShortcutAction.TOGGLE_DIFF_MODE,
                newBinding = defaultDiff,
                isMacOs = isMac,
            )
        assertTrue(displacedRestored.isEmpty())
        assertFalse(restoredDiff.containsKey(ShortcutAction.TOGGLE_DIFF_MODE.id))
        assertEquals(ShortcutBinding.UNBOUND, restoredDiff[ShortcutAction.TOGGLE_RECORD_MODE.id])

        // Validation rejects unmodified letter keys but accepts modifier chords & function keys
        assertFalse(ShortcutCatalog.validate(ShortcutBinding(key = "D"), isMac) == null)
        assertTrue(ShortcutCatalog.validate(ShortcutBinding(key = "F5"), isMac) == null)
        assertTrue(ShortcutCatalog.validate(ShortcutBinding(key = "D", alt = true), isMac) == null)

        // Manual conflict map detection
        val manualConflicts =
            ShortcutCatalog.findConflicts(
                mapOf(
                    ShortcutAction.TOGGLE_DIFF_MODE to ShortcutBinding(key = "D", ctrl = true),
                    ShortcutAction.CLEAR_FLOWS to ShortcutBinding(key = "d", ctrl = true),
                ),
            )
        assertEquals(1, manualConflicts.size)
    }

    @Test
    fun configSerializationSupportsKeyboardShortcuts() {
        val customCfg =
            KokakoConfig(
                keyboardShortcutsEnabled = false,
                keyboardShortcuts =
                    mapOf(
                        ShortcutAction.TOGGLE_DIFF_MODE.id to ShortcutBinding(key = "D", ctrl = true, shift = true),
                        ShortcutAction.CLEAR_FLOWS.id to ShortcutBinding.UNBOUND,
                    ),
            )
        val encoded = json.encodeToString(customCfg)
        val decoded = json.decodeFromString<KokakoConfig>(encoded)
        assertFalse(decoded.keyboardShortcutsEnabled)
        assertEquals(
            ShortcutBinding(key = "D", ctrl = true, shift = true),
            decoded.keyboardShortcuts[ShortcutAction.TOGGLE_DIFF_MODE.id],
        )
        assertEquals(ShortcutBinding.UNBOUND, decoded.keyboardShortcuts[ShortcutAction.CLEAR_FLOWS.id])

        val legacyDecoded = json.decodeFromString<KokakoConfig>("""{"proxyPort":4272,"mockPort":9090}""")
        assertTrue(legacyDecoded.keyboardShortcutsEnabled)
        assertTrue(legacyDecoded.keyboardShortcuts.isEmpty())
    }

    @Test
    fun headerRuleEngineAndHarExporterPreserveMultipleSetCookieHeaders() {
        val raw =
            listOf(
                dev.kokako.model.HeaderEntry("Content-Type", "application/json"),
                dev.kokako.model.HeaderEntry("Set-Cookie", "sid=abc; Path=/; HttpOnly"),
                dev.kokako.model.HeaderEntry("Set-Cookie", "csrf=xyz; Expires=Wed, 21 Oct 2015 07:28:00 GMT; Path=/; Secure"),
            )
        val rules =
            listOf(
                HeaderRule(
                    id = "r1",
                    urlPattern = "*",
                    target = HeaderTarget.RESPONSE,
                    operation = HeaderOperation.SET,
                    headerName = "X-Trace",
                    headerValue = "1",
                ),
                HeaderRule(
                    id = "r2",
                    urlPattern = "*",
                    target = HeaderTarget.RESPONSE,
                    operation = HeaderOperation.APPEND,
                    headerName = "Set-Cookie",
                    headerValue = "pref=dark; Path=/",
                ),
            )
        val (updated, applied) =
            HeaderRuleEngine.applyEntries(
                url = "https://api.example.com/login",
                target = HeaderTarget.RESPONSE,
                headers = raw,
                rules = rules,
            )
        assertEquals(2, applied.size)
        val cookies = updated.filter { it.name.equals("Set-Cookie", ignoreCase = true) }.map { it.value }
        assertEquals(
            listOf(
                "sid=abc; Path=/; HttpOnly",
                "csrf=xyz; Expires=Wed, 21 Oct 2015 07:28:00 GMT; Path=/; Secure",
                "pref=dark; Path=/",
            ),
            cookies,
        )

        val flow =
            FlowRecord(
                id = "multi-cookie-flow",
                startTime = 1_700_000_000.0,
                durationSeconds = 0.05,
                source = FlowSource.PROXY,
                request = FlowRequest(url = "https://api.example.com/login", method = "POST"),
                response =
                    FlowResponse(
                        code = 200,
                        reason = "OK",
                        headers = updated.associate { it.name to it.value },
                        rawHeaders = updated,
                        data = """{"ok":true}""",
                    ),
            )
        val harEntry = HarExporter.toHarEntry(flow)
        val harSetCookies =
            harEntry.response.headers
                .filter { it.name.equals("Set-Cookie", ignoreCase = true) }
                .map { it.value }
        assertEquals(cookies, harSetCookies)
        assertEquals(listOf("sid", "csrf", "pref"), harEntry.response.cookies.map { it.name })
    }
}
