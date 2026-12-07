package dev.kokako.ui.screens

import dev.kokako.filter.QuickFlowFilter
import dev.kokako.model.BandwidthPreset
import dev.kokako.model.FlowRecord
import dev.kokako.model.HeaderRule
import dev.kokako.model.HostExclusionRule
import dev.kokako.model.MockDataItem
import dev.kokako.model.MockLabel
import dev.kokako.model.ShortcutAction
import dev.kokako.model.ShortcutBinding
import dev.kokako.model.WorkMode
import dev.kokako.ui.state.DataDetailTab
import dev.kokako.ui.state.InspectorDetailTab
import dev.kokako.ui.state.KokakoActions
import dev.kokako.ui.state.NavSection
import dev.kokako.ui.state.PluginTab
import dev.kokako.ui.state.SettingsCategory

internal open class FakeKokakoActions : KokakoActions {
    override fun selectSection(section: NavSection) {}

    override fun setWorkMode(mode: WorkMode) {}

    override fun toggleDiffMode() {}

    override fun setBandwidth(preset: BandwidthPreset) {}

    override fun toggleThemeMode() {}

    override fun setCompactNavigationRail(compact: Boolean) {}

    override fun toggleNavigationRailMode() {}

    override fun setShowWelcomeOnStartup(show: Boolean) {}

    override fun setShowSystemTray(show: Boolean) {}

    override fun setCloseToTray(closeToTray: Boolean) {}

    override fun setInjectResponseHeaders(enabled: Boolean) {}

    override fun setFontSizeSp(sizeSp: Int) {}

    override fun setUiZoomPercent(percent: Int) {}

    override fun zoomIn() {}

    override fun zoomOut() {}

    override fun resetZoom() {}

    override fun selectIp(ip: String) {}

    override fun restartServers(
        proxyPort: Int,
        mockPort: Int,
    ) {}

    override fun toggleProxyServer() {}

    override fun setProxyServerRunning(running: Boolean) {}

    override fun selectFlow(id: String?) {}

    override fun toggleFlowChecked(id: String) {}

    override fun setAllFlowsChecked(
        checked: Boolean,
        visibleIds: List<String>,
    ) {}

    override fun setInspectorSearch(query: String) {}

    override fun commitSearchHistory(query: String) {}

    override fun setQuickFlowFilter(filter: QuickFlowFilter) {}

    override fun setInspectorDetailTab(tab: InspectorDetailTab) {}

    override fun setJsonPathQuery(query: String) {}

    override fun clearFlows() {}

    override fun replayFlow(id: String) {}

    override fun saveCheckedFlowsToActiveGroup() {}

    override fun exportHar(onlyChecked: Boolean) {}

    override fun createTempMockFromFlow(flow: FlowRecord) {}

    override fun toggleTempMockDrawer(open: Boolean?) {}

    override fun toggleTempMockEnabled(id: String) {}

    override fun deleteTempMock(id: String) {}

    override fun copyToClipboard(
        text: String,
        toast: String,
    ) {}

    override fun openExcludeHostPrompt(host: String?) {}

    override fun confirmQuickExcludeHost(
        pattern: String,
        note: String,
    ) {}

    override fun selectNode(id: String) {}

    override fun toggleGroupExpanded(id: String) {}

    override fun setDataSearchQuery(query: String) {}

    override fun setLabelFilter(label: String?) {}

    override fun setDataDetailTab(tab: DataDetailTab) {}

    override fun activateGroup(id: String) {}

    override fun deactivateGroup() {}

    override fun createGroup(
        parentId: String,
        name: String,
    ) {}

    override fun createMockData(
        parentId: String,
        name: String,
    ) {}

    override fun updateGroupDetails(
        id: String,
        name: String,
        superId: String?,
        labels: List<MockLabel>,
    ) {}

    override fun saveMockDataItem(item: MockDataItem) {}

    override fun deleteNode(id: String) {}

    override fun copyNode(id: String) {}

    override fun cutNode(id: String) {}

    override fun pasteNode(targetGroupId: String) {}

    override fun duplicateNode(id: String) {}

    override fun runConflictCheck(groupId: String) {}

    override fun clearConflictCheck() {}

    override fun exportSnapshot(groupId: String) {}

    override fun importSnapshot(parentGroupId: String) {}

    override fun reloadDataManager() {}

    override fun previewRenderedTemplate(raw: String): String = raw

    override fun selectScript(id: String?) {}

    override fun setScriptSearch(query: String) {}

    override fun toggleScript(id: String) {}

    override fun saveScript(
        fileName: String,
        content: String,
    ) {}

    override fun createNewScript(name: String) {}

    override fun deleteScript(id: String) {}

    override fun reloadScripts() {}

    override fun toggleEventChannel(channel: String) {}

    override fun setEventSearch(query: String) {}

    override fun setEventPage(page: Int) {}

    override fun selectEvent(eventId: String?) {}

    override fun clearEvents() {}

    override fun exportEvents() {}

    override fun selectPluginTab(tab: PluginTab) {}

    override fun resetApiCoverage() {}

    override fun exportApiCoverage() {}

    override fun selectSettingsCategory(category: SettingsCategory) {}

    override fun addExcludeHost(
        pattern: String,
        note: String,
    ) {}

    override fun toggleExcludeHost(id: String) {}

    override fun removeExcludeHost(id: String) {}

    override fun addExcludePresets(rules: List<HostExclusionRule>) {}

    override fun upsertHeaderRule(rule: HeaderRule) {}

    override fun toggleHeaderRule(id: String) {}

    override fun deleteHeaderRule(id: String) {}

    override fun installNativeMessagingHost(extensionId: String) {}

    override fun updateProxyWhitelist(filters: List<String>) {}

    override fun updateProxyHeaders(
        schemeHeader: String,
        hostHeader: String,
        portHeader: String,
    ) {}

    override fun updateMockBehavior(
        strictAnd: Boolean,
        enableTemplates: Boolean,
        verifySsl: Boolean,
    ) {}

    override fun saveRawConfig(rawJson: String) {}

    override fun regenerateRootCa() {}

    override fun exportCaCert(der: Boolean) {}

    override fun toggleNoticeDrawer(open: Boolean?) {}

    override fun muteNotice(
        id: String,
        mute: Boolean,
    ) {}

    override fun deleteNotice(id: String) {}

    override fun clearNotices() {}

    override fun setShowQrModal(show: Boolean) {}

    override fun dismissToast() {}

    override fun setKeyboardShortcutsEnabled(enabled: Boolean) {}

    override fun startRecordingShortcut(action: ShortcutAction) {}

    override fun cancelRecordingShortcut() {}

    override fun setShortcutRecorderHint(hint: String?) {}

    override fun applyRecordedShortcut(
        action: ShortcutAction,
        binding: ShortcutBinding,
    ) {}

    override fun unbindShortcut(action: ShortcutAction) {}

    override fun resetShortcut(action: ShortcutAction) {}

    override fun resetAllShortcuts() {}

    override fun setShowShortcutsModal(show: Boolean) {}

    override fun requestFocusSearch() {}

    override fun consumeSearchFocus() {}

    override fun selectAdjacentFlow(delta: Int) {}

    override fun executeShortcutAction(action: ShortcutAction) {}

    override fun handleEscapeKey(): Boolean = false
}
