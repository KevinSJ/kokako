package dev.kokako.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

@Serializable
data class MockLabel(
    val name: String,
    val color: String = "#6366F1",
    val description: String = "",
)

@Serializable
data class MockNode(
    val id: String,
    val name: String,
    val type: String = "group", // "group", "data", "json", "config"
    val parentId: String? = null,
    val superId: String? = null,
    val superBy: String? = null,
    val labels: List<MockLabel> = emptyList(),
    val customProps: Map<String, String> = emptyMap(),
    val children: List<MockNode> = emptyList(),
    val link: String? = null,
) {
    val isGroup: Boolean get() = type == "group"
    val isData: Boolean get() = type == "data"
    val isJson: Boolean get() = type == "json"
    val isConfig: Boolean get() = type == "config"
}

@Serializable
data class MockRequestSpec(
    val url: String = "",
    val method: String = "GET",
    val headers: Map<String, String> = emptyMap(),
    val data: String = "",
    val rawHeaders: List<HeaderEntry> = emptyList(),
) {
    fun allHeaders(): List<HeaderEntry> =
        if (rawHeaders.isNotEmpty()) {
            rawHeaders
        } else {
            headers.entries.map { (k, v) -> HeaderEntry(k, v) }
        }
}

@Serializable
data class MockResponseSpec(
    val code: Int = 200,
    val headers: Map<String, String> = mapOf("Content-Type" to "application/json"),
    val data: String = "{}",
    val rawHeaders: List<HeaderEntry> = emptyList(),
) {
    fun allHeaders(): List<HeaderEntry> =
        if (rawHeaders.isNotEmpty()) {
            rawHeaders
        } else {
            headers.entries.map { (k, v) -> HeaderEntry(k, v) }
        }
}

@Serializable
data class MockDataItem(
    val id: String,
    val name: String,
    val rule: JsonObject = JsonObject(emptyMap()),
    val request: MockRequestSpec = MockRequestSpec(),
    val response: MockResponseSpec = MockResponseSpec(),
    val apiDiffConfig: JsonObject? = null,
    val superId: String? = null,
)

@Serializable
data class TempMockItem(
    val id: String,
    val name: String,
    val enabled: Boolean = true,
    val data: MockDataItem,
)

@Serializable
data class ConflictEntry(
    val firstId: String,
    val firstName: String,
    val firstRule: JsonElement,
    val secondId: String,
    val secondName: String,
    val secondRule: JsonElement,
    val reason: String,
)

@Serializable
data class ClipboardState(
    val mode: String, // "copy" | "cut"
    val nodeId: String,
    val nodeName: String,
)
