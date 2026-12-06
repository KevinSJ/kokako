package dev.kokako.rpc

import dev.kokako.model.KokakoConfig
import dev.kokako.platform.PlatformInfo
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration

/**
 * Implements Chrome Native Messaging stdio binary framing (4-byte unsigned little-endian length prefix + UTF-8 JSON)
 * forwarding each JSON-RPC 2.0 frame to the running Kokako desktop `/api/rpc` server.
 *
 * IMPORTANT: Never write diagnostic text to stdout while running as a Native Messaging host!
 */
object NativeMessagingHost {
    private const val MAX_FRAME_BYTES = 1_048_576
    private val json =
        Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

    fun readFrame(input: InputStream): String? {
        val lenBuf = ByteArray(4)
        var read = 0
        while (read < 4) {
            val n = input.read(lenBuf, read, 4 - read)
            if (n < 0) {
                if (read == 0) return null
                throw EOFException("Truncated Chrome native messaging frame header")
            }
            read += n
        }
        val length =
            ByteBuffer
                .wrap(lenBuf)
                .order(ByteOrder.LITTLE_ENDIAN)
                .int
        require(length in 1..MAX_FRAME_BYTES) { "Invalid Chrome native messaging frame length: $length" }

        val payload = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val n = input.read(payload, offset, length - offset)
            if (n < 0) throw EOFException("Truncated Chrome native messaging frame payload")
            offset += n
        }
        return payload.toString(Charsets.UTF_8)
    }

    fun writeFrame(
        output: OutputStream,
        payload: String,
    ) {
        val bytes = payload.toByteArray(Charsets.UTF_8)
        val header =
            ByteBuffer
                .allocate(4)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(bytes.size)
                .array()
        output.write(header)
        output.write(bytes)
        output.flush()
    }

    fun resolveLocalRpcUrl(homeDir: Path = PlatformInfo.defaultHomeDir()): String {
        val confPath = homeDir.resolve("conf.json")
        val port =
            if (Files.exists(confPath)) {
                runCatching {
                    json.decodeFromString<KokakoConfig>(Files.readString(confPath)).mockPort
                }.getOrDefault(9090)
            } else {
                9090
            }.takeIf { it > 0 } ?: 9090
        return "http://127.0.0.1:$port/api/rpc"
    }

    fun runStdio(homeDir: Path = PlatformInfo.defaultHomeDir()) {
        runLoop(System.`in`, System.out, resolveLocalRpcUrl(homeDir))
    }

    fun runLoop(
        input: InputStream,
        output: OutputStream,
        rpcEndpointUrl: String = resolveLocalRpcUrl(),
    ) {
        val client =
            HttpClient
                .newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .build()
        val endpointUri = URI.create(rpcEndpointUrl)

        while (true) {
            val frame =
                runCatching { readFrame(input) }.getOrNull() ?: break
            val responseJson =
                runCatching {
                    val req =
                        HttpRequest
                            .newBuilder(endpointUri)
                            .timeout(Duration.ofSeconds(10))
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(frame, Charsets.UTF_8))
                            .build()
                    val resp = client.send(req, HttpResponse.BodyHandlers.ofString(Charsets.UTF_8))
                    if (resp.statusCode() in 200..299 && resp.body().isNotBlank()) {
                        resp.body()
                    } else {
                        unreachableError(frame, "Kokako RPC returned HTTP ${resp.statusCode()}")
                    }
                }.getOrElse { err ->
                    unreachableError(frame, "Kokako desktop app is unreachable at $rpcEndpointUrl: ${err.message}")
                }

            writeFrame(output, responseJson)
        }
    }

    private fun unreachableError(
        requestFrame: String,
        message: String,
    ): String {
        val reqId: JsonElement =
            runCatching {
                json.parseToJsonElement(requestFrame).jsonObject["id"] ?: JsonNull
            }.getOrDefault(JsonNull)
        val obj =
            buildJsonObject {
                put("jsonrpc", "2.0")
                put("id", reqId)
                put(
                    "error",
                    buildJsonObject {
                        put("code", -32001)
                        put("message", message)
                    },
                )
            }
        return json.encodeToString(JsonObjectSerializerHelper.serializer, obj)
    }

    private object ObjectSerializerAnchor

    private object JsonObjectSerializerHelper {
        val serializer =
            kotlinx.serialization.json.JsonObject
                .serializer()
    }
}
