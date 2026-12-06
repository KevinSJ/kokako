package dev.kokako.rpc

import dev.kokako.config.ConfigManager
import dev.kokako.dm.DataManager
import dev.kokako.model.FlowRecord
import dev.kokako.model.HeaderOperation
import dev.kokako.model.HeaderRule
import dev.kokako.model.HeaderTarget
import dev.kokako.model.HostExclusionRule
import dev.kokako.model.KokakoBuildInfo
import dev.kokako.model.MockDataItem
import dev.kokako.model.MockNode
import dev.kokako.model.MockRequestSpec
import dev.kokako.model.MockResponseSpec
import dev.kokako.model.TempMockItem
import dev.kokako.model.WorkMode
import dev.kokako.platform.PlatformInfo
import dev.kokako.proxy.FlowPipeline
import dev.kokako.store.FlowStore
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.UUID

/**
 * JSON-RPC 2.0 dispatcher shared between Chrome Native Messaging host bridges
 * and the HTTP `/api/rpc` endpoint.
 */
class KokakoRpcHandler(
    private val configManager: ConfigManager,
    private val dataManager: DataManager,
    private val flowStore: FlowStore,
    private val pipeline: FlowPipeline,
    private val proxyPortProvider: () -> Int,
    private val mockPortProvider: () -> Int,
) {
    private val json =
        Json {
            prettyPrint = false
            ignoreUnknownKeys = true
            encodeDefaults = true
            isLenient = true
        }

    fun handleJson(rawBody: String): String {
        val reqObj =
            runCatching { json.parseToJsonElement(rawBody).jsonObject }.getOrNull()
                ?: return errorResponse(JsonNull, -32700, "Parse error: expected JSON object")

        val reqId = reqObj["id"] ?: JsonNull
        val method = reqObj["method"]?.jsonPrimitive?.contentOrNull?.trim()
        if (method.isNullOrEmpty()) {
            return errorResponse(reqId, -32600, "Invalid Request: missing method")
        }

        val params =
            when (val p = reqObj["params"]) {
                null, JsonNull -> JsonObject(emptyMap())
                is JsonObject -> p
                else -> return errorResponse(reqId, -32602, "Invalid params: expected JSON object")
            }

        return runCatching {
            val result: JsonElement =
                when (method) {
                    "system.ping" -> {
                        handlePing()
                    }

                    "system.status" -> {
                        handleStatus()
                    }

                    "flows.list" -> {
                        handleFlowsList(params)
                    }

                    "flows.clear" -> {
                        flowStore.clear()
                        buildJsonObject { put("cleared", true) }
                    }

                    "mocks.list" -> {
                        handleMocksList()
                    }

                    "mocks.create" -> {
                        handleMocksCreate(params)
                    }

                    "mocks.createFromFlow" -> {
                        handleMocksCreateFromFlow(params)
                    }

                    "mocks.updateTemp" -> {
                        handleMocksUpdateTemp(params)
                    }

                    "mocks.toggleTemp" -> {
                        handleMocksToggleTemp(params)
                    }

                    "mocks.deleteTemp" -> {
                        handleMocksDeleteTemp(params)
                    }

                    "mocks.activateGroup" -> {
                        handleMocksActivateGroup(params)
                    }

                    "headers.list" -> {
                        handleHeadersList()
                    }

                    "headers.upsert" -> {
                        handleHeadersUpsert(params)
                    }

                    "headers.toggle" -> {
                        handleHeadersToggle(params)
                    }

                    "headers.delete" -> {
                        handleHeadersDelete(params)
                    }

                    "exclusions.list" -> {
                        encodeExclusions(configManager.config.value.excludeHosts)
                    }

                    "exclusions.add" -> {
                        val pattern = params.stringOrNull("pattern").orEmpty().trim()
                        require(pattern.isNotEmpty()) { "pattern must not be empty" }
                        val note = params.stringOrNull("note").orEmpty()
                        val updated = configManager.addExcludeHost(pattern, note)
                        encodeExclusions(updated.excludeHosts)
                    }

                    "exclusions.delete" -> {
                        val id = params.stringOrNull("id").orEmpty()
                        require(id.isNotEmpty()) { "id must not be empty" }
                        val updated = configManager.removeExcludeHost(id)
                        encodeExclusions(updated.excludeHosts)
                    }

                    "proxy.setMode" -> {
                        handleProxySetMode(params)
                    }

                    else -> {
                        return errorResponse(reqId, -32601, "Method not found: $method")
                    }
                }
            successResponse(reqId, result)
        }.getOrElse { err ->
            val code = if (err is IllegalArgumentException) -32602 else -32603
            errorResponse(reqId, code, err.message ?: "Internal RPC error")
        }
    }

    private fun handlePing(): JsonObject =
        buildJsonObject {
            put("pong", true)
            put("version", KokakoBuildInfo.VERSION)
        }

    private fun handleStatus(): JsonObject {
        val cfg = configManager.config.value
        val proxyP = proxyPortProvider().takeIf { it > 0 } ?: cfg.proxyPort
        val mockP = mockPortProvider().takeIf { it > 0 } ?: cfg.mockPort
        return buildJsonObject {
            put("version", KokakoBuildInfo.VERSION)
            put("ip", cfg.selectedIp.ifBlank { PlatformInfo.primaryLocalIp() })
            put("proxyPort", proxyP)
            put("mockPort", mockP)
            put("workMode", pipeline.workMode.value.apiValue)
            put("diffMode", pipeline.diffMode.value)
            put("activatedGroupId", dataManager.activatedGroupId.value?.let { JsonPrimitive(it) } ?: JsonNull)
            put("activatedGroupName", dataManager.activatedGroupName.value?.let { JsonPrimitive(it) } ?: JsonNull)
            put("flowCount", flowStore.flows.value.size)
            put("tempMockCount", dataManager.tempMockStore.items.value.size)
            put("headerRuleCount", cfg.headerRules.size)
            put("excludedHostCount", cfg.excludeHosts.count { it.enabled })
        }
    }

    private fun handleFlowsList(params: JsonObject): JsonObject {
        val limit = (params["limit"]?.jsonPrimitive?.intOrNull ?: 40).coerceIn(1, 200)
        val hostFilter =
            params
                .stringOrNull("host")
                ?.trim()
                ?.lowercase()
                .orEmpty()
        val search =
            params
                .stringOrNull("search")
                ?.trim()
                ?.lowercase()
                .orEmpty()

        val filtered =
            flowStore.flows.value
                .asSequence()
                .filter { flow ->
                    val hostOk =
                        hostFilter.isEmpty() ||
                            flow.request.host
                                .lowercase()
                                .contains(hostFilter)
                    val searchOk =
                        search.isEmpty() ||
                            flow.request.url
                                .lowercase()
                                .contains(search) ||
                            flow.request.method
                                .lowercase()
                                .contains(search) ||
                            flow.response.code
                                .toString()
                                .contains(search)
                    hostOk && searchOk
                }.take(limit)
                .toList()

        return buildJsonObject {
            put(
                "flows",
                buildJsonArray {
                    filtered.forEach { add(encodeFlowSummary(it)) }
                },
            )
        }
    }

    private fun handleMocksList(): JsonObject {
        val rootId = dataManager.rootNode.value.id
        val groups =
            dataManager
                .getAllNodes()
                .filter { it.isGroup && it.id != rootId }
                .map { encodeGroupSummary(it) }
        val temps = dataManager.tempMockStore.items.value
        return buildJsonObject {
            put("activatedGroupId", dataManager.activatedGroupId.value?.let { JsonPrimitive(it) } ?: JsonNull)
            put("activatedGroupName", dataManager.activatedGroupName.value?.let { JsonPrimitive(it) } ?: JsonNull)
            put("groups", JsonArray(groups))
            put(
                "tempMocks",
                buildJsonArray {
                    temps.forEach { add(json.encodeToJsonElement(TempMockItem.serializer(), it)) }
                },
            )
        }
    }

    private fun handleMocksCreate(params: JsonObject): JsonObject {
        val urlPattern = params.stringOrNull("urlPattern")?.trim().orEmpty()
        require(urlPattern.isNotEmpty()) { "urlPattern is required" }

        val mode = params.stringOrNull("mode")?.lowercase() ?: "temp"
        val method =
            params
                .stringOrNull("method")
                ?.trim()
                ?.uppercase()
                .orEmpty()
        val statusCode = (params["statusCode"]?.jsonPrimitive?.intOrNull ?: 200).coerceIn(100, 599)
        val responseBody = params.stringOrNull("responseBody") ?: "{}"
        val enabled = params["enabled"]?.jsonPrimitive?.booleanOrNull ?: true
        val name =
            params.stringOrNull("name")?.trim()?.takeIf { it.isNotEmpty() }
                ?: "[Chrome] ${method.ifBlank { "ANY" }} $urlPattern"
        val respHeaders = parseHeadersMap(params["responseHeaders"])
        val effectiveRespHeaders =
            if (respHeaders.isEmpty()) {
                mapOf("Content-Type" to "application/json")
            } else {
                respHeaders
            }

        val rule =
            buildJsonObject {
                put("request.url", urlPattern)
                if (method.isNotEmpty() && method != "ANY") {
                    put("request.method", "^${Regex.escape(method)}$")
                }
            }

        val id = if (mode == "group") UUID.randomUUID().toString() else "temp-${UUID.randomUUID()}"
        val mockData =
            MockDataItem(
                id = id,
                name = name,
                rule = rule,
                request =
                    MockRequestSpec(
                        url = urlPattern,
                        method = method.ifBlank { "GET" },
                    ),
                response =
                    MockResponseSpec(
                        code = statusCode,
                        headers = effectiveRespHeaders,
                        data = responseBody,
                    ),
            )

        return if (mode == "group") {
            val targetGroupId =
                params.stringOrNull("groupId")?.takeIf { it.isNotBlank() && dataManager.getNode(it)?.isGroup == true }
                    ?: dataManager.activatedGroupId.value
                    ?: ensureDefaultBrowserGroup()
            val addedNode = dataManager.addData(targetGroupId, mockData)
            if (dataManager.activatedGroupId.value == null) {
                dataManager.activate(targetGroupId)
            }
            val savedItem = dataManager.getDataItem(addedNode.id) ?: mockData.copy(id = addedNode.id)
            buildJsonObject {
                put("mode", "group")
                put("groupId", targetGroupId)
                put("item", json.encodeToJsonElement(MockDataItem.serializer(), savedItem))
            }
        } else {
            val temp =
                TempMockItem(
                    id = id,
                    name = name,
                    enabled = enabled,
                    data = mockData,
                )
            dataManager.tempMockStore.addOrUpdate(temp)
            buildJsonObject {
                put("mode", "temp")
                put("item", json.encodeToJsonElement(TempMockItem.serializer(), temp))
            }
        }
    }

    private fun handleMocksCreateFromFlow(params: JsonObject): JsonObject {
        val flowId = params.stringOrNull("flowId")?.trim().orEmpty()
        require(flowId.isNotEmpty()) { "flowId is required" }
        val flow = flowStore.getById(flowId) ?: throw IllegalArgumentException("Flow not found: $flowId")
        val mode = params.stringOrNull("mode")?.lowercase() ?: "temp"

        return if (mode == "group") {
            val targetGroupId =
                params.stringOrNull("groupId")?.takeIf { it.isNotBlank() && dataManager.getNode(it)?.isGroup == true }
                    ?: dataManager.activatedGroupId.value
                    ?: ensureDefaultBrowserGroup()
            val node = dataManager.saveFlowToGroup(flow, targetGroupId)
            if (dataManager.activatedGroupId.value == null) {
                dataManager.activate(targetGroupId)
            }
            val savedItem = dataManager.getDataItem(node.id)
            buildJsonObject {
                put("mode", "group")
                put("groupId", targetGroupId)
                put("node", json.encodeToJsonElement(MockNode.serializer(), node))
                if (savedItem != null) {
                    put("item", json.encodeToJsonElement(MockDataItem.serializer(), savedItem))
                }
            }
        } else {
            val temp = dataManager.tempMockStore.addFromFlow(flow)
            buildJsonObject {
                put("mode", "temp")
                put("item", json.encodeToJsonElement(TempMockItem.serializer(), temp))
            }
        }
    }

    private fun handleMocksUpdateTemp(params: JsonObject): JsonObject {
        val id = params.stringOrNull("id")?.trim().orEmpty()
        require(id.isNotEmpty()) { "id is required" }
        val existing =
            dataManager.tempMockStore.items.value
                .firstOrNull { it.id == id }
                ?: throw IllegalArgumentException("Temp mock not found: $id")

        val nextMethod = params.stringOrNull("method")?.trim()?.uppercase()
        val nextUrl = params.stringOrNull("urlPattern")?.trim()
        val nextRule =
            if (nextUrl != null || nextMethod != null) {
                buildJsonObject {
                    val u = nextUrl ?: existing.data.request.url
                    val m = nextMethod ?: existing.data.request.method
                    put("request.url", u)
                    if (m.isNotBlank() && m != "ANY") {
                        put("request.method", "^${Regex.escape(m)}$")
                    }
                }
            } else {
                existing.data.rule
            }

        val nextHeaders =
            if (params.containsKey("responseHeaders")) {
                parseHeadersMap(params["responseHeaders"])
            } else {
                existing.data.response.headers
            }

        val nextData =
            existing.data.copy(
                name = params.stringOrNull("name")?.trim()?.ifEmpty { null } ?: existing.data.name,
                rule = nextRule,
                request =
                    existing.data.request.copy(
                        url = nextUrl ?: existing.data.request.url,
                        method = nextMethod ?: existing.data.request.method,
                    ),
                response =
                    existing.data.response.copy(
                        code = params["statusCode"]?.jsonPrimitive?.intOrNull?.coerceIn(100, 599) ?: existing.data.response.code,
                        headers = nextHeaders,
                        data = params.stringOrNull("responseBody") ?: existing.data.response.data,
                    ),
            )
        val updated =
            existing.copy(
                name = params.stringOrNull("name")?.trim()?.ifEmpty { null } ?: existing.name,
                enabled = params["enabled"]?.jsonPrimitive?.booleanOrNull ?: existing.enabled,
                data = nextData,
            )
        dataManager.tempMockStore.addOrUpdate(updated)
        return buildJsonObject {
            put("item", json.encodeToJsonElement(TempMockItem.serializer(), updated))
        }
    }

    private fun handleMocksToggleTemp(params: JsonObject): JsonObject {
        val id = params.stringOrNull("id")?.trim().orEmpty()
        require(id.isNotEmpty()) { "id is required" }
        dataManager.tempMockStore.toggleEnabled(id)
        val item =
            dataManager.tempMockStore.items.value
                .firstOrNull { it.id == id }
        return buildJsonObject {
            put("id", id)
            put("enabled", item?.enabled ?: false)
        }
    }

    private fun handleMocksDeleteTemp(params: JsonObject): JsonObject {
        val id = params.stringOrNull("id")?.trim().orEmpty()
        require(id.isNotEmpty()) { "id is required" }
        dataManager.tempMockStore.delete(setOf(id))
        return buildJsonObject {
            put("deleted", true)
            put("id", id)
        }
    }

    private fun handleMocksActivateGroup(params: JsonObject): JsonObject {
        val id = params.stringOrNull("id")?.trim()
        if (id.isNullOrEmpty()) {
            dataManager.deactivate()
            return buildJsonObject {
                put("activatedGroupId", JsonNull)
                put("activatedGroupName", JsonNull)
            }
        }
        val ok = dataManager.activate(id)
        require(ok) { "Group not found: $id" }
        return buildJsonObject {
            put("activatedGroupId", dataManager.activatedGroupId.value?.let { JsonPrimitive(it) } ?: JsonNull)
            put("activatedGroupName", dataManager.activatedGroupName.value?.let { JsonPrimitive(it) } ?: JsonNull)
        }
    }

    private fun handleHeadersList(): JsonObject =
        buildJsonObject {
            put(
                "rules",
                buildJsonArray {
                    configManager.config.value.headerRules.forEach {
                        add(json.encodeToJsonElement(HeaderRule.serializer(), it))
                    }
                },
            )
        }

    private fun handleHeadersUpsert(params: JsonObject): JsonObject {
        val headerName = params.stringOrNull("headerName")?.trim().orEmpty()
        require(headerName.isNotEmpty()) { "headerName is required" }

        val targetRaw = params.stringOrNull("target")?.uppercase() ?: "REQUEST"
        val target =
            runCatching { HeaderTarget.valueOf(targetRaw) }.getOrElse {
                throw IllegalArgumentException("Invalid header target: $targetRaw")
            }

        val opRaw = params.stringOrNull("operation")?.uppercase() ?: "SET"
        val operation =
            runCatching { HeaderOperation.valueOf(opRaw) }.getOrElse {
                throw IllegalArgumentException("Invalid header operation: $opRaw")
            }

        val id = params.stringOrNull("id")?.trim()?.takeIf { it.isNotEmpty() } ?: "hdr-${UUID.randomUUID()}"
        val urlPattern = params.stringOrNull("urlPattern")?.trim()?.ifEmpty { "*" } ?: "*"
        val headerValue = params.stringOrNull("headerValue").orEmpty()
        val enabled = params["enabled"]?.jsonPrimitive?.booleanOrNull ?: true
        val name =
            params.stringOrNull("name")?.trim()?.takeIf { it.isNotEmpty() }
                ?: "${target.name} ${operation.name} $headerName"

        val rule =
            HeaderRule(
                id = id,
                name = name,
                urlPattern = urlPattern,
                target = target,
                operation = operation,
                headerName = headerName,
                headerValue = headerValue,
                enabled = enabled,
            )
        val updatedCfg = configManager.upsertHeaderRule(rule)
        val savedRule = updatedCfg.headerRules.firstOrNull { it.id == rule.id } ?: rule
        return buildJsonObject {
            put("rule", json.encodeToJsonElement(HeaderRule.serializer(), savedRule))
            put(
                "rules",
                buildJsonArray {
                    updatedCfg.headerRules.forEach { add(json.encodeToJsonElement(HeaderRule.serializer(), it)) }
                },
            )
        }
    }

    private fun handleHeadersToggle(params: JsonObject): JsonObject {
        val id = params.stringOrNull("id")?.trim().orEmpty()
        require(id.isNotEmpty()) { "id is required" }
        val updatedCfg = configManager.toggleHeaderRule(id)
        return buildJsonObject {
            put(
                "rules",
                buildJsonArray {
                    updatedCfg.headerRules.forEach { add(json.encodeToJsonElement(HeaderRule.serializer(), it)) }
                },
            )
        }
    }

    private fun handleHeadersDelete(params: JsonObject): JsonObject {
        val id = params.stringOrNull("id")?.trim().orEmpty()
        require(id.isNotEmpty()) { "id is required" }
        val updatedCfg = configManager.removeHeaderRule(id)
        return buildJsonObject {
            put(
                "rules",
                buildJsonArray {
                    updatedCfg.headerRules.forEach { add(json.encodeToJsonElement(HeaderRule.serializer(), it)) }
                },
            )
        }
    }

    private fun handleProxySetMode(params: JsonObject): JsonObject {
        params.stringOrNull("workMode")?.let { raw ->
            val mode = WorkMode.fromApi(raw) ?: throw IllegalArgumentException("Unknown workMode: $raw")
            pipeline.setWorkMode(mode)
        }
        params["diffMode"]?.jsonPrimitive?.booleanOrNull?.let { diff ->
            pipeline.setDiffMode(diff)
        }
        return buildJsonObject {
            put("workMode", pipeline.workMode.value.apiValue)
            put("diffMode", pipeline.diffMode.value)
        }
    }

    private fun ensureDefaultBrowserGroup(): String {
        val rootId = dataManager.rootNode.value.id
        val existing =
            dataManager
                .getAllNodes()
                .firstOrNull { it.isGroup && it.id != rootId && it.name.equals("Browser Mocks", ignoreCase = true) }
        return existing?.id ?: dataManager.addGroup(parentId = rootId, name = "Browser Mocks").id
    }

    private fun encodeExclusions(rules: List<HostExclusionRule>): JsonObject =
        buildJsonObject {
            put(
                "rules",
                buildJsonArray {
                    rules.forEach { add(json.encodeToJsonElement(HostExclusionRule.serializer(), it)) }
                },
            )
        }

    private fun encodeFlowSummary(flow: FlowRecord): JsonObject {
        val previewLimit = 65_536
        val respBody =
            if (flow.response.data.length > previewLimit) {
                flow.response.data.take(previewLimit)
            } else {
                flow.response.data
            }
        return buildJsonObject {
            put("id", flow.id)
            put("source", flow.source.label)
            put("method", flow.request.method)
            put("url", flow.request.url)
            put("host", flow.request.host)
            put("path", flow.request.path)
            put("statusCode", flow.response.code)
            put("durationMs", flow.durationMs)
            put("size", flow.size)
            put("isModified", flow.isModified)
            put(
                "requestHeaders",
                buildJsonObject {
                    flow.request.headers.forEach { (k, v) -> put(k, v) }
                },
            )
            put(
                "responseHeaders",
                buildJsonObject {
                    flow.response.headers.forEach { (k, v) -> put(k, v) }
                },
            )
            put("responseBody", respBody)
        }
    }

    private fun encodeGroupSummary(node: MockNode): JsonObject =
        buildJsonObject {
            put("id", node.id)
            put("name", node.name)
            put("childCount", node.children.count { !it.isGroup })
        }

    private fun parseHeadersMap(elem: JsonElement?): Map<String, String> {
        val obj = elem as? JsonObject ?: return emptyMap()
        val out = linkedMapOf<String, String>()
        obj.forEach { (k, v) ->
            val key = k.trim()
            if (key.isNotEmpty()) {
                out[key] = v.jsonPrimitive.contentOrNull.orEmpty()
            }
        }
        return out
    }

    private fun JsonObject.stringOrNull(key: String): String? = this[key]?.takeUnless { it is JsonNull }?.jsonPrimitive?.contentOrNull

    private fun successResponse(
        id: JsonElement,
        result: JsonElement,
    ): String {
        val obj =
            buildJsonObject {
                put("jsonrpc", "2.0")
                put("id", id)
                put("result", result)
            }
        return json.encodeToString(obj)
    }

    private fun errorResponse(
        id: JsonElement,
        code: Int,
        message: String,
    ): String {
        val obj =
            buildJsonObject {
                put("jsonrpc", "2.0")
                put("id", id)
                put(
                    "error",
                    buildJsonObject {
                        put("code", code)
                        put("message", message)
                    },
                )
            }
        return json.encodeToString(obj)
    }
}
