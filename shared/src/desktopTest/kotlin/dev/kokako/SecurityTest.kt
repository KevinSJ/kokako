package dev.kokako

import dev.kokako.ca.CertificateAuthority
import dev.kokako.dm.DataManager
import dev.kokako.dm.SnapshotArchiver
import dev.kokako.dm.SnapshotManifest
import dev.kokako.engine.KokakoRuntime
import dev.kokako.extension.ExtensionEngine
import dev.kokako.extension.HookPhase
import dev.kokako.model.FlowRecord
import dev.kokako.model.FlowRequest
import dev.kokako.model.MockDataItem
import dev.kokako.model.MockNode
import dev.kokako.model.MockResponseSpec
import dev.kokako.store.NoticeCenter
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Ignore
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.attribute.PosixFileAttributeView
import java.nio.file.attribute.PosixFilePermission
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

class SecurityTest {
    private val json = Json { encodeDefaults = true }

    @Ignore("Known gap: KokakoApiServer CORS uses anyHost(), allowing arbitrary cross-origin API requests")
    @Test
    fun crossOriginApiRequestShouldNotAllowArbitraryOrigin() {
        val tmp = Files.createTempDirectory("kokako-sec-cors-")
        val runtime = KokakoRuntime(homeDir = tmp, seedSampleMockData = false)
        val client = OkHttpClient()
        try {
            val (_, apiPort) = runtime.start(proxyPortOverride = 0, mockPortOverride = 0)
            val evilOrigin = "https://evil.example"

            val getReq =
                Request
                    .Builder()
                    .url("http://127.0.0.1:$apiPort/api/status")
                    .header("Origin", evilOrigin)
                    .build()
            client.newCall(getReq).execute().use { resp ->
                val allowOrigin = resp.header("Access-Control-Allow-Origin")
                assertFalse(
                    allowOrigin == "*" || allowOrigin == evilOrigin,
                    "Unexpected permissive CORS header on GET /api/status: $allowOrigin",
                )
            }

            val preflightReq =
                Request
                    .Builder()
                    .url("http://127.0.0.1:$apiPort/api/conf")
                    .method("OPTIONS", null)
                    .header("Origin", evilOrigin)
                    .header("Access-Control-Request-Method", "PUT")
                    .build()
            client.newCall(preflightReq).execute().use { resp ->
                val allowOrigin = resp.header("Access-Control-Allow-Origin")
                assertFalse(
                    allowOrigin == "*" || allowOrigin == evilOrigin,
                    "Unexpected permissive CORS preflight header on OPTIONS /api/conf: $allowOrigin",
                )
            }
        } finally {
            try {
                client.dispatcher.executorService.shutdown()
            } catch (_: Throwable) {
            }
            runtime.shutdown()
            tmp.toFile().deleteRecursively()
        }
    }

    @Ignore("Known gap: CertificateAuthority writes kokako-ca.key without restricting POSIX permissions to 0600")
    @Test
    fun caPrivateKeyShouldHaveOwnerOnly0600Permissions() {
        val tmp = Files.createTempDirectory("kokako-sec-ca-")
        try {
            val ca = CertificateAuthority(tmp)
            assertTrue(Files.exists(ca.pemKeyPath))
            val supportsPosix = Files.getFileStore(ca.pemKeyPath).supportsFileAttributeView(PosixFileAttributeView::class.java)
            if (supportsPosix) {
                val perms = Files.getPosixFilePermissions(ca.pemKeyPath)
                assertEquals(
                    setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
                    perms,
                    "CA private key should have 0600 permissions, actual=$perms",
                )
            }
        } finally {
            tmp.toFile().deleteRecursively()
        }
    }

