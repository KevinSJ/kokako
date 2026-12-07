package dev.kokako.dm

import dev.kokako.matching.MatchRules
import dev.kokako.model.FlowRecord
import dev.kokako.model.MockDataItem
import dev.kokako.model.MockRequestSpec
import dev.kokako.model.MockResponseSpec
import dev.kokako.model.TempMockItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.util.UUID

/**
 * Ephemeral in-memory mock overrides triggered from Inspector's 'M' button.
 * Evaluated before persistent activated mock groups.
 */
class TempMockStore {
    private val _items = MutableStateFlow<List<TempMockItem>>(emptyList())
    val items: StateFlow<List<TempMockItem>> = _items.asStateFlow()

    @Synchronized
    fun addFromFlow(flow: FlowRecord): TempMockItem {
        val id = "temp-${UUID.randomUUID()}"
        val pathName = flow.request.path.ifBlank { "/" }
        val authority = if (flow.request.port.isNotBlank()) "${flow.request.host}:${flow.request.port}" else flow.request.host
        val rule: JsonObject =
            buildJsonObject {
                put("request.url", JsonPrimitive(Regex.escape(authority + pathName)))
                put("request.method", JsonPrimitive("^${Regex.escape(flow.request.method)}$"))
            }
        val item =
            TempMockItem(
                id = id,
                name = "[Temp] ${flow.request.method} $pathName",
                enabled = true,
                data =
                    MockDataItem(
                        id = id,
                        name = pathName,
                        rule = rule,
                        request =
                            MockRequestSpec(
                                url = flow.request.url,
                                method = flow.request.method,
                                headers = flow.request.headers,
                                data = flow.request.data,
                                rawHeaders = flow.request.allHeaders(),
                            ),
                        response =
                            MockResponseSpec(
                                code = if (flow.response.code in 100..599) flow.response.code else 200,
                                headers = flow.response.headers.ifEmpty { mapOf("Content-Type" to "application/json") },
                                data = flow.response.data,
                                rawHeaders =
                                    flow.response.allHeaders().ifEmpty {
                                        listOf(dev.kokako.model.HeaderEntry("Content-Type", "application/json"))
                                    },
                            ),
                    ),
            )
        _items.value = listOf(item) + _items.value
        return item
    }

    @Synchronized
    fun addOrUpdate(item: TempMockItem) {
        val filtered = _items.value.filterNot { it.id == item.id }
        _items.value = listOf(item) + filtered
    }

    @Synchronized
    fun toggleEnabled(id: String) {
        _items.value =
            _items.value.map {
                if (it.id == id) it.copy(enabled = !it.enabled) else it
            }
    }

    @Synchronized
    fun delete(ids: Set<String>) {
        _items.value = _items.value.filterNot { it.id in ids }
    }

    @Synchronized
    fun clear() {
        _items.value = emptyList()
    }

    fun match(
        flow: FlowRecord,
        andLogic: Boolean,
    ): MockDataItem? {
        val flowJson = MatchRules.flowToJsonObject(flow)
        return _items.value
            .firstOrNull { it.enabled && MatchRules.match(flowJson, it.data.rule, andLogic) }
            ?.data
    }
}
