package dev.kokako.filter

import dev.kokako.model.HostExclusionRule

/**
 * Evaluates whether a destination host[:port] should bypass MITM interception and use raw TCP passthrough.
 * Supported rule patterns:
 * - Exact host: `gateway.icloud.com`
 * - Host + port: `internal.corp:8443`
 * - Wildcard subdomain/suffix: `*.apple.com` (matches both `apple.com` and `push.apple.com`), `ocsp.*`
 * - Regex rule: `regex:.*\.bank\.(com|org)$`
 */
object HostExclusionMatcher {
    val PRESET_APPLE =
        listOf(
            HostExclusionRule("preset-apple-1", "*.apple.com", true, "Apple Services & APNs"),
            HostExclusionRule("preset-apple-2", "*.icloud.com", true, "iCloud Sync"),
            HostExclusionRule("preset-apple-3", "*.mzstatic.com", true, "App Store CDN"),
        )

    val PRESET_GOOGLE =
        listOf(
            HostExclusionRule("preset-google-1", "*.googleapis.com", true, "Google APIs"),
            HostExclusionRule("preset-google-2", "*.gstatic.com", true, "Google Static CDN"),
            HostExclusionRule("preset-google-3", "clients*.google.com", true, "Chrome/Android Telemetry"),
        )

    val PRESET_LOCAL =
        listOf(
            HostExclusionRule("preset-local-1", "localhost", true, "Local loopback"),
            HostExclusionRule("preset-local-2", "127.0.0.1", true, "IPv4 loopback"),
            HostExclusionRule("preset-local-3", "::1", true, "IPv6 loopback"),
        )

    fun isExcluded(
        host: String,
        port: Int? = null,
        rules: List<HostExclusionRule>,
    ): Boolean = findMatchingRule(host, port, rules) != null

    fun findMatchingRule(
        host: String,
        port: Int? = null,
        rules: List<HostExclusionRule>,
    ): HostExclusionRule? {
        val cleanHost =
            host
                .trim()
                .lowercase()
                .removePrefix("[")
                .removeSuffix("]")
        if (cleanHost.isEmpty()) return null
        val hostWithPort = if (port != null && port > 0) "$cleanHost:$port" else cleanHost

        return rules.firstOrNull { rule ->
            rule.enabled && matchesPattern(cleanHost, hostWithPort, rule.pattern)
        }
    }

    fun matchesPattern(
        host: String,
        hostWithPort: String,
        rawPattern: String,
    ): Boolean {
        val pattern = rawPattern.trim()
        if (pattern.isEmpty()) return false

        if (pattern.startsWith("regex:", ignoreCase = true)) {
            val expr = pattern.substring(6).trim()
            val regex = runCatching { Regex(expr, RegexOption.IGNORE_CASE) }.getOrNull() ?: return false
            return regex.containsMatchIn(host) || regex.containsMatchIn(hostWithPort)
        }

        val lowerPattern = pattern.lowercase()

        // If pattern explicitly specifies a port (and isn't bare IPv6), match against hostWithPort
        val hasPort = lowerPattern.count { it == ':' } == 1 && lowerPattern.substringAfter(':').all { it.isDigit() }
        val target = if (hasPort) hostWithPort else host

        // Special convenient wildcard semantics for leading `*.domain.tld`: match both `domain.tld` and `sub.domain.tld`
        if (lowerPattern.startsWith("*.") && !hasPort) {
            val rootDomain = lowerPattern.removePrefix("*.")
            if (target == rootDomain) return true
        }

        if (!lowerPattern.contains('*') && !lowerPattern.contains('?')) {
            return target == lowerPattern
        }

        val wildcardRegex = globToRegex(lowerPattern)
        return wildcardRegex.matches(target)
    }

    private fun globToRegex(glob: String): Regex {
        val sb = StringBuilder("^")
        for (ch in glob) {
            when (ch) {
                '*' -> sb.append(".*")
                '?' -> sb.append('.')
                '.', '+', '(', ')', '|', '^', '$', '[', ']', '{', '}', '\\' -> sb.append('\\').append(ch)
                else -> sb.append(ch)
            }
        }
        sb.append('$')
        return Regex(sb.toString(), RegexOption.IGNORE_CASE)
    }
}
