package dev.kokako.api

import dev.kokako.ca.CertificateAuthority
import dev.kokako.ca.QrCodeRenderer
import dev.kokako.config.ConfigManager
import dev.kokako.dm.DataManager
import dev.kokako.dm.SnapshotArchiver
import dev.kokako.extension.ExtensionEngine
import dev.kokako.har.HarExporter
import dev.kokako.model.BandwidthPreset
import dev.kokako.model.HeaderOperation
import dev.kokako.model.HeaderRule
import dev.kokako.model.HeaderTarget
import dev.kokako.model.KokakoBuildInfo
import dev.kokako.model.MockDataItem
import dev.kokako.model.MockLabel
import dev.kokako.model.TempMockItem
import dev.kokako.model.WorkMode
import dev.kokako.platform.PlatformInfo
import dev.kokako.plugin.PluginManager
import dev.kokako.proxy.FlowPipeline
import dev.kokako.rpc.KokakoRpcHandler
import dev.kokako.store.EventBus
import dev.kokako.store.FlowStore
import dev.kokako.store.NoticeCenter
import dev.kokako.template.TemplateRenderer
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.install
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.netty.NettyApplicationEngine
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.cors.routing.CORS
import io.ktor.server.request.httpMethod
import io.ktor.server.request.queryString
import io.ktor.server.request.receive
import io.ktor.server.request.receiveText
import io.ktor.server.request.uri
import io.ktor.server.response.header
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.nio.file.Files

