package dev.kokako

import dev.kokako.dm.SnapshotArchiver
import dev.kokako.engine.KokakoRuntime
import dev.kokako.filter.FlowSearchFilter
import dev.kokako.filter.QuickFlowFilter
import dev.kokako.har.HarExporter
import dev.kokako.model.BandwidthPreset
import dev.kokako.model.ExtensionCategory
import dev.kokako.model.FlowRecord
import dev.kokako.model.HeaderRule
import dev.kokako.model.HostExclusionRule
import dev.kokako.model.MockDataItem
import dev.kokako.model.MockLabel
import dev.kokako.model.MockNode
import dev.kokako.model.ProxyHeaderMapping
import dev.kokako.model.ShortcutAction
import dev.kokako.model.ShortcutBinding
import dev.kokako.model.ShortcutCatalog
import dev.kokako.model.ThemeMode
import dev.kokako.model.WorkMode
import dev.kokako.platform.PlatformInfo
import dev.kokako.rpc.NativeMessagingInstaller
import dev.kokako.template.TemplateRenderer
import dev.kokako.ui.state.DataDetailTab
import dev.kokako.ui.state.InspectorDetailTab
import dev.kokako.ui.state.KokakoActions
import dev.kokako.ui.state.KokakoUiState
import dev.kokako.ui.state.NavSection
import dev.kokako.ui.state.PluginTab
import dev.kokako.ui.state.QrMatrixUi
import dev.kokako.ui.state.SettingsCategory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.awt.FileDialog
import java.awt.Frame
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID

