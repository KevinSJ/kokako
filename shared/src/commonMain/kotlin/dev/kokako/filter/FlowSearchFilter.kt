package dev.kokako.filter

import dev.kokako.model.FlowRecord
import dev.kokako.model.FlowSource

enum class QuickFlowFilter(
    val label: String,
) {
    ALL("All"),
    MOCK("Mocked"),
    PROXY("Proxied"),
    DIFF("Diff"),
    ERRORS("Errors (4xx/5xx)"),
}

/**
 * Implements Lyrebird Inspector multi-keyword search:
 * - Space-separated clauses use AND logic.
 * - Pipe `|` within a clause uses OR logic.
 */
object FlowSearchFilter {
    fun matches(
        flow: FlowRecord,
        searchQuery: String,
        quickFilter: QuickFlowFilter = QuickFlowFilter.ALL,
    ): Boolean {
        val passesQuick =
            when (quickFilter) {
                QuickFlowFilter.ALL -> true
                QuickFlowFilter.MOCK -> flow.source == FlowSource.MOCK
                QuickFlowFilter.PROXY -> flow.source == FlowSource.PROXY
                QuickFlowFilter.DIFF -> flow.isDiff
                QuickFlowFilter.ERRORS -> flow.isError
            }
        if (!passesQuick) return false

        val trimmed = searchQuery.trim()
        if (trimmed.isEmpty()) return true

        val searchable = buildSearchableText(flow)
        val andTerms = trimmed.split(Regex("\\s+")).filter { it.isNotEmpty() }
        return andTerms.all { andTerm ->
            val orOptions = andTerm.split('|').filter { it.isNotEmpty() }
            orOptions.any { option -> searchable.contains(option, ignoreCase = true) }
        }
    }

    private fun buildSearchableText(flow: FlowRecord): String =
        buildString {
            append(flow.request.method).append(' ')
            append(flow.request.url).append(' ')
            append(flow.request.host).append(' ')
            append(flow.request.path).append(' ')
            append(flow.response.code).append(' ')
            append(flow.source.label).append(' ')
            flow.mockGroupName?.let { append(it).append(' ') }
            flow.mockDataName?.let { append(it).append(' ') }
            if (flow.request.data.length <= 8192) append(flow.request.data).append(' ')
            if (flow.response.data.length <= 8192) append(flow.response.data)
        }
}
