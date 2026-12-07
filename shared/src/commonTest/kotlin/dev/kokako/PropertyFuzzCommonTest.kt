package dev.kokako

import dev.kokako.har.HarExporter
import dev.kokako.matching.JsonPathEngine
import dev.kokako.matching.MatchRules
import dev.kokako.model.FlowRecord
import dev.kokako.model.FlowRequest
import dev.kokako.model.FlowResponse
import dev.kokako.template.TemplateRenderer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PropertyFuzzCommonTest {
    private val alphaNum = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
    private val methods = listOf("GET", "POST", "PUT", "DELETE", "PATCH")
    private val badRegexes = listOf("[unclosed", "(?!bad", "*+", "(abc", "\\")

    private fun randomAlphaNum(
        rnd: Random,
        lengthRange: IntRange,
    ): String {
        val len = rnd.nextInt(lengthRange.first, lengthRange.last + 1)
        return buildString(len) {
            repeat(len) { append(alphaNum[rnd.nextInt(alphaNum.length)]) }
        }
    }

    private fun randomJsonTree(
        rnd: Random,
        prefix: String,
        depth: Int,
        leaves: MutableList<Pair<String, JsonElement>>,
        arrays: MutableList<Pair<String, List<JsonElement>>>,
    ): JsonElement {
        if (depth >= 3 || (depth >= 1 && rnd.nextDouble() < 0.4)) {
            val leaf: JsonElement =
                when (rnd.nextInt(4)) {
                    0 -> JsonPrimitive(randomAlphaNum(rnd, 1..10))
                    1 -> JsonPrimitive(rnd.nextInt(-10000, 10000))
                    2 -> JsonPrimitive(rnd.nextBoolean())
                    else -> JsonNull
                }
            leaves += prefix to leaf
            return leaf
        }
        return if (depth == 0 || rnd.nextBoolean()) {
            val count = rnd.nextInt(1, 4)
            buildJsonObject {
                repeat(count) { i ->
                    val key = "k${i}_${randomAlphaNum(rnd, 2..4)}"
                    val childPath = if (prefix.isEmpty()) key else "$prefix.$key"
                    put(key, randomJsonTree(rnd, childPath, depth + 1, leaves, arrays))
                }
            }
        } else {
            val count = rnd.nextInt(1, 4)
            val children =
                List(count) { idx ->
                    randomJsonTree(rnd, "$prefix[$idx]", depth + 1, leaves, arrays)
                }
            arrays += prefix to children
            JsonArray(children)
        }
    }

    @Test
    fun v2MustMatchAndMustNotDualityHoldsAcrossRandomFlows() {
        val rnd = Random(0x5EED_0001L)
        repeat(200) {
            val host = "svc-${rnd.nextInt(1, 50)}.example.test"
            val path = "/v${rnd.nextInt(1, 5)}/${randomAlphaNum(rnd, 4..10)}"
            val method = methods[rnd.nextInt(methods.size)]
            val count = rnd.nextInt(-1000, 1000)
            val flag = rnd.nextBoolean()
            val tag = "tag_${randomAlphaNum(rnd, 3..8)}"
            val flow =
                FlowRecord(
                    id = "flow-$it",
                    request =
                        FlowRequest(
                            url = "https://$host$path",
                            scheme = "https",
                            host = host,
                            path = path,
                            method = method,
                            data = """{"count":$count,"flag":$flag,"tag":"$tag"}""",
                        ),
                    response = FlowResponse(code = 200),
                )

            val mustRule =
                buildJsonObject {
                    put(
                        "must",
                        buildJsonObject {
                            put(
                                "match",
                                buildJsonObject {
                                    put("request.host", JsonPrimitive("^${Regex.escape(host)}$"))
                                    put("request.method", JsonPrimitive("^$method$"))
                                    put("request.data.count", JsonPrimitive(count))
                                    put("request.data.flag", JsonPrimitive(flag))
                                    put("request.data.tag", JsonPrimitive("^${Regex.escape(tag)}$"))
                                },
                            )
                            put("exists", buildJsonArray { add(JsonPrimitive("request.data.tag")) })
                        },
                    )
                }
            assertTrue(MatchRules.isRuleV2(mustRule))
            assertTrue(MatchRules.isValidRule(mustRule))
            assertFalse(MatchRules.isRuleV1(mustRule))
            assertTrue(MatchRules.match(flow, mustRule))

            val mustNotSameRule =
                buildJsonObject {
                    put(
                        "must_not",
                        buildJsonObject {
                            put(
                                "match",
                                buildJsonObject {
                                    put("request.data.tag", JsonPrimitive("^${Regex.escape(tag)}$"))
                                },
                            )
                        },
                    )
                }
            assertTrue(MatchRules.isRuleV2(mustNotSameRule))
            assertFalse(MatchRules.match(flow, mustNotSameRule))

            val mustNotDisjointRule =
                buildJsonObject {
                    put(
                        "must",
                        buildJsonObject {
                            put(
                                "match",
                                buildJsonObject {
                                    put("request.host", JsonPrimitive("^${Regex.escape(host)}$"))
                                },
                            )
                        },
                    )
                    put(
                        "must_not",
                        buildJsonObject {
                            put(
                                "match",
                                buildJsonObject {
                                    put("request.data.tag", JsonPrimitive("^nomatch_"))
                                    put("request.data.count", JsonPrimitive(count + 1))
                                },
                            )
                        },
                    )
                }
            assertTrue(MatchRules.match(flow, mustNotDisjointRule))
        }
    }

    @Test
    fun v2ExistsAndMustNotExistsPartitionSpace() {
        val rnd = Random(0x5EED_0001L)
        repeat(200) {
            val leaves = mutableListOf<Pair<String, JsonElement>>()
            val arrays = mutableListOf<Pair<String, List<JsonElement>>>()
            val tree = randomJsonTree(rnd, prefix = "", depth = 0, leaves = leaves, arrays = arrays) as JsonObject
            val presentPath = leaves[rnd.nextInt(leaves.size)].first
            val missingPath = "$.nonexistent_${rnd.nextInt(100_000)}"

            val mustPresent =
                buildJsonObject {
                    put("must", buildJsonObject { put("exists", buildJsonArray { add(JsonPrimitive(presentPath)) }) })
                }
            val mustNotPresent =
                buildJsonObject {
                    put("must_not", buildJsonObject { put("exists", buildJsonArray { add(JsonPrimitive(presentPath)) }) })
                }
            assertTrue(MatchRules.match(tree, mustPresent))
            assertFalse(MatchRules.match(tree, mustNotPresent))

            val mustMissing =
                buildJsonObject {
                    put("must", buildJsonObject { put("exists", buildJsonArray { add(JsonPrimitive(missingPath)) }) })
                }
            val mustNotMissing =
                buildJsonObject {
                    put("must_not", buildJsonObject { put("exists", buildJsonArray { add(JsonPrimitive(missingPath)) }) })
                }
            assertFalse(MatchRules.match(tree, mustMissing))
            assertTrue(MatchRules.match(tree, mustNotMissing))

            val combined =
                buildJsonObject {
                    put("must", buildJsonObject { put("exists", buildJsonArray { add(JsonPrimitive(presentPath)) }) })
                    put("must_not", buildJsonObject { put("exists", buildJsonArray { add(JsonPrimitive(missingPath)) }) })
                }
            assertEquals(
                MatchRules.match(tree, mustPresent) && MatchRules.match(tree, mustNotMissing),
                MatchRules.match(tree, combined),
            )

            // Verify andLogic=true vs andLogic=false on mixed wildcard array
            val mixedArrayDoc =
                buildJsonObject {
                    put(
                        "items",
                        buildJsonArray {
                            add(JsonPrimitive("hit_${rnd.nextInt(100)}"))
                            add(JsonPrimitive("other_${rnd.nextInt(100)}"))
                        },
                    )
                }
            val wildcardMust =
                buildJsonObject {
                    put(
                        "must",
                        buildJsonObject {
                            put("match", buildJsonObject { put("items[*]", JsonPrimitive("^hit_")) })
                        },
                    )
                }
            assertFalse(MatchRules.match(mixedArrayDoc, wildcardMust, andLogic = true))
            assertTrue(MatchRules.match(mixedArrayDoc, wildcardMust, andLogic = false))
        }
    }

    @Test
    fun matchRulesFuzzMalformedInputsNeverThrow() {
        val rnd = Random(0x5EED_0001L)
        val keys = listOf("must", "must_not", "match", "exists", "request.url", "request.data.x", "", "$", "[0]")

        fun randomRuleValue(depth: Int): JsonElement {
            if (depth >= 2) {
                return when (rnd.nextInt(6)) {
                    0 -> JsonPrimitive(badRegexes[rnd.nextInt(badRegexes.size)])
                    1 -> JsonPrimitive(randomAlphaNum(rnd, 0..12))
                    2 -> JsonPrimitive(rnd.nextInt())
                    3 -> JsonPrimitive(rnd.nextBoolean())
                    4 -> JsonNull
                    else -> buildJsonArray { repeat(rnd.nextInt(0, 3)) { add(JsonPrimitive(randomAlphaNum(rnd, 0..6))) } }
                }
            }
            return when (rnd.nextInt(5)) {
                0 -> {
                    buildJsonObject {
                        repeat(rnd.nextInt(0, 4)) {
                            put(keys[rnd.nextInt(keys.size)], randomRuleValue(depth + 1))
                        }
                    }
                }

                1 -> {
                    buildJsonArray {
                        repeat(rnd.nextInt(0, 4)) { add(randomRuleValue(depth + 1)) }
                    }
                }

                2 -> {
                    JsonPrimitive(badRegexes[rnd.nextInt(badRegexes.size)])
                }

                3 -> {
                    JsonNull
                }

                else -> {
                    JsonPrimitive(rnd.nextInt())
                }
            }
        }

        repeat(300) { iter ->
            val rule =
                buildJsonObject {
                    repeat(rnd.nextInt(0, 4)) {
                        put(keys[rnd.nextInt(keys.size)], randomRuleValue(0))
                    }
                }
            val flow =
                FlowRecord(
                    id = "fuzz-$iter",
                    request =
                        FlowRequest(
                            url = "https://fuzz.test/${randomAlphaNum(rnd, 0..8)}",
                            method = methods[rnd.nextInt(methods.size)],
                            data = if (rnd.nextBoolean()) """{"x":${rnd.nextInt()}}""" else "{{not-json",
                        ),
                )

            MatchRules.isValidRule(rule)
            MatchRules.isRuleV1(rule)
            MatchRules.isRuleV2(rule)
            MatchRules.match(flow, rule, andLogic = true)
            MatchRules.match(flow, rule, andLogic = false)
        }
    }

    @Test
    fun jsonPathFindsEveryGeneratedLeafAndWildcardMatchesIndices() {
        val rnd = Random(0x5EED_0002L)
        repeat(200) {
            val leaves = mutableListOf<Pair<String, JsonElement>>()
            val arrays = mutableListOf<Pair<String, List<JsonElement>>>()
            val tree = randomJsonTree(rnd, prefix = "", depth = 0, leaves = leaves, arrays = arrays)

            for ((relPath, expected) in leaves) {
                assertEquals(expected, JsonPathEngine.searchFirst(tree, "$.$relPath"))
                assertEquals(expected, JsonPathEngine.searchFirst(tree, relPath))
                assertEquals(listOf(expected), JsonPathEngine.search(tree, "$.$relPath").map { it.value })
            }

            for ((arrayPath, items) in arrays) {
                val wildcardResults = JsonPathEngine.search(tree, "$.$arrayPath[*]").map { it.value }
                assertEquals(items, wildcardResults)
                for (i in items.indices) {
                    assertEquals(items[i], JsonPathEngine.searchFirst(tree, "$.$arrayPath[$i]"))
                }
                assertTrue(JsonPathEngine.search(tree, "$.$arrayPath[${items.size + 1}]").isEmpty())
            }

            assertTrue(JsonPathEngine.search(tree, "$.missing_key_${rnd.nextInt(1000)}").isEmpty())
        }
    }

    @Test
    fun jsonPathFuzzMalformedPathsNeverThrow() {
        val rnd = Random(0x5EED_0002L)
        val pathAlphabet = "$.[]*0123456789abcxyz_- \t\n"
        val sampleDocs: List<JsonElement?> =
            listOf(
                buildJsonObject {
                    put("a", buildJsonArray { add(buildJsonObject { put("b", JsonPrimitive(1)) }) })
                },
                buildJsonArray { add(JsonPrimitive("x")) },
                JsonPrimitive("scalar"),
                JsonNull,
                null,
            )
        val adversarialPaths =
            listOf(
                "",
                "   ",
                "$",
                "$$",
                "[",
                "]",
                "[]",
                "[*]",
                "$.[*]",
                "[9999999999999999999999999]",
                "...",
                "$.a..[0]..b",
                "$[-1]",
            )

        for (p in adversarialPaths) {
            JsonPathEngine.parseTokens(p)
            sampleDocs.forEach { doc ->
                JsonPathEngine.search(doc, p)
                JsonPathEngine.searchFirst(doc, p)
            }
        }

        repeat(500) {
            val len = rnd.nextInt(0, 48)
            val path =
                buildString(len) {
                    repeat(len) { append(pathAlphabet[rnd.nextInt(pathAlphabet.length)]) }
                }
            JsonPathEngine.parseTokens(path)
            val doc = sampleDocs[rnd.nextInt(sampleDocs.size)]
            JsonPathEngine.search(doc, path)
            JsonPathEngine.searchFirst(doc, path)
        }
    }

    @Test
    fun templateRendererIdentityAndDeterministicExpansion() {
        val rnd = Random(0x5EED_0003L)
        val plainLiterals = listOf("", "plain text", """{"a":1,"b":"$0\\x"}""", "{single}", "no double braces { }")
        for (plain in plainLiterals) {
            assertEquals(plain, TemplateRenderer.render(plain))
        }

        repeat(200) { iter ->
            val nowMillis = rnd.nextLong(0L, 4_102_444_800_000L)
            val fixedUuid = "uuid-$iter-${rnd.nextInt(1000, 9999)}"
            val host = "api${rnd.nextInt(1, 20)}.demo.test"
            val path = "/v1/${randomAlphaNum(rnd, 3..8)}"
            val method = methods[rnd.nextInt(methods.size)]
            val roleVal = randomAlphaNum(rnd, 3..8)
            val headerVal = "hdr_${randomAlphaNum(rnd, 2..6)}_\$0"
            val userName = randomAlphaNum(rnd, 4..10)
            val flow =
                FlowRecord(
                    id = "tpl-$iter",
                    request =
                        FlowRequest(
                            url = "https://$host$path?role=$roleVal",
                            scheme = "https",
                            host = host,
                            path = path,
                            params = "role=$roleVal",
                            query = mapOf("role" to roleVal),
                            method = method,
                            headers = mapOf("X-Custom-Header" to headerVal),
                            data = """{"user":{"name":"$userName"}}""",
                        ),
                )

            val tokens =
                listOf(
                    "{{now}}" to HarExporter.formatEpochSecondsIsoUtc(nowMillis / 1000.0),
                    "{{ timestamp }}" to (nowMillis / 1000L).toString(),
                    "{{timestamp_ms}}" to nowMillis.toString(),
                    "{{uuid}}" to fixedUuid,
                    "{{request.url}}" to flow.request.url,
                    "{{request.method}}" to method,
                    "{{request.host}}" to host,
                    "{{request.path}}" to path,
                    "{{request.query.role}}" to roleVal,
                    "{{request.query.missing}}" to "",
                    "{{request.headers.x-custom-header}}" to headerVal,
                    "{{request.data.user.name}}" to userName,
                    "{{unknown_token_$iter}}" to "{{unknown_token_$iter}}",
                )

            val tplBuilder = StringBuilder()
            val expectedBuilder = StringBuilder()
            val segments = rnd.nextInt(2, 7)
            repeat(segments) {
                val sep = "${randomAlphaNum(rnd, 0..4)}:$0/"
                tplBuilder.append(sep)
                expectedBuilder.append(sep)
                val (placeholder, resolved) = tokens[rnd.nextInt(tokens.size)]
                tplBuilder.append(placeholder)
                expectedBuilder.append(resolved)
            }

            val template = tplBuilder.toString()
            val expected = expectedBuilder.toString()
            val actual1 = TemplateRenderer.render(template, flow = flow, nowMillis = nowMillis, uuidProvider = { fixedUuid })
            val actual2 = TemplateRenderer.render(template, flow = flow, nowMillis = nowMillis, uuidProvider = { fixedUuid })
            assertEquals(expected, actual1)
            assertEquals(actual1, actual2)
        }
    }

    @Test
    fun templateRendererFuzzMalformedTemplatesAndInvalidJsonBodiesNeverThrow() {
        val rnd = Random(0x5EED_0003L)
        val tplAlphabet = "{ }abcdefghijklmnop0123456789._[]*-\t\n$"
        val weirdTemplates =
            listOf(
                "{{",
                "}}",
                "{{}}",
                "{{{{now}}}}",
                "{{   }}",
                "{{request.data.}}",
                "{{request.data.[[0}}",
                "{{request.headers.}}",
                "{{request.query.}}",
            )

        val brokenJsonFlow =
            FlowRecord(
                id = "broken-json",
                request =
                    FlowRequest(
                        url = "https://demo.test/x",
                        data = "{not valid json [[",
                    ),
            )

        for (wt in weirdTemplates) {
            TemplateRenderer.render(wt, flow = null, nowMillis = 0L) { "u" }
            TemplateRenderer.render(wt, flow = brokenJsonFlow, nowMillis = 1234L) { "u" }
        }

        repeat(300) {
            val len = rnd.nextInt(0, 80)
            val tpl =
                buildString(len) {
                    repeat(len) { append(tplAlphabet[rnd.nextInt(tplAlphabet.length)]) }
                }
            TemplateRenderer.render(tpl, flow = brokenJsonFlow, nowMillis = rnd.nextLong(0L, 2_000_000_000_000L)) { "u" }
        }
    }
}
