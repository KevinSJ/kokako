package dev.kokako.curl

import dev.kokako.model.FlowRecord

/**
 * Generates shell-safe `curl` commands from captured [FlowRecord] objects.
 */
object CurlGenerator {
    private val skipHeaders = setOf("content-length", "host", "connection")

    fun generate(flow: FlowRecord): String =
        buildString {
            append("curl -X ${shellQuote(flow.request.method)} ${shellQuote(flow.request.url)}")
            flow.request.allHeaders().forEach { (k, v) ->
                if (k.lowercase() !in skipHeaders) {
                    append(" \\\n  -H ${shellQuote("$k: $v")}")
                }
            }
            val body = flow.request.data
            if (body.isNotEmpty() && !flow.request.isBinary) {
                append(" \\\n  --data-raw ${shellQuote(body)}")
            }
        }

    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\"'\"'") + "'"
}
