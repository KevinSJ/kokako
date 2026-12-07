package dev.kokako

import dev.kokako.dm.SnapshotArchiver
import dev.kokako.engine.KokakoRuntime
import dev.kokako.model.HeaderOperation
import dev.kokako.model.HeaderRule
import dev.kokako.model.HeaderTarget
import dev.kokako.model.MockDataItem
import dev.kokako.model.MockRequestSpec
import dev.kokako.model.MockResponseSpec
import dev.kokako.model.WorkMode
import dev.kokako.rpc.NativeMessagingHost
import io.ktor.http.ContentType
import io.ktor.server.application.call
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.BasicConstraints
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.GeneralName
import org.bouncycastle.asn1.x509.GeneralNames
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.SecureRandom
import java.security.Security
import java.security.cert.X509Certificate
import java.util.Date
import java.util.UUID
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EngineIntegrationTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun dataManagerInheritanceAndSnapshotRoundTripWork() {
        val tmp = Files.createTempDirectory("kokako-dm-test-")
        val runtime = KokakoRuntime(homeDir = tmp, seedSampleMockData = false)
        try {
            val dm = runtime.dataManager
            val parent = dm.addGroup(name = "Parent Base")
            val child = dm.addGroup(name = "Child Group", superId = parent.id)
            dm.addData(
                parent.id,
                MockDataItem(
                    id = UUID.randomUUID().toString(),
                    name = "Base Auth",
                    rule = buildJsonObject { put("request.url", JsonPrimitive("/auth")) },
                    response = MockResponseSpec(200, mapOf("Content-Type" to "application/json"), """{"base":true}"""),
                ),
            )
            dm.addData(
                child.id,
                MockDataItem(
                    id = UUID.randomUUID().toString(),
                    name = "Child Feed",
                    rule = buildJsonObject { put("request.url", JsonPrimitive("/feed")) },
                    response = MockResponseSpec(200, mapOf("Content-Type" to "application/json"), """{"child":true}"""),
                ),
            )
            assertTrue(dm.activate(child.id))
            assertEquals(2, dm.activatedDataItems.value.size)

            val snapFile = tmp.resolve("export.lb")
            assertTrue(SnapshotArchiver.exportGroup(dm, child.id, snapFile).isSuccess)
            val imported = SnapshotArchiver.importSnapshot(dm, snapFile, dm.rootNode.value.id, "Imported Child").getOrThrow()
            assertEquals("Imported Child", imported.name)
            assertEquals(1, imported.children.size)

            dm.copyToClipboard(child.id)
            val pasted = dm.pasteInto(dm.rootNode.value.id)
            assertNotNull(pasted)
        } finally {
            runtime.shutdown()
            tmp.toFile().deleteRecursively()
        }
    }

    @Test
    fun endToEndHttpHttpsMitmMockDiffRecordHostExclusionAndHarApiWork() {
        val tmp = Files.createTempDirectory("kokako-e2e-")
        val runtime = KokakoRuntime(homeDir = tmp, seedSampleMockData = false)

        // Start a real local HTTP upstream server
        val httpUpstream =
            embeddedServer(Netty, port = 0) {
                routing {
                    get("/hello") {
                        call.respondText("""{"upstream":"live","ok":true}""", io.ktor.http.ContentType.Application.Json)
                    }
                    get("/record-me") {
                        call.respondText("""{"recorded":123}""", io.ktor.http.ContentType.Application.Json)
                    }
                }
            }.start(wait = false)

        // Resolve actual ephemeral port for HTTP upstream
        val httpPort =
            kotlinx.coroutines.runBlocking {
                httpUpstream.engine
                    .resolvedConnectors()
                    .first()
                    .port
            }

        // Start a real local self-signed HTTPS upstream server to verify BOTH MITM and Excluded raw TCP passthrough!
        val (tlsCert, tlsServerSocket) = startSimpleHttpsServer()
        val httpsPort = tlsServerSocket.localPort

        try {
            val (proxyPort, apiPort) = runtime.start(proxyPortOverride = 0, mockPortOverride = 0)
            val proxy = Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", proxyPort))

            val mitmTrustedClient = clientTrustingCert(runtime.ca.rootCert, proxy)
            val upstreamOnlyClient = clientTrustingCert(tlsCert, proxy)
            val directClient = OkHttpClient()

            // 1. Plain HTTP proxying + Extension onResponse tag + Coverage + SQLite EventBus
            val req1 = Request.Builder().url("http://127.0.0.1:$httpPort/hello").build()
            mitmTrustedClient.newCall(req1).execute().use { resp ->
                assertEquals(200, resp.code)
                val body = resp.body.string()
                assertTrue(body.contains("\"upstream\":\"live\""))
                assertEquals("Kokako-Workbench", resp.header("X-Kokako-Tag"))
            }
            assertEquals(1, runtime.flowStore.flows.value.size)
            assertEquals(1, runtime.pluginManager.apiCoverage.endpoints.value.size)

            // 2. Mock hit + Template rendering + Diff Mode parallel real fetch
            val mockGroup = runtime.dataManager.addGroup(name = "E2E Mocks")
            runtime.dataManager.addData(
                mockGroup.id,
                MockDataItem(
                    id = UUID.randomUUID().toString(),
                    name = "Mock Hello",
                    rule = buildJsonObject { put("request.url", JsonPrimitive("/hello")) },
                    response =
                        MockResponseSpec(
                            code = 200,
                            headers = mapOf("Content-Type" to "application/json"),
                            data = """{"mocked":true,"id":"{{uuid}}"}""",
                        ),
                ),
            )
            runtime.dataManager.activate(mockGroup.id)
            runtime.pipeline.setDiffMode(true)

            mitmTrustedClient.newCall(req1).execute().use { resp ->
                assertEquals(200, resp.code)
                assertEquals("True", resp.header("isMocked"))
                val body = resp.body.string()
                assertTrue(body.contains("\"mocked\":true"))
            }
            val latestFlow =
                runtime.flowStore.flows.value
                    .first()
            val realResp = latestFlow.proxyResponse
            assertNotNull(realResp)
            assertTrue(realResp.data.contains("\"upstream\":\"live\""))

            // 3. Direct-connect /mock/{url} endpoint
            val directMockReq =
                Request
                    .Builder()
                    .url("http://127.0.0.1:$apiPort/mock/http://127.0.0.1:$httpPort/hello")
                    .build()
            directClient.newCall(directMockReq).execute().use { resp ->
                assertEquals(200, resp.code)
                assertTrue(resp.body.string().contains("\"mocked\":true"))
            }

            // 4. Record Mode auto-captures proxied misses into activated group
            runtime.pipeline.setWorkMode(WorkMode.RECORD)
            val recReq = Request.Builder().url("http://127.0.0.1:$httpPort/record-me").build()
            mitmTrustedClient.newCall(recReq).execute().use { resp ->
                assertEquals(200, resp.code)
                assertTrue(resp.body.string().contains("\"recorded\":123"))
            }
            assertEquals(2, runtime.dataManager.activatedDataItems.value.size)
            runtime.pipeline.setWorkMode(WorkMode.NORMAL)

            // 5. HTTPS MITM Interception (trusting ONLY Kokako CA!)
            val httpsReq = Request.Builder().url("https://localhost:$httpsPort/hello").build()
            mitmTrustedClient.newCall(httpsReq).execute().use { resp ->
                assertEquals(200, resp.code)
                assertTrue(resp.body.string().contains("\"mocked\":true"))
            }

            // 6. Host Exclusion raw TCP passthrough (trusting ONLY real upstream self-signed cert, NOT Kokako CA!)
            val flowCountBeforeExclude = runtime.flowStore.flows.value.size
            runtime.configManager.addExcludeHost("localhost:$httpsPort", "Bypass TLS MITM")
            upstreamOnlyClient.newCall(httpsReq).execute().use { resp ->
                assertEquals(200, resp.code)
                assertTrue(resp.body.string().contains("\"https_upstream\":true"))
            }
            // Excluded host must NOT be intercepted or added to FlowStore!
            assertEquals(flowCountBeforeExclude, runtime.flowStore.flows.value.size)

            // 7. REST API: HAR Export & Status & CA Download
            directClient.newCall(Request.Builder().url("http://127.0.0.1:$apiPort/api/har/export").build()).execute().use { resp ->
                assertEquals(200, resp.code)
                val harObj = json.parseToJsonElement(resp.body.string()).jsonObject
                assertEquals("1.2", harObj["log"]!!.jsonObject["version"]!!.jsonPrimitive.content)
                assertTrue(harObj["log"]!!.jsonObject["entries"]!!.jsonArray.isNotEmpty())
            }
            directClient.newCall(Request.Builder().url("http://127.0.0.1:$apiPort/api/ca.crt").build()).execute().use { resp ->
                assertEquals(200, resp.code)
                assertTrue(resp.body.string().contains("BEGIN CERTIFICATE"))
            }
            assertFalse(
                runtime.eventBus.recentEvents.value
                    .isEmpty(),
            )
        } finally {
            runCatching { tlsServerSocket.close() }
            runCatching { httpUpstream.stop(100, 500) }
            runtime.shutdown()
            tmp.toFile().deleteRecursively()
        }
    }

    @Test
    fun rpcAndHeaderRulesWorkEndToEnd() {
        val tmp = Files.createTempDirectory("kokako-rpc-test-")
        val runtime = KokakoRuntime(homeDir = tmp, seedSampleMockData = false)
        val httpUpstream =
            embeddedServer(Netty, host = "127.0.0.1", port = 0) {
                routing {
                    get("/echo") {
                        val headerVal = call.request.headers["X-Browser-Req"].orEmpty()
                        call.respondText("""{"receivedReqHeader":"$headerVal"}""")
                    }
                }
            }
        httpUpstream.start(wait = false)
        val upstreamPort =
            kotlinx.coroutines.runBlocking {
                httpUpstream.engine
                    .resolvedConnectors()
                    .first()
                    .port
            }

        try {
            val (proxyPort, apiPort) = runtime.start(proxyPortOverride = 0, mockPortOverride = 0)
            val directClient = OkHttpClient()
            val proxyClient =
                OkHttpClient
                    .Builder()
                    .proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", proxyPort)))
                    .build()

            fun rpcCall(
                method: String,
                paramsJson: String = "{}",
            ): kotlinx.serialization.json.JsonObject {
                val payload = """{"jsonrpc":"2.0","id":1,"method":"$method","params":$paramsJson}"""
                val req =
                    Request
                        .Builder()
                        .url("http://127.0.0.1:$apiPort/api/rpc")
                        .post(payload.toRequestBody("application/json".toMediaType()))
                        .build()
                directClient.newCall(req).execute().use { resp ->
                    assertEquals(200, resp.code)
                    return json.parseToJsonElement(resp.body.string()).jsonObject
                }
            }

            // 1. Ping & Status via JSON-RPC
            val pingResp = rpcCall("system.ping")
            assertEquals(true, pingResp["result"]!!.jsonObject["pong"]!!.jsonPrimitive.booleanOrNull)

            // 2. Create REQUEST and RESPONSE header rules via JSON-RPC
            val reqHdrResp =
                rpcCall(
                    "headers.upsert",
                    """{"target":"REQUEST","operation":"SET","urlPattern":"*127.0.0.1:$upstreamPort/echo*","headerName":"X-Browser-Req","headerValue":"kokako-chrome"}""",
                )
            val reqRuleId =
                reqHdrResp["result"]!!
                    .jsonObject["rule"]!!
                    .jsonObject["id"]!!
                    .jsonPrimitive.content

            rpcCall(
                "headers.upsert",
                """{"target":"RESPONSE","operation":"SET","urlPattern":"*echo*","headerName":"X-Browser-Resp","headerValue":"injected"}""",
            )

            // 3. Proxy traffic sees both request and response header edits
            proxyClient.newCall(Request.Builder().url("http://127.0.0.1:$upstreamPort/echo").build()).execute().use { resp ->
                assertEquals(200, resp.code)
                assertEquals("injected", resp.header("X-Browser-Resp"))
                assertTrue(resp.body.string().contains("\"receivedReqHeader\":\"kokako-chrome\""))
            }

            val flowsResp = rpcCall("flows.list", """{"limit":10}""")
            val latestFlow =
                flowsResp["result"]!!
                    .jsonObject["flows"]!!
                    .jsonArray
                    .first()
                    .jsonObject
            assertEquals(true, latestFlow["isModified"]!!.jsonPrimitive.booleanOrNull)

            // 4. Create Temp Mock via JSON-RPC and verify immediate proxy interception
            val mockResp =
                rpcCall(
                    "mocks.create",
                    """{"mode":"temp","method":"GET","urlPattern":"127.0.0.1:$upstreamPort/echo","statusCode":201,"responseHeaders":{"X-Mock-Source":"chrome","Content-Type":"application/json"},"responseBody":"{\"fromChromeMock\":true}"}""",
                )
            val tempMockId =
                mockResp["result"]!!
                    .jsonObject["item"]!!
                    .jsonObject["id"]!!
                    .jsonPrimitive.content

            proxyClient.newCall(Request.Builder().url("http://127.0.0.1:$upstreamPort/echo").build()).execute().use { resp ->
                assertEquals(201, resp.code)
                assertEquals("chrome", resp.header("X-Mock-Source"))
                assertEquals("injected", resp.header("X-Browser-Resp"))
                assertTrue(resp.body.string().contains("\"fromChromeMock\":true"))
            }

            // 5. Toggle/Delete mock & header rules + JSON-RPC error code
            rpcCall("mocks.toggleTemp", """{"id":"$tempMockId"}""")
            rpcCall("mocks.deleteTemp", """{"id":"$tempMockId"}""")
            rpcCall("headers.delete", """{"id":"$reqRuleId"}""")

            val unknownMethod = rpcCall("unknown.method")
            assertEquals(-32601, unknownMethod["error"]!!.jsonObject["code"]!!.jsonPrimitive.int)

            // 6. Chrome Native Messaging stdio binary framing bridge test
            val inBytes = ByteArrayOutputStream()
            NativeMessagingHost.writeFrame(inBytes, """{"jsonrpc":"2.0","id":77,"method":"system.ping","params":{}}""")
            NativeMessagingHost.writeFrame(inBytes, """{"jsonrpc":"2.0","id":78,"method":"headers.list","params":{}}""")

            val outBytes = ByteArrayOutputStream()
            NativeMessagingHost.runLoop(
                input = ByteArrayInputStream(inBytes.toByteArray()),
                output = outBytes,
                rpcEndpointUrl = "http://127.0.0.1:$apiPort/api/rpc",
            )

            val reader = ByteArrayInputStream(outBytes.toByteArray())
            val frame1 = NativeMessagingHost.readFrame(reader)
            val frame2 = NativeMessagingHost.readFrame(reader)
            assertNotNull(frame1)
            assertNotNull(frame2)
            assertEquals(
                77,
                json
                    .parseToJsonElement(frame1)
                    .jsonObject["id"]!!
                    .jsonPrimitive.int,
            )
            assertEquals(
                true,
                json
                    .parseToJsonElement(frame1)
                    .jsonObject["result"]!!
                    .jsonObject["pong"]!!
                    .jsonPrimitive.booleanOrNull,
            )
            assertEquals(
                78,
                json
                    .parseToJsonElement(frame2)
                    .jsonObject["id"]!!
                    .jsonPrimitive.int,
            )
            assertEquals(
                1,
                json
                    .parseToJsonElement(frame2)
                    .jsonObject["result"]!!
                    .jsonObject["rules"]!!
                    .jsonArray.size,
            )
        } finally {
            runCatching { httpUpstream.stop(100, 500) }
            runtime.shutdown()
            tmp.toFile().deleteRecursively()
        }
    }

    @Test
    fun directConnectUrlPathAndHeaderRoutingWorkWithoutProxy() {
        val tmp = Files.createTempDirectory("kokako-direct-test-")
        val runtime = KokakoRuntime(homeDir = tmp, seedSampleMockData = false)
        val upstream =
            embeddedServer(Netty, host = "127.0.0.1", port = 0) {
                routing {
                    get("/items") {
                        val env = call.request.queryParameters["env"].orEmpty()
                        val leakedHostHdr = call.request.headers["MKOriginHost"] != null
                        val leakedSchemeHdr = call.request.headers["MKScheme"] != null
                        val customHdr = call.request.headers["X-Client"].orEmpty()
                        call.respondText(
                            """{"upstream":true,"env":"$env","client":"$customHdr","leakedHost":$leakedHostHdr,"leakedScheme":$leakedSchemeHdr}""",
                        )
                    }
                }
            }
        upstream.start(wait = false)
        val upstreamPort =
            kotlinx.coroutines.runBlocking {
                upstream.engine
                    .resolvedConnectors()
                    .first()
                    .port
            }

        try {
            val (_, apiPort) = runtime.start(proxyPortOverride = 0, mockPortOverride = 0)
            // Plain client with NO proxy configured (pure Direct-Connect)
            val directClient = OkHttpClient()

            // 1. URL-path Direct-Connect routing to real upstream
            val urlModeReq =
                Request
                    .Builder()
                    .url("http://127.0.0.1:$apiPort/mock/http://127.0.0.1:$upstreamPort/items?env=urlmode")
                    .header("X-Client", "ios-app")
                    .build()
            directClient.newCall(urlModeReq).execute().use { resp ->
                assertEquals(200, resp.code)
                val body = resp.body.string()
                assertTrue(body.contains("\"upstream\":true"))
                assertTrue(body.contains("\"env\":\"urlmode\""))
                assertTrue(body.contains("\"client\":\"ios-app\""))
            }

            // 2. Header-based Direct-Connect routing (MKScheme / MKOriginHost / MKOriginPort) without leaking MK* headers upstream
            val headerModeReq =
                Request
                    .Builder()
                    .url("http://127.0.0.1:$apiPort/mock/items?env=hdrmode")
                    .header("MKScheme", "http")
                    .header("MKOriginHost", "127.0.0.1")
                    .header("MKOriginPort", upstreamPort.toString())
                    .header("X-Client", "android-app")
                    .build()
            directClient.newCall(headerModeReq).execute().use { resp ->
                assertEquals(200, resp.code)
                val body = resp.body.string()
                assertTrue(body.contains("\"upstream\":true"))
                assertTrue(body.contains("\"env\":\"hdrmode\""))
                assertTrue(body.contains("\"client\":\"android-app\""))
                assertTrue(body.contains("\"leakedHost\":false"))
                assertTrue(body.contains("\"leakedScheme\":false"))
            }

            // 3. Unmatched path-only request with NO upstream target returns 404 cleanly without self-looping
            directClient.newCall(Request.Builder().url("http://127.0.0.1:$apiPort/mock/unmatched/only").build()).execute().use { resp ->
                assertEquals(404, resp.code)
            }

            // 4. Activate mock rule: both URL-path mode and header mode hit the mock instead of upstream
            val rootId = runtime.dataManager.rootNode.value.id
            val grp = runtime.dataManager.addGroup(parentId = rootId, name = "DirectGroup")
            runtime.dataManager.addData(
                grp.id,
                MockDataItem(
                    id = "direct-mock-1",
                    name = "Mocked Items",
                    rule = buildJsonObject { put("request.url", JsonPrimitive("127\\.0\\.0\\.1.*/items")) },
                    request = MockRequestSpec(url = "/items", method = "GET"),
                    response = MockResponseSpec(code = 200, data = """{"mockedDirect":true}"""),
                ),
            )
            runtime.dataManager.activate(grp.id)

            directClient.newCall(urlModeReq).execute().use { resp ->
                assertEquals(200, resp.code)
                assertEquals("True", resp.header("isMocked"))
                assertTrue(resp.body.string().contains("\"mockedDirect\":true"))
            }
            directClient.newCall(headerModeReq).execute().use { resp ->
                assertEquals(200, resp.code)
                assertEquals("True", resp.header("isMocked"))
                assertTrue(resp.body.string().contains("\"mockedDirect\":true"))
            }
        } finally {
            runCatching { upstream.stop(100, 500) }
            runtime.shutdown()
            tmp.toFile().deleteRecursively()
        }
    }

    @Test
    fun toggleOffInjectResponseHeadersPreservesMinimalPingResponse() {
        val tmp = Files.createTempDirectory("kokako-no-resp-headers-")
        val upstreamPort = ServerSocket(0).use { it.localPort }
        val upstream =
            embeddedServer(Netty, host = "127.0.0.1", port = upstreamPort) {
                routing {
                    get("/ping") {
                        call.respondText("pong", ContentType.Text.Plain)
                    }
                }
            }.start(wait = false)

        val runtime = KokakoRuntime(homeDir = tmp, seedSampleMockData = false)
        try {
            val (proxyPort, _) = runtime.start(proxyPortOverride = 0, mockPortOverride = 0)
            runtime.configManager.upsertHeaderRule(
                HeaderRule(
                    id = "r-ping",
                    urlPattern = "*/ping*",
                    target = HeaderTarget.RESPONSE,
                    operation = HeaderOperation.SET,
                    headerName = "X-Custom-Ping",
                    headerValue = "injected",
                ),
            )
            val client =
                OkHttpClient
                    .Builder()
                    .proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", proxyPort)))
                    .build()

            // Default (enabled): lyrebird + response header rule are injected
            client.newCall(Request.Builder().url("http://127.0.0.1:$upstreamPort/ping").build()).execute().use { resp ->
                assertEquals(200, resp.code)
                assertEquals("pong", resp.body.string())
                assertEquals("proxy", resp.header("lyrebird"))
                assertEquals("injected", resp.header("X-Custom-Ping"))
            }

            // Disabled: no lyrebird or response header rules injected on proxied ping
            runtime.configManager.update { it.copy(injectResponseHeaders = false) }
            client.newCall(Request.Builder().url("http://127.0.0.1:$upstreamPort/ping").build()).execute().use { resp ->
                assertEquals(200, resp.code)
                assertEquals("pong", resp.body.string())
                assertNull(resp.header("lyrebird"))
                assertNull(resp.header("X-Custom-Ping"))
            }

            // Disabled on mocked response too: no isMocked or lyrebird injected
            val grp = runtime.dataManager.addGroup(name = "PingGroup")
            runtime.dataManager.activate(grp.id)
            runtime.dataManager.addData(
                grp.id,
                MockDataItem(
                    id = UUID.randomUUID().toString(),
                    name = "Ping Mock",
                    rule = buildJsonObject { put("request.url", JsonPrimitive("/ping")) },
                    response =
                        MockResponseSpec(
                            code = 200,
                            headers = mapOf("Content-Type" to "text/plain"),
                            data = "mock-pong",
                        ),
                ),
            )
            client.newCall(Request.Builder().url("http://127.0.0.1:$upstreamPort/ping").build()).execute().use { resp ->
                assertEquals(200, resp.code)
                assertEquals("mock-pong", resp.body.string())
                assertNull(resp.header("isMocked"))
                assertNull(resp.header("lyrebird"))
                assertNull(resp.header("X-Custom-Ping"))
            }
        } finally {
            runCatching { upstream.stop(100, 500) }
            runtime.shutdown()
            tmp.toFile().deleteRecursively()
        }
    }

    @Test
    fun multipleSetCookieHeadersArePreservedEndToEnd() {
        val tmp = Files.createTempDirectory("kokako-cookies-")
        val upstreamPort = ServerSocket(0).use { it.localPort }
        val expectedCookies =
            listOf(
                "session=abc123; Path=/; HttpOnly; SameSite=Lax",
                "csrf=tok456; Expires=Wed, 21 Oct 2015 07:28:00 GMT; Path=/; Secure",
                "prefs=theme%3Ddark; Path=/",
            )
        val upstream =
            embeddedServer(Netty, port = upstreamPort) {
                routing {
                    get("/login") {
                        expectedCookies.forEach { cookie ->
                            call.response.headers.append("Set-Cookie", cookie)
                        }
                        call.respondText("""{"ok":true}""", ContentType.Application.Json)
                    }
                }
            }.start(wait = false)

        val runtime = KokakoRuntime(homeDir = tmp, seedSampleMockData = false)
        try {
            val (proxyPort, apiPort) = runtime.start(proxyPortOverride = 0, mockPortOverride = 0)
            // Add a response HeaderRule alongside the built-in JS onResponse extension to confirm neither swallows Set-Cookie
            runtime.configManager.upsertHeaderRule(
                HeaderRule(
                    id = "r-trace",
                    urlPattern = "*/login*",
                    target = HeaderTarget.RESPONSE,
                    operation = HeaderOperation.SET,
                    headerName = "X-Trace",
                    headerValue = "multi-cookie",
                ),
            )

            val proxyClient =
                OkHttpClient
                    .Builder()
                    .proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", proxyPort)))
                    .build()

            // 1. Proxied response via KokakoProxyServer must preserve all 3 Set-Cookie headers
            proxyClient.newCall(Request.Builder().url("http://127.0.0.1:$upstreamPort/login").build()).execute().use { resp ->
                assertEquals(200, resp.code)
                assertEquals(expectedCookies, resp.headers("Set-Cookie"))
                assertEquals("multi-cookie", resp.header("X-Trace"))
                assertEquals("Kokako-Workbench", resp.header("X-Kokako-Tag"))
            }

            // 2. Captured FlowRecord & HAR export must retain all 3 Set-Cookie headers
            val captured =
                runtime.flowStore.flows.value
                    .first { it.request.path == "/login" }
            val capturedCookies =
                captured.response
                    .allHeaders()
                    .filter { it.name.equals("Set-Cookie", ignoreCase = true) }
                    .map { it.value }
            assertEquals(expectedCookies, capturedCookies)
            val harEntry =
                dev.kokako.har.HarExporter
                    .toHarEntry(captured)
            assertEquals(listOf("session", "csrf", "prefs"), harEntry.response.cookies.map { it.name })

            // 3. Direct-connect /mock/ endpoint must also preserve all 3 Set-Cookie headers
            val directClient = OkHttpClient()
            directClient
                .newCall(Request.Builder().url("http://127.0.0.1:$apiPort/mock/http://127.0.0.1:$upstreamPort/login").build())
                .execute()
                .use { resp ->
                    assertEquals(200, resp.code)
                    assertEquals(expectedCookies, resp.headers("Set-Cookie"))
                }

            // 4. Recorded / saved mock replay must preserve all 3 Set-Cookie headers
            val grp = runtime.dataManager.addGroup(name = "CookieGroup")
            runtime.dataManager.activate(grp.id)
            runtime.dataManager.saveFlowToGroup(captured, grp.id)
            proxyClient.newCall(Request.Builder().url("http://127.0.0.1:$upstreamPort/login").build()).execute().use { resp ->
                assertEquals(200, resp.code)
                assertEquals("True", resp.header("isMocked"))
                assertEquals(expectedCookies, resp.headers("Set-Cookie"))
            }

            // 5. APPEND HeaderRule on Set-Cookie must add a 4th distinct Set-Cookie header (never comma-joined)
            val extraCookie = "extra=4; Path=/"
            runtime.configManager.upsertHeaderRule(
                HeaderRule(
                    id = "r-append-cookie",
                    urlPattern = "*/login*",
                    target = HeaderTarget.RESPONSE,
                    operation = HeaderOperation.APPEND,
                    headerName = "Set-Cookie",
                    headerValue = extraCookie,
                ),
            )
            proxyClient.newCall(Request.Builder().url("http://127.0.0.1:$upstreamPort/login").build()).execute().use { resp ->
                assertEquals(200, resp.code)
                assertEquals(expectedCookies + extraCookie, resp.headers("Set-Cookie"))
            }
        } finally {
            runCatching { upstream.stop(100, 500) }
            runtime.shutdown()
            tmp.toFile().deleteRecursively()
        }
    }

    private fun clientTrustingCert(
        cert: X509Certificate,
        proxy: Proxy,
    ): OkHttpClient {
        val ks =
            KeyStore.getInstance(KeyStore.getDefaultType()).apply {
                load(null, null)
                setCertificateEntry("trusted", cert)
            }
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(ks) }
        val sslCtx = SSLContext.getInstance("TLS").apply { init(null, tmf.trustManagers, SecureRandom()) }
        return OkHttpClient
            .Builder()
            .proxy(proxy)
            .sslSocketFactory(sslCtx.socketFactory, tmf.trustManagers.first() as X509TrustManager)
            .hostnameVerifier { _, _ -> true }
            .build()
    }

    private fun startSimpleHttpsServer(): Pair<X509Certificate, SSLServerSocket> {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(BouncyCastleProvider())
        }
        val kpg = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }
        val kp = kpg.generateKeyPair()
        val now = System.currentTimeMillis()
        val name = X500Name("CN=localhost")
        val builder =
            JcaX509v3CertificateBuilder(
                name,
                BigInteger.valueOf(now),
                Date(now - 60_000),
                Date(now + 86_400_000),
                name,
                kp.public,
            )
        builder.addExtension(Extension.basicConstraints, true, BasicConstraints(false))
        builder.addExtension(Extension.subjectAlternativeName, false, GeneralNames(GeneralName(GeneralName.dNSName, "localhost")))
        val signer = JcaContentSignerBuilder("SHA256WithRSA").setProvider("BC").build(kp.private)
        val cert = JcaX509CertificateConverter().setProvider("BC").getCertificate(builder.build(signer))

        val ks =
            KeyStore.getInstance(KeyStore.getDefaultType()).apply {
                load(null, null)
                setKeyEntry("server", kp.private, "changeit".toCharArray(), arrayOf(cert))
            }
        val kmf =
            KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
                init(ks, "changeit".toCharArray())
            }
        val sslCtx = SSLContext.getInstance("TLS").apply { init(kmf.keyManagers, null, SecureRandom()) }
        val server = sslCtx.serverSocketFactory.createServerSocket(0) as SSLServerSocket

        thread(isDaemon = true) {
            while (!server.isClosed) {
                runCatching {
                    val sock = server.accept()
                    val reader = sock.getInputStream().bufferedReader()
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                    }
                    val payload = """{"https_upstream":true}"""
                    val resp =
                        "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\n" +
                            "Content-Length: ${payload.length}\r\nConnection: close\r\n\r\n$payload"
                    sock.getOutputStream().write(resp.toByteArray())
                    sock.getOutputStream().flush()
                    sock.close()
                }
            }
        }
        return cert to server
    }
}