class KokakoApiServer(
    private val configManager: ConfigManager,
    private val ca: CertificateAuthority,
    private val dataManager: DataManager,
    private val extensionEngine: ExtensionEngine,
    private val pluginManager: PluginManager,
    private val flowStore: FlowStore,
    private val eventBus: EventBus,
    private val noticeCenter: NoticeCenter,
    private val pipeline: FlowPipeline,
    private val proxyPortProvider: () -> Int,
) {
    private val json =
        Json {
            prettyPrint = false
            ignoreUnknownKeys = true
            encodeDefaults = true
            isLenient = true
        }

    val rpcHandler =
        KokakoRpcHandler(
            configManager = configManager,
            dataManager = dataManager,
            flowStore = flowStore,
            pipeline = pipeline,
            proxyPortProvider = proxyPortProvider,
            mockPortProvider = { _boundPort.value.takeIf { it > 0 } ?: configManager.config.value.mockPort },
        )

    internal var server: EmbeddedServer<NettyApplicationEngine, NettyApplicationEngine.Configuration>? = null
        private set

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val _boundPort = MutableStateFlow(0)
    val boundPort: StateFlow<Int> = _boundPort.asStateFlow()

    @Synchronized
    fun start(port: Int = configManager.config.value.mockPort): Int {
        if (_isRunning.value) stop()

        val engine =
            embeddedServer(Netty, host = "0.0.0.0", port = port) {
                install(ContentNegotiation) {
                    json(json)
                }
                install(CORS) {
                    anyHost()
                    allowMethod(HttpMethod.Get)
                    allowMethod(HttpMethod.Post)
                    allowMethod(HttpMethod.Put)
                    allowMethod(HttpMethod.Delete)
                    allowMethod(HttpMethod.Options)
                    allowNonSimpleContentTypes = true
                    allowHeader(HttpHeaders.ContentType)
                    allowHeader(HttpHeaders.Authorization)
                    allowHeader(HttpHeaders.Accept)
                }

                routing {
                    // Direct-connect Mock & Proxy Endpoint (/mock/...)
                    route("/mock/{...}") {
                        handle { handleDirectMock(call) }
                    }
                    route("/mock") {
                        handle { handleDirectMock(call) }
                    }

                    // Lyrebird-compatible REST API + Kokako Extensions
                    route("/api") {
                        get("/status") {
                            val cfg = configManager.config.value
                            val proxyP = proxyPortProvider().takeIf { it > 0 } ?: cfg.proxyPort
                            val mockP = _boundPort.value.takeIf { it > 0 } ?: cfg.mockPort
                            call.respondOk(
                                "ip" to JsonPrimitive(cfg.selectedIp.ifBlank { PlatformInfo.primaryLocalIp() }),
                                "mock.port" to JsonPrimitive(mockP),
                                "proxy.port" to JsonPrimitive(proxyP),
                                "version" to JsonPrimitive(KokakoBuildInfo.VERSION),
                                "work_mode" to JsonPrimitive(pipeline.workMode.value.apiValue),
                                "diff_mode" to JsonPrimitive(pipeline.diffMode.value),
                            )
                        }

                        // --- Flows & HAR ---
                        get("/flow") {
                            val list =
                                flowStore.flows.value.map { flow ->
                                    buildJsonObject {
                                        put("id", flow.id)
                                        put("size", flow.size)
                                        put("duration", flow.durationSeconds)
                                        put("start_time", flow.startTime)
                                        put("status", flow.status)
                                        put("source", flow.source.label)
                                        put(
                                            "request",
                                            json.encodeToJsonElement(
                                                dev.kokako.model.FlowRequest
                                                    .serializer(),
                                                flow.request,
                                            ),
                                        )
                                        put(
                                            "response",
                                            json.encodeToJsonElement(
                                                dev.kokako.model.FlowResponse
                                                    .serializer(),
                                                flow.response,
                                            ),
                                        )
                                    }
                                }
                            call.respondOk("data" to kotlinx.serialization.json.JsonArray(list))
                        }

                        delete("/flow") {
                            flowStore.clear()
                            call.respondOk()
                        }

                        get("/flow/{id}") {
                            val id = call.parameters["id"].orEmpty()
                            val flow = flowStore.getById(id)
                            if (flow == null) {
                                call.respondFail("Flow not found: $id", HttpStatusCode.NotFound)
                            } else {
                                call.respondOk(
                                    "data" to
                                        json.encodeToJsonElement(
                                            dev.kokako.model.FlowRecord
                                                .serializer(),
                                            flow,
                                        ),
                                )
                            }
                        }

                        post("/flow/save") {
                            val body = call.receiveJsonObject()
                            val ids = body["ids"]?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList()
                            val groupId = body["groupId"]?.jsonPrimitive?.content ?: dataManager.activatedGroupId.value
                            var saved = 0
                            for (fid in ids) {
                                val flow = flowStore.getById(fid) ?: continue
                                dataManager.saveFlowToGroup(flow, groupId)
                                saved++
                            }
                            call.respondOk("saved" to JsonPrimitive(saved))
                        }

                        post("/flow/{id}/replay") {
                            val id = call.parameters["id"].orEmpty()
                            val replayed = withContext(Dispatchers.IO) { pipeline.replayFlow(id) }
                            if (replayed == null) {
                                call.respondFail("Flow not found: $id", HttpStatusCode.NotFound)
                            } else {
                                call.respondOk(
                                    "data" to
                                        json.encodeToJsonElement(
                                            dev.kokako.model.FlowRecord
                                                .serializer(),
                                            replayed,
                                        ),
                                )
                            }
                        }

                        get("/har/export") {
                            val har = HarExporter.exportToJson(flowStore.flows.value)
                            call.response.header("Content-Disposition", "attachment; filename=\"kokako-capture.har\"")
                            call.respondText(har, ContentType.Application.Json)
                        }

                        post("/har/export") {
                            val body = call.receiveJsonObject()
                            val ids = body["ids"]?.jsonArray?.map { it.jsonPrimitive.content }?.toSet()
                            val target =
                                if (ids.isNullOrEmpty()) {
                                    flowStore.flows.value
                                } else {
                                    flowStore.flows.value.filter { it.id in ids }
                                }
                            val har = HarExporter.exportToJson(target)
                            call.response.header("Content-Disposition", "attachment; filename=\"kokako-capture.har\"")
                            call.respondText(har, ContentType.Application.Json)
                        }

                        // --- DataManager Tree & CRUD ---
                        get("/tree") {
                            call.respondOk(
                                "data" to
                                    json.encodeToJsonElement(
                                        dev.kokako.model.MockNode
                                            .serializer(),
                                        dataManager.rootNode.value,
                                    ),
                            )
                        }

                        post("/group") {
                            val body = call.receiveJsonObject()
                            val name = body["name"]?.jsonPrimitive?.content ?: "New Group"
                            val parentId = body["parent_id"]?.jsonPrimitive?.content ?: dataManager.rootNode.value.id
                            val superId = body["super_id"]?.jsonPrimitive?.content
                            val group = dataManager.addGroup(parentId = parentId, name = name, superId = superId)
                            call.respondOk(
                                "data" to
                                    json.encodeToJsonElement(
                                        dev.kokako.model.MockNode
                                            .serializer(),
                                        group,
                                    ),
                            )
                        }

                        get("/group/{id}") {
                            val id = call.parameters["id"].orEmpty()
                            val node = dataManager.getNode(id)
                            if (node == null) {
                                call.respondFail("Group not found", HttpStatusCode.NotFound)
                            } else {
                                call.respondOk(
                                    "data" to
                                        json.encodeToJsonElement(
                                            dev.kokako.model.MockNode
                                                .serializer(),
                                            node,
                                        ),
                                )
                            }
                        }

                        put("/group/{id}") {
                            val id = call.parameters["id"].orEmpty()
                            val body = call.receiveJsonObject()
                            val name = body["name"]?.jsonPrimitive?.content
                            val superId =
                                if (body.containsKey("super_id")) {
                                    body["super_id"]?.takeUnless { it is JsonNull }?.jsonPrimitive?.content
                                } else {
                                    dataManager.getNode(id)?.superId
                                }
                            val updated = dataManager.updateGroup(id, name = name, superId = superId)
                            if (updated == null) {
                                call.respondFail("Group not found", HttpStatusCode.NotFound)
                            } else {
                                call.respondOk(
                                    "data" to
                                        json.encodeToJsonElement(
                                            dev.kokako.model.MockNode
                                                .serializer(),
                                            updated,
                                        ),
                                )
                            }
                        }

                        delete("/group/{id}") {
                            val id = call.parameters["id"].orEmpty()
                            if (dataManager.deleteNode(id)) {
                                call.respondOk()
                            } else {
                                call.respondFail("Unable to delete node $id", HttpStatusCode.NotFound)
                            }
                        }

                        post("/data") {
                            val body = call.receiveJsonObject()
                            val parentId = body["parent_id"]?.jsonPrimitive?.content ?: dataManager.rootNode.value.id
                            val dataElem = body["data"] ?: body
                            val item = json.decodeFromJsonElement(MockDataItem.serializer(), dataElem)
                            val node = dataManager.addData(parentId, item)
                            call.respondOk(
                                "data" to
                                    json.encodeToJsonElement(
                                        dev.kokako.model.MockNode
                                            .serializer(),
                                        node,
                                    ),
                            )
                        }

                        get("/data/{id}") {
                            val id = call.parameters["id"].orEmpty()
                            val item = dataManager.getDataItem(id)
                            if (item == null) {
                                call.respondFail("Mock data not found", HttpStatusCode.NotFound)
                            } else {
                                call.respondOk("data" to json.encodeToJsonElement(MockDataItem.serializer(), item))
                            }
                        }

                        put("/data/{id}") {
                            val id = call.parameters["id"].orEmpty()
                            val body = call.receiveJsonObject()
                            val item = json.decodeFromJsonElement(MockDataItem.serializer(), body).copy(id = id)
                            val updated = dataManager.updateDataItem(item)
                            if (updated == null) {
                                call.respondFail("Mock data not found", HttpStatusCode.NotFound)
                            } else {
                                call.respondOk("data" to json.encodeToJsonElement(MockDataItem.serializer(), updated))
                            }
                        }

                        delete("/data/{id}") {
                            val id = call.parameters["id"].orEmpty()
                            if (dataManager.deleteNode(id)) {
                                call.respondOk()
                            } else {
                                call.respondFail("Mock data not found", HttpStatusCode.NotFound)
                            }
                        }

                        put("/cut/{id}") {
                            dataManager.cutToClipboard(call.parameters["id"].orEmpty())
                            call.respondOk()
                        }
                        put("/copy/{id}") {
                            dataManager.copyToClipboard(call.parameters["id"].orEmpty())
                            call.respondOk()
                        }
                        put("/paste/{id}") {
                            val node = dataManager.pasteInto(call.parameters["id"].orEmpty())
                            if (node == null) {
                                call.respondFail("Paste failed")
                            } else {
                                call.respondOk(
                                    "data" to
                                        json.encodeToJsonElement(
                                            dev.kokako.model.MockNode
                                                .serializer(),
                                            node,
                                        ),
                                )
                            }
                        }
                        put("/duplicate/{id}") {
                            val node = dataManager.duplicateNode(call.parameters["id"].orEmpty())
                            if (node == null) {
                                call.respondFail("Duplicate failed")
                            } else {
                                call.respondOk(
                                    "data" to
                                        json.encodeToJsonElement(
                                            dev.kokako.model.MockNode
                                                .serializer(),
                                            node,
                                        ),
                                )
                            }
                        }

                        get("/search/group/{query?}") {
                            val query = call.parameters["query"] ?: call.request.queryParameters["q"].orEmpty()
                            val results = dataManager.searchGroupsAndData(query)
                            call.respondOk(
                                "data" to
                                    buildJsonArray {
                                        results.forEach {
                                            add(
                                                json.encodeToJsonElement(
                                                    dev.kokako.model.MockNode
                                                        .serializer(),
                                                    it,
                                                ),
                                            )
                                        }
                                    },
                            )
                        }

                        get("/conflict/id/{id}") {
                            val id = call.parameters["id"].orEmpty()
                            val conflicts = dataManager.checkConflicts(id)
                            call.respondOk(
                                "data" to
                                    buildJsonArray {
                                        conflicts.forEach {
                                            add(
                                                json.encodeToJsonElement(
                                                    dev.kokako.model.ConflictEntry
                                                        .serializer(),
                                                    it,
                                                ),
                                            )
                                        }
                                    },
                            )
                        }

                        get("/conflict/activated") {
                            val conflicts = dataManager.checkActivatedConflicts()
                            call.respondOk(
                                "data" to
                                    buildJsonArray {
                                        conflicts.forEach {
                                            add(
                                                json.encodeToJsonElement(
                                                    dev.kokako.model.ConflictEntry
                                                        .serializer(),
                                                    it,
                                                ),
                                            )
                                        }
                                    },
                            )
                        }

                        get("/mock/activated") {
                            val id = dataManager.activatedGroupId.value
                            val name = dataManager.activatedGroupName.value
                            call.respondOk(
                                "id" to (id?.let { JsonPrimitive(it) } ?: JsonNull),
                                "name" to (name?.let { JsonPrimitive(it) } ?: JsonNull),
                            )
                        }

                        put("/mock/{id}/activate") {
                            val id = call.parameters["id"].orEmpty()
                            if (dataManager.activate(id)) {
                                call.respondOk("name" to JsonPrimitive(dataManager.activatedGroupName.value.orEmpty()))
                            } else {
                                call.respondFail("Group not found: $id", HttpStatusCode.NotFound)
                            }
                        }

                        put("/mock/{id}/deactivate") {
                            dataManager.deactivate()
                            call.respondOk()
                        }

                        post("/mock_by_name") {
                            val body = call.receiveJsonObject()
                            val name = body["group_name"]?.jsonPrimitive?.content ?: ""
                            if (dataManager.activateByName(name)) {
                                call.respondOk("id" to JsonPrimitive(dataManager.activatedGroupId.value.orEmpty()))
                            } else {
                                call.respondFail("Group not found: $name", HttpStatusCode.NotFound)
                            }
                        }

                        get("/label") {
                            call.respondOk(
                                "labels" to
                                    buildJsonArray {
                                        dataManager.labels.value.forEach { add(json.encodeToJsonElement(MockLabel.serializer(), it)) }
                                    },
                            )
                        }

                        post("/label") {
                            val body = call.receiveJsonObject()
                            val label = json.decodeFromJsonElement(MockLabel.serializer(), body)
                            dataManager.upsertLabel(label)
                            call.respondOk()
                        }

                        delete("/label") {
                            val name =
                                call.request.queryParameters["name"] ?: call
                                    .receiveJsonObject()["name"]
                                    ?.jsonPrimitive
                                    ?.content
                                    .orEmpty()
                            dataManager.deleteLabel(name)
                            call.respondOk()
                        }

                        // --- Modes, Render & Bandwidth ---
                        get("/mode") {
                            call.respondOk("data" to JsonPrimitive(pipeline.workMode.value.apiValue))
                        }
                        put("/mode/{mode}") {
                            val mode = WorkMode.fromApi(call.parameters["mode"])
                            if (mode == null) {
                                call.respondFail("Unknown mode")
                            } else {
                                pipeline.setWorkMode(mode)
                                call.respondOk("data" to JsonPrimitive(mode.apiValue))
                            }
                        }

                        get("/diffmode") {
                            call.respondOk("diffmode" to JsonPrimitive(pipeline.diffMode.value))
                        }
                        put("/diffmode") {
                            val body = call.receiveJsonObject()
                            val status = body["status"]?.jsonPrimitive?.booleanOrNull ?: false
                            pipeline.setDiffMode(status)
                            call.respondOk("diffmode" to JsonPrimitive(status))
                        }

                        put("/render") {
                            val body = call.receiveJsonObject()
                            val data = body["data"]?.jsonPrimitive?.content.orEmpty()
                            call.respondOk("data" to JsonPrimitive(TemplateRenderer.render(data, nowMillis = System.currentTimeMillis())))
                        }

                        get("/bandwidth") {
                            val preset = pipeline.throttler.preset.value
                            call.respondOk(
                                "bandwidth" to JsonPrimitive(preset.bandwidthKbps),
                                "templateName" to JsonPrimitive(preset.templateName),
                            )
                        }
                        put("/bandwidth") {
                            val body = call.receiveJsonObject()
                            val tpl = body["templateName"]?.jsonPrimitive?.content.orEmpty()
                            if (pipeline.throttler.setByName(tpl)) {
                                call.respondOk(
                                    "bandwidth" to JsonPrimitive(pipeline.throttler.preset.value.bandwidthKbps),
                                    "templateName" to JsonPrimitive(tpl),
                                )
                            } else {
                                call.respondFail("Invalid bandwidth template: $tpl")
                            }
                        }
                        get("/bandwidth_templates") {
                            call.respondOk(
                                "bandwidth_templates" to
                                    buildJsonArray {
                                        BandwidthPreset.PRESETS.forEach { p ->
                                            add(json.encodeToJsonElement(BandwidthPreset.serializer(), p))
                                        }
                                    },
                            )
                        }

                        // --- Checkers / Extensions ---
                        get("/checker") {
                            call.respondOk(
                                "data" to
                                    buildJsonArray {
                                        extensionEngine.scripts.value.forEach { s ->
                                            add(
                                                json.encodeToJsonElement(
                                                    dev.kokako.model.ExtensionScript
                                                        .serializer(),
                                                    s,
                                                ),
                                            )
                                        }
                                    },
                            )
                        }
                        get("/checker/{id}") {
                            val id = call.parameters["id"].orEmpty()
                            val s = extensionEngine.scripts.value.firstOrNull { it.id == id }
                            if (s == null) {
                                call.respondFail("Script not found", HttpStatusCode.NotFound)
                            } else {
                                call.respondOk(
                                    "data" to
                                        json.encodeToJsonElement(
                                            dev.kokako.model.ExtensionScript
                                                .serializer(),
                                            s,
                                        ),
                                )
                            }
                        }
                        put("/checker/{id}") {
                            val id = call.parameters["id"].orEmpty()
                            val body = call.receiveJsonObject()
                            val updated =
                                if (body.containsKey("content")) {
                                    extensionEngine.saveScript(id, body["content"]!!.jsonPrimitive.content)
                                } else {
                                    val en =
                                        body["activated"]?.jsonPrimitive?.booleanOrNull ?: body["enabled"]?.jsonPrimitive?.booleanOrNull
                                    extensionEngine.toggleScript(id, en)
                                }
                            if (updated == null) {
                                call.respondFail("Script not found", HttpStatusCode.NotFound)
                            } else {
                                call.respondOk(
                                    "data" to
                                        json.encodeToJsonElement(
                                            dev.kokako.model.ExtensionScript
                                                .serializer(),
                                            updated,
                                        ),
                                )
                            }
                        }
                        post("/checker") {
                            val body = call.receiveJsonObject()
                            val fileName = body["fileName"]?.jsonPrimitive?.content ?: "custom_script.js"
                            val content = body["content"]?.jsonPrimitive?.content ?: ""
                            val saved = extensionEngine.saveScript(fileName, content)
                            call.respondOk(
                                "data" to
                                    json.encodeToJsonElement(
                                        dev.kokako.model.ExtensionScript
                                            .serializer(),
                                        saved,
                                    ),
                            )
                        }
                        delete("/checker/{id}") {
                            val id = call.parameters["id"].orEmpty()
                            if (extensionEngine.deleteScript(id)) {
                                call.respondOk()
                            } else {
                                call.respondFail("Script not found", HttpStatusCode.NotFound)
                            }
                        }

                        // --- Events ---
                        get("/event") {
                            val page = call.request.queryParameters["page"]?.toIntOrNull() ?: 0
                            val search = call.request.queryParameters["search"].orEmpty()
                            val res = eventBus.query(emptyList(), search, page, 50)
                            call.respondOk(
                                "events" to
                                    buildJsonArray {
                                        res.events.forEach {
                                            add(
                                                json.encodeToJsonElement(
                                                    dev.kokako.model.EventRecord
                                                        .serializer(),
                                                    it,
                                                ),
                                            )
                                        }
                                    },
                                "page" to JsonPrimitive(res.page),
                                "page_count" to JsonPrimitive(res.pageCount),
                                "total" to JsonPrimitive(res.totalCount),
                            )
                        }
                        get("/event/fileinfo") {
                            val info = eventBus.dbInfo.value
                            call.respondOk(
                                "path" to JsonPrimitive(info.path),
                                "size" to JsonPrimitive(info.sizeBytes),
                                "total" to JsonPrimitive(info.totalEvents),
                                "oversized" to JsonPrimitive(info.isOversized),
                            )
                        }
                        get("/event/{channel}") {
                            val channelParam = call.parameters["channel"].orEmpty()
                            val channels = channelParam.split('+').filter { it.isNotBlank() }
                            val page = call.request.queryParameters["page"]?.toIntOrNull() ?: 0
                            val search = call.request.queryParameters["search"].orEmpty()
                            val res = eventBus.query(channels, search, page, 50)
                            call.respondOk(
                                "events" to
                                    buildJsonArray {
                                        res.events.forEach {
                                            add(
                                                json.encodeToJsonElement(
                                                    dev.kokako.model.EventRecord
                                                        .serializer(),
                                                    it,
                                                ),
                                            )
                                        }
                                    },
                                "page" to JsonPrimitive(res.page),
                                "page_count" to JsonPrimitive(res.pageCount),
                                "total" to JsonPrimitive(res.totalCount),
                            )
                        }
                        delete("/event") {
                            eventBus.clearAll()
                            call.respondOk()
                        }

                        // --- Notice Center ---
                        get("/notice") {
                            call.respondOk(
                                "notices" to
                                    buildJsonArray {
                                        noticeCenter.notices.value.forEach {
                                            add(
                                                json.encodeToJsonElement(
                                                    dev.kokako.model.NoticeItem
                                                        .serializer(),
                                                    it,
                                                ),
                                            )
                                        }
                                    },
                            )
                        }
                        put("/notice") {
                            val body = call.receiveJsonObject()
                            val id = body["id"]?.jsonPrimitive?.content.orEmpty()
                            val alert = body["alert"]?.jsonPrimitive?.booleanOrNull ?: false
                            noticeCenter.setAlertStatus(id, alert)
                            call.respondOk()
                        }
                        delete("/notice") {
                            val id = call.request.queryParameters["id"]
                            if (id != null) noticeCenter.removeNotice(id) else noticeCenter.clearAll()
                            call.respondOk()
                        }

                        // --- Config & Excluded Hosts ---
                        get("/conf") {
                            call.respondOk("data" to json.parseToJsonElement(configManager.exportJson()))
                        }
                        put("/conf") {
                            val text = call.receiveText()
                            val res = configManager.replaceFromJson(text)
                            if (res.isSuccess) {
                                call.respondOk()
                            } else {
                                call.respondFail(res.exceptionOrNull()?.message ?: "Invalid config")
                            }
                        }

                        get("/exclude_hosts") {
                            call.respondOk(
                                "data" to
                                    buildJsonArray {
                                        configManager.config.value.excludeHosts.forEach {
                                            add(
                                                json.encodeToJsonElement(
                                                    dev.kokako.model.HostExclusionRule
                                                        .serializer(),
                                                    it,
                                                ),
                                            )
                                        }
                                    },
                            )
                        }
                        post("/exclude_hosts") {
                            val body = call.receiveJsonObject()
                            val pattern = body["pattern"]?.jsonPrimitive?.content.orEmpty()
                            val note = body["note"]?.jsonPrimitive?.content.orEmpty()
                            val updated = configManager.addExcludeHost(pattern, note)
                            call.respondOk(
                                "data" to
                                    buildJsonArray {
                                        updated.excludeHosts.forEach {
                                            add(
                                                json.encodeToJsonElement(
                                                    dev.kokako.model.HostExclusionRule
                                                        .serializer(),
                                                    it,
                                                ),
                                            )
                                        }
                                    },
                            )
                        }
                        delete("/exclude_hosts/{id}") {
                            val id = call.parameters["id"].orEmpty()
                            configManager.removeExcludeHost(id)
                            call.respondOk()
                        }

                        // --- CA & QR ---
                        get("/ca.crt") {
                            call.response.header("Content-Disposition", "attachment; filename=\"Kokako-CA.crt\"")
                            call.respondBytes(ca.exportPemBytes(), ContentType.parse("application/x-x509-ca-cert"))
                        }
                        get("/ca.der") {
                            call.response.header("Content-Disposition", "attachment; filename=\"Kokako-CA.der\"")
                            call.respondBytes(ca.exportDerBytes(), ContentType.parse("application/pkix-cert"))
                        }
                        get("/qrcode") {
                            val cfg = configManager.config.value
                            val ip = cfg.selectedIp.ifBlank { PlatformInfo.primaryLocalIp() }
                            val proxyP = proxyPortProvider().takeIf { it > 0 } ?: cfg.proxyPort
                            val png = QrCodeRenderer.renderPngBytes("http://$ip:$proxyP/ca.crt")
                            call.respondBytes(png, ContentType.Image.PNG)
                        }

                        // --- Snapshots ---
                        get("/snapshot/export/{groupId}") {
                            val groupId = call.parameters["groupId"].orEmpty()
                            val tmp = Files.createTempFile("kokako-snapshot-", ".lb")
                            val res = SnapshotArchiver.exportGroup(dataManager, groupId, tmp)
                            if (res.isFailure) {
                                Files.deleteIfExists(tmp)
                                call.respondFail(res.exceptionOrNull()?.message ?: "Export failed", HttpStatusCode.NotFound)
                            } else {
                                val bytes = Files.readAllBytes(tmp)
                                Files.deleteIfExists(tmp)
                                call.response.header("Content-Disposition", "attachment; filename=\"snapshot-$groupId.lb\"")
                                call.respondBytes(bytes, ContentType.Application.Zip)
                            }
                        }
                        post("/snapshot/import") {
                            val parentId = call.request.queryParameters["parentId"] ?: dataManager.rootNode.value.id
                            val name = call.request.queryParameters["name"]
                            val bytes = call.receive<ByteArray>()
                            val tmp = Files.createTempFile("kokako-import-", ".lb")
                            Files.write(tmp, bytes)
                            val res = SnapshotArchiver.importSnapshot(dataManager, tmp, parentId, name)
                            Files.deleteIfExists(tmp)
                            if (res.isSuccess) {
                                call.respondOk(
                                    "data" to
                                        json.encodeToJsonElement(
                                            dev.kokako.model.MockNode
                                                .serializer(),
                                            res.getOrThrow(),
                                        ),
                                )
                            } else {
                                call.respondFail(res.exceptionOrNull()?.message ?: "Import failed")
                            }
                        }

                        // --- API Coverage Plugin ---
                        get("/coverage") {
                            call.respondOk(
                                "data" to
                                    buildJsonArray {
                                        pluginManager.apiCoverage.endpoints.value.forEach {
                                            add(
                                                json.encodeToJsonElement(
                                                    dev.kokako.model.ApiCoverageEndpoint
                                                        .serializer(),
                                                    it,
                                                ),
                                            )
                                        }
                                    },
                            )
                        }
                        post("/coverage/reset") {
                            pluginManager.apiCoverage.reset()
                            call.respondOk()
                        }

                        // --- Header Rules & Temp Mocks REST ---
                        get("/header_rules") {
                            call.respondOk(
                                "data" to
                                    buildJsonArray {
                                        configManager.config.value.headerRules.forEach {
                                            add(json.encodeToJsonElement(HeaderRule.serializer(), it))
                                        }
                                    },
                            )
                        }
                        post("/header_rules") {
                            val body = call.receiveJsonObject()
                            val headerName =
                                body["headerName"]
                                    ?.jsonPrimitive
                                    ?.content
                                    .orEmpty()
                                    .trim()
                            if (headerName.isEmpty()) {
                                call.respondFail("headerName is required")
                            } else {
                                val rule =
                                    HeaderRule(
                                        id =
                                            body["id"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                                                ?: "hdr-${System.currentTimeMillis()}",
                                        name = body["name"]?.jsonPrimitive?.content.orEmpty(),
                                        urlPattern = body["urlPattern"]?.jsonPrimitive?.content?.ifBlank { "*" } ?: "*",
                                        target =
                                            runCatching {
                                                HeaderTarget.valueOf(body["target"]?.jsonPrimitive?.content?.uppercase() ?: "REQUEST")
                                            }.getOrDefault(HeaderTarget.REQUEST),
                                        operation =
                                            runCatching {
                                                HeaderOperation.valueOf(body["operation"]?.jsonPrimitive?.content?.uppercase() ?: "SET")
                                            }.getOrDefault(HeaderOperation.SET),
                                        headerName = headerName,
                                        headerValue = body["headerValue"]?.jsonPrimitive?.content.orEmpty(),
                                        enabled = body["enabled"]?.jsonPrimitive?.booleanOrNull ?: true,
                                    )
                                val updated = configManager.upsertHeaderRule(rule)
                                call.respondOk(
                                    "data" to
                                        buildJsonArray {
                                            updated.headerRules.forEach { add(json.encodeToJsonElement(HeaderRule.serializer(), it)) }
                                        },
                                )
                            }
                        }
                        put("/header_rules/{id}/toggle") {
                            val id = call.parameters["id"].orEmpty()
                            val updated = configManager.toggleHeaderRule(id)
                            call.respondOk(
                                "data" to
                                    buildJsonArray {
                                        updated.headerRules.forEach { add(json.encodeToJsonElement(HeaderRule.serializer(), it)) }
                                    },
                            )
                        }
                        delete("/header_rules/{id}") {
                            val id = call.parameters["id"].orEmpty()
                            configManager.removeHeaderRule(id)
                            call.respondOk()
                        }

                        get("/temp_mocks") {
                            call.respondOk(
                                "data" to
                                    buildJsonArray {
                                        dataManager.tempMockStore.items.value.forEach {
                                            add(json.encodeToJsonElement(TempMockItem.serializer(), it))
                                        }
                                    },
                            )
                        }
                        post("/temp_mocks") {
                            val body = call.receiveJsonObject()
                            val item = json.decodeFromJsonElement(TempMockItem.serializer(), body)
                            dataManager.tempMockStore.addOrUpdate(item)
                            call.respondOk("data" to json.encodeToJsonElement(TempMockItem.serializer(), item))
                        }
                        put("/temp_mocks/{id}/toggle") {
                            val id = call.parameters["id"].orEmpty()
                            dataManager.tempMockStore.toggleEnabled(id)
                            call.respondOk()
                        }
                        delete("/temp_mocks/{id}") {
                            val id = call.parameters["id"].orEmpty()
                            dataManager.tempMockStore.delete(setOf(id))
                            call.respondOk()
                        }

                        // --- JSON-RPC 2.0 (Chrome Extension / Native Messaging Bridge) ---
                        post("/rpc") {
                            val raw = call.receiveText()
                            val resp = withContext(Dispatchers.IO) { rpcHandler.handleJson(raw) }
                            call.respondText(resp, ContentType.Application.Json, HttpStatusCode.OK)
                        }
                    }
                }
            }

        engine.start(wait = false)
        val resolved =
            runCatching {
                kotlinx.coroutines.runBlocking {
                    engine.engine
                        .resolvedConnectors()
                        .firstOrNull()
                        ?.port
                }
            }.getOrNull() ?: port

        server = engine
        _boundPort.value = resolved
        _isRunning.value = true
        return resolved
    }

    @Synchronized
    fun stop() {
        runCatching { server?.stop(200, 1000) }
        server = null
        _isRunning.value = false
        _boundPort.value = 0
    }

    private suspend fun handleDirectMock(call: ApplicationCall) {
        val cfg = configManager.config.value
        val reqHeaders = linkedMapOf<String, String>()
        val rawReqHeaders = mutableListOf<dev.kokako.model.HeaderEntry>()
        call.request.headers.forEach { name, values ->
            values.forEach { v -> rawReqHeaders += dev.kokako.model.HeaderEntry(name, v) }
            reqHeaders[name] = values.joinToString(", ")
        }

        val uriPath = call.request.uri.substringAfter("/mock", "")
        val query = call.request.queryString()
        val rawTarget = uriPath.removePrefix("/")
        val normalizedTarget =
            when {
                rawTarget.startsWith("https:/", ignoreCase = true) && !rawTarget.startsWith("https://", ignoreCase = true) -> {
                    "https://" + rawTarget.substring("https:/".length).trimStart('/')
                }

                rawTarget.startsWith("http:/", ignoreCase = true) && !rawTarget.startsWith("http://", ignoreCase = true) -> {
                    "http://" + rawTarget.substring("http:/".length).trimStart('/')
                }

                else -> {
                    rawTarget
                }
            }

        val headerHost =
            reqHeaders.entries
                .firstOrNull { it.key.equals(cfg.proxyHeaders.host, true) }
                ?.value
                ?.trim()
        val (resolvedUrl, resolvedAllowUpstream) =
            when {
                normalizedTarget.startsWith("http://", ignoreCase = true) ||
                    normalizedTarget.startsWith("https://", ignoreCase = true) -> {
                    normalizedTarget to true
                }

                !headerHost.isNullOrEmpty() -> {
                    val scheme =
                        reqHeaders.entries
                            .firstOrNull { it.key.equals(cfg.proxyHeaders.scheme, true) }
                            ?.value
                            ?.trim()
                            ?.lowercase()
                            ?.ifEmpty { "http" }
                            ?: "http"
                    val originPort =
                        reqHeaders.entries
                            .firstOrNull { it.key.equals(cfg.proxyHeaders.port, true) }
                            ?.value
                            ?.trim()
                            .orEmpty()
                    val isDefaultPort =
                        (scheme == "http" && originPort == "80") ||
                            (scheme == "https" && originPort == "443")
                    val authority =
                        if (originPort.isNotEmpty() && !headerHost.contains(':') && !isDefaultPort) {
                            "$headerHost:$originPort"
                        } else {
                            headerHost
                        }
                    val pathOnly = ("/" + rawTarget.substringBefore('?')).replace(Regex("/+"), "/")
                    val qs = if (query.isNotBlank()) "?$query" else ""
                    "$scheme://$authority$pathOnly$qs" to true
                }

                else -> {
                    val pathOnly = ("/" + rawTarget.substringBefore('?')).replace(Regex("/+"), "/")
                    val qs = if (query.isNotBlank()) "?$query" else ""
                    "$pathOnly$qs" to false
                }
            }

        val allowUpstream =
            if (!resolvedAllowUpstream) {
                false
            } else {
                val parsedUri = runCatching { java.net.URI(resolvedUrl) }.getOrNull()
                val targetHost = parsedUri?.host?.lowercase().orEmpty()
                val targetPort =
                    when {
                        parsedUri == null -> -1
                        parsedUri.port > 0 -> parsedUri.port
                        parsedUri.scheme.equals("https", true) -> 443
                        else -> 80
                    }
                val mockPort = _boundPort.value
                !(targetHost in setOf("127.0.0.1", "localhost") && mockPort > 0 && targetPort == mockPort)
            }

        val bodyBytes = call.receive<ByteArray>()
        val contentType = reqHeaders.entries.firstOrNull { it.key.equals("Content-Type", true) }?.value
        val flowReq =
            FlowPipeline.buildFlowRequest(
                method = call.request.httpMethod.value,
                fullUrl = resolvedUrl,
                headers = reqHeaders,
                bodyBytes = bodyBytes,
                contentType = contentType,
                rawHeaders = rawReqHeaders,
            )
        val clientAddr =
            reqHeaders.entries
                .firstOrNull { it.key.equals("Lyrebird-Client-Address", true) }
                ?.value
                ?.trim()
                ?.ifEmpty { null }
                ?: "127.0.0.1"

        val result =
            withContext(Dispatchers.IO) {
                pipeline.process(flowReq, clientAddress = clientAddr, allowUpstreamProxy = allowUpstream)
            }

        val resp = result.flow.response
        resp.allHeaders().forEach { (k, v) ->
            if (!k.equals("content-type", true) && !k.equals("content-length", true) && !k.equals("transfer-encoding", true)) {
                call.response.headers.append(k, v)
            }
        }
        val respContentType =
            resp.headers.entries
                .firstOrNull { it.key.equals("Content-Type", true) }
                ?.value
                ?.let { runCatching { ContentType.parse(it) }.getOrNull() }
                ?: ContentType.Application.Json

        call.respondBytes(
            bytes = result.responseBytes,
            contentType = respContentType,
            status = HttpStatusCode.fromValue(resp.code.coerceIn(100, 599)),
        )
    }

    private suspend fun ApplicationCall.receiveJsonObject(): JsonObject {
        val text = receiveText().trim()
        if (text.isEmpty()) return JsonObject(emptyMap())
        return runCatching { json.parseToJsonElement(text).jsonObject }.getOrDefault(JsonObject(emptyMap()))
    }

    private suspend fun ApplicationCall.respondOk(vararg fields: Pair<String, JsonElement>) {
        val obj =
            buildJsonObject {
                put("code", 1000)
                put("message", "success")
                fields.forEach { (k, v) -> put(k, v) }
            }
        respondText(json.encodeToString(obj), ContentType.Application.Json, HttpStatusCode.OK)
    }

    private suspend fun ApplicationCall.respondFail(
        msg: String,
        status: HttpStatusCode = HttpStatusCode.BadRequest,
    ) {
        val obj =
            buildJsonObject {
                put("code", 3000)
                put("message", msg)
            }
        respondText(json.encodeToString(obj), ContentType.Application.Json, status)
    }
}
