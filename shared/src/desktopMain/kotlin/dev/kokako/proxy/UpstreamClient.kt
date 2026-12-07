package dev.kokako.proxy

import dev.kokako.encoding.ContentCodec
import dev.kokako.model.FlowRequest
import dev.kokako.model.FlowResponse
import dev.kokako.model.HeaderEntry
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

data class UpstreamResult(
    val response: FlowResponse,
    val rawBytes: ByteArray,
)

class UpstreamClient {
    private val skipRequestHeaders = setOf("proxy-connection", "connection", "content-length", "host", "accept-encoding")
    private val skipResponseHeaders = setOf("transfer-encoding", "connection")

    private val strictClient: OkHttpClient =
        OkHttpClient
            .Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()

    private val insecureClient: OkHttpClient = buildTrustAllClient()

    fun execute(
        request: FlowRequest,
        verifySsl: Boolean = false,
        extraSkipHeaders: Set<String> = emptySet(),
        injectResponseHeaders: Boolean = true,
    ): UpstreamResult {
        val client = if (verifySsl) strictClient else insecureClient
        val builder = Request.Builder().url(request.url)

        request.allHeaders().forEach { (k, v) ->
            val lower = k.lowercase()
            if (lower !in skipRequestHeaders && lower !in extraSkipHeaders) {
                runCatching { builder.addHeader(k, v) }
            }
        }
        // Request encodings we can decode cleanly
        builder.header("Accept-Encoding", "gzip, deflate, br, zstd")

        val bodyBytes =
            when {
                request.isBinary && request.rawBase64 != null -> {
                    runCatching { Base64.getDecoder().decode(request.rawBase64) }.getOrDefault(ByteArray(0))
                }

                else -> {
                    request.data.toByteArray(Charsets.UTF_8)
                }
            }
        val mediaType =
            request.headers.entries
                .firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
                ?.value
                ?.toMediaTypeOrNull()

        val upperMethod = request.method.uppercase()
        val requiresBody = upperMethod in setOf("POST", "PUT", "PATCH", "PROPPATCH", "REPORT")
        val permitsBody = upperMethod !in setOf("GET", "HEAD")
        val reqBody =
            when {
                requiresBody -> bodyBytes.toRequestBody(mediaType)
                permitsBody && bodyBytes.isNotEmpty() -> bodyBytes.toRequestBody(mediaType)
                else -> null
            }
        builder.method(upperMethod, reqBody)

        return try {
            client.newCall(builder.build()).execute().use { resp ->
                val rawBody = resp.body.bytes()
                val encoding = resp.header("Content-Encoding")
                val decompressed = ContentCodec.decompress(rawBody, encoding)
                val contentType = resp.header("Content-Type")
                val isText = ContentCodec.isProbablyText(contentType, decompressed)

                val outHeaders = linkedMapOf<String, String>()
                val outRawHeaders = mutableListOf<HeaderEntry>()
                if (injectResponseHeaders) {
                    outHeaders["lyrebird"] = "proxy"
                    outRawHeaders += HeaderEntry("lyrebird", "proxy")
                }
                for (i in 0 until resp.headers.size) {
                    val name = resp.headers.name(i)
                    val value = resp.headers.value(i)
                    val lower = name.lowercase()
                    if (lower in skipResponseHeaders) continue
                    if (lower == "content-encoding" && encoding != null) continue
                    if (lower == "content-length" && encoding != null) continue
                    outRawHeaders += HeaderEntry(name, value)
                    outHeaders[name] = value
                }
                if (resp.code != 204 && resp.code != 304) {
                    val len = decompressed.size.toString()
                    outHeaders["Content-Length"] = len
                    outRawHeaders.removeAll { it.name.equals("Content-Length", ignoreCase = true) }
                    outRawHeaders += HeaderEntry("Content-Length", len)
                }

                val textData = if (isText) decompressed.toString(Charsets.UTF_8) else "[Binary payload: ${decompressed.size} bytes]"
                val base64 = if (isText) null else Base64.getEncoder().encodeToString(decompressed)

                UpstreamResult(
                    response =
                        FlowResponse(
                            code = resp.code,
                            reason = resp.message,
                            headers = outHeaders,
                            timestamp = System.currentTimeMillis() / 1000.0,
                            data = textData,
                            mock = "proxy",
                            isBinary = !isText,
                            rawBase64 = base64,
                            size = decompressed.size.toLong(),
                            rawHeaders = outRawHeaders,
                        ),
                    rawBytes = decompressed,
                )
            }
        } catch (t: Throwable) {
            val errJson = """{"code":3000,"message":"proxy error","detail":${escapeJsonString(t.message ?: t.javaClass.simpleName)}}"""
            val errBytes = errJson.toByteArray(Charsets.UTF_8)
            val errHeaders =
                linkedMapOf(
                    "Content-Type" to "application/json",
                    "Content-Length" to errBytes.size.toString(),
                )
            if (injectResponseHeaders) {
                errHeaders["lyrebird"] = "proxy-error"
            }
            val errRawHeaders = errHeaders.entries.map { (k, v) -> HeaderEntry(k, v) }
            UpstreamResult(
                response =
                    FlowResponse(
                        code = 502,
                        reason = "Bad Gateway",
                        headers = errHeaders,
                        timestamp = System.currentTimeMillis() / 1000.0,
                        data = errJson,
                        mock = "proxy",
                        size = errBytes.size.toLong(),
                        rawHeaders = errRawHeaders,
                    ),
                rawBytes = errBytes,
            )
        }
    }

    private fun escapeJsonString(s: String): String = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""

    private fun buildTrustAllClient(): OkHttpClient {
        val trustAll =
            object : X509TrustManager {
                override fun checkClientTrusted(
                    chain: Array<out X509Certificate>?,
                    authType: String?,
                ) {}

                override fun checkServerTrusted(
                    chain: Array<out X509Certificate>?,
                    authType: String?,
                ) {}

                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            }
        val sslContext = SSLContext.getInstance("TLS")
        sslContext.init(null, arrayOf<TrustManager>(trustAll), SecureRandom())
        return OkHttpClient
            .Builder()
            .sslSocketFactory(sslContext.socketFactory, trustAll)
            .hostnameVerifier { _, _ -> true }
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()
    }
}
