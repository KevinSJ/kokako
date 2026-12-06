package dev.kokako.filter

import dev.kokako.model.HeaderOperation
import dev.kokako.model.HeaderRule
import dev.kokako.model.HeaderTarget

/**
 * Evaluates and applies request/response HeaderRule transforms with URL glob/regex matching.
 */
object HeaderRuleEngine {
    fun matchesUrl(
        url: String,
        pattern: String,
    ): Boolean {
        val raw = pattern.trim()
        if (raw.isEmpty() || raw == "*") return true
        if (raw.startsWith("regex:", ignoreCase = true)) {
            val expr = raw.substringAfter(":").trim()
            if (expr.isEmpty()) return false
            return runCatching { Regex(expr, RegexOption.IGNORE_CASE).containsMatchIn(url) }.getOrDefault(false)
        }
        if ('*' in raw) {
            val regexStr =
                raw
                    .split('*')
                    .joinToString(".*") { Regex.escape(it) }
            return runCatching { Regex(regexStr, RegexOption.IGNORE_CASE).containsMatchIn(url) }.getOrDefault(false)
        }
        return url.contains(raw, ignoreCase = true)
    }

    fun apply(
        url: String,
        target: HeaderTarget,
        headers: Map<String, String>,
        rules: List<HeaderRule>,
    ): Pair<Map<String, String>, List<HeaderRule>> {
        if (rules.isEmpty()) return headers to emptyList()
        val result = LinkedHashMap<String, String>(headers)
        val applied = mutableListOf<HeaderRule>()

        for (rule in rules) {
            if (!rule.enabled) continue
            if (rule.target != target) continue
            val name = rule.headerName.trim()
            if (name.isEmpty()) continue
            if (!matchesUrl(url, rule.urlPattern)) continue

            val existingKey = result.keys.firstOrNull { it.equals(name, ignoreCase = true) }
            when (rule.operation) {
                HeaderOperation.SET -> {
                    if (existingKey != null && existingKey != name) {
                        result.remove(existingKey)
                    }
                    result[name] = rule.headerValue
                }

                HeaderOperation.APPEND -> {
                    val prev = existingKey?.let { result[it] }
                    if (prev != null && prev.isNotBlank()) {
                        result[existingKey] = "$prev, ${rule.headerValue}"
                    } else {
                        result[name] = rule.headerValue
                    }
                }

                HeaderOperation.REMOVE -> {
                    val keysToRemove = result.keys.filter { it.equals(name, ignoreCase = true) }
                    keysToRemove.forEach { result.remove(it) }
                }
            }
            applied += rule
        }
        return result to applied
    }
}
