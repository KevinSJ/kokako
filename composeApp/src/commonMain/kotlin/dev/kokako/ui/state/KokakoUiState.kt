package dev.kokako.ui.state

import dev.kokako.filter.QuickFlowFilter
import dev.kokako.model.ApiCoverageEndpoint
import dev.kokako.model.BandwidthPreset
import dev.kokako.model.ConflictEntry
import dev.kokako.model.EventDbInfo
import dev.kokako.model.EventRecord
import dev.kokako.model.ExtensionScript
import dev.kokako.model.FlowRecord
import dev.kokako.model.KokakoConfig
import dev.kokako.model.MockDataItem
import dev.kokako.model.MockLabel
import dev.kokako.model.MockNode
import dev.kokako.model.NoticeItem
import dev.kokako.model.PluginSummary
import dev.kokako.model.ShortcutAction
import dev.kokako.model.ShortcutBinding
import dev.kokako.model.ShortcutCatalog
import dev.kokako.model.StatusSnapshot
import dev.kokako.model.TempMockItem
import dev.kokako.model.WorkMode

enum class NavSection(
    val title: String,
) {
    WELCOME("Welcome"),
    INSPECTOR("Inspector"),
    DATA_MANAGER("Data Manager"),
    EXTENSIONS("Extensions"),
    EVENTS("Events"),
    PLUGINS("Plugins"),
    SETTINGS("Settings"),
}

enum class InspectorDetailTab(
    val title: String,
) {
    REQ_HEADERS("Request"),
    REQ_BODY("Request Body"),
    RESP_HEADERS("Response"),
    RESP_BODY("Response Body"),
    DIFF("Diff"),
    ACTIONS("Actions"),
}

enum class DataDetailTab(
    val title: String,
) {
    RULE("Match Rule"),
    REQUEST("Request"),
    RESPONSE("Response"),
    INFO("Group Info"),
    CONFLICTS("Conflict Check"),
}

enum class SettingsCategory(
    val title: String,
    val subtitle: String,
) {
    PROXY("Proxy & Network", "Ports, IP interface, and whitelist filters"),
    EXCLUSIONS("Host Exclusion", "Bypass MITM for pinned or system domains"),
    BROWSER_EXTENSION("Browser & Headers", "Chrome companion, RPC & header rules"),
    CERTIFICATES("HTTPS & Root CA", "Trust setup, fingerprints, and downloads"),
    MOCK("Mock & Storage", "Mock directory, matching logic, and templates"),
    APPEARANCE("Appearance & Platform", "Theme mode, navigation rail, and startup screen"),
    SHORTCUTS("Keyboard Shortcuts", "Customize keybindings, resolve conflicts & reset defaults"),
    RAW_CONFIG("Raw Config (conf.json)", "Direct JSON configuration editor"),
}

enum class PluginTab(
    val title: String,
) {
    COVERAGE("API Coverage"),
    MOBILE_CONNECT("Mobile Connect & CA"),
    EXTERNAL("Installed Plugins"),
}

data class QrMatrixUi(
    val size: Int = 0,
    val modules: List<Boolean> = emptyList(),
    val targetUrl: String = "",
)

