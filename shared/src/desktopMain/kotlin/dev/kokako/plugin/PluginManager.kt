package dev.kokako.plugin

import dev.kokako.ca.CertificateAuthority
import dev.kokako.model.EventRecord
import dev.kokako.model.FlowRecord
import dev.kokako.model.PluginSummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.file.Files
import java.nio.file.Path

class PluginManager(
    val pluginsDir: Path,
    ca: CertificateAuthority,
) {
    val apiCoverage = ApiCoveragePlugin()
    val mobileConnect = MobileConnectPlugin(ca)

    private val plugins = mutableListOf<KokakoPlugin>(apiCoverage, mobileConnect)

    private val _summaries = MutableStateFlow(plugins.map { it.summary() })
    val summaries: StateFlow<List<PluginSummary>> = _summaries.asStateFlow()

    init {
        Files.createDirectories(pluginsDir)
    }

    fun onFlow(flow: FlowRecord) {
        plugins.forEach { runCatching { it.onFlow(flow) } }
        _summaries.value = plugins.map { it.summary() }
    }

    fun onEvent(event: EventRecord) {
        plugins.forEach { runCatching { it.onEvent(event) } }
    }

    fun externalPluginFiles(): List<String> =
        if (!Files.exists(pluginsDir)) {
            emptyList()
        } else {
            Files.list(pluginsDir).use { stream ->
                stream.map { it.fileName.toString() }.sorted().toList()
            }
        }
}
