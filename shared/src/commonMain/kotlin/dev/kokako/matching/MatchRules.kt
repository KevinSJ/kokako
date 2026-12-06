package dev.kokako.matching

import dev.kokako.model.FlowRecord
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * Exact implementation of Lyrebird's v1 simple rules and v2 boolean (`must` / `must_not` + `match` / `exists`) rules.
 */
object MatchRules {
    private val json =
        Json {
            ignoreUnknownKeys = true
            isLenient = true
        }
    private val boolKeys = setOf("must", "must_not")
    private val queryKeys = setOf("match", "exists")

    fun flowToJsonObject(flow: FlowRecord): JsonObject =
        buildJsonObject {
            put("id", flow.id)
            put("size", flow.size)
            put("duration", flow.durationSeconds)
            put("start_time", flow.startTime)
            put("client_address", flow.clientAddress)
            put("status", flow.status)
            putJsonObject("request") {
                put("url", flow.request.url)
                put("scheme", flow.request.scheme)
                put("host", flow.request.host)
                put("port", flow.request.port)
                put("path", flow.request.path)
                put("params", flow.request.params)
                put("method", flow.request.method)
                put("timestamp", flow.request.timestamp)
                putJsonObject("headers") {
                    flow.request.headers.forEach { (k, v) -> put(k, v) }
                }
                putJsonObject("query") {
                    flow.request.query.forEach { (k, v) -> put(k, v) }
                }
                val parsedReqBody =
                    flow.request.jsonData ?: runCatching {
                        val trimmed = flow.request.data.trim()
                        if (trimmed.startsWith("{") || trimmed.startsWith("[")) json.parseToJsonElement(trimmed) else null
                    }.getOrNull()
                if (parsedReqBody != null) {
                    put("data", parsedReqBody)
                } else {
                    put("data", flow.request.data)
                }
            }
            putJsonObject("response") {
                put("code", flow.response.code)
                put("timestamp", flow.response.timestamp)
                put("mock", flow.response.mock)
                putJsonObject("headers") {
                    flow.response.headers.forEach { (k, v) -> put(k, v) }
                }
                val parsedRespBody =
                    flow.response.jsonData ?: runCatching {
                        val trimmed = flow.response.data.trim()
                        if (trimmed.startsWith("{") || trimmed.startsWith("[")) json.parseToJsonElement(trimmed) else null
                    }.getOrNull()
                if (parsedRespBody != null) {
                    put("data", parsedRespBody)
                } else {
                    put("data", flow.response.data)
                }
            }
        }

    fun isValidRule(rules: JsonObject): Boolean = isRuleV1(rules) || isRuleV2(rules)

    fun isRuleV1(rules: JsonObject): Boolean {
        if (rules.isEmpty()) return false
        if (rules.keys.any { it in boolKeys }) {
            // Disambiguate: if all keys are must/must_not with object values, treat as v2
            if (rules.values.all { it is JsonObject }) return false
        }
        return validateMatchMap(rules)
    }

    fun isRuleV2(rules: JsonObject): Boolean {
        if (rules.isEmpty()) return false
        if (rules.keys.any { it !in boolKeys }) return false
        return rules.values.all { boolVal ->
            boolVal is JsonObject && validateQueryObject(boolVal)
        }
    }

    private fun validateMatchMap(obj: JsonObject): Boolean = obj.values.all { it is JsonPrimitive || it is JsonNull }

    private fun validateExistsList(elem: JsonElement): Boolean =
        runCatching {
            val arr = elem.jsonArray
            arr.all { it is JsonPrimitive && it.isString }
        }.getOrDefault(false)

    private fun validateQueryObject(obj: JsonObject): Boolean {
        if (obj.keys.any { it !in queryKeys }) return false
        for ((k, v) in obj) {
            when (k) {
                "match" -> if (v !is JsonObject || !validateMatchMap(v)) return false
                "exists" -> if (!validateExistsList(v)) return false
            }
        }
        return true
    }

    fun match(
        flow: FlowRecord,
        rules: JsonObject,
        andLogic: Boolean = true,
    ): Boolean = match(flowToJsonObject(flow), rules, andLogic)

    fun match(
        flowJson: JsonObject,
        rules: JsonObject,
        andLogic: Boolean = true,
    ): Boolean {
        if (rules.isEmpty()) return false
        return when {
            isRuleV1(rules) -> evaluateMatch(flowJson, rules, expected = true, andLogic = andLogic)
            isRuleV2(rules) -> evaluateV2(flowJson, rules, andLogic = andLogic)
            else -> false
        }
    }

    private fun evaluateV2(
        flowJson: JsonObject,
        rules: JsonObject,
        andLogic: Boolean,
    ): Boolean {
        for ((boolKey, boolValue) in rules) {
            if (boolValue !is JsonObject || boolValue.isEmpty()) return false
            val expected =
                when (boolKey) {
                    "must" -> true
                    "must_not" -> false
                    else -> return false
                }
            if (!evaluateBoolQuery(flowJson, boolValue, expected, andLogic)) return false
        }
        return true
    }

    private fun evaluateBoolQuery(
        flowJson: JsonObject,
        query: JsonObject,
        expected: Boolean,
        andLogic: Boolean,
    ): Boolean {
        for ((queryKey, queryValue) in query) {
            when (queryKey) {
                "match" -> {
                    if (queryValue !is JsonObject || queryValue.isEmpty()) return false
                    if (!evaluateMatch(flowJson, queryValue, expected, andLogic)) return false
                }

                "exists" -> {
                    val arr = runCatching { queryValue.jsonArray }.getOrNull() ?: return false
                    if (arr.isEmpty()) return false
                    for (pathElem in arr) {
                        val path = (pathElem as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return false
                        val found = JsonPathEngine.search(flowJson, path).isNotEmpty()
                        if (found != expected) return false
                    }
                }

                else -> {
                    return false
                }
            }
        }
        return true
    }

    private fun evaluateMatch(
        flowJson: JsonObject,
        matchMap: JsonObject,
        expected: Boolean,
        andLogic: Boolean,
    ): Boolean {
        for ((matchPath, patternElem) in matchMap) {
            val targets = JsonPathEngine.search(flowJson, matchPath).map { it.value }
            if (targets.isEmpty()) return false
            val matched =
                if (andLogic) {
                    targets.all { targetMatches(it, patternElem) == expected }
                } else {
                    val anyMatch = targets.any { targetMatches(it, patternElem) }
                    if (expected) anyMatch else !anyMatch
                }
            if (!matched) return false
        }
        return true
    }

    fun targetMatches(
        target: JsonElement,
        pattern: JsonElement,
    ): Boolean {
        if (pattern is JsonNull) return target is JsonNull
        if (target is JsonNull || target !is JsonPrimitive || pattern !is JsonPrimitive) return false

        return when {
            pattern.isString -> {
                if (!target.isString) return false
                val regex = runCatching { Regex(pattern.content) }.getOrNull()
                if (regex != null) {
                    regex.containsMatchIn(target.content)
                } else {
                    target.content.contains(pattern.content)
                }
            }

            pattern.booleanOrNull != null -> {
                !target.isString && target.booleanOrNull == pattern.booleanOrNull
            }

            pattern.longOrNull != null -> {
                !target.isString && target.longOrNull == pattern.longOrNull
            }

            pattern.doubleOrNull != null -> {
                !target.isString && target.doubleOrNull == pattern.doubleOrNull
            }

            else -> {
                false
            }
        }
    }
}
