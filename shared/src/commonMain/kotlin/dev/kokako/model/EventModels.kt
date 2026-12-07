package dev.kokako.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class EventRecord(
    val id: Long = 0L,
    val eventId: String,
    val channel: String,
    val content: String,
    val timestamp: Double,
    val summary: String = "",
)

@Serializable
data class NoticeItem(
    val id: String,
    val title: String,
    val message: String,
    val sender: String = "Checker",
    val level: NoticeLevel = NoticeLevel.WARNING,
    val count: Int = 1,
    val alert: Boolean = true, // true = Notifications tab, false = Muted/NotRemind tab
    val timestamp: Double = 0.0,
    val flowId: String? = null,
)

@Serializable
enum class NoticeLevel {
    INFO,
    WARNING,
    ERROR,
}

@Serializable
enum class ExtensionCategory(
    val displayName: String,
    val description: String,
    val sortOrder: Int,
) {
    MODIFIER("Modifier", "Modify requests or responses inline", 0),
    CHECKER("Checker", "Inspect traffic/events and raise alerts", 1),
    PATCHER("Patcher", "Custom encoders, decoders & runtime hooks", 2),
    OTHER("Other", "General automation & utilities", 3),
    ;

    companion object {
        fun fromString(raw: String?): ExtensionCategory =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) || it.displayName.equals(raw, ignoreCase = true) }
                ?: OTHER
    }
}

@Serializable
data class ExtensionScript(
    val id: String,
    val fileName: String,
    val title: String,
    val category: ExtensionCategory = ExtensionCategory.CHECKER,
    val enabled: Boolean = true,
    val content: String,
    val lastError: String? = null,
    val recentLogs: List<String> = emptyList(),
)

@Serializable
data class HostExclusionRule(
    val id: String,
    val pattern: String,
    val enabled: Boolean = true,
    val note: String = "",
)

@Serializable
enum class ThemeMode(
    val label: String,
) {
    DARK("Obsidian Dark"),
    LIGHT("Porcelain Light"),
    SYSTEM("Follow System"),
}

@Serializable
data class ProxyHeaderMapping(
    val scheme: String = "MKScheme",
    val host: String = "MKOriginHost",
    val port: String = "MKOriginPort",
)

@Serializable
enum class HeaderTarget {
    REQUEST,
    RESPONSE,
}

@Serializable
enum class HeaderOperation {
    SET,
    APPEND,
    REMOVE,
}

@Serializable
data class HeaderRule(
    val id: String,
    val name: String = "",
    val urlPattern: String = "*",
    val target: HeaderTarget = HeaderTarget.REQUEST,
    val operation: HeaderOperation = HeaderOperation.SET,
    val headerName: String,
    val headerValue: String = "",
    val enabled: Boolean = true,
)

@Serializable
data class KokakoConfig(
    val version: String = KokakoBuildInfo.VERSION,
    val proxyPort: Int = 4272,
    val mockPort: Int = 9090,
    val mockDataDir: String = "",
    val proxyFilters: List<String> = emptyList(),
    val excludeHosts: List<HostExclusionRule> = emptyList(),
    val headerRules: List<HeaderRule> = emptyList(),
    val proxyHeaders: ProxyHeaderMapping = ProxyHeaderMapping(),
    val strictAndMatching: Boolean = true,
    val enableTemplateRendering: Boolean = true,
    val verifyUpstreamSsl: Boolean = false,
    val injectResponseHeaders: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val fontSizeSp: Int = 12,
    val uiZoomPercent: Int = 100,
    val compactNavigationRail: Boolean = false,
    val showWelcomeOnStartup: Boolean = true,
    val showSystemTray: Boolean = true,
    val closeToTray: Boolean = false,
    val keyboardShortcutsEnabled: Boolean = true,
    val keyboardShortcuts: Map<String, ShortcutBinding> = emptyMap(),
    val selectedIp: String = "",
)

@Serializable
data class ApiCoverageEndpoint(
    val method: String,
    val pathTemplate: String,
    val host: String,
    val hitCount: Int,
    val mockedCount: Int,
    val proxiedCount: Int,
    val errorCount: Int,
    val avgDurationMs: Long,
    val lastStatusCode: Int,
    val lastSeenTimestamp: Double,
)

@Serializable
data class PluginSummary(
    val id: String,
    val name: String,
    val version: String,
    val description: String,
    val enabled: Boolean = true,
    val statusText: String = "",
)

@Serializable
data class EventDbInfo(
    val path: String,
    val sizeBytes: Long,
    val totalEvents: Long,
    val isOversized: Boolean,
)

@Serializable
data class StatusSnapshot(
    val version: String = KokakoBuildInfo.VERSION,
    val ip: String = "127.0.0.1",
    val availableIps: List<String> = listOf("127.0.0.1"),
    val proxyPort: Int = 4272,
    val mockPort: Int = 9090,
    val proxyRunning: Boolean = false,
    val apiRunning: Boolean = false,
    val workMode: WorkMode = WorkMode.NORMAL,
    val diffMode: Boolean = false,
    val bandwidth: BandwidthPreset = BandwidthPreset.UNLIMITED,
    val activatedGroupId: String? = null,
    val activatedGroupName: String? = null,
    val totalFlows: Int = 0,
    val mockHits: Int = 0,
    val excludedCount: Int = 0,
)

object KokakoBuildInfo {
    const val APP_NAME = "Kokako"
    const val VERSION = "0.4.0"
    const val TAG = "v0.4"
}
