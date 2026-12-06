package dev.kokako

import dev.kokako.dm.SnapshotArchiver
import dev.kokako.engine.KokakoRuntime
import dev.kokako.model.MockDataItem
import dev.kokako.model.MockRequestSpec
import dev.kokako.model.MockResponseSpec
import dev.kokako.model.WorkMode
import io.ktor.server.application.call
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.BasicConstraints
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.GeneralName
import org.bouncycastle.asn1.x509.GeneralNames
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Proxy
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
