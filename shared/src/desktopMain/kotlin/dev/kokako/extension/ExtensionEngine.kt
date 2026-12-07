package dev.kokako.extension

import dev.kokako.matching.MatchRules
import dev.kokako.model.EventRecord
import dev.kokako.model.ExtensionCategory
import dev.kokako.model.ExtensionScript
import dev.kokako.model.FlowAction
import dev.kokako.model.FlowRecord
import dev.kokako.model.FlowSource
import dev.kokako.model.HeaderEntry
import dev.kokako.model.NoticeLevel
import dev.kokako.store.NoticeCenter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.mozilla.javascript.Context
import org.mozilla.javascript.Function
import org.mozilla.javascript.NativeArray
import org.mozilla.javascript.NativeObject
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList

enum class HookPhase {
    DECODER,
    ON_REQUEST,
    ON_REQUEST_UPSTREAM,
    ON_RESPONSE_UPSTREAM,
    ON_RESPONSE,
    ENCODER,
}

private data class RegisteredFlowHook(
    val scriptId: String,
    val scriptName: String,
    val phase: HookPhase,
    val rules: JsonObject,
    val rank: Int,
    val scope: Scriptable,
    val callback: Function,
)

private data class RegisteredEventHook(
    val scriptId: String,
    val scriptName: String,
    val channel: String,
    val scope: Scriptable,
    val callback: Function,
)

@Serializable
private data class CheckerStatePrefs(
    val disabledScripts: Set<String> = emptySet(),
)

