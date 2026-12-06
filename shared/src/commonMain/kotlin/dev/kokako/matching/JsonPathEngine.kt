package dev.kokako.matching

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Lyrebird-compatible JSONPath traversal supporting root `$`, dot navigation,
 * array index `[0]`, and wildcard array matching `[*]`.
 */
object JsonPathEngine {
    private val splitPattern = Regex("""(?:\.)|(?=\[.*\])""")
    private val arrayIndexPattern = Regex("""^\[(\d+|\*)\]$""")

    data class MatchNode(
        val key: String,
        val value: JsonElement,
    )

    fun parseTokens(rawPath: String): List<String> {
        if (rawPath.isBlank()) return emptyList()
        val trimmed = if (rawPath.startsWith("$")) rawPath.removePrefix("$") else rawPath
        return trimmed.split(splitPattern).filter { it.isNotEmpty() }
    }

    fun search(
        root: JsonElement?,
        path: String,
    ): List<MatchNode> {
        if (root == null) return emptyList()
        if (root !is JsonObject && root !is JsonArray) return emptyList()
        val tokens = parseTokens(path)
        if (tokens.isEmpty()) return emptyList()

        val result = mutableListOf<MatchNode>()
        searchRecursive(root, tokens, 0, result)
        return result
    }

    fun searchFirst(
        root: JsonElement?,
        path: String,
    ): JsonElement? = search(root, path).firstOrNull()?.value

    private fun searchRecursive(
        current: JsonElement,
        tokens: List<String>,
        depth: Int,
        result: MutableList<MatchNode>,
    ) {
        val token = tokens[depth]
        val isLast = depth == tokens.lastIndex
        val listMatch = arrayIndexPattern.matchEntire(token)

        if (listMatch != null) {
            if (current !is JsonArray) return
            val indexToken = listMatch.groupValues[1]
            if (indexToken == "*") {
                for (i in current.indices) {
                    val elem = current[i]
                    if (isLast) {
                        result += MatchNode(i.toString(), elem)
                    } else {
                        searchRecursive(elem, tokens, depth + 1, result)
                    }
                }
            } else {
                val idx = indexToken.toIntOrNull() ?: return
                if (idx in current.indices) {
                    val elem = current[idx]
                    if (isLast) {
                        result += MatchNode(idx.toString(), elem)
                    } else {
                        searchRecursive(elem, tokens, depth + 1, result)
                    }
                }
            }
        } else {
            if (current !is JsonObject) return
            if (token in current) {
                val elem = current.getValue(token)
                if (isLast) {
                    result += MatchNode(token, elem)
                } else {
                    searchRecursive(elem, tokens, depth + 1, result)
                }
            }
        }
    }
}