data class KokakoUiState(
    val activeSection: NavSection = NavSection.INSPECTOR,
    val config: KokakoConfig = KokakoConfig(),
    val status: StatusSnapshot = StatusSnapshot(),
    val platformLabel: String = "Desktop",
    val isMacOs: Boolean = false,
    val traySupported: Boolean = false,
    val shortcutModifier: String = "Ctrl+",
    val caFingerprint: String = "",
    val caPemPath: String = "",
    val macOsTrustCmd: String = "",
    val linuxTrustCmd: String = "",
    val qrCode: QrMatrixUi = QrMatrixUi(),
    // Inspector
    val flows: List<FlowRecord> = emptyList(),
    val selectedFlowId: String? = null,
    val checkedFlowIds: Set<String> = emptySet(),
    val inspectorSearch: String = "",
    val searchHistory: List<String> = emptyList(),
    val quickFlowFilter: QuickFlowFilter = QuickFlowFilter.ALL,
    val inspectorDetailTab: InspectorDetailTab = InspectorDetailTab.RESP_BODY,
    val jsonPathQuery: String = "",
    val showTempMockDrawer: Boolean = false,
    val tempMocks: List<TempMockItem> = emptyList(),
    // DataManager
    val mockRoot: MockNode = MockNode(id = "root", name = "$", type = "group"),
    val selectedNodeId: String? = null,
    val selectedMockData: MockDataItem? = null,
    val dataSearchQuery: String = "",
    val selectedLabelFilter: String? = null,
    val labels: List<MockLabel> = emptyList(),
    val expandedGroupIds: Set<String> = emptySet(),
    val clipboardLabel: String? = null,
    val dataDetailTab: DataDetailTab = DataDetailTab.INFO,
    val groupConflicts: List<ConflictEntry> = emptyList(),
    // Extensions
    val scripts: List<ExtensionScript> = emptyList(),
    val selectedScriptId: String? = null,
    val scriptSearchQuery: String = "",
    // Events
    val events: List<EventRecord> = emptyList(),
    val selectedEventId: String? = null,
    val eventChannels: List<String> = listOf("flow", "notice", "system"),
    val activeEventChannels: Set<String> = emptySet(),
    val eventSearchQuery: String = "",
    val eventPage: Int = 0,
    val eventPageCount: Int = 1,
    val eventTotalCount: Long = 0L,
    val eventDbInfo: EventDbInfo = EventDbInfo("", 0L, 0L, false),
    // Plugins
    val activePluginTab: PluginTab = PluginTab.COVERAGE,
    val coverageEndpoints: List<ApiCoverageEndpoint> = emptyList(),
    val plugins: List<PluginSummary> = emptyList(),
    val externalPluginFiles: List<String> = emptyList(),
    // Settings & Notices & Modals & Shortcuts
    val activeSettingsCategory: SettingsCategory = SettingsCategory.PROXY,
    val rawConfigJson: String = "{}",
    val showNoticeDrawer: Boolean = false,
    val notices: List<NoticeItem> = emptyList(),
    val showQrModal: Boolean = false,
    val showShortcutsModal: Boolean = false,
    val recordingShortcutAction: ShortcutAction? = null,
    val shortcutRecorderHint: String? = null,
    val searchFocusTarget: NavSection? = null,
    val searchFocusToken: Int = 0,
    val excludeQuickHostDraft: String? = null,
    val statusToast: String? = null,
) {
    val selectedFlow: FlowRecord? get() = flows.firstOrNull { it.id == selectedFlowId }
    val selectedScript: ExtensionScript? get() = scripts.firstOrNull { it.id == selectedScriptId }
    val selectedEvent: EventRecord? get() = events.firstOrNull { it.eventId == selectedEventId }
    val unreadNoticeCount: Int get() = notices.count { it.alert }
    val resolvedShortcuts: Map<ShortcutAction, ShortcutBinding>
        get() = ShortcutCatalog.resolveAll(config.keyboardShortcuts, isMacOs)

    fun shortcutFor(action: ShortcutAction): ShortcutBinding = ShortcutCatalog.resolve(action, config.keyboardShortcuts, isMacOs)

    fun shortcutLabel(action: ShortcutAction): String = shortcutFor(action).formatDisplay(isMacOs)
}

interface KokakoActions {
    fun selectSection(section: NavSection)

    fun setWorkMode(mode: WorkMode)

    fun toggleDiffMode()

    fun setBandwidth(preset: BandwidthPreset)

    fun toggleThemeMode()

    fun setCompactNavigationRail(compact: Boolean)

    fun toggleNavigationRailMode()

    fun setShowWelcomeOnStartup(show: Boolean)

    fun setShowSystemTray(show: Boolean)

    fun setCloseToTray(closeToTray: Boolean)

    fun setInjectResponseHeaders(enabled: Boolean)

    fun setFontSizeSp(sizeSp: Int)

    fun setUiZoomPercent(percent: Int)

    fun zoomIn()

    fun zoomOut()

    fun resetZoom()

    fun selectIp(ip: String)

    fun restartServers(
        proxyPort: Int,
        mockPort: Int,
    )

    fun toggleProxyServer()

    fun setProxyServerRunning(running: Boolean)

    // Inspector
    fun selectFlow(id: String?)

    fun toggleFlowChecked(id: String)

    fun setAllFlowsChecked(
        checked: Boolean,
        visibleIds: List<String>,
    )

    fun setInspectorSearch(query: String)

    fun commitSearchHistory(query: String)

    fun setQuickFlowFilter(filter: QuickFlowFilter)

    fun setInspectorDetailTab(tab: InspectorDetailTab)

    fun setJsonPathQuery(query: String)

    fun clearFlows()