    @Ignore("Known gap: ExtensionEngine Rhino context lacks ClassShutter sandbox, allowing java.lang.System and Packages access")
    @Test
    fun rhinoScriptShouldNotAccessJavaSystemOrPackages() {
        val tmp = Files.createTempDirectory("kokako-sec-rhino-sandbox-")
        val noticeCenter = NoticeCenter()
        val engine = ExtensionEngine(tmp, noticeCenter)
        try {
            val script =
                """
                onRequest(function(flow) {
                  try {
                    flow.request.headers["X-Leaked-Java"] = String(java.lang.System.getProperty("java.version"));
                  } catch (e) {}
                  try {
                    flow.request.headers["X-Leaked-Pkg"] = String(Packages.java.lang.System.getProperty("user.home"));
                  } catch (e) {}
                });
                """.trimIndent()
            engine.saveScript("malicious_java_access.js", script)

            val flow =
                FlowRecord(
                    id = "f-sandbox",
                    request = FlowRequest(url = "https://api.example.test/data", host = "api.example.test", path = "/data"),
                )
            val result = engine.runFlowHooks(HookPhase.ON_REQUEST, flow)
            assertNull(result.request.headers["X-Leaked-Java"], "Rhino script leaked java.lang.System property")
            assertNull(result.request.headers["X-Leaked-Pkg"], "Rhino script leaked Packages.java.lang.System property")
            val scriptState = engine.scripts.value.firstOrNull { it.id == "malicious_java_access.js" }
            assertNotNull(scriptState)
            assertNotNull(scriptState.lastError, "Expected sandbox denial error for Java reflection access")
        } finally {
            tmp.toFile().deleteRecursively()
        }
    }

