package dev.kokako

import com.sun.net.httpserver.HttpServer
import dev.kokako.ca.CertificateAuthority
import dev.kokako.config.ConfigManager
import dev.kokako.dm.DataManager
import dev.kokako.extension.ExtensionEngine
import dev.kokako.plugin.PluginManager
import dev.kokako.proxy.BandwidthThrottler
import dev.kokako.proxy.FlowPipeline
import dev.kokako.proxy.KokakoProxyServer
import dev.kokako.proxy.UpstreamClient
import dev.kokako.store.EventBus
import dev.kokako.store.EventDatabase
import dev.kokako.store.FlowStore
import dev.kokako.store.NoticeCenter
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.InetSocketAddress
import java.net.Proxy
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProxyLoadSoakTest {
    @Test
    fun concurrentProxyLoadBoundedFlowStoreAndHeapGrowth() {
        val shmRoot = Path.of("/dev/shm")
        val tmp =
            if (Files.isDirectory(shmRoot) && Files.isWritable(shmRoot)) {
                Files.createTempDirectory(shmRoot, "kokako-soak-")
            } else {
                Files.createTempDirectory("kokako-soak-")
            }
        val upstreamExecutor = Executors.newFixedThreadPool(8)
        val payloadBytes = """{"ok":true}""".toByteArray(Charsets.UTF_8)
        val upstream =
            HttpServer.create(InetSocketAddress("127.0.0.1", 0), 256).apply {
                createContext("/items/") { exchange ->
                    exchange.requestBody.close()
                    exchange.responseHeaders.add("Content-Type", "application/json")
                    exchange.sendResponseHeaders(200, payloadBytes.size.toLong())
                    exchange.responseBody.use { it.write(payloadBytes) }
                }
                executor = upstreamExecutor
                start()
            }
        val upstreamPort = upstream.address.port

        val maxFlows = 1000
        val configManager = ConfigManager(tmp)
        val ca = CertificateAuthority(tmp.resolve("ca"))
        val eventDb = EventDatabase(tmp.resolve("events.db"))
        val eventBus = EventBus(eventDb)
        val noticeCenter = NoticeCenter()
        val flowStore = FlowStore(maxFlows = maxFlows)
        val dataManager = DataManager(tmp.resolve("mocks"))
        val extensionEngine = ExtensionEngine(tmp.resolve("checkers"), noticeCenter)
        val pluginManager = PluginManager(tmp.resolve("plugins"), ca)
        val throttler = BandwidthThrottler()
        val upstreamClient = UpstreamClient()
        val pipeline =
            FlowPipeline(
                configManager = configManager,
                dataManager = dataManager,
                extensionEngine = extensionEngine,
                pluginManager = pluginManager,
                flowStore = flowStore,
                eventBus = eventBus,
                throttler = throttler,
                upstreamClient = upstreamClient,
            )
        val proxyServer = KokakoProxyServer(configManager, ca, pipeline)

        val workers = 16
        val executor = Executors.newFixedThreadPool(workers)
        val dispatcher =
            Dispatcher().apply {
                maxRequests = 32
                maxRequestsPerHost = 32
            }
        var client: OkHttpClient? = null

        try {
            extensionEngine.scripts.value
                .filter { it.enabled }
                .forEach { extensionEngine.toggleScript(it.id, enabled = false) }

            val proxyPort = proxyServer.start(0)
            val proxyClient =
                OkHttpClient
                    .Builder()
                    .proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", proxyPort)))
                    .dispatcher(dispatcher)
                    .connectionPool(ConnectionPool(32, 30, TimeUnit.SECONDS))
                    .connectTimeout(15, TimeUnit.SECONDS)
                    .readTimeout(30, TimeUnit.SECONDS)
                    .writeTimeout(30, TimeUnit.SECONDS)
                    .build()
            client = proxyClient

            fun runConcurrentBatch(
                startIndex: Int,
                count: Int,
            ) {
                val nextIndex = AtomicInteger(startIndex)
                val endIndex = startIndex + count
                val failures = AtomicInteger(0)
                val firstError = AtomicReference<String?>(null)

                val tasks =
                    List(workers) {
                        Callable {
                            while (true) {
                                val idx = nextIndex.getAndIncrement()
                                if (idx >= endIndex) break
                                val req =
                                    Request
                                        .Builder()
                                        .url("http://127.0.0.1:$upstreamPort/items/$idx")
                                        .build()
                                val outcome =
                                    runCatching {
                                        proxyClient.newCall(req).execute().use { resp ->
                                            val body = resp.body.string()
                                            check(resp.code == 200) { "HTTP ${resp.code} for idx=$idx" }
                                            check(body.contains("\"ok\":true")) { "Unexpected body for idx=$idx: $body" }
                                        }
                                    }
                                if (outcome.isFailure) {
                                    failures.incrementAndGet()
                                    firstError.compareAndSet(null, outcome.exceptionOrNull()?.toString())
                                }
                            }
                        }
                    }

                executor.invokeAll(tasks).forEach { it.get() }
                assertNull(firstError.get(), "Proxy request failures=${failures.get()}, first=${firstError.get()}")
                assertEquals(0, failures.get())
            }

            // Warmup batch so Netty/OkHttp pools & JIT stabilize before measuring heap baseline
            runConcurrentBatch(startIndex = 0, count = 200)
            val jvmRuntime = Runtime.getRuntime()
            System.gc()
            Thread.sleep(50)
            System.gc()
            val baselineHeapBytes = jvmRuntime.totalMemory() - jvmRuntime.freeMemory()

            // Main concurrent soak batch exceeding FlowStore maxFlows (1000)
            runConcurrentBatch(startIndex = 200, count = 2300)

            assertEquals(maxFlows, flowStore.flows.value.size)
            assertTrue(eventBus.recentEvents.value.size <= 300)

            System.gc()
            Thread.sleep(50)
            System.gc()
            val afterHeapBytes = jvmRuntime.totalMemory() - jvmRuntime.freeMemory()
            val heapGrowthBytes = afterHeapBytes - baselineHeapBytes
            assertTrue(
                heapGrowthBytes < 128L * 1024L * 1024L,
                "Unexpected heap growth after 2500 requests: ${heapGrowthBytes / (1024 * 1024)} MB",
            )
        } finally {
            try {
                executor.shutdownNow()
            } catch (_: Throwable) {
            }
            try {
                client?.dispatcher?.executorService?.shutdown()
            } catch (_: Throwable) {
            }
            try {
                client?.connectionPool?.evictAll()
            } catch (_: Throwable) {
            }
            try {
                upstream.stop(0)
            } catch (_: Throwable) {
            }
            try {
                upstreamExecutor.shutdownNow()
            } catch (_: Throwable) {
            }
            try {
                proxyServer.stop()
            } catch (_: Throwable) {
            }
            try {
                eventDb.close()
            } catch (_: Throwable) {
            }
            tmp.toFile().deleteRecursively()
        }
    }
}
