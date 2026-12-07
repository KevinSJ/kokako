package dev.kokako.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

@Serializable
enum class FlowSource(
    val label: String,
) {
    @SerialName("mock")
    MOCK("mock"),

    @SerialName("proxy")
    PROXY("proxy"),

    @SerialName("kill")
    KILL("kill"),

    @SerialName("pending")
    PENDING("pending"),
}

@Serializable
enum class WorkMode(
    val apiValue: String,
    val displayName: String,
) {
    @SerialName("normal")
    NORMAL("normal", "Normal"),

    @SerialName("record")
    RECORD("record", "Record"),
    ;

    companion object {
        fun fromApi(value: String?): WorkMode? = entries.firstOrNull { it.apiValue.equals(value, ignoreCase = true) }
    }
}

@Serializable
data class BandwidthPreset(
    val templateName: String,
    val bandwidthKbps: Int,
    val display: String,
) {
    companion object {
        val UNLIMITED = BandwidthPreset("UNLIMITED", -1, "Unlimited")
        val PRESETS =
            listOf(
                UNLIMITED,
                BandwidthPreset("2G", 10, "2G (10 KB/s)"),
                BandwidthPreset("2.5G", 35, "2.5G (35 KB/s)"),
                BandwidthPreset("3G", 120, "3G (120 KB/s)"),
                BandwidthPreset("4G", 1500, "4G (1.5 MB/s)"),
            )

        fun byName(name: String?): BandwidthPreset? = PRESETS.firstOrNull { it.templateName.equals(name, ignoreCase = true) }
    }
}

@Serializable
data class FlowAction(
    val id: String,
    val name: String,
    val type: String = "modifier",
    val groupId: String? = null,
    val mockId: String? = null,
    val detail: String = "",
)

@Serializable
data class HeaderEntry(
    val name: String,
    val value: String,
)

fun List<HeaderEntry>.toHeaderMap(): Map<String, String> {
    val map = LinkedHashMap<String, String>(size)
    for (entry in this) {
        map[entry.name] = entry.value
    }
    return map
}

@Serializable
data class FlowRequest(
    val url: String,
    val scheme: String = "http",
    val host: String = "",
    val port: String = "",
    val path: String = "/",
    val params: String = "",
    val query: Map<String, String> = emptyMap(),
    val method: String = "GET",
    val headers: Map<String, String> = emptyMap(),
    val timestamp: Double = 0.0,
    val data: String = "",
    val jsonData: JsonElement? = null,
    val isBinary: Boolean = false,
    val rawBase64: String? = null,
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
data class FlowResponse(
    val code: Int = 0,
    val reason: String = "",
    val headers: Map<String, String> = emptyMap(),
    val timestamp: Double = 0.0,
    val data: String = "",
    val jsonData: JsonElement? = null,
    val mock: String = "pending",
    val isBinary: Boolean = false,
    val rawBase64: String? = null,
    val size: Long = 0L,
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
data class FlowRecord(
    val id: String,
    val size: Long = 0L,
    val durationSeconds: Double = 0.0,
    val startTime: Double = 0.0,
    val clientAddress: String = "127.0.0.1",
    val status: String = "",
    val source: FlowSource = FlowSource.PENDING,
    val request: FlowRequest,
    val response: FlowResponse = FlowResponse(),
    val proxyResponse: FlowResponse? = null,
    val actions: List<FlowAction> = emptyList(),
    val mockGroupId: String? = null,
    val mockGroupName: String? = null,
    val mockDataId: String? = null,
    val mockDataName: String? = null,
    val apiDiffConfig: JsonObject? = null,
    val serverReqTime: Double = 0.0,
    val serverRespTime: Double = 0.0,
) {
    val durationMs: Long get() = (durationSeconds * 1000.0).toLong().coerceAtLeast(0L)
    val isModified: Boolean get() = actions.any { it.type == "modifier" || it.type == "header" || it.id.startsWith("mod") }
    val isDiff: Boolean get() = proxyResponse != null
    val isKilled: Boolean get() = status == "kill" || source == FlowSource.KILL
    val isError: Boolean get() = isKilled || response.code >= 400
}