class ExtensionEngine(
    val checkersDir: Path,
    private val noticeCenter: NoticeCenter,
) {
    private val stateFile: Path = checkersDir.resolve(".kokako_checkers_state.json")
    private val json =
        Json {
            prettyPrint = true
            ignoreUnknownKeys = true
        }

    private val _scripts = MutableStateFlow<List<ExtensionScript>>(emptyList())
    val scripts: StateFlow<List<ExtensionScript>> = _scripts.asStateFlow()

    private val flowHooks = CopyOnWriteArrayList<RegisteredFlowHook>()
    private val eventHooks = CopyOnWriteArrayList<RegisteredEventHook>()
    private val logsByScript = linkedMapOf<String, MutableList<String>>()
    private var disabledScripts: MutableSet<String> = linkedSetOf()

    init {
        Files.createDirectories(checkersDir)
        loadStatePrefs()
        seedExamplesIfEmpty()
        reloadAll()
    }

    private fun loadStatePrefs() {
        if (Files.exists(stateFile)) {
            runCatching {
                val prefs = json.decodeFromString<CheckerStatePrefs>(Files.readString(stateFile))
                disabledScripts = prefs.disabledScripts.toMutableSet()
            }
        }
    }

    private fun saveStatePrefs() {
        runCatching {
            Files.writeString(stateFile, json.encodeToString(CheckerStatePrefs(disabledScripts)))
        }
    }

    private fun seedExamplesIfEmpty() {
        val hasJsFiles =
            Files.list(checkersDir).use { stream ->
                stream.anyMatch { it.fileName.toString().endsWith(".js") }
            }
        if (!hasJsFiles) {
            for (example in BuiltinExamples.ALL) {
                Files.writeString(checkersDir.resolve(example.fileName), example.content)
                if (!example.defaultEnabled) {
                    disabledScripts += example.fileName
                }
            }
            saveStatePrefs()
        }
    }

    @Synchronized
    fun reloadAll() {
        Files.createDirectories(checkersDir)
        flowHooks.clear()
        eventHooks.clear()

        val loaded = mutableListOf<ExtensionScript>()
        val files =
            Files.list(checkersDir).use { stream ->
                stream
                    .filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".js") }
                    .sorted()
                    .toList()
            }

        for (file in files) {
            val fileName = file.fileName.toString()
            val code = Files.readString(file)
            val meta = parseMetadata(fileName, code)
            val enabled = fileName !in disabledScripts
            var lastError: String? = null

            if (enabled) {
                lastError = compileAndRegister(fileName, code)
            }

            loaded +=
                ExtensionScript(
                    id = fileName,
                    fileName = fileName,
                    title = meta.first,
                    category = meta.second,
                    enabled = enabled,
                    content = code,
                    lastError = lastError,
                    recentLogs = logsByScript[fileName]?.toList() ?: emptyList(),
                )
        }
        _scripts.value = loaded.sortedWith(compareBy<ExtensionScript> { it.category.sortOrder }.thenBy { it.title })
    }

    @Synchronized
    fun toggleScript(
        id: String,
        enabled: Boolean? = null,
    ): ExtensionScript? {
        val current = _scripts.value.firstOrNull { it.id == id } ?: return null
        val targetState = enabled ?: !current.enabled
        if (targetState) disabledScripts.remove(id) else disabledScripts.add(id)
        saveStatePrefs()
        reloadAll()
        return _scripts.value.firstOrNull { it.id == id }
    }

    @Synchronized
    fun saveScript(
        fileName: String,
        content: String,
    ): ExtensionScript {
        val safeName = if (fileName.endsWith(".js")) fileName else "$fileName.js"
        Files.writeString(checkersDir.resolve(safeName), content)
        reloadAll()
        return _scripts.value.first { it.id == safeName }
    }

    @Synchronized
    fun deleteScript(id: String): Boolean {
        val path = checkersDir.resolve(id)
        if (!Files.exists(path)) return false
        Files.deleteIfExists(path)
        disabledScripts.remove(id)
        logsByScript.remove(id)
        saveStatePrefs()
        reloadAll()
        return true
    }

    private fun enterRhinoContext(): Context =
        Context.enter().apply {
            optimizationLevel = -1
            languageVersion = Context.VERSION_ES6
        }

    fun runFlowHooks(
        phase: HookPhase,
        flow: FlowRecord,
    ): FlowRecord {
        val matching = flowHooks.filter { it.phase == phase }.sortedBy { it.rank }
        if (matching.isEmpty()) return flow

        var current = flow
        val flowJson = MatchRules.flowToJsonObject(current)
        val cx = enterRhinoContext()
        try {
            for (hook in matching) {
                val shouldRun = hook.rules.isEmpty() || MatchRules.match(flowJson, hook.rules, true)
                if (!shouldRun) continue

                val jsFlow = toJsFlow(cx, hook.scope, current)
                try {
                    hook.callback.call(cx, hook.scope, hook.scope, arrayOf(jsFlow))
                    current = applyJsFlowMutations(current, jsFlow, hook, phase)
                } catch (t: Throwable) {
                    recordError(hook.scriptId, "${phase.name} error: ${t.message}")
                }
            }
        } finally {
            Context.exit()
        }
        return current
    }

    fun dispatchEvent(
        event: EventRecord,
        flow: FlowRecord? = null,
    ) {
        val matching = eventHooks.filter { it.channel == event.channel || it.channel == "*" }
        if (matching.isEmpty()) return

        val cx = enterRhinoContext()
        try {
            for (hook in matching) {
                val jsEvent = cx.newObject(hook.scope)
                ScriptableObject.putProperty(jsEvent, "id", event.eventId)
                ScriptableObject.putProperty(jsEvent, "channel", event.channel)
                ScriptableObject.putProperty(jsEvent, "content", event.content)
                ScriptableObject.putProperty(jsEvent, "timestamp", event.timestamp)
                if (flow != null) {
                    ScriptableObject.putProperty(jsEvent, "flow", toJsFlow(cx, hook.scope, flow))
                }
                try {
                    hook.callback.call(cx, hook.scope, hook.scope, arrayOf(jsEvent))
                } catch (t: Throwable) {
                    recordError(hook.scriptId, "onEvent(${event.channel}) error: ${t.message}")
                }
            }
        } finally {
            Context.exit()
        }
    }

    @Synchronized
    private fun compileAndRegister(
        scriptId: String,
        source: String,
    ): String? {
        val cx = enterRhinoContext()
        try {
            val scope = cx.initStandardObjects()
            installApi(cx, scope, scriptId)
            cx.evaluateString(scope, source, scriptId, 1, null)
            return null
        } catch (t: Throwable) {
            val msg = t.message ?: t.javaClass.simpleName
            recordLog(scriptId, "[ERROR] $msg")
            return msg
        } finally {
            Context.exit()
        }
    }

    private fun installApi(
        cx: Context,
        scope: ScriptableObject,
        scriptId: String,
    ) {
        fun addFlowHookFn(
            jsName: String,
            phase: HookPhase,
        ) {
            val fn =
                object : org.mozilla.javascript.BaseFunction() {
                    override fun call(
                        ctx: Context,
                        sc: Scriptable,
                        thisObj: Scriptable,
                        args: Array<out Any?>,
                    ): Any? {
                        val (rulesObj, cb, rank) =
                            when (args.size) {
                                1 -> {
                                    Triple(JsonObject(emptyMap()), args[0] as? Function, 0)
                                }

                                2 -> {
                                    Triple(jsObjectToJsonObject(args[0]), args[1] as? Function, 0)
                                }

                                else -> {
                                    Triple(
                                        jsObjectToJsonObject(args[0]),
                                        args[1] as? Function,
                                        (args.getOrNull(2) as? Number)?.toInt() ?: 0,
                                    )
                                }
                            }
                        if (cb != null) {
                            flowHooks += RegisteredFlowHook(scriptId, scriptId, phase, rulesObj, rank, scope, cb)
                        }
                        return Context.getUndefinedValue()
                    }
                }
            ScriptableObject.putProperty(scope, jsName, fn)
        }

        addFlowHookFn("onRequest", HookPhase.ON_REQUEST)
        addFlowHookFn("onRequestUpstream", HookPhase.ON_REQUEST_UPSTREAM)
        addFlowHookFn("onResponseUpstream", HookPhase.ON_RESPONSE_UPSTREAM)
        addFlowHookFn("onResponse", HookPhase.ON_RESPONSE)
        addFlowHookFn("encoder", HookPhase.ENCODER)
        addFlowHookFn("decoder", HookPhase.DECODER)

        val onEventFn =
            object : org.mozilla.javascript.BaseFunction() {
                override fun call(
                    ctx: Context,
                    sc: Scriptable,
                    thisObj: Scriptable,
                    args: Array<out Any?>,
                ): Any? {
                    val channel = args.getOrNull(0)?.toString() ?: "flow"
                    val cb = args.getOrNull(1) as? Function ?: return Context.getUndefinedValue()
                    eventHooks += RegisteredEventHook(scriptId, scriptId, channel, scope, cb)
                    return Context.getUndefinedValue()
                }
            }
        ScriptableObject.putProperty(scope, "onEvent", onEventFn)

        val killFn =
            object : org.mozilla.javascript.BaseFunction() {
                override fun call(
                    ctx: Context,
                    sc: Scriptable,
                    thisObj: Scriptable,
                    args: Array<out Any?>,
                ): Any? {
                    val flowObj = args.getOrNull(0) as? Scriptable ?: return Context.getUndefinedValue()
                    ScriptableObject.putProperty(flowObj, "killed", true)
                    ScriptableObject.putProperty(flowObj, "status", "kill")
                    return Context.getUndefinedValue()
                }
            }
        ScriptableObject.putProperty(scope, "killFlow", killFn)

        val issueFn =
            object : org.mozilla.javascript.BaseFunction() {
                override fun call(
                    ctx: Context,
                    sc: Scriptable,
                    thisObj: Scriptable,
                    args: Array<out Any?>,
                ): Any? {
                    val title = args.getOrNull(0)?.toString() ?: "Checker Notice"
                    val message = args.getOrNull(1)?.toString() ?: title
                    val levelStr = args.getOrNull(2)?.toString() ?: "WARNING"
                    val flowId = args.getOrNull(3)?.toString()?.takeIf { it != "undefined" && it != "null" }
                    val level = runCatching { NoticeLevel.valueOf(levelStr.uppercase()) }.getOrDefault(NoticeLevel.WARNING)
                    noticeCenter.addNotice(title, message, sender = scriptId, level = level, flowId = flowId)
                    recordLog(scriptId, "[ISSUE:$level] $title")
                    return Context.getUndefinedValue()
                }
            }
        ScriptableObject.putProperty(scope, "issue", issueFn)

        val logFn =
            object : org.mozilla.javascript.BaseFunction() {
                override fun call(
                    ctx: Context,
                    sc: Scriptable,
                    thisObj: Scriptable,
                    args: Array<out Any?>,
                ): Any? {
                    val msg = args.joinToString(" ") { it?.toString() ?: "null" }
                    recordLog(scriptId, msg)
                    return Context.getUndefinedValue()
                }
            }
        ScriptableObject.putProperty(scope, "log", logFn)
    }

    private fun toJsFlow(
        cx: Context,
        scope: Scriptable,
        flow: FlowRecord,
    ): Scriptable {
        val obj = cx.newObject(scope)
        ScriptableObject.putProperty(obj, "id", flow.id)
        ScriptableObject.putProperty(obj, "size", flow.size.toDouble())
        ScriptableObject.putProperty(obj, "duration", flow.durationSeconds)
        ScriptableObject.putProperty(obj, "status", flow.status)
        ScriptableObject.putProperty(obj, "killed", flow.isKilled)

        val reqObj = cx.newObject(scope)
        ScriptableObject.putProperty(reqObj, "url", flow.request.url)
        ScriptableObject.putProperty(reqObj, "scheme", flow.request.scheme)
        ScriptableObject.putProperty(reqObj, "host", flow.request.host)
        ScriptableObject.putProperty(reqObj, "port", flow.request.port)
        ScriptableObject.putProperty(reqObj, "path", flow.request.path)
        ScriptableObject.putProperty(reqObj, "params", flow.request.params)
        ScriptableObject.putProperty(reqObj, "method", flow.request.method)
        ScriptableObject.putProperty(reqObj, "data", flow.request.data)
        val reqHeaders = cx.newObject(scope)
        flow.request.headers.forEach { (k, v) -> ScriptableObject.putProperty(reqHeaders, k, v) }
        ScriptableObject.putProperty(reqObj, "headers", reqHeaders)
        ScriptableObject.putProperty(obj, "request", reqObj)

        val respObj = cx.newObject(scope)
        ScriptableObject.putProperty(respObj, "code", flow.response.code)
        ScriptableObject.putProperty(respObj, "data", flow.response.data)
        ScriptableObject.putProperty(respObj, "mock", flow.response.mock)
        val respHeaders = cx.newObject(scope)
        flow.response.headers.forEach { (k, v) -> ScriptableObject.putProperty(respHeaders, k, v) }
        ScriptableObject.putProperty(respObj, "headers", respHeaders)
        ScriptableObject.putProperty(obj, "response", respObj)

        return obj
    }

    private fun applyJsFlowMutations(
        original: FlowRecord,
        jsFlow: Scriptable,
        hook: RegisteredFlowHook,
        phase: HookPhase,
    ): FlowRecord {
        val killed =
            (ScriptableObject.getProperty(jsFlow, "killed") as? Boolean) == true ||
                ScriptableObject.getProperty(jsFlow, "status")?.toString() == "kill"

        val jsReq = ScriptableObject.getProperty(jsFlow, "request") as? Scriptable
        val newUrl = jsReq?.let { ScriptableObject.getProperty(it, "url")?.toString() } ?: original.request.url
        val newMethod = jsReq?.let { ScriptableObject.getProperty(it, "method")?.toString() } ?: original.request.method
        val newReqData = jsReq?.let { ScriptableObject.getProperty(it, "data")?.toString() } ?: original.request.data
        val (newReqHeaders, newReqRawHeaders) =
            jsReq?.let {
                mergeJsHeaders(
                    originalMap = original.request.headers,
                    originalRaw = original.request.rawHeaders,
                    jsRaw = ScriptableObject.getProperty(it, "headers"),
                )
            } ?: (original.request.headers to original.request.rawHeaders)

        val jsResp = ScriptableObject.getProperty(jsFlow, "response") as? Scriptable
        val newCode =
            jsResp?.let {
                (ScriptableObject.getProperty(it, "code") as? Number)?.toInt()
            } ?: original.response.code
        val newRespData = jsResp?.let { ScriptableObject.getProperty(it, "data")?.toString() } ?: original.response.data
        val (newRespHeaders, newRespRawHeaders) =
            jsResp?.let {
                mergeJsHeaders(
                    originalMap = original.response.headers,
                    originalRaw = original.response.rawHeaders,
                    jsRaw = ScriptableObject.getProperty(it, "headers"),
                )
            } ?: (original.response.headers to original.response.rawHeaders)

        val reqModified =
            newUrl != original.request.url ||
                newMethod != original.request.method ||
                newReqData != original.request.data ||
                newReqHeaders != original.request.headers ||
                newReqRawHeaders != original.request.allHeaders()
        val respModified =
            newCode != original.response.code ||
                newRespData != original.response.data ||
                newRespHeaders != original.response.headers ||
                newRespRawHeaders != original.response.allHeaders()

        val nextActions =
            if (reqModified || respModified || killed) {
                original.actions +
                    FlowAction(
                        id = "mod-${hook.scriptId}",
                        name = hook.scriptName,
                        type = "modifier",
                        detail = if (killed) "killFlow" else phase.name.lowercase(),
                    )
            } else {
                original.actions
            }

        val parsedUri = runCatching { java.net.URI(newUrl) }.getOrNull()
        val updatedReq =
            original.request.copy(
                url = newUrl,
                method = newMethod,
                headers = newReqHeaders,
                data = newReqData,
                path = parsedUri?.rawPath?.ifEmpty { "/" } ?: original.request.path,
                params = parsedUri?.rawQuery.orEmpty(),
                rawHeaders = newReqRawHeaders,
            )
        val bodyModified = newRespData != original.response.data
        val updatedSize = if (bodyModified) newRespData.encodeToByteArray().size.toLong() else original.response.size
        val updatedResp =
            if (killed) {
                original.response.copy(
                    code = 0,
                    headers = emptyMap(),
                    data = "",
                    mock = "kill",
                    size = 0L,
                    rawHeaders = emptyList(),
                )
            } else {
                original.response.copy(
                    code = newCode,
                    headers = newRespHeaders,
                    data = newRespData,
                    size = updatedSize,
                    rawHeaders = newRespRawHeaders,
                )
            }

        return original.copy(
            status = if (killed) "kill" else original.status,
            source = if (killed) FlowSource.KILL else original.source,
            request = updatedReq,
            response = updatedResp,
            size =
                if (killed) {
                    0L
                } else if (bodyModified) {
                    updatedSize
                } else {
                    original.size
                },
            actions = nextActions,
        )
    }

    private fun mergeJsHeaders(
        originalMap: Map<String, String>,
        originalRaw: List<HeaderEntry>,
        jsRaw: Any?,
    ): Pair<Map<String, String>, List<HeaderEntry>> {
        val scriptable = jsRaw as? Scriptable ?: return originalMap to originalRaw
        val newEntriesByKey = linkedMapOf<String, List<String>>()
        for (id in scriptable.ids) {
            val key = id.toString()
            val value = ScriptableObject.getProperty(scriptable, key)
            if (value != null && value != Scriptable.NOT_FOUND) {
                val values =
                    when (value) {
                        is NativeArray -> {
                            (0 until value.length.toInt()).mapNotNull { idx ->
                                val elem = value.get(idx, value)
                                if (elem == null || elem == Scriptable.NOT_FOUND) null else elem.toString()
                            }
                        }

                        else -> {
                            listOf(value.toString())
                        }
                    }
                if (values.isNotEmpty()) {
                    newEntriesByKey[key] = values
                }
            }
        }

        val newMap = linkedMapOf<String, String>()
        newEntriesByKey.forEach { (k, vals) -> newMap[k] = vals.last() }

        val baseRaw =
            if (originalRaw.isNotEmpty()) {
                originalRaw.toMutableList()
            } else {
                originalMap.entries.map { (k, v) -> HeaderEntry(k, v) }.toMutableList()
            }

        val newKeysLower = newEntriesByKey.keys.mapTo(hashSetOf()) { it.lowercase() }
        baseRaw.removeAll { it.name.lowercase() !in newKeysLower }

        for ((key, vals) in newEntriesByKey) {
            val origEntry = originalMap.entries.firstOrNull { it.key.equals(key, ignoreCase = true) }
            val unchangedSingle = origEntry != null && vals.size == 1 && vals.first() == origEntry.value
            if (unchangedSingle) continue
            baseRaw.removeAll { it.name.equals(key, ignoreCase = true) }
            vals.forEach { v -> baseRaw += HeaderEntry(key, v) }
        }

        return newMap to baseRaw
    }

    private fun jsObjectToJsonObject(raw: Any?): JsonObject {
        val obj = raw as? NativeObject ?: return JsonObject(emptyMap())
        return buildJsonObject {
            for (id in obj.ids) {
                val key = id.toString()
                put(key, anyToJsonElement(ScriptableObject.getProperty(obj, key)))
            }
        }
    }

    private fun anyToJsonElement(value: Any?): JsonElement =
        when (value) {
            null, Scriptable.NOT_FOUND -> JsonNull
            is Boolean -> JsonPrimitive(value)
            is Number -> JsonPrimitive(value)
            is String -> JsonPrimitive(value)
            is NativeArray -> JsonArray((0 until value.length.toInt()).map { anyToJsonElement(value.get(it, value)) })
            is NativeObject -> jsObjectToJsonObject(value)
            else -> JsonPrimitive(value.toString())
        }

    private fun parseMetadata(
        fileName: String,
        content: String,
    ): Pair<String, ExtensionCategory> {
        var title = fileName
        var category = ExtensionCategory.CHECKER
        for (line in content.lineSequence().take(15)) {
            val trimmed = line.trim()
            if (trimmed.contains("@title")) {
                title = trimmed.substringAfter("@title").trim()
            } else if (trimmed.contains("@category")) {
                category = ExtensionCategory.fromString(trimmed.substringAfter("@category").trim())
            }
        }
        return title to category
    }

    @Synchronized
    private fun recordLog(
        scriptId: String,
        line: String,
    ) {
        val list = logsByScript.getOrPut(scriptId) { mutableListOf() }
        list += line
        if (list.size > 100) list.removeAt(0)
        _scripts.value =
            _scripts.value.map {
                if (it.id == scriptId) it.copy(recentLogs = list.toList()) else it
            }
    }

    @Synchronized
    private fun recordError(
        scriptId: String,
        err: String,
    ) {
        recordLog(scriptId, "[ERROR] $err")
        _scripts.value =
            _scripts.value.map {
                if (it.id == scriptId) it.copy(lastError = err) else it
            }
    }
}
