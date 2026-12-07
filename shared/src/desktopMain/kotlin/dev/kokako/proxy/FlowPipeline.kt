package dev.kokako.proxy

import dev.kokako.config.ConfigManager
import dev.kokako.dm.DataManager
import dev.kokako.extension.ExtensionEngine
import dev.kokako.extension.HookPhase
import dev.kokako.filter.HeaderRuleEngine
import dev.kokako.filter.HostExclusionMatcher
import dev.kokako.filter.ProxyWhitelistMatcher
import dev.kokako.model.FlowAction
import dev.kokako.model.FlowRecord
import dev.kokako.model.FlowRequest
import dev.kokako.model.FlowResponse
import dev.kokako.model.FlowSource
import dev.kokako.model.HeaderEntry
import dev.kokako.model.HeaderTarget
import dev.kokako.model.WorkMode
import dev.kokako.model.toHeaderMap
import dev.kokako.plugin.PluginManager
import dev.kokako.store.EventBus
import dev.kokako.store.FlowStore
import dev.kokako.template.TemplateRenderer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.URI
import java.util.Base64
import java.util.UUID

data class PipelineExecutionResult(
    val flow: FlowRecord,
    val responseBytes: ByteArray,
    val killed: Boolean,
    val bypassed: Boolean,
)

/**
 * Orchestrates the complete Lyrebird-equivalent HTTP/HTTPS flow lifecycle:
 * Exclusion/Whitelist check -> Decoder -> onRequest -> Mock Match (+ optional Diff parallel fetch)
 * or Upstream Proxy (+ Record Mode auto-save) -> onResponse -> Bandwidth Throttle -> FlowStore & EventBus.
 */
