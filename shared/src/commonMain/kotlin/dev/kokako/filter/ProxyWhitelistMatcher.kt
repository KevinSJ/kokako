package dev.kokako.filter

/**
 * Implements Lyrebird's `proxy.filters` whitelist semantics:
 * - Empty filter list => intercept all non-excluded URLs.
 * - Non-empty filter list => intercept only URLs matching at least one filter substring or regex.
 */
object ProxyWhitelistMatcher {
    fun shouldIntercept(
        url: String,
        whitelistFilters: List<String>,
    ): Boolean {
        val active = whitelistFilters.map { it.trim() }.filter { it.isNotEmpty() }
        if (active.isEmpty()) return true
        return active.any { filter ->
            if (filter.startsWith("regex:", ignoreCase = true)) {
                val regex = runCatching { Regex(filter.substring(6), RegexOption.IGNORE_CASE) }.getOrNull()
                regex?.containsMatchIn(url) == true
            } else {
                url.contains(filter, ignoreCase = true) ||
                    runCatching { Regex(filter, RegexOption.IGNORE_CASE).containsMatchIn(url) }.getOrDefault(false)
            }
        }
    }
}
