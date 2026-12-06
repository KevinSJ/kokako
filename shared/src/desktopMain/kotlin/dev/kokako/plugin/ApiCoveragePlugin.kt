package dev.kokako.plugin

import dev.kokako.model.ApiCoverageEndpoint
import dev.kokako.model.FlowRecord
import dev.kokako.model.FlowSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Built-in API Coverage plugin inspired by `lyrebird-api-coverage`:
 * tracks unique endpoints normalized with `{id}`, hit counts, mock vs proxy ratio, errors, and average latency.
 */
class ApiCoveragePlugin : KokakoPlugin {
    override val id: String = "builtin.api-coverage"
    override val name: String = "API Coverage Tracker"
    override val version: String = "0.1.0"
    override val description: String = "Tracks unique endpoint hit counts, mock coverage %, status codes, and latency"

    private val json = Json { prettyPrint = true }
    private val map = linkedMapOf<String, MutableCoverageStats>()

    private val _endpoints = MutableStateFlow<List<ApiCoverageEndpoint>>(emptyList())
    val endpoints: StateFlow<List<ApiCoverageEndpoint>> = _endpoints.asStateFlow()

    private class MutableCoverageStats(
        val method: String,
        val pathTemplate: String,
        val host: String,
        var hitCount: Int = 0,
        var mockedCount: Int = 0,
        var proxiedCount: Int = 0,
        var errorCount: Int = 0,
        var totalDurationMs: Long = 0,
        var lastStatusCode: Int = 0,
        var lastSeenTimestamp: Double = 0.0,
    )

    @Synchronized
    override fun onFlow(flow: FlowRecord) {
        val template = normalizePath(flow.request.path)
        val key = "${flow.request.method} ${flow.request.host}$template"
        val stats =
            map.getOrPut(key) {
                MutableCoverageStats(flow.request.method, template, flow.request.host)
            }
        stats.hitCount += 1
        if (flow.source == FlowSource.MOCK) {
            stats.mockedCount += 1
        } else if (flow.source == FlowSource.PROXY) {
            stats.proxiedCount += 1
        }
        if (flow.isError) stats.errorCount += 1
        stats.totalDurationMs += flow.durationMs
        stats.lastStatusCode = flow.response.code
        stats.lastSeenTimestamp = flow.startTime

        refreshSnapshot()
    }

    @Synchronized
    fun reset() {
        map.clear()
        _endpoints.value = emptyList()
    }

    fun exportReportJson(): String = json.encodeToString(_endpoints.value)

    override fun statusBarText(): String = "${_endpoints.value.size} endpoints"

    private fun refreshSnapshot() {
        _endpoints.value =
            map.values
                .map { s ->
                    ApiCoverageEndpoint(
                        method = s.method,
                        pathTemplate = s.pathTemplate,
                        host = s.host,
                        hitCount = s.hitCount,
                        mockedCount = s.mockedCount,
                        proxiedCount = s.proxiedCount,
                        errorCount = s.errorCount,
                        avgDurationMs = if (s.hitCount > 0) s.totalDurationMs / s.hitCount else 0L,
                        lastStatusCode = s.lastStatusCode,
                        lastSeenTimestamp = s.lastSeenTimestamp,
                    )
                }.sortedByDescending { it.hitCount }
    }

    companion object {
        private val uuidRegex = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
        private val digitsRegex = Regex("^\\d+$")

        fun normalizePath(rawPath: String): String {
            if (rawPath.isBlank() || rawPath == "/") return "/"
            return rawPath.split('/').joinToString("/") { segment ->
                when {
                    segment.isEmpty() -> ""
                    digitsRegex.matches(segment) -> "{id}"
                    uuidRegex.matches(segment) -> "{uuid}"
                    else -> segment
                }
            }
        }
    }
}
