package dev.kokako.plugin

import dev.kokako.model.EventRecord
import dev.kokako.model.FlowRecord
import dev.kokako.model.PluginSummary

interface KokakoPlugin {
    val id: String
    val name: String
    val version: String
    val description: String

    fun onFlow(flow: FlowRecord) {}

    fun onEvent(event: EventRecord) {}

    fun statusBarText(): String = ""

    fun summary(): PluginSummary =
        PluginSummary(
            id = id,
            name = name,
            version = version,
            description = description,
            enabled = true,
            statusText = statusBarText(),
        )
}