    fun replayFlow(id: String)

    fun saveCheckedFlowsToActiveGroup()

    fun exportHar(onlyChecked: Boolean)

    fun createTempMockFromFlow(flow: FlowRecord)

    fun toggleTempMockDrawer(open: Boolean? = null)

    fun toggleTempMockEnabled(id: String)

    fun deleteTempMock(id: String)

    fun copyToClipboard(
        text: String,
        toast: String = "Copied to clipboard",
    )

    fun openExcludeHostPrompt(host: String?)

    fun confirmQuickExcludeHost(
        pattern: String,
        note: String,
    )

    // DataManager
    fun selectNode(id: String)

    fun toggleGroupExpanded(id: String)

    fun setDataSearchQuery(query: String)

    fun setLabelFilter(label: String?)

    fun setDataDetailTab(tab: DataDetailTab)

    fun activateGroup(id: String)

    fun deactivateGroup()

    fun createGroup(
        parentId: String,
        name: String,
    )

    fun createMockData(
        parentId: String,
        name: String,
    )

    fun updateGroupDetails(
        id: String,
        name: String,
        superId: String?,
        labels: List<MockLabel>,
    )

    fun saveMockDataItem(item: MockDataItem)

    fun deleteNode(id: String)

    fun copyNode(id: String)

    fun cutNode(id: String)

    fun pasteNode(targetGroupId: String)

    fun duplicateNode(id: String)

    fun runConflictCheck(groupId: String)

    fun clearConflictCheck()

    fun exportSnapshot(groupId: String)

    fun importSnapshot(parentGroupId: String)

    fun reloadDataManager()

    fun previewRenderedTemplate(raw: String): String

    // Extensions
    fun selectScript(id: String?)

    fun setScriptSearch(query: String)

    fun toggleScript(id: String)

    fun saveScript(
        fileName: String,
        content: String,
    )

    fun createNewScript(name: String)

    fun deleteScript(id: String)

    fun reloadScripts()

    // Events
    fun toggleEventChannel(channel: String)

    fun setEventSearch(query: String)

    fun setEventPage(page: Int)

    fun selectEvent(eventId: String?)

    fun clearEvents()

    fun exportEvents()

    // Plugins
    fun selectPluginTab(tab: PluginTab)

    fun resetApiCoverage()

    fun exportApiCoverage()

    // Settings & CA
    fun selectSettingsCategory(category: SettingsCategory)

    fun addExcludeHost(
        pattern: String,
        note: String,
    )

    fun toggleExcludeHost(id: String)

    fun removeExcludeHost(id: String)

    fun addExcludePresets(rules: List<dev.kokako.model.HostExclusionRule>)

    fun upsertHeaderRule(rule: dev.kokako.model.HeaderRule)

    fun toggleHeaderRule(id: String)

    fun deleteHeaderRule(id: String)

    fun installNativeMessagingHost(extensionId: String)

    fun updateProxyWhitelist(filters: List<String>)

    fun updateProxyHeaders(
        schemeHeader: String,
        hostHeader: String,
        portHeader: String,
    )

    fun updateMockBehavior(
        strictAnd: Boolean,
        enableTemplates: Boolean,
        verifySsl: Boolean,
    )

    fun saveRawConfig(rawJson: String)

    fun regenerateRootCa()

    fun exportCaCert(der: Boolean)

    // Notices & Modals
    fun toggleNoticeDrawer(open: Boolean? = null)

    fun muteNotice(
        id: String,
        mute: Boolean,
    )

    fun deleteNotice(id: String)

    fun clearNotices()

    fun setShowQrModal(show: Boolean)

    fun dismissToast()

    // Keyboard Shortcuts
    fun setKeyboardShortcutsEnabled(enabled: Boolean)

    fun startRecordingShortcut(action: ShortcutAction)

    fun cancelRecordingShortcut()

    fun setShortcutRecorderHint(hint: String?)

    fun applyRecordedShortcut(
        action: ShortcutAction,
        binding: ShortcutBinding,
    )

    fun unbindShortcut(action: ShortcutAction)

    fun resetShortcut(action: ShortcutAction)

    fun resetAllShortcuts()

    fun setShowShortcutsModal(show: Boolean)

    fun requestFocusSearch()

    fun consumeSearchFocus()

    fun selectAdjacentFlow(delta: Int)

    fun executeShortcutAction(action: ShortcutAction)

    fun handleEscapeKey(): Boolean
}
