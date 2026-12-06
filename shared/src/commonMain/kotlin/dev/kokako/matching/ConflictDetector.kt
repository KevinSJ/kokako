package dev.kokako.matching

import dev.kokako.model.ConflictEntry
import dev.kokako.model.MockDataItem
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/**
 * Detects conflicting or overlapping mock rules within a group or across active mock groups.
 */
object ConflictDetector {
    fun detectConflicts(items: List<MockDataItem>): List<ConflictEntry> {
        if (items.size < 2) return emptyList()
        val conflicts = mutableListOf<ConflictEntry>()
        for (i in items.indices) {
            for (j in i + 1 until items.size) {
                val a = items[i]
                val b = items[j]
                val reason = compareRules(a.rule, b.rule)
                if (reason != null) {
                    conflicts +=
                        ConflictEntry(
                            firstId = a.id,
                            firstName = a.name,
                            firstRule = a.rule,
                            secondId = b.id,
                            secondName = b.name,
                            secondRule = b.rule,
                            reason = reason,
                        )
                }
            }
        }
        return conflicts
    }

    private fun compareRules(
        r1: JsonObject,
        r2: JsonObject,
    ): String? {
        if (r1.isEmpty() || r2.isEmpty()) return null
        if (r1 == r2) return "Identical match rules"

        val m1 = extractMustMatches(r1)
        val m2 = extractMustMatches(r2)
        if (m1.isEmpty() || m2.isEmpty()) return null

        val url1 = m1["request.url"]
        val url2 = m2["request.url"]
        if (url1 != null && url2 != null && rulesOverlap(url1, url2)) {
            // Check whether remaining keys disagree (e.g., different request.method makes them non-conflicting)
            val commonKeys = m1.keys.intersect(m2.keys)
            val allOverlap = commonKeys.all { key -> rulesOverlap(m1.getValue(key), m2.getValue(key)) }
            if (allOverlap) {
                return "Overlapping pattern on request.url ('$url1' vs '$url2')"
            }
        }
        return null
    }

    private fun extractMustMatches(rule: JsonObject): Map<String, String> {
        if (MatchRules.isRuleV1(rule)) {
            return rule
                .mapNotNull { (k, v) ->
                    (v as? JsonPrimitive)?.content?.let { k to it }
                }.toMap()
        }
        val must = rule["must"] as? JsonObject ?: return emptyMap()
        val match = must["match"] as? JsonObject ?: return emptyMap()
        return match
            .mapNotNull { (k, v) ->
                (v as? JsonPrimitive)?.content?.let { k to it }
            }.toMap()
    }

    private fun rulesOverlap(
        p1: String,
        p2: String,
    ): Boolean {
        if (p1 == p2) return true
        val norm1 = stripRegexNoise(p1)
        val norm2 = stripRegexNoise(p2)
        if (norm1.isNotEmpty() && norm2.isNotEmpty()) {
            if (norm1.contains(norm2) || norm2.contains(norm1)) return true
        }
        val r1 = runCatching { Regex(p1) }.getOrNull()
        val r2 = runCatching { Regex(p2) }.getOrNull()
        if (r1 != null && norm2.isNotEmpty() && r1.containsMatchIn(norm2)) return true
        if (r2 != null && norm1.isNotEmpty() && r2.containsMatchIn(norm1)) return true
        return false
    }

    private fun stripRegexNoise(raw: String): String =
        raw
            .removePrefix("^")
            .removeSuffix("$")
            .replace("(?=.*", "")
            .replace(")", "")
            .trim()
}