class KokakoController(
    val runtime: KokakoRuntime,
    private val headlessDialogs: Boolean = false,
) : KokakoActions {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val exportJson =
        Json {
            prettyPrint = true
            encodeDefaults = true
        }

    private val _uiState = MutableStateFlow(buildInitialState())
    val uiState: StateFlow<KokakoUiState> = _uiState.asStateFlow()

    init {
        refreshEventsSync()
        observeRuntime()
    }

    private fun buildInitialState(): KokakoUiState {
        val status = runtime.status.value
        val cfg = runtime.configManager.config.value
        val qrUrl = runtime.pluginManager.mobileConnect.certPortalUrl(status.ip, status.proxyPort)
        val qrMatrix = runtime.pluginManager.mobileConnect.buildQrMatrix(status.ip, status.proxyPort)
        val pemPath =
            runtime.ca.pemCertPath
                .toAbsolutePath()
                .toString()
        val firstChildId =
            runtime.dataManager.rootNode.value.children
                .firstOrNull()
                ?.id
                ?: runtime.dataManager.rootNode.value.id

        return KokakoUiState(
            activeSection = if (cfg.showWelcomeOnStartup) NavSection.WELCOME else NavSection.INSPECTOR,
            config = cfg,
            status = status,
            platformLabel = PlatformInfo.displayOs,
            isMacOs = PlatformInfo.isMacOs,
            traySupported = isSystemTrayAvailable(),
            shortcutModifier = PlatformInfo.shortcutModifierLabel,
            caFingerprint = runtime.ca.sha256Fingerprint(),
            caPemPath = pemPath,
            macOsTrustCmd = PlatformInfo.macOsTrustCommand(pemPath),
            linuxTrustCmd = PlatformInfo.linuxTrustCommand(pemPath),
            qrCode = QrMatrixUi(qrMatrix.size, qrMatrix.modules.toList(), qrUrl),
            flows = runtime.flowStore.flows.value,
            selectedFlowId =
                runtime.flowStore.flows.value
                    .firstOrNull()
                    ?.id,
            tempMocks = runtime.dataManager.tempMockStore.items.value,
            mockRoot = runtime.dataManager.rootNode.value,
            selectedNodeId = firstChildId,
            expandedGroupIds =
                setOf(runtime.dataManager.rootNode.value.id) +
                    runtime.dataManager.rootNode.value.children
                        .filter { it.isGroup }
                        .map { it.id },
            labels = runtime.dataManager.labels.value,
            scripts = runtime.extensionEngine.scripts.value,
            selectedScriptId =
                runtime.extensionEngine.scripts.value
                    .firstOrNull()
                    ?.id,
            eventChannels = runtime.eventBus.channels.value,
            eventDbInfo = runtime.eventBus.dbInfo.value,
            coverageEndpoints = runtime.pluginManager.apiCoverage.endpoints.value,
            plugins = runtime.pluginManager.summaries.value,
            externalPluginFiles = runtime.pluginManager.externalPluginFiles(),
            rawConfigJson = runtime.configManager.exportJson(),
            notices = runtime.noticeCenter.notices.value,
        )
    }

    private fun observeRuntime() {
        scope.launch {
            combine(
                runtime.status,
                runtime.configManager.config,
                runtime.flowStore.flows,
                runtime.dataManager.tempMockStore.items,
                runtime.dataManager.rootNode,
            ) { _, _, _, _, _ -> Unit }.collect {
                val snapStatus = runtime.status.value
                val certPortalUrl = runtime.pluginManager.mobileConnect.certPortalUrl(snapStatus.ip, snapStatus.proxyPort)
                val currentQr = _uiState.value.qrCode
                val qrCode =
                    if (currentQr.targetUrl == certPortalUrl && currentQr.size > 0) {
                        currentQr
                    } else {
                        val qrMatrix = runtime.pluginManager.mobileConnect.buildQrMatrix(snapStatus.ip, snapStatus.proxyPort)
                        QrMatrixUi(qrMatrix.size, qrMatrix.modules.toList(), certPortalUrl)
                    }
                val pemPath =
                    runtime.ca.pemCertPath
                        .toAbsolutePath()
                        .toString()
                _uiState.update { prev ->
                    val liveCfg = runtime.configManager.config.value
                    val liveFlows = runtime.flowStore.flows.value
                    val liveTempMocks = runtime.dataManager.tempMockStore.items.value
                    val liveRoot = runtime.dataManager.rootNode.value
                    val liveStatus =
                        runtime.status.value.copy(
                            workMode = runtime.pipeline.workMode.value,
                            diffMode = runtime.pipeline.diffMode.value,
                        )
                    val validFlowSelection =
                        prev.selectedFlowId?.takeIf { id -> liveFlows.any { it.id == id } }
                            ?: liveFlows.firstOrNull()?.id
                    prev.copy(
                        status = liveStatus,
                        config = liveCfg,
                        flows = liveFlows,
                        selectedFlowId = validFlowSelection,
                        tempMocks = liveTempMocks,
                        mockRoot = liveRoot,
                        rawConfigJson = runtime.configManager.exportJson(),
                        caFingerprint = runtime.ca.sha256Fingerprint(),
                        caPemPath = pemPath,
                        macOsTrustCmd = PlatformInfo.macOsTrustCommand(pemPath),
                        linuxTrustCmd = PlatformInfo.linuxTrustCommand(pemPath),
                        qrCode = qrCode,
                    )
                }
            }
        }

        scope.launch {
            combine(
                runtime.dataManager.labels,
                runtime.dataManager.clipboard,
                runtime.extensionEngine.scripts,
                runtime.noticeCenter.notices,
                runtime.pluginManager.apiCoverage.endpoints,
            ) { _, _, _, _, _ -> Unit }.collect {
                _uiState.update { prev ->
                    val labels = runtime.dataManager.labels.value
                    val clipboard = runtime.dataManager.clipboard.value
                    val scripts = runtime.extensionEngine.scripts.value
                    val notices = runtime.noticeCenter.notices.value
                    val coverage = runtime.pluginManager.apiCoverage.endpoints.value
                    val clipDesc = clipboard?.let { "${it.mode}: ${it.nodeName}" }
                    val validScriptId =
                        prev.selectedScriptId?.takeIf { id -> scripts.any { it.id == id } }
                            ?: scripts.firstOrNull()?.id
                    prev.copy(
                        labels = labels,
                        clipboardLabel = clipDesc,
                        scripts = scripts,
                        selectedScriptId = validScriptId,
                        notices = notices,
                        coverageEndpoints = coverage,
                        plugins = runtime.pluginManager.summaries.value,
                    )
                }
            }
        }

        scope.launch {
            combine(
                runtime.eventBus.recentEvents,
                runtime.eventBus.channels,
                runtime.eventBus.dbInfo,
            ) { _, _, _ -> Unit }.collect {
                _uiState.update { prev ->
                    prev.copy(
                        eventChannels = runtime.eventBus.channels.value,
                        eventDbInfo = runtime.eventBus.dbInfo.value,
                    )
                }
                refreshEventsSync()
            }
        }
    }

    override fun selectSection(section: NavSection) {
        _uiState.update {
            it.copy(
                activeSection = section,
                recordingShortcutAction = null,
                shortcutRecorderHint = null,
            )
        }
        if (section == NavSection.EVENTS) refreshEventsSync()
    }

    override fun setWorkMode(mode: WorkMode) {
        runtime.pipeline.setWorkMode(mode)
        _uiState.update { it.copy(status = it.status.copy(workMode = mode)) }
        showToast("Work mode: ${mode.displayName}")
    }

    override fun toggleDiffMode() {
        val next = !runtime.pipeline.diffMode.value
        runtime.pipeline.setDiffMode(next)
        _uiState.update { it.copy(status = it.status.copy(diffMode = next)) }
        showToast(if (next) "Diff Mode enabled" else "Diff Mode disabled")
    }

    override fun setBandwidth(preset: BandwidthPreset) {
        runtime.throttler.setPreset(preset)
        showToast("Bandwidth limit: ${preset.display}")
    }

    override fun toggleThemeMode() {
        val current = runtime.configManager.config.value.themeMode
        val next = if (current == ThemeMode.DARK) ThemeMode.LIGHT else ThemeMode.DARK
        val updatedCfg = runtime.configManager.update { it.copy(themeMode = next) }
        _uiState.update { it.copy(config = updatedCfg) }
    }

    override fun setCompactNavigationRail(compact: Boolean) {
        val updatedCfg = runtime.configManager.update { it.copy(compactNavigationRail = compact) }
        _uiState.update { it.copy(config = updatedCfg) }
    }

    override fun toggleNavigationRailMode() {
        val next = !runtime.configManager.config.value.compactNavigationRail
        setCompactNavigationRail(next)
    }

    override fun setShowWelcomeOnStartup(show: Boolean) {
        val updatedCfg = runtime.configManager.update { it.copy(showWelcomeOnStartup = show) }
        _uiState.update { it.copy(config = updatedCfg) }
    }

    override fun setShowSystemTray(show: Boolean) {
        val updatedCfg =
            runtime.configManager.update {
                it.copy(
                    showSystemTray = show,
                    closeToTray = if (show) it.closeToTray else false,
                )
            }
        _uiState.update { it.copy(config = updatedCfg) }
        showToast(if (show) "System tray icon enabled" else "System tray icon hidden")
    }

    override fun setCloseToTray(closeToTray: Boolean) {
        val updatedCfg =
            runtime.configManager.update {
                it.copy(
                    showSystemTray = if (closeToTray) true else it.showSystemTray,
                    closeToTray = closeToTray,
                )
            }
        _uiState.update { it.copy(config = updatedCfg) }
        showToast(if (closeToTray) "Closing window will keep Kokako in tray" else "Closing window will quit Kokako")
    }

    override fun setInjectResponseHeaders(enabled: Boolean) {
        val updatedCfg = runtime.configManager.update { it.copy(injectResponseHeaders = enabled) }
        _uiState.update { it.copy(config = updatedCfg) }
        showToast(
            if (enabled) {
                "Response header injection enabled"
            } else {
                "Response header injection disabled (pass-through headers untouched)"
            },
        )
    }

    override fun setFontSizeSp(sizeSp: Int) {
        val clamped = sizeSp.coerceIn(10, 20)
        val updatedCfg = runtime.configManager.update { it.copy(fontSizeSp = clamped) }
        _uiState.update { it.copy(config = updatedCfg) }
        showToast("Font size: ${clamped}sp")
    }

    override fun setUiZoomPercent(percent: Int) {
        val clamped = percent.coerceIn(70, 180)
        val updatedCfg = runtime.configManager.update { it.copy(uiZoomPercent = clamped) }
        _uiState.update { it.copy(config = updatedCfg) }
        showToast("Zoom: $clamped%")
    }

    override fun zoomIn() {
        val current = runtime.configManager.config.value.uiZoomPercent
        setUiZoomPercent(current + 10)
    }

    override fun zoomOut() {
        val current = runtime.configManager.config.value.uiZoomPercent
        setUiZoomPercent(current - 10)
    }

    override fun resetZoom() {
        setUiZoomPercent(100)
    }

    override fun selectIp(ip: String) {
        runtime.configManager.update { it.copy(selectedIp = ip) }
        showToast("Selected LAN IP: $ip")
    }

    override fun restartServers(
        proxyPort: Int,
        mockPort: Int,
    ) {
        scope.launch(Dispatchers.IO) {
            runCatching {
                runtime.restartServers(proxyPort, mockPort)
                showToast("Servers restarted (proxy :$proxyPort, API :$mockPort)")
            }.onFailure { err ->
                showToast("Restart failed: ${err.message}")
            }
        }
    }

    override fun toggleProxyServer() {
        setProxyServerRunning(!runtime.proxyServer.isRunning.value)
    }

    override fun setProxyServerRunning(running: Boolean) {
        scope.launch(Dispatchers.IO) {
            runCatching {
                if (running) {
                    if (!runtime.proxyServer.isRunning.value) {
                        val port = runtime.proxyServer.start()
                        _uiState.update {
                            it.copy(status = it.status.copy(proxyRunning = true, proxyPort = port))
                        }
                        showToast("Proxy listening on :$port")
                    }
                } else {
                    if (runtime.proxyServer.isRunning.value) {
                        runtime.proxyServer.stop()
                        _uiState.update {
                            it.copy(status = it.status.copy(proxyRunning = false))
                        }
                        showToast("Proxy paused")
                    }
                }
            }.onFailure { err ->
                showToast("Proxy toggle failed: ${err.message}")
            }
        }
    }

    override fun selectFlow(id: String?) {
        _uiState.update { it.copy(selectedFlowId = id) }
    }

    override fun toggleFlowChecked(id: String) {
        _uiState.update { st ->
            val next = if (id in st.checkedFlowIds) st.checkedFlowIds - id else st.checkedFlowIds + id
            st.copy(checkedFlowIds = next)
        }
    }

    override fun setAllFlowsChecked(
        checked: Boolean,
        visibleIds: List<String>,
    ) {
        _uiState.update { st ->
            val next = if (checked) st.checkedFlowIds + visibleIds else st.checkedFlowIds - visibleIds.toSet()
            st.copy(checkedFlowIds = next)
        }
    }

    override fun setInspectorSearch(query: String) {
        _uiState.update { it.copy(inspectorSearch = query) }
    }

    override fun commitSearchHistory(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        _uiState.update { st ->
            val next = (listOf(q) + st.searchHistory.filterNot { it == q }).take(15)
            st.copy(searchHistory = next)
        }
    }

    override fun setQuickFlowFilter(filter: QuickFlowFilter) {
        _uiState.update { it.copy(quickFlowFilter = filter) }
    }

    override fun setInspectorDetailTab(tab: InspectorDetailTab) {
        _uiState.update { it.copy(inspectorDetailTab = tab) }
    }

    override fun setJsonPathQuery(query: String) {
        _uiState.update { it.copy(jsonPathQuery = query) }
    }

    override fun clearFlows() {
        runtime.flowStore.clear()
        _uiState.update { it.copy(checkedFlowIds = emptySet(), selectedFlowId = null) }
        showToast("Cleared captured flows")
    }

    override fun replayFlow(id: String) {
        scope.launch(Dispatchers.IO) {
            val replayed = runtime.pipeline.replayFlow(id)
            if (replayed != null) {
                _uiState.update { it.copy(selectedFlowId = replayed.id) }
                showToast("Replayed ${replayed.request.method} ${replayed.request.path}")
            }
        }
    }

    override fun saveCheckedFlowsToActiveGroup() {
        val checked = _uiState.value.checkedFlowIds
        val flows =
            runtime.flowStore.flows.value
                .filter { it.id in checked }
        if (flows.isEmpty()) return
        val groupId =
            runtime.dataManager.activatedGroupId.value
                ?: runtime.dataManager
                    .addGroup(name = "Captured Mocks")
                    .also {
                        runtime.dataManager.activate(it.id)
                    }.id
        flows.forEach { runtime.dataManager.saveFlowToGroup(it, groupId) }
        _uiState.update { it.copy(checkedFlowIds = emptySet()) }
        showToast("Saved ${flows.size} flow(s) to ${runtime.dataManager.activatedGroupName.value}")
    }

    override fun exportHar(onlyChecked: Boolean) {
        val all = runtime.flowStore.flows.value
        val checked = _uiState.value.checkedFlowIds
        val targets = if (onlyChecked) all.filter { it.id in checked } else all
        if (targets.isEmpty()) {
            showToast("No flows to export")
            return
        }
        val harJson = HarExporter.exportToJson(targets, "Kokako Capture (${targets.size} flows)")
        val file = pickSaveFile("Save HAR 1.2 Archive", "kokako-capture.har") ?: return
        Files.writeString(file, harJson)
        showToast("Exported ${targets.size} flow(s) to ${file.fileName}")
    }

    override fun createTempMockFromFlow(flow: FlowRecord) {
        runtime.dataManager.tempMockStore.addFromFlow(flow)
        _uiState.update { it.copy(showTempMockDrawer = true) }
        showToast("Created Temporary Mock for ${flow.request.path}")
    }

    override fun toggleTempMockDrawer(open: Boolean?) {
        _uiState.update { st ->
            val target = open ?: !st.showTempMockDrawer
            st.copy(showTempMockDrawer = target, showNoticeDrawer = if (target) false else st.showNoticeDrawer)
        }
    }

    override fun toggleTempMockEnabled(id: String) {
        runtime.dataManager.tempMockStore.toggleEnabled(id)
    }

    override fun deleteTempMock(id: String) {
        runtime.dataManager.tempMockStore.delete(setOf(id))
    }

    override fun copyToClipboard(
        text: String,
        toast: String,
    ) {
        runCatching {
            val clipboard = Toolkit.getDefaultToolkit().systemClipboard
            clipboard.setContents(StringSelection(text), null)
        }
        showToast(toast)
    }

    override fun openExcludeHostPrompt(host: String?) {
        _uiState.update { it.copy(excludeQuickHostDraft = host) }
    }

    override fun confirmQuickExcludeHost(
        pattern: String,
        note: String,
    ) {
        runtime.configManager.addExcludeHost(pattern, note)
        _uiState.update { it.copy(excludeQuickHostDraft = null) }
        showToast("Excluded host: $pattern")
    }

    // --- DataManager ---
    override fun selectNode(id: String) {
        val node = runtime.dataManager.getNode(id)
        val item = if (node != null && !node.isGroup) runtime.dataManager.getDataItem(id) else null
        _uiState.update { st ->
            val nextTab =
                when {
                    node?.isGroup == true && st.dataDetailTab !in listOf(DataDetailTab.INFO, DataDetailTab.CONFLICTS) -> DataDetailTab.INFO

                    node?.isGroup == false && st.dataDetailTab !in
                        listOf(
                            DataDetailTab.RULE,
                            DataDetailTab.REQUEST,
                            DataDetailTab.RESPONSE,
                        )
                    -> DataDetailTab.RESPONSE

                    else -> st.dataDetailTab
                }
            st.copy(
                selectedNodeId = id,
                selectedMockData = item,
                dataDetailTab = nextTab,
                groupConflicts = emptyList(),
            )
        }
    }

    override fun toggleGroupExpanded(id: String) {
        _uiState.update { st ->
            val next = if (id in st.expandedGroupIds) st.expandedGroupIds - id else st.expandedGroupIds + id
            st.copy(expandedGroupIds = next)
        }
    }

    override fun setDataSearchQuery(query: String) {
        _uiState.update { it.copy(dataSearchQuery = query) }
    }

    override fun setLabelFilter(label: String?) {
        _uiState.update { it.copy(selectedLabelFilter = label) }
    }

    override fun setDataDetailTab(tab: DataDetailTab) {
        _uiState.update { it.copy(dataDetailTab = tab) }
    }

    override fun activateGroup(id: String) {
        if (runtime.dataManager.activate(id)) {
            showToast("Activated mock group: ${runtime.dataManager.activatedGroupName.value}")
        }
    }

    override fun deactivateGroup() {
        runtime.dataManager.deactivate()
        showToast("Deactivated mock group")
    }

    override fun createGroup(
        parentId: String,
        name: String,
    ) {
        val created = runtime.dataManager.addGroup(parentId = parentId, name = name)
        _uiState.update { st ->
            st.copy(expandedGroupIds = st.expandedGroupIds + parentId + created.id)
        }
        selectNode(created.id)
        showToast("Created group '$name'")
    }

    override fun createMockData(
        parentId: String,
        name: String,
    ) {
        val item =
            MockDataItem(
                id = UUID.randomUUID().toString(),
                name = name,
            )
        val created = runtime.dataManager.addData(parentId = parentId, item = item)
        _uiState.update { st -> st.copy(expandedGroupIds = st.expandedGroupIds + parentId) }
        selectNode(created.id)
        showToast("Created mock data '$name'")
    }

    override fun updateGroupDetails(
        id: String,
        name: String,
        superId: String?,
        labels: List<MockLabel>,
    ) {
        runtime.dataManager.updateGroup(id = id, name = name, superId = superId, labels = labels)
        showToast("Saved group '$name'")
    }

    override fun saveMockDataItem(item: MockDataItem) {
        runtime.dataManager.updateDataItem(item)
        _uiState.update { it.copy(selectedMockData = item) }
        showToast("Saved mock '${item.name}'")
    }

    override fun deleteNode(id: String) {
        runtime.dataManager.deleteNode(id)
        selectNode(runtime.dataManager.rootNode.value.id)
        showToast("Deleted item")
    }

    override fun copyNode(id: String) {
        runtime.dataManager.copyToClipboard(id)
        showToast("Copied node to clipboard")
    }

    override fun cutNode(id: String) {
        runtime.dataManager.cutToClipboard(id)
        showToast("Cut node to clipboard")
    }

    override fun pasteNode(targetGroupId: String) {
        val pasted = runtime.dataManager.pasteInto(targetGroupId)
        if (pasted != null) {
            selectNode(pasted.id)
            showToast("Pasted '${pasted.name}'")
        }
    }

    override fun duplicateNode(id: String) {
        val dup = runtime.dataManager.duplicateNode(id)
        if (dup != null) {
            selectNode(dup.id)
            showToast("Duplicated '${dup.name}'")
        }
    }

    override fun runConflictCheck(groupId: String) {
        val conflicts = runtime.dataManager.checkConflicts(groupId)
        _uiState.update { it.copy(groupConflicts = conflicts, dataDetailTab = DataDetailTab.CONFLICTS) }
        showToast("Found ${conflicts.size} conflict(s)")
    }

    override fun clearConflictCheck() {
        _uiState.update { it.copy(groupConflicts = emptyList()) }
    }

    override fun exportSnapshot(groupId: String) {
        val name =
            runtime.dataManager
                .getNode(groupId)
                ?.name
                ?.replace(Regex("[^a-zA-Z0-9._-]"), "_") ?: groupId
        val file = pickSaveFile("Export Snapshot (.lb)", "$name.lb") ?: return
        val res = SnapshotArchiver.exportGroup(runtime.dataManager, groupId, file)
        showToast(if (res.isSuccess) "Exported snapshot to ${file.fileName}" else "Snapshot export failed")
    }

    override fun importSnapshot(parentGroupId: String) {
        val file = pickOpenFile("Import Snapshot (.lb)") ?: return
        val res = SnapshotArchiver.importSnapshot(runtime.dataManager, file, parentGroupId)
        res
            .onSuccess { node ->
                selectNode(node.id)
                showToast("Imported '${node.name}'")
            }.onFailure { err ->
                showToast("Import failed: ${err.message}")
            }
    }

    override fun reloadDataManager() {
        runtime.dataManager.reload()
        showToast("Reloaded mock data")
    }

    override fun previewRenderedTemplate(raw: String): String = TemplateRenderer.render(raw, nowMillis = System.currentTimeMillis())

    // --- Extensions ---
    override fun selectScript(id: String?) {
        _uiState.update { it.copy(selectedScriptId = id) }
    }

    override fun setScriptSearch(query: String) {
        _uiState.update { it.copy(scriptSearchQuery = query) }
    }

    override fun toggleScript(id: String) {
        val updated = runtime.extensionEngine.toggleScript(id)
        if (updated != null) {
            showToast("${updated.title}: ${if (updated.enabled) "Enabled" else "Disabled"}")
        }
    }

    override fun saveScript(
        fileName: String,
        content: String,
    ) {
        val saved = runtime.extensionEngine.saveScript(fileName, content)
        _uiState.update { it.copy(selectedScriptId = saved.id) }
        showToast("Saved & reloaded ${saved.fileName}")
    }

    override fun createNewScript(name: String) {
        val clean = if (name.endsWith(".js")) name else "$name.js"
        val template =
            """
            // @title $clean
            // @category ${ExtensionCategory.CHECKER.displayName}

            onEvent("flow", function(evt) {
              var flow = evt.flow;
              if (!flow) return;
              // Inspect flow and issue alerts if needed:
              // issue("Title", "Details", "WARNING", flow.id);
            });
            """.trimIndent()
        saveScript(clean, template)
    }

    override fun deleteScript(id: String) {
        if (runtime.extensionEngine.deleteScript(id)) {
            showToast("Deleted $id")
        }
    }

    override fun reloadScripts() {
        runtime.extensionEngine.reloadAll()
        showToast("Reloaded extension scripts")
    }

    // --- Events ---
    override fun toggleEventChannel(channel: String) {
        _uiState.update { st ->
            val next = if (channel in st.activeEventChannels) st.activeEventChannels - channel else st.activeEventChannels + channel
            st.copy(activeEventChannels = next, eventPage = 0)
        }
        refreshEventsSync()
    }

    override fun setEventSearch(query: String) {
        _uiState.update { it.copy(eventSearchQuery = query, eventPage = 0) }
        refreshEventsSync()
    }

    override fun setEventPage(page: Int) {
        _uiState.update { it.copy(eventPage = page.coerceAtLeast(0)) }
        refreshEventsSync()
    }

    override fun selectEvent(eventId: String?) {
        _uiState.update { it.copy(selectedEventId = eventId) }
    }

    override fun clearEvents() {
        runtime.eventBus.clearAll()
        refreshEventsSync()
        showToast("Cleared SQLite event log")
    }

    override fun exportEvents() {
        val file = pickSaveFile("Export Events JSON", "kokako-events.json") ?: return
        val page = runtime.eventBus.query(_uiState.value.activeEventChannels.toList(), _uiState.value.eventSearchQuery, 0, 500)
        Files.writeString(file, exportJson.encodeToString(page.events))
        showToast("Exported ${page.events.size} events to ${file.fileName}")
    }

    fun refreshEventsSync() {
        val st = _uiState.value
        val result =
            runtime.eventBus.query(
                channels = st.activeEventChannels.toList(),
                search = st.eventSearchQuery,
                page = st.eventPage,
                pageSize = 50,
            )
        _uiState.update { prev ->
            prev.copy(
                events = result.events,
                eventPage = result.page,
                eventPageCount = result.pageCount,
                eventTotalCount = result.totalCount,
                selectedEventId =
                    prev.selectedEventId?.takeIf { id -> result.events.any { it.eventId == id } }
                        ?: result.events.firstOrNull()?.eventId,
            )
        }
    }

    // --- Plugins ---
    override fun selectPluginTab(tab: PluginTab) {
        _uiState.update { it.copy(activePluginTab = tab) }
    }

    override fun resetApiCoverage() {
        runtime.pluginManager.apiCoverage.reset()
        showToast("Reset API coverage counters")
    }

    override fun exportApiCoverage() {
        val file = pickSaveFile("Export API Coverage Report", "api-coverage.json") ?: return
        Files.writeString(file, runtime.pluginManager.apiCoverage.exportReportJson())
        showToast("Saved coverage report to ${file.fileName}")
    }

    // --- Settings & CA ---
    override fun selectSettingsCategory(category: SettingsCategory) {
        _uiState.update {
            it.copy(
                activeSettingsCategory = category,
                recordingShortcutAction = null,
                shortcutRecorderHint = null,
            )
        }
    }

    override fun addExcludeHost(
        pattern: String,
        note: String,
    ) {
        runtime.configManager.addExcludeHost(pattern, note)
        showToast("Added exclusion rule: $pattern")
    }

    override fun toggleExcludeHost(id: String) {
        runtime.configManager.toggleExcludeHost(id)
    }

    override fun removeExcludeHost(id: String) {
        runtime.configManager.removeExcludeHost(id)
        showToast("Removed exclusion rule")
    }

    override fun addExcludePresets(rules: List<HostExclusionRule>) {
        rules.forEach { runtime.configManager.addExcludeHost(it.pattern, it.note) }
        showToast("Added ${rules.size} preset exclusion rules")
    }

    override fun upsertHeaderRule(rule: HeaderRule) {
        runtime.configManager.upsertHeaderRule(rule)
        showToast("Saved ${rule.target.name.lowercase()} header rule: ${rule.headerName}")
    }

    override fun toggleHeaderRule(id: String) {
        runtime.configManager.toggleHeaderRule(id)
    }

    override fun deleteHeaderRule(id: String) {
        runtime.configManager.removeHeaderRule(id)
        showToast("Removed header rule")
    }

    override fun installNativeMessagingHost(extensionId: String) {
        runCatching {
            val res = NativeMessagingInstaller.install(extensionId, homeDir = runtime.configManager.homeDir)
            showToast("Installed ${res.hostName} for ${res.manifestPaths.size} browser(s)")
        }.onFailure { err ->
            showToast(err.message ?: "Failed to install Native Messaging host")
        }
    }

    override fun updateProxyWhitelist(filters: List<String>) {
        runtime.configManager.update { it.copy(proxyFilters = filters) }
        showToast("Updated proxy whitelist (${filters.size} filters)")
    }

    override fun updateProxyHeaders(
        schemeHeader: String,
        hostHeader: String,
        portHeader: String,
    ) {
        val next =
            ProxyHeaderMapping(
                scheme = schemeHeader.trim().ifEmpty { "MKScheme" },
                host = hostHeader.trim().ifEmpty { "MKOriginHost" },
                port = portHeader.trim().ifEmpty { "MKOriginPort" },
            )
        runtime.configManager.update { it.copy(proxyHeaders = next) }
        showToast("Saved direct-connect routing headers (${next.host})")
    }

    override fun updateMockBehavior(
        strictAnd: Boolean,
        enableTemplates: Boolean,
        verifySsl: Boolean,
    ) {
        runtime.configManager.update {
            it.copy(
                strictAndMatching = strictAnd,
                enableTemplateRendering = enableTemplates,
                verifyUpstreamSsl = verifySsl,
            )
        }
        showToast("Updated mock engine settings")
    }

    override fun saveRawConfig(rawJson: String) {
        val res = runtime.configManager.replaceFromJson(rawJson)
        if (res.isSuccess) {
            showToast("Saved conf.json")
        } else {
            showToast("Invalid JSON: ${res.exceptionOrNull()?.message}")
        }
    }

    override fun regenerateRootCa() {
        runtime.ca.regenerateRootCa()
        _uiState.update { it.copy(caFingerprint = runtime.ca.sha256Fingerprint()) }
        showToast("Generated new Kokako Root CA")
    }

    override fun exportCaCert(der: Boolean) {
        val defaultName = if (der) "Kokako-CA.der" else "Kokako-CA.crt"
        val file = pickSaveFile("Export Root CA Certificate", defaultName) ?: return
        val bytes = if (der) runtime.ca.exportDerBytes() else runtime.ca.exportPemBytes()
        Files.write(file, bytes)
        showToast("Exported CA certificate to ${file.fileName}")
    }

    // --- Notices & Modals ---
    override fun toggleNoticeDrawer(open: Boolean?) {
        _uiState.update { st ->
            val target = open ?: !st.showNoticeDrawer
            st.copy(showNoticeDrawer = target, showTempMockDrawer = if (target) false else st.showTempMockDrawer)
        }
    }

    override fun muteNotice(
        id: String,
        mute: Boolean,
    ) {
        runtime.noticeCenter.setAlertStatus(id, alert = !mute)
    }

    override fun deleteNotice(id: String) {
        runtime.noticeCenter.removeNotice(id)
    }

    override fun clearNotices() {
        runtime.noticeCenter.clearAll()
    }

    override fun setShowQrModal(show: Boolean) {
        _uiState.update { it.copy(showQrModal = show) }
    }

    override fun dismissToast() {
        _uiState.update { it.copy(statusToast = null) }
    }

    override fun setKeyboardShortcutsEnabled(enabled: Boolean) {
        val updatedCfg = runtime.configManager.setKeyboardShortcutsEnabled(enabled)
        _uiState.update { st ->
            st.copy(
                config = updatedCfg,
                recordingShortcutAction = if (enabled) st.recordingShortcutAction else null,
                shortcutRecorderHint = if (enabled) st.shortcutRecorderHint else null,
            )
        }
        showToast(if (enabled) "Keyboard shortcuts enabled" else "Keyboard shortcuts disabled")
    }

    override fun startRecordingShortcut(action: ShortcutAction) {
        _uiState.update { st ->
            if (st.recordingShortcutAction == action) {
                st.copy(recordingShortcutAction = null, shortcutRecorderHint = null)
            } else {
                st.copy(recordingShortcutAction = action, shortcutRecorderHint = null)
            }
        }
    }

    override fun cancelRecordingShortcut() {
        _uiState.update { it.copy(recordingShortcutAction = null, shortcutRecorderHint = null) }
    }

    override fun setShortcutRecorderHint(hint: String?) {
        _uiState.update { it.copy(shortcutRecorderHint = hint) }
    }

    override fun applyRecordedShortcut(
        action: ShortcutAction,
        binding: ShortcutBinding,
    ) {
        val isMac = PlatformInfo.isMacOs
        val validationError = ShortcutCatalog.validate(binding, isMac)
        if (validationError != null) {
            _uiState.update { it.copy(shortcutRecorderHint = validationError) }
            return
        }
        val (updatedCfg, displaced) = runtime.configManager.setShortcutBinding(action, binding, isMac)
        _uiState.update {
            it.copy(
                config = updatedCfg,
                recordingShortcutAction = null,
                shortcutRecorderHint = null,
            )
        }
        val label = binding.normalized().formatDisplay(isMac)
        val toast =
            if (displaced.isEmpty()) {
                "Shortcut for ${action.title}: $label"
            } else {
                val displacedNames = displaced.joinToString(", ") { it.title }
                "Bound ${action.title} to $label (unbound: $displacedNames)"
            }
        showToast(toast)
    }

    override fun unbindShortcut(action: ShortcutAction) {
        val (updatedCfg, _) = runtime.configManager.setShortcutBinding(action, ShortcutBinding.UNBOUND, PlatformInfo.isMacOs)
        _uiState.update { st ->
            if (st.recordingShortcutAction == action) {
                st.copy(config = updatedCfg, recordingShortcutAction = null, shortcutRecorderHint = null)
            } else {
                st.copy(config = updatedCfg)
            }
        }
        showToast("Unbound ${action.title}")
    }

    override fun resetShortcut(action: ShortcutAction) {
        val isMac = PlatformInfo.isMacOs
        val defaultBinding = ShortcutCatalog.defaultBinding(action, isMac)
        val (updatedCfg, displaced) = runtime.configManager.setShortcutBinding(action, defaultBinding, isMac)
        _uiState.update { st ->
            if (st.recordingShortcutAction == action) {
                st.copy(config = updatedCfg, recordingShortcutAction = null, shortcutRecorderHint = null)
            } else {
                st.copy(config = updatedCfg)
            }
        }
        val label = defaultBinding.formatDisplay(isMac)
        val toast =
            if (displaced.isEmpty()) {
                "Reset ${action.title} to $label"
            } else {
                val displacedNames = displaced.joinToString(", ") { it.title }
                "Reset ${action.title} to $label (unbound: $displacedNames)"
            }
        showToast(toast)
    }

    override fun resetAllShortcuts() {
        val updatedCfg = runtime.configManager.resetAllShortcuts()
        _uiState.update { it.copy(config = updatedCfg, recordingShortcutAction = null, shortcutRecorderHint = null) }
        showToast("Reset all keyboard shortcuts to defaults")
    }

    override fun setShowShortcutsModal(show: Boolean) {
        _uiState.update { it.copy(showShortcutsModal = show) }
    }

    override fun requestFocusSearch() {
        _uiState.update { st ->
            val target =
                when {
                    st.activeSection == NavSection.INSPECTOR ||
                        st.activeSection == NavSection.DATA_MANAGER ||
                        st.activeSection == NavSection.EXTENSIONS ||
                        st.activeSection == NavSection.EVENTS -> {
                        st.activeSection
                    }

                    st.activeSection == NavSection.SETTINGS && st.activeSettingsCategory == SettingsCategory.SHORTCUTS -> {
                        NavSection.SETTINGS
                    }

                    else -> {
                        NavSection.INSPECTOR
                    }
                }
            st.copy(
                activeSection = target,
                searchFocusTarget = target,
                searchFocusToken = st.searchFocusToken + 1,
            )
        }
    }

    override fun consumeSearchFocus() {
        _uiState.update { it.copy(searchFocusTarget = null) }
    }

    override fun selectAdjacentFlow(delta: Int) {
        val allFlows = runtime.flowStore.flows.value
        _uiState.update { st ->
            val visible =
                allFlows.filter {
                    FlowSearchFilter.matches(it, st.inspectorSearch, st.quickFlowFilter)
                }
            if (visible.isEmpty()) {
                st.copy(activeSection = NavSection.INSPECTOR, flows = allFlows)
            } else {
                val currentIdx = visible.indexOfFirst { it.id == st.selectedFlowId }
                val nextIdx =
                    if (currentIdx < 0) {
                        0
                    } else {
                        (currentIdx + delta).coerceIn(0, visible.lastIndex)
                    }
                st.copy(
                    activeSection = NavSection.INSPECTOR,
                    flows = allFlows,
                    selectedFlowId = visible[nextIdx].id,
                )
            }
        }
    }

    override fun executeShortcutAction(action: ShortcutAction) {
        when (action) {
            ShortcutAction.OPEN_WELCOME -> {
                selectSection(NavSection.WELCOME)
            }

            ShortcutAction.OPEN_INSPECTOR -> {
                selectSection(NavSection.INSPECTOR)
            }

            ShortcutAction.OPEN_DATA_MANAGER -> {
                selectSection(NavSection.DATA_MANAGER)
            }

            ShortcutAction.OPEN_EXTENSIONS -> {
                selectSection(NavSection.EXTENSIONS)
            }

            ShortcutAction.OPEN_EVENTS -> {
                selectSection(NavSection.EVENTS)
            }

            ShortcutAction.OPEN_PLUGINS -> {
                selectSection(NavSection.PLUGINS)
            }

            ShortcutAction.OPEN_SETTINGS -> {
                selectSection(NavSection.SETTINGS)
            }

            ShortcutAction.OPEN_EXCLUDED_HOSTS -> {
                selectSection(NavSection.SETTINGS)
                selectSettingsCategory(SettingsCategory.EXCLUSIONS)
            }

            ShortcutAction.TOGGLE_PROXY_SERVER -> {
                toggleProxyServer()
            }

            ShortcutAction.TOGGLE_RECORD_MODE -> {
                val next =
                    if (_uiState.value.status.workMode == WorkMode.RECORD) {
                        WorkMode.NORMAL
                    } else {
                        WorkMode.RECORD
                    }
                setWorkMode(next)
            }

            ShortcutAction.TOGGLE_DIFF_MODE -> {
                toggleDiffMode()
            }

            ShortcutAction.CLEAR_FLOWS -> {
                clearFlows()
            }

            ShortcutAction.EXPORT_HAR -> {
                exportHar(onlyChecked = false)
            }

            ShortcutAction.REPLAY_SELECTED_FLOW -> {
                val flowId = _uiState.value.selectedFlowId
                if (flowId != null) {
                    replayFlow(flowId)
                } else {
                    showToast("Select a flow to replay")
                }
            }

            ShortcutAction.TOGGLE_TEMP_MOCK_DRAWER -> {
                toggleTempMockDrawer()
            }

            ShortcutAction.FOCUS_SEARCH -> {
                requestFocusSearch()
            }

            ShortcutAction.SELECT_NEXT_FLOW -> {
                selectAdjacentFlow(1)
            }

            ShortcutAction.SELECT_PREV_FLOW -> {
                selectAdjacentFlow(-1)
            }

            ShortcutAction.SAVE_CHECKED_MOCKS -> {
                if (_uiState.value.checkedFlowIds.isNotEmpty()) {
                    saveCheckedFlowsToActiveGroup()
                } else {
                    showToast("Check at least one flow to save as a mock")
                }
            }

            ShortcutAction.TOGGLE_THEME -> {
                toggleThemeMode()
            }

            ShortcutAction.TOGGLE_SIDEBAR -> {
                toggleNavigationRailMode()
            }

            ShortcutAction.TOGGLE_NOTICE_CENTER -> {
                toggleNoticeDrawer()
            }

            ShortcutAction.OPEN_QR_MODAL -> {
                setShowQrModal(!_uiState.value.showQrModal)
            }

            ShortcutAction.SHOW_SHORTCUTS_OVERLAY -> {
                setShowShortcutsModal(!_uiState.value.showShortcutsModal)
            }

            ShortcutAction.ZOOM_IN -> {
                zoomIn()
            }

            ShortcutAction.ZOOM_OUT -> {
                zoomOut()
            }

            ShortcutAction.ZOOM_RESET -> {
                resetZoom()
            }
        }
    }

    override fun handleEscapeKey(): Boolean {
        val st = _uiState.value
        return when {
            st.recordingShortcutAction != null -> {
                cancelRecordingShortcut()
                true
            }

            st.showShortcutsModal -> {
                setShowShortcutsModal(false)
                true
            }

            st.showQrModal -> {
                setShowQrModal(false)
                true
            }

            st.excludeQuickHostDraft != null -> {
                openExcludeHostPrompt(null)
                true
            }

            st.showNoticeDrawer -> {
                toggleNoticeDrawer(false)
                true
            }

            st.showTempMockDrawer -> {
                toggleTempMockDrawer(false)
                true
            }

            else -> {
                false
            }
        }
    }

    fun showToast(message: String) {
        _uiState.update { it.copy(statusToast = message) }
    }

    private fun pickSaveFile(
        title: String,
        defaultName: String,
    ): Path? {
        if (headlessDialogs) {
            val outDir = runtime.configManager.homeDir.resolve("exports")
            Files.createDirectories(outDir)
            return outDir.resolve(defaultName)
        }
        val dialog = FileDialog(null as Frame?, title, FileDialog.SAVE)
        dialog.file = defaultName
        dialog.isVisible = true
        val dir = dialog.directory ?: return null
        val file = dialog.file ?: return null
        return File(dir, file).toPath()
    }

    private fun pickOpenFile(title: String): Path? {
        if (headlessDialogs) return null
        val dialog = FileDialog(null as Frame?, title, FileDialog.LOAD)
        dialog.isVisible = true
        val dir = dialog.directory ?: return null
        val file = dialog.file ?: return null
        return File(dir, file).toPath()
    }

    fun shutdown() {
        scope.cancel()
    }
}