    @Ignore("Known gap: ExtensionEngine Rhino context has no instruction-count or execution timeout guard")
    @Test
    fun rhinoInfiniteLoopScriptShouldTimeOut() {
        val tmp = Files.createTempDirectory("kokako-sec-rhino-timeout-")
        val noticeCenter = NoticeCenter()
        val engine = ExtensionEngine(tmp, noticeCenter)
        val executor =
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "rhino-timeout-probe").apply { isDaemon = true }
            }
        try {
            engine.saveScript(
                "infinite_loop.js",
                """
                onRequest(function(flow) {
                  while (true) {}
                });
                """.trimIndent(),
            )
            val flow =
                FlowRecord(
                    id = "f-loop",
                    request = FlowRequest(url = "https://api.example.test/loop", host = "api.example.test", path = "/loop"),
                )
            val future = executor.submit<FlowRecord> { engine.runFlowHooks(HookPhase.ON_REQUEST, flow) }
            try {
                future.get(2, TimeUnit.SECONDS)
            } catch (_: TimeoutException) {
                future.cancel(true)
                fail("Expected infinite-loop Rhino script to abort within 2s")
            }
            val scriptState = engine.scripts.value.firstOrNull { it.id == "infinite_loop.js" }
            assertNotNull(scriptState?.lastError, "Expected timeout error recorded on infinite-loop script")
        } finally {
            executor.shutdownNow()
            tmp.toFile().deleteRecursively()
        }
    }

    @Test
    fun snapshotImportBlocksZipSlipAndPathTraversal() {
        val tmp = Files.createTempDirectory("kokako-sec-zipslip-")
        val mocksDir = tmp.resolve("workspace/mocks")
        val dm = DataManager(mocksDir)
        val maliciousZip = tmp.resolve("malicious.lb")
        try {
            val payload =
                MockDataItem(
                    id = "../../escaped-payload.json",
                    name = "../../evil-item",
                    response = MockResponseSpec(code = 200, data = """{"ok":true}"""),
                )
            val manifest =
                SnapshotManifest(
                    rootGroup =
                        MockNode(
                            id = "evil-group",
                            name = "../../evil-group",
                            type = "group",
                            children =
                                listOf(
                                    MockNode(
                                        id = "../../escaped-payload.json",
                                        name = "../../evil-item",
                                        type = "data",
                                        parentId = "evil-group",
                                    ),
                                ),
                        ),
                )

            ZipOutputStream(Files.newOutputStream(maliciousZip)).use { zos ->
                zos.putNextEntry(ZipEntry("../../escaped-zipslip.txt"))
                zos.write("pwned".toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("data/../../escaped-payload.json"))
                zos.write(json.encodeToString(payload).toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                zos.putNextEntry(ZipEntry(DataManager.PROP_FILE_NAME))
                zos.write(json.encodeToString(manifest).toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }

            val imported = SnapshotArchiver.importSnapshot(dm, maliciousZip, dm.rootNode.value.id).getOrThrow()
            assertEquals(1, imported.children.size)
            val importedChild = imported.children.first()
            assertFalse(importedChild.id.contains("/"))
            assertFalse(importedChild.id.contains(".."))

            val realMocksRoot = mocksDir.toRealPath()
            val realZipPath = maliciousZip.toRealPath()
            Files.walk(tmp).use { paths ->
                val escapedFiles =
                    paths
                        .filter { Files.isRegularFile(it) }
                        .map { it.toRealPath() }
                        .filter { it != realZipPath && !it.startsWith(realMocksRoot) }
                        .toList()
                assertTrue(escapedFiles.isEmpty(), "Found files written outside mocksDir: $escapedFiles")
            }
            assertFalse(Files.exists(tmp.resolve("escaped-zipslip.txt")))
            assertFalse(Files.exists(tmp.resolve("escaped-payload.json")))
        } finally {
            tmp.toFile().deleteRecursively()
        }
    }

    @Test
    fun snapshotImportRejectsTraversalOnlyArchiveWithoutManifest() {
        val tmp = Files.createTempDirectory("kokako-sec-zipnomf-")
        val mocksDir = tmp.resolve("workspace/mocks")
        val dm = DataManager(mocksDir)
        val traversalOnlyZip = tmp.resolve("traversal-only.lb")
        try {
            ZipOutputStream(Files.newOutputStream(traversalOnlyZip)).use { zos ->
                zos.putNextEntry(ZipEntry("../escape.txt"))
                zos.write("escape".toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("data/../../escape"))
                zos.write("{}".toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }

            val result = SnapshotArchiver.importSnapshot(dm, traversalOnlyZip, dm.rootNode.value.id)
            assertTrue(result.isFailure, "Archive missing .lyrebird_prop must fail import")

            val realMocksRoot = mocksDir.toRealPath()
            val realZipPath = traversalOnlyZip.toRealPath()
            Files.walk(tmp).use { paths ->
                val outside =
                    paths
                        .filter { Files.isRegularFile(it) }
                        .map { it.toRealPath() }
                        .filter { it != realZipPath && !it.startsWith(realMocksRoot) }
                        .toList()
                assertTrue(outside.isEmpty(), "Unexpected files created outside mocksDir: $outside")
            }
        } finally {
            tmp.toFile().deleteRecursively()
        }
    }

    @Ignore("Known gap: KokakoProxyServer binds to 0.0.0.0 wildcard instead of 127.0.0.1")
    @Test
    fun proxyServerShouldBindToLoopbackByDefault() {
        val tmp = Files.createTempDirectory("kokako-sec-proxy-bind-")
        val runtime = KokakoRuntime(homeDir = tmp, seedSampleMockData = false)
        try {
            runtime.proxyServer.start(0)
            val addr = (runtime.proxyServer.serverChannel?.localAddress() as? InetSocketAddress)?.address
            assertNotNull(addr)
            assertTrue(
                addr.isLoopbackAddress && !addr.isAnyLocalAddress,
                "Expected proxy to bind to loopback, but bound to ${addr.hostAddress}",
            )
        } finally {
            runtime.shutdown()
            tmp.toFile().deleteRecursively()
        }
    }

    @Ignore("Known gap: KokakoApiServer binds to 0.0.0.0 wildcard instead of 127.0.0.1")
    @Test
    fun apiServerShouldBindToLoopbackByDefault() {
        val tmp = Files.createTempDirectory("kokako-sec-api-bind-")
        val runtime = KokakoRuntime(homeDir = tmp, seedSampleMockData = false)
        try {
            runtime.apiServer.start(0)
            val host =
                runBlocking {
                    runtime.apiServer.server
                        ?.engine
                        ?.resolvedConnectors()
                        ?.firstOrNull()
                        ?.host
                }
            assertTrue(
                host in setOf("127.0.0.1", "::1", "localhost"),
                "Expected API server to bind to loopback, but bound to $host",
            )
        } finally {
            runtime.shutdown()
            tmp.toFile().deleteRecursively()
        }
    }
}
