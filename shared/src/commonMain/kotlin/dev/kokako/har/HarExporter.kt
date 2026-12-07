package dev.kokako.har

import dev.kokako.model.FlowRecord
import dev.kokako.model.HeaderEntry
import dev.kokako.model.KokakoBuildInfo
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt

/**
 * Exports captured [FlowRecord] entries into a standards-compliant HAR 1.2 archive JSON.
 */
object HarExporter {
    private val json =
        Json {
            prettyPrint = true
            encodeDefaults = true
            explicitNulls = false
        }

    fun exportToJson(
        flows: List<FlowRecord>,
        sessionTitle: String = "Kokako Session",
        epochToIsoUtc: (Double) -> String = ::formatEpochSecondsIsoUtc,
    ): String {
        val sortedFlows = flows.sortedBy { it.startTime }
        val firstStart = sortedFlows.firstOrNull()?.startTime ?: 0.0
        val pageId = "page_1"
        val pages =
            if (sortedFlows.isNotEmpty()) {
                listOf(
                    HarPage(
                        startedDateTime = epochToIsoUtc(firstStart),
                        id = pageId,
                        title = sessionTitle,
                    ),
                )
            } else {
                emptyList()
            }

        val entries = sortedFlows.map { flow -> toHarEntry(flow, pageId, epochToIsoUtc) }
        val root =
            HarRoot(
                log =
                    HarLog(
                        version = "1.2",
                        creator =
                            HarCreator(
                                name = KokakoBuildInfo.APP_NAME,
                                version = KokakoBuildInfo.VERSION,
                            ),
                        pages = pages,
                        entries = entries,
                    ),
            )
        return json.encodeToString(root)
    }

    fun toHarEntry(
        flow: FlowRecord,
        pageId: String? = "page_1",
        epochToIsoUtc: (Double) -> String = ::formatEpochSecondsIsoUtc,
    ): HarEntry {
        val totalMs = (flow.durationSeconds * 1000.0).coerceAtLeast(0.0)
        val reqHeaders = flow.request.allHeaders().map { HarNameValue(it.name, it.value) }
        val reqCookies = parseRequestCookies(flow.request.headers)
        val queryPairs = parseQueryPairs(flow.request.params, flow.request.query)
        val reqMime = headerValueIgnoreCase(flow.request.headers, "Content-Type") ?: "application/octet-stream"
        val reqBodyText = if (flow.request.isBinary) flow.request.rawBase64 ?: "" else flow.request.data
        val postData =
            if (reqBodyText.isNotEmpty() || flow.request.method in setOf("POST", "PUT", "PATCH")) {
                if (reqBodyText.isEmpty()) {
                    null
                } else {
                    HarPostData(
                        mimeType = reqMime,
                        text = reqBodyText,
                        params =
                            if (reqMime.contains("application/x-www-form-urlencoded", ignoreCase = true)) {
                                parseUrlEncodedForm(reqBodyText)
                            } else {
                                emptyList()
                            },
                    )
                }
            } else {
                null
            }

        val respHeaders = flow.response.allHeaders().map { HarNameValue(it.name, it.value) }
        val respCookies = parseSetCookieHeaders(flow.response.allHeaders())
        val respMime = headerValueIgnoreCase(flow.response.headers, "Content-Type") ?: "application/octet-stream"
        val respBodySize =
            if (flow.response.size > 0) {
                flow.response.size
            } else {
                flow.response.data
                    .encodeToByteArray()
                    .size
                    .toLong()
            }
        val respContent =
            if (flow.response.isBinary && flow.response.rawBase64 != null) {
                HarContent(
                    size = respBodySize,
                    mimeType = respMime,
                    text = flow.response.rawBase64,
                    encoding = "base64",
                )
            } else {
                HarContent(
                    size = respBodySize,
                    mimeType = respMime,
                    text = flow.response.data,
                )
            }

        val reqHeaderBytes = reqHeaders.sumOf { (it.name.length + it.value.length + 4).toLong() }
        val respHeaderBytes = respHeaders.sumOf { (it.name.length + it.value.length + 4).toLong() }
        val waitMs =
            ((flow.serverRespTime - flow.serverReqTime).takeIf { it > 0 }?.times(1000.0) ?: totalMs)
                .coerceIn(0.0, totalMs)
        val receiveMs = (totalMs - waitMs).coerceAtLeast(0.0)

        val commentParts =
            buildList {
                add("source=${flow.source.label}")
                flow.mockGroupName?.let { add("mockGroup=$it") }
                flow.mockDataName?.let { add("mockData=$it") }
                if (flow.isDiff) add("diff=true")
                if (flow.isKilled) add("killed=true")
            }

        return HarEntry(
            pageref = pageId,
            startedDateTime = epochToIsoUtc(flow.startTime),
            time = roundTwoDecimals(totalMs),
            request =
                HarRequest(
                    method = flow.request.method,
                    url = flow.request.url,
                    cookies = reqCookies,
                    headers = reqHeaders,
                    queryString = queryPairs,
                    postData = postData,
                    headersSize = reqHeaderBytes,
                    bodySize =
                        flow.request.data
                            .encodeToByteArray()
                            .size
                            .toLong(),
                ),
            response =
                HarResponse(
                    status = flow.response.code,
                    statusText = flow.response.reason.ifBlank { defaultHttpStatusReason(flow.response.code) },
                    cookies = respCookies,
                    headers = respHeaders,
                    content = respContent,
                    redirectURL = headerValueIgnoreCase(flow.response.headers, "Location") ?: "",
                    headersSize = respHeaderBytes,
                    bodySize = respBodySize,
                ),
            timings =
                HarTimings(
                    send = 0.0,
                    wait = roundTwoDecimals(waitMs),
                    receive = roundTwoDecimals(receiveMs),
                ),
            serverIPAddress = flow.clientAddress.takeIf { it.isNotBlank() },
            comment = commentParts.joinToString("; "),
        )
    }

