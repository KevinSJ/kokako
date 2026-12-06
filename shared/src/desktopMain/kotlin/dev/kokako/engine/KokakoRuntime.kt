package dev.kokako.engine

import dev.kokako.api.KokakoApiServer
import dev.kokako.ca.CertificateAuthority
import dev.kokako.config.ConfigManager
import dev.kokako.dm.DataManager
import dev.kokako.extension.ExtensionEngine
import dev.kokako.model.KokakoBuildInfo
import dev.kokako.model.StatusSnapshot
import dev.kokako.platform.PlatformInfo
import dev.kokako.plugin.PluginManager
import dev.kokako.proxy.BandwidthThrottler
import dev.kokako.proxy.FlowPipeline
import dev.kokako.proxy.KokakoProxyServer
import dev.kokako.proxy.UpstreamClient
import dev.kokako.store.EventBus
import dev.kokako.store.EventDatabase
import dev.kokako.store.FlowStore
import dev.kokako.store.NoticeCenter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.nio.file.Path

/**
 * Top-level runtime coordinator tying together Config, CA, DataManager, Extensions,
 * Plugins, SQLite EventBus, Netty MITM Proxy, and Ktor REST/Direct-Mock API Server.
 */
class KokakoRuntime(
    homeDir: Path = PlatformInfo.defaultHomeDir(),
    customConfigPath: Path? = null,
    customMockDataDir: Path? = null,
    seedSampleMockData: Boolean = true,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val configManager = ConfigManager(homeDir, customConfigPath, customMockDataDir)
    val ca = CertificateAuthority(homeDir.resolve("ca"))
    val eventDb = EventDatabase(homeDir.resolve("events.db"))
    val eventBus = EventBus(eventDb)
    val noticeCenter = NoticeCenter()
    val flowStore = FlowStore()
    val dataManager = DataManager(Path.of(configManager.config.value.mockDataDir))
    val extensionEngine = ExtensionEngine(homeDir.resolve("checkers"), noticeCenter)
    val pluginManager = PluginManager(homeDir.resolve("plugins"), ca)
    val throttler = BandwidthThrottler()
    val upstreamClient = UpstreamClient()
    val pipeline =
        FlowPipeline(
            configManager = configManager,
            dataManager = dataManager,
            extensionEngine = extensionEngine,
            pluginManager = pluginManager,
            flowStore = flowStore,
            eventBus = eventBus,
            throttler = throttler,
            upstreamClient = upstreamClient,
        )
    val proxyServer = KokakoProxyServer(configManager, ca, pipeline)
    val apiServer =
        KokakoApiServer(
            configManager = configManager,
            ca = ca,
            dataManager = dataManager,
            extensionEngine = extensionEngine,
            pluginManager = pluginManager,
            flowStore = flowStore,
            eventBus = eventBus,
            noticeCenter = noticeCenter,
            pipeline = pipeline,
            proxyPortProvider = { proxyServer.boundPort.value },
        )

    private val _status = MutableStateFlow(buildStatusSnapshot())
    val status: StateFlow<StatusSnapshot> = _status.asStateFlow()

    init {
        if (seedSampleMockData && dataManager.isFirstRunWithoutProp) {
            dataManager.seedStarterGroupIfEmpty()
        }

        scope.launch {
            combine(
                configManager.config,
                proxyServer.isRunning,
                proxyServer.boundPort,
                apiServer.isRunning,
                apiServer.boundPort,
            ) { _, _, _, _, _ -> Unit }.collect {
                _status.value = buildStatusSnapshot()
            }
        }
        scope.launch {
            combine(
                pipeline.workMode,
                pipeline.diffMode,
                throttler.preset,
                dataManager.activatedGroupId,
                flowStore.flows,
            ) { _, _, _, _, _ -> Unit }.collect {
                _status.value = buildStatusSnapshot()
            }
        }
    }

    fun start(
        proxyPortOverride: Int? = null,
        mockPortOverride: Int? = null,
    ): Pair<Int, Int> {
        val cfg = configManager.config.value
        val targetProxy = proxyPortOverride ?: cfg.proxyPort
        val targetMock = mockPortOverride ?: cfg.mockPort
        val actualProxy = proxyServer.start(targetProxy)
        val actualMock = apiServer.start(targetMock)

        eventBus.emit(
            channel = "system",
            content = "Kokako v${KokakoBuildInfo.VERSION} started (proxy=:$actualProxy, api=:$actualMock)",
            summary = "Engine started on proxy :$actualProxy and API :$actualMock",
        )
        _status.value = buildStatusSnapshot()
        return actualProxy to actualMock
    }

    fun restartServers(
        proxyPort: Int = configManager.config.value.proxyPort,
        mockPort: Int = configManager.config.value.mockPort,
    ) {
        stopServersOnly()
        configManager.update { it.copy(proxyPort = proxyPort, mockPort = mockPort) }
        start(proxyPort, mockPort)
    }

    fun stopServersOnly() {
        proxyServer.stop()
        apiServer.stop()
        _status.value = buildStatusSnapshot()
    }

    fun shutdown() {
        stopServersOnly()
        eventDb.close()
    }

    private fun buildStatusSnapshot(): StatusSnapshot {
        val cfg = configManager.config.value
        val availableIps = PlatformInfo.detectLocalIpv4Addresses()
        val ip = cfg.selectedIp.takeIf { it.isNotBlank() } ?: availableIps.firstOrNull() ?: "127.0.0.1"
        return StatusSnapshot(
            version = KokakoBuildInfo.VERSION,
            ip = ip,
            availableIps = availableIps,
            proxyPort = proxyServer.boundPort.value.takeIf { it > 0 } ?: cfg.proxyPort,
            mockPort = apiServer.boundPort.value.takeIf { it > 0 } ?: cfg.mockPort,
            proxyRunning = proxyServer.isRunning.value,
            apiRunning = apiServer.isRunning.value,
            workMode = pipeline.workMode.value,
            diffMode = pipeline.diffMode.value,
            bandwidth = throttler.preset.value,
            activatedGroupId = dataManager.activatedGroupId.value,
            activatedGroupName = dataManager.activatedGroupName.value,
            totalFlows = flowStore.flows.value.size,
            mockHits = flowStore.mockHitCount(),
            excludedCount = cfg.excludeHosts.count { it.enabled },
        )
    }
}