class FlowPipeline(
    private val configManager: ConfigManager,
    private val dataManager: DataManager,
    private val extensionEngine: ExtensionEngine,
    private val pluginManager: PluginManager,
    private val flowStore: FlowStore,
    private val eventBus: EventBus,
    val throttler: BandwidthThrottler,
    private val upstreamClient: UpstreamClient,
) {
    private val json = Json { encodeDefaults = true }

    private val _workMode = MutableStateFlow(WorkMode.NORMAL)
    val workMode: StateFlow<WorkMode> = _workMode.asStateFlow()

    private val _diffMode = MutableStateFlow(false)
    val diffMode: StateFlow<Boolean> = _diffMode.asStateFlow()

    fun setWorkMode(mode: WorkMode) {
        _workMode.value = mode
    }

    fun setDiffMode(enabled: Boolean) {
        _diffMode.value = enabled
    }

    fun process(
        request: FlowRequest,
        clientAddress: String = "127.0.0.1",
        allowUpstreamProxy: Boolean = true,
    ): PipelineExecutionResult {
        val cfg = configManager.config.value
        val extraSkip =
            setOf(
                cfg.proxyHeaders.scheme.lowercase(),
                cfg.proxyHeaders.host.lowercase(),
                cfg.proxyHeaders.port.lowercase(),
                "lyrebird-client-address",
            )
        val startNs = System.nanoTime()
        val startEpoch = System.currentTimeMillis() / 1000.0
        val portNum = request.port.toIntOrNull()

        // 1. Host Exclusion or Whitelist bypass (pass straight to upstream without recording/mocking)
        if (allowUpstreamProxy &&
            (
                HostExclusionMatcher.isExcluded(request.host, portNum, cfg.excludeHosts) ||
                    !ProxyWhitelistMatcher.shouldIntercept(request.url, cfg.proxyFilters)
            )
        ) {
            val direct =
                upstreamClient.execute(
                    request = request,
                    verifySsl = cfg.verifyUpstreamSsl,
                    extraSkipHeaders = extraSkip,
                    injectResponseHeaders = false,
                )
            val bypassedFlow =
                FlowRecord(
                    id = UUID.randomUUID().toString(),
                    size = direct.rawBytes.size.toLong(),
                    durationSeconds = (System.nanoTime() - startNs) / 1_000_000_000.0,
                    startTime = startEpoch,
                    clientAddress = clientAddress,
                    source = FlowSource.PROXY,
                    request = request,
                    response = direct.response,
                )
            return PipelineExecutionResult(
                flow = bypassedFlow,
                responseBytes = direct.rawBytes,
                killed = false,
                bypassed = true,
            )
        }

        var flow =
            FlowRecord(
                id = UUID.randomUUID().toString(),
                startTime = startEpoch,
                clientAddress = clientAddress,
                source = FlowSource.PENDING,
                request = request.copy(timestamp = startEpoch),
                serverReqTime = startEpoch,
            )

        // 2. Request decoders, modifiers & browser/desktop header rules
        flow = extensionEngine.runFlowHooks(HookPhase.DECODER, flow)
        flow = extensionEngine.runFlowHooks(HookPhase.ON_REQUEST, flow)
        val (modifiedReqRawHeaders, appliedReqRules) =
            HeaderRuleEngine.applyEntries(
                url = flow.request.url,
                target = HeaderTarget.REQUEST,
                headers = flow.request.allHeaders(),
                rules = cfg.headerRules,
            )
        if (appliedReqRules.isNotEmpty()) {
            val headerActions =
                appliedReqRules.map { rule ->
                    FlowAction(
                        id = "header-${rule.id}",
                        name = rule.name.ifBlank { "${rule.operation.name} ${rule.headerName}" },
                        type = "header",
                        detail = "REQUEST ${rule.operation.name} ${rule.headerName}",
                    )
                }
            flow =
                flow.copy(
                    request =
                        flow.request.copy(
                            headers = modifiedReqRawHeaders.toHeaderMap(),
                            rawHeaders = modifiedReqRawHeaders,
                        ),
                    actions = flow.actions + headerActions,
                )
        }
        flow = extensionEngine.runFlowHooks(HookPhase.ENCODER, flow)

        if (flow.isKilled) {
            val finalized =
                flow.copy(
                    durationSeconds = (System.nanoTime() - startNs) / 1_000_000_000.0,
                    serverRespTime = System.currentTimeMillis() / 1000.0,
                )
            publishCompletedFlow(finalized)
            return PipelineExecutionResult(
                flow = finalized,
                responseBytes = ByteArray(0),
                killed = true,
                bypassed = false,
            )
        }

        // 3. Mock matching (TempMock first, then active MockGroup + super_id chain)
        val mockHit = dataManager.matchFlow(flow, cfg.strictAndMatching)
        var rawRespBytes: ByteArray

        if (mockHit != null) {
            val rawTemplate = mockHit.data.response.data
            val renderedBody =
                if (cfg.enableTemplateRendering) {
                    TemplateRenderer.render(rawTemplate, flow, System.currentTimeMillis())
                } else {
                    rawTemplate
                }
            rawRespBytes = renderedBody.toByteArray(Charsets.UTF_8)
            val respRawHeaders =
                mockHit.data.response
                    .allHeaders()
                    .toMutableList()
            if (cfg.injectResponseHeaders) {
                respRawHeaders.removeAll { it.name.equals("isMocked", ignoreCase = true) || it.name.equals("lyrebird", ignoreCase = true) }
                respRawHeaders += HeaderEntry("isMocked", "True")
                respRawHeaders += HeaderEntry("lyrebird", "mock")
            }
            if (mockHit.data.response.code != 204 && mockHit.data.response.code != 304) {
                respRawHeaders.removeAll { it.name.equals("Content-Length", ignoreCase = true) }
                respRawHeaders += HeaderEntry("Content-Length", rawRespBytes.size.toString())
            }

            val mockResp =
                FlowResponse(
                    code = mockHit.data.response.code,
                    reason = defaultStatusReason(mockHit.data.response.code),
                    headers = respRawHeaders.toHeaderMap(),
                    timestamp = System.currentTimeMillis() / 1000.0,
                    data = renderedBody,
                    mock = "mock",
                    size = rawRespBytes.size.toLong(),
                    rawHeaders = respRawHeaders,
                )
            val action =
                FlowAction(
                    id = "mock",
                    name = mockHit.data.name,
                    type = "mock",
                    groupId = mockHit.groupId,
                    mockId = mockHit.data.id,
                    detail = if (mockHit.isTempMock) "TempMock" else mockHit.groupName,
                )

            // Diff Mode: simultaneously fetch real server response for side-by-side comparison
            val realDiffResponse =
                if (_diffMode.value && allowUpstreamProxy) {
                    upstreamClient
                        .execute(
                            request = flow.request,
                            verifySsl = cfg.verifyUpstreamSsl,
                            extraSkipHeaders = extraSkip,
                            injectResponseHeaders = cfg.injectResponseHeaders,
                        ).response
                } else {
                    null
                }

            flow =
                flow.copy(
                    source = FlowSource.MOCK,
                    response = mockResp,
                    proxyResponse = realDiffResponse,
                    actions = flow.actions + action,
                    mockGroupId = mockHit.groupId,
                    mockGroupName = mockHit.groupName,
                    mockDataId = mockHit.data.id,
                    mockDataName = mockHit.data.name,
                    apiDiffConfig = mockHit.data.apiDiffConfig,
                    size = rawRespBytes.size.toLong(),
                )
        } else if (!allowUpstreamProxy) {
            val notFoundJson =
                """{"code":3000,"message":"No mock rule matched and no upstream target (URL path or ${cfg.proxyHeaders.host} header) was provided"}"""
            rawRespBytes = notFoundJson.toByteArray(Charsets.UTF_8)
            val errRawHeaders =
                mutableListOf(
                    HeaderEntry("Content-Type", "application/json"),
                    HeaderEntry("Content-Length", rawRespBytes.size.toString()),
                )
            if (cfg.injectResponseHeaders) {
                errRawHeaders += HeaderEntry("lyrebird", "mock")
            }
            val errResp =
                FlowResponse(
                    code = 404,
                    reason = "Not Found",
                    headers = errRawHeaders.toHeaderMap(),
                    timestamp = System.currentTimeMillis() / 1000.0,
                    data = notFoundJson,
                    mock = "mock",
                    size = rawRespBytes.size.toLong(),
                    rawHeaders = errRawHeaders,
                )
            flow =
                flow.copy(
                    source = FlowSource.MOCK,
                    response = errResp,
                    size = rawRespBytes.size.toLong(),
                )
        } else {
            // 4. Proxy to upstream server
            flow = extensionEngine.runFlowHooks(HookPhase.ON_REQUEST_UPSTREAM, flow)
            val upstream =
                upstreamClient.execute(
                    request = flow.request,
                    verifySsl = cfg.verifyUpstreamSsl,
                    extraSkipHeaders = extraSkip,
                    injectResponseHeaders = cfg.injectResponseHeaders,
                )
            rawRespBytes = upstream.rawBytes

            flow =
                flow.copy(
                    source = FlowSource.PROXY,
                    response = upstream.response,
                    size = rawRespBytes.size.toLong(),
                )
            flow = extensionEngine.runFlowHooks(HookPhase.ON_RESPONSE_UPSTREAM, flow)
            if (!flow.response.isBinary) {
                rawRespBytes = flow.response.data.toByteArray(Charsets.UTF_8)
            }

            // Record Mode: auto-save proxied flow into the activated mock group
            if (_workMode.value == WorkMode.RECORD && dataManager.activatedGroupId.value != null) {
                runCatching { dataManager.saveFlowToGroup(flow, dataManager.activatedGroupId.value) }
            }
        }

        // 4b. Browser/desktop response header rules (skipped when response header injection is toggled off)
        val latestCfg = configManager.config.value
        if (latestCfg.injectResponseHeaders) {
            val (modifiedRespRawHeaders, appliedRespRules) =
                HeaderRuleEngine.applyEntries(
                    url = flow.request.url,
                    target = HeaderTarget.RESPONSE,
                    headers = flow.response.allHeaders(),
                    rules = latestCfg.headerRules,
                )
            if (appliedRespRules.isNotEmpty()) {
                val headerActions =
                    appliedRespRules.map { rule ->
                        FlowAction(
                            id = "header-${rule.id}",
                            name = rule.name.ifBlank { "${rule.operation.name} ${rule.headerName}" },
                            type = "header",
                            detail = "RESPONSE ${rule.operation.name} ${rule.headerName}",
                        )
                    }
                flow =
                    flow.copy(
                        response =
                            flow.response.copy(
                                headers = modifiedRespRawHeaders.toHeaderMap(),
                                rawHeaders = modifiedRespRawHeaders,
                            ),
                        actions = flow.actions + headerActions,
                    )
            }
        }

        // 5. Post-response modifiers
        val beforeRespMod = flow.response.data
        flow = extensionEngine.runFlowHooks(HookPhase.ON_RESPONSE, flow)
        if (!flow.response.isBinary && flow.response.data != beforeRespMod) {
            rawRespBytes = flow.response.data.toByteArray(Charsets.UTF_8)
        } else if (flow.response.isBinary && flow.response.rawBase64 != null) {
            rawRespBytes = runCatching { Base64.getDecoder().decode(flow.response.rawBase64) }.getOrDefault(rawRespBytes)
        }

        // 6. Bandwidth throttling
        throttler.applyThrottleBlocking(rawRespBytes.size)

        val finalized =
            flow.copy(
                durationSeconds = (System.nanoTime() - startNs) / 1_000_000_000.0,
                serverRespTime = System.currentTimeMillis() / 1000.0,
                size = rawRespBytes.size.toLong(),
            )
        publishCompletedFlow(finalized)

        return PipelineExecutionResult(
            flow = finalized,
            responseBytes = rawRespBytes,
            killed = finalized.isKilled,
            bypassed = false,
        )
    }

    fun replayFlow(flowId: String): FlowRecord? {
        val original = flowStore.getById(flowId) ?: return null
        return process(original.request, original.clientAddress).flow
    }

    private fun publishCompletedFlow(flow: FlowRecord) {
        flowStore.add(flow)
        pluginManager.onFlow(flow)
        val summary = "${flow.request.method} ${flow.request.url} -> ${flow.response.code} (${flow.source.label}, ${flow.durationMs}ms)"
        val event =
            eventBus.emit(
                channel = "flow",
                content = json.encodeToString(flow),
                summary = summary,
                timestamp = flow.startTime,
            )
        extensionEngine.dispatchEvent(event, flow)
    }

    companion object {
        fun buildFlowRequest(
            method: String,
            fullUrl: String,
            headers: Map<String, String>,
            bodyBytes: ByteArray,
            contentType: String?,
            rawHeaders: List<HeaderEntry> = emptyList(),
        ): FlowRequest {
            val uri = runCatching { URI(fullUrl) }.getOrNull()
            val scheme = uri?.scheme?.lowercase() ?: "http"
            val host =
                uri?.host ?: headers.entries
                    .firstOrNull { it.key.equals("Host", ignoreCase = true) }
                    ?.value
                    ?.substringBefore(':') ?: ""
            val portStr =
                when {
                    uri != null && uri.port > 0 -> uri.port.toString()
                    else -> ""
                }
            val path = uri?.rawPath?.ifEmpty { "/" } ?: "/"
            val rawQuery = uri?.rawQuery.orEmpty()
            val queryMap = parseQueryMap(rawQuery)
            val isText =
                dev.kokako.encoding.ContentCodec
                    .isProbablyText(contentType, bodyBytes)
            val textBody = if (isText) bodyBytes.toString(Charsets.UTF_8) else "[Binary: ${bodyBytes.size} bytes]"
            val base64 = if (isText) null else Base64.getEncoder().encodeToString(bodyBytes)

            return FlowRequest(
                url = fullUrl,
                scheme = scheme,
                host = host,
                port = portStr,
                path = path,
                params = rawQuery,
                query = queryMap,
                method = method.uppercase(),
                headers = headers,
                timestamp = System.currentTimeMillis() / 1000.0,
                data = textBody,
                isBinary = !isText,
                rawBase64 = base64,
                rawHeaders = if (rawHeaders.isNotEmpty()) rawHeaders else headers.entries.map { (k, v) -> HeaderEntry(k, v) },
            )
        }

        private fun parseQueryMap(rawQuery: String): Map<String, String> {
            if (rawQuery.isBlank()) return emptyMap()
            val out = linkedMapOf<String, String>()
            rawQuery.split('&').filter { it.isNotEmpty() }.forEach { part ->
                val idx = part.indexOf('=')
                if (idx >= 0) {
                    val k =
                        runCatching { java.net.URLDecoder.decode(part.substring(0, idx), Charsets.UTF_8) }
                            .getOrDefault(part.substring(0, idx))
                    val v =
                        runCatching { java.net.URLDecoder.decode(part.substring(idx + 1), Charsets.UTF_8) }
                            .getOrDefault(part.substring(idx + 1))
                    out[k] = v
                } else {
                    out[part] = ""
                }
            }
            return out
        }

        private fun defaultStatusReason(code: Int): String =
            dev.kokako.har.HarExporter
                .defaultHttpStatusReason(code)
    }
}