    private fun roundTwoDecimals(value: Double): Double = (value * 100.0).roundToInt() / 100.0

    private fun headerValueIgnoreCase(
        headers: Map<String, String>,
        key: String,
    ): String? = headers.entries.firstOrNull { it.key.equals(key, ignoreCase = true) }?.value

    private fun parseQueryPairs(
        params: String,
        fallback: Map<String, String>,
    ): List<HarNameValue> {
        if (params.isNotBlank()) {
            return params.split('&').filter { it.isNotEmpty() }.map { pair ->
                val idx = pair.indexOf('=')
                if (idx >= 0) {
                    HarNameValue(pair.substring(0, idx), pair.substring(idx + 1))
                } else {
                    HarNameValue(pair, "")
                }
            }
        }
        return fallback.map { (k, v) -> HarNameValue(k, v) }
    }

    private fun parseUrlEncodedForm(body: String): List<HarNameValue> =
        body.split('&').filter { it.isNotEmpty() }.map { pair ->
            val idx = pair.indexOf('=')
            if (idx >= 0) {
                HarNameValue(pair.substring(0, idx), pair.substring(idx + 1))
            } else {
                HarNameValue(pair, "")
            }
        }

    private fun parseRequestCookies(headers: Map<String, String>): List<HarCookie> {
        val cookieHeader = headerValueIgnoreCase(headers, "Cookie") ?: return emptyList()
        return cookieHeader.split(';').mapNotNull { part ->
            val trimmed = part.trim()
            val eq = trimmed.indexOf('=')
            if (eq > 0) {
                HarCookie(trimmed.substring(0, eq).trim(), trimmed.substring(eq + 1).trim())
            } else {
                null
            }
        }
    }

    private fun parseSetCookieHeaders(headers: List<HeaderEntry>): List<HarCookie> =
        headers.filter { it.name.equals("Set-Cookie", ignoreCase = true) }.mapNotNull { (_, v) ->
            val segments = v.split(';').map { it.trim() }
            val first = segments.firstOrNull() ?: return@mapNotNull null
            val eq = first.indexOf('=')
            if (eq <= 0) return@mapNotNull null
            var path: String? = null
            var domain: String? = null
            var httpOnly: Boolean? = null
            var secure: Boolean? = null
            for (attr in segments.drop(1)) {
                val eqAttr = attr.indexOf('=')
                if (eqAttr > 0) {
                    val ak = attr.substring(0, eqAttr).trim().lowercase()
                    val av = attr.substring(eqAttr + 1).trim()
                    when (ak) {
                        "path" -> path = av
                        "domain" -> domain = av
                    }
                } else {
                    when (attr.lowercase()) {
                        "httponly" -> httpOnly = true
                        "secure" -> secure = true
                    }
                }
            }
            HarCookie(first.substring(0, eq), first.substring(eq + 1), path, domain, httpOnly, secure)
        }

    fun formatEpochSecondsIsoUtc(epochSeconds: Double): String {
        if (epochSeconds <= 0.0) return "1970-01-01T00:00:00.000Z"
        val totalMillis = (epochSeconds * 1000.0).toLong()
        val millis = ((totalMillis % 1000L) + 1000L) % 1000L
        var secs = (totalMillis - millis) / 1000L
        val secOfDay = ((secs % 86400L) + 86400L) % 86400L
        var days = (secs - secOfDay) / 86400L

        val hour = (secOfDay / 3600L).toInt()
        val minute = ((secOfDay % 3600L) / 60L).toInt()
        val second = (secOfDay % 60L).toInt()

        // Howard Hinnant civil-from-days algorithm
        days += 719468L
        val era = (if (days >= 0) days else days - 146096L) / 146097L
        val doe = days - era * 146097L
        val yoe = (doe - doe / 1460L + doe / 36524L - doe / 146096L) / 365L
        val y = yoe + era * 400L
        val doy = doe - (365L * yoe + yoe / 4L - yoe / 100L)
        val mp = (5L * doy + 2L) / 153L
        val d = (doy - (153L * mp + 2L) / 5L + 1L).toInt()
        val m = (mp + if (mp < 10L) 3L else -9L).toInt()
        val year = (y + if (m <= 2) 1L else 0L).toInt()

        return "${pad4(year)}-${pad2(m)}-${pad2(d)}T${pad2(hour)}:${pad2(minute)}:${pad2(second)}.${pad3(millis.toInt())}Z"
    }

    private fun pad2(v: Int): String = v.toString().padStart(2, '0')

    private fun pad3(v: Int): String = v.toString().padStart(3, '0')

    private fun pad4(v: Int): String = v.toString().padStart(4, '0')

    fun defaultHttpStatusReason(code: Int): String =
        when (code) {
            200 -> "OK"
            201 -> "Created"
            204 -> "No Content"
            301 -> "Moved Permanently"
            302 -> "Found"
            304 -> "Not Modified"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            403 -> "Forbidden"
            404 -> "Not Found"
            409 -> "Conflict"
            429 -> "Too Many Requests"
            500 -> "Internal Server Error"
            502 -> "Bad Gateway"
            503 -> "Service Unavailable"
            504 -> "Gateway Timeout"
            else -> ""
        }
}
