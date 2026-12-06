package dev.kokako.template

import dev.kokako.har.HarExporter
import dev.kokako.matching.JsonPathEngine
import dev.kokako.model.FlowRecord
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlin.random.Random

/**
 * Renders dynamic mock response templates supporting:
 * - `{{now}}` (ISO-8601 UTC)
 * - `{{timestamp}}` (epoch seconds)
 * - `{{timestamp_ms}}` (epoch milliseconds)
 * - `{{uuid}}` (UUID v4)
 * - `{{request.url}}`, `{{request.method}}`, `{{request.host}}`, `{{request.path}}`
 * - `{{request.query.<key>}}`
 * - `{{request.headers.<key>}}`
 * - `{{request.data.<jsonpath>}}`
 */
object TemplateRenderer {
    private val placeholderRegex = Regex("""\{\{\s*([a-zA-Z0-9_.\[\]*-]+)\s*\}\}""")
    private val json =
        Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

    fun render(
        template: String,
        flow: FlowRecord? = null,
        nowMillis: Long = 0L,
        uuidProvider: () -> String = ::randomUuid,
    ): String {
        if (!template.contains("{{")) return template
        return placeholderRegex.replace(template) { match ->
            val key = match.groupValues[1]
            resolveToken(key, flow, nowMillis, uuidProvider) ?: match.value
        }
    }

    private fun resolveToken(
        key: String,
        flow: FlowRecord?,
        nowMillis: Long,
        uuidProvider: () -> String,
    ): String? =
        when (key) {
            "now" -> {
                HarExporter.formatEpochSecondsIsoUtc(nowMillis / 1000.0)
            }

            "timestamp" -> {
                (nowMillis / 1000L).toString()
            }

            "timestamp_ms" -> {
                nowMillis.toString()
            }

            "uuid" -> {
                uuidProvider()
            }

            "request.url" -> {
                flow?.request?.url
            }

            "request.method" -> {
                flow?.request?.method
            }

            "request.scheme" -> {
                flow?.request?.scheme
            }

            "request.host" -> {
                flow?.request?.host
            }

            "request.port" -> {
                flow?.request?.port
            }

            "request.path" -> {
                flow?.request?.path
            }

            "request.params" -> {
                flow?.request?.params
            }

            else -> {
                when {
                    key.startsWith("request.query.") -> {
                        val paramKey = key.removePrefix("request.query.")
                        flow?.request?.query?.get(paramKey) ?: ""
                    }

                    key.startsWith("request.headers.") -> {
                        val headerKey = key.removePrefix("request.headers.")
                        flow
                            ?.request
                            ?.headers
                            ?.entries
                            ?.firstOrNull { it.key.equals(headerKey, ignoreCase = true) }
                            ?.value ?: ""
                    }

                    key.startsWith("request.data.") -> {
                        val jsonPath = key.removePrefix("request.data.")
                        val root =
                            flow?.request?.jsonData ?: flow?.request?.data?.let { raw ->
                                runCatching { json.parseToJsonElement(raw) }.getOrNull()
                            }
                        val found = JsonPathEngine.searchFirst(root, jsonPath)
                        when (found) {
                            is JsonPrimitive -> found.content
                            null -> ""
                            else -> found.toString()
                        }
                    }

                    else -> {
                        null
                    }
                }
            }
        }

    fun randomUuid(): String {
        val bytes = ByteArray(16)
        Random.nextBytes(bytes)
        bytes[6] = ((bytes[6].toInt() and 0x0f) or 0x40).toByte()
        bytes[8] = ((bytes[8].toInt() and 0x3f) or 0x80).toByte()
        val hex =
            bytes.joinToString("") { b ->
                ((b.toInt() and 0xFF) + 0x100).toString(16).substring(1)
            }
        return "${hex.substring(0, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-${hex.substring(16, 20)}-${hex.substring(20)}"
    }
}
