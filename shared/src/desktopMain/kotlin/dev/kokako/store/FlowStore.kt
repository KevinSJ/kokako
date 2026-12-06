package dev.kokako.store

import dev.kokako.model.FlowRecord
import dev.kokako.model.FlowSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Thread-safe bounded ring store for captured HTTP/HTTPS flows.
 */
class FlowStore(
    private val maxFlows: Int = 2000,
) {
    private val _flows = MutableStateFlow<List<FlowRecord>>(emptyList())
    val flows: StateFlow<List<FlowRecord>> = _flows.asStateFlow()

    @Synchronized
    fun add(flow: FlowRecord) {
        val next = ArrayList<FlowRecord>(minOf(_flows.value.size + 1, maxFlows))
        next.add(flow)
        val remaining = maxFlows - 1
        val current = _flows.value
        for (i in 0 until minOf(current.size, remaining)) {
            next.add(current[i])
        }
        _flows.value = next
    }

    fun getById(id: String): FlowRecord? = _flows.value.firstOrNull { it.id == id }

    @Synchronized
    fun deleteByIds(ids: Set<String>) {
        if (ids.isEmpty()) return
        _flows.value = _flows.value.filterNot { it.id in ids }
    }

    @Synchronized
    fun clear() {
        _flows.value = emptyList()
    }

    fun mockHitCount(): Int = _flows.value.count { it.source == FlowSource.MOCK }
}
