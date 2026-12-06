package dev.kokako.har

import kotlinx.serialization.Serializable

@Serializable
data class HarRoot(
    val log: HarLog,
)

@Serializable
data class HarLog(
    val version: String = "1.2",
    val creator: HarCreator,
    val pages: List<HarPage> = emptyList(),
    val entries: List<HarEntry>,
)

@Serializable
data class HarCreator(
    val name: String,
    val version: String,
)

@Serializable
data class HarPage(
    val startedDateTime: String,
    val id: String,
    val title: String,
    val pageTimings: HarPageTimings = HarPageTimings(),
)

@Serializable
data class HarPageTimings(
    val onContentLoad: Double = -1.0,
    val onLoad: Double = -1.0,
)

@Serializable
data class HarEntry(
    val pageref: String? = null,
    val startedDateTime: String,
    val time: Double,
    val request: HarRequest,
    val response: HarResponse,
    val cache: HarCache = HarCache(),
    val timings: HarTimings,
    val serverIPAddress: String? = null,
    val comment: String? = null,
)

@Serializable
data class HarNameValue(
    val name: String,
    val value: String,
)

@Serializable
data class HarCookie(
    val name: String,
    val value: String,
    val path: String? = null,
    val domain: String? = null,
    val httpOnly: Boolean? = null,
    val secure: Boolean? = null,
)

@Serializable
data class HarPostData(
    val mimeType: String,
    val text: String,
    val params: List<HarNameValue> = emptyList(),
)

@Serializable
data class HarRequest(
    val method: String,
    val url: String,
    val httpVersion: String = "HTTP/1.1",
    val cookies: List<HarCookie> = emptyList(),
    val headers: List<HarNameValue> = emptyList(),
    val queryString: List<HarNameValue> = emptyList(),
    val postData: HarPostData? = null,
    val headersSize: Long = -1L,
    val bodySize: Long = -1L,
)

@Serializable
data class HarContent(
    val size: Long,
    val compression: Long? = null,
    val mimeType: String,
    val text: String? = null,
    val encoding: String? = null,
)

@Serializable
data class HarResponse(
    val status: Int,
    val statusText: String,
    val httpVersion: String = "HTTP/1.1",
    val cookies: List<HarCookie> = emptyList(),
    val headers: List<HarNameValue> = emptyList(),
    val content: HarContent,
    val redirectURL: String = "",
    val headersSize: Long = -1L,
    val bodySize: Long = -1L,
)

@Serializable
class HarCache

@Serializable
data class HarTimings(
    val blocked: Double = -1.0,
    val dns: Double = -1.0,
    val connect: Double = -1.0,
    val send: Double = 0.0,
    val wait: Double = 0.0,
    val receive: Double = 0.0,
    val ssl: Double = -1.0,
)
