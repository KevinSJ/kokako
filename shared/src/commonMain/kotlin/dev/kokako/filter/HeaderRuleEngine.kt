package dev.kokako.filter

import dev.kokako.model.HeaderEntry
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

    /**
     * Applies [rules] to an ordered multi-value header list, preserving duplicate headers
     * such as multiple `Set-Cookie` headers.
     */
    fun applyEntries(
        url: String,
        target: HeaderTarget,
        headers: List<HeaderEntry>,
        rules: List<HeaderRule>,
    ): Pair<List<HeaderEntry>, List<HeaderRule>> {
        if (rules.isEmpty()) return headers to emptyList()
        val result = headers.toMutableList()
        val applied = mutableListOf<HeaderRule>()

        for (rule in rules) {
            if (!rule.enabled) continue
            if (rule.target != target) continue
            val name = rule.headerName.trim()
            if (name.isEmpty()) continue
            if (!matchesUrl(url, rule.urlPattern)) continue

            when (rule.operation) {
                HeaderOperation.SET -> {
                    result.removeAll { it.name.equals(name, ignoreCase = true) }
                    result += HeaderEntry(name, rule.headerValue)
                }

                HeaderOperation.APPEND -> {
                    if (name.equals("Set-Cookie", ignoreCase = true)) {
                        // RFC 6265 / RFC 9110: Set-Cookie must never be comma-folded.
                        result += HeaderEntry(name, rule.headerValue)
                    } else {
                        val existingIdx = result.indexOfLast { it.name.equals(name, ignoreCase = true) }
                        if (existingIdx >= 0 && result[existingIdx].value.isNotBlank()) {
                            val existing = result[existingIdx]
                            result[existingIdx] = existing.copy(value = "${existing.value}, ${rule.headerValue}")
                        } else if (existingIdx >= 0) {
                            result[existingIdx] = result[existingIdx].copy(value = rule.headerValue)
                        } else {
                            result += HeaderEntry(name, rule.headerValue)
                        }
                    }
                }

                HeaderOperation.REMOVE -> {
                    result.removeAll { it.name.equals(name, ignoreCase = true) }
                }
            }
            applied += rule
        }
        return result to applied
    }
}
