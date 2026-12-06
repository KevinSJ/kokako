package dev.kokako

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.Density
import dev.kokako.engine.KokakoRuntime
import dev.kokako.filter.HostExclusionMatcher
import dev.kokako.model.BandwidthPreset
import dev.kokako.model.FlowAction
import dev.kokako.model.FlowRecord
import dev.kokako.model.FlowRequest
import dev.kokako.model.FlowResponse
import dev.kokako.model.FlowSource
import dev.kokako.model.MockDataItem
import dev.kokako.model.MockLabel
import dev.kokako.model.MockRequestSpec
import dev.kokako.model.MockResponseSpec
import dev.kokako.model.NoticeLevel
import dev.kokako.model.ShortcutAction
import dev.kokako.model.ShortcutBinding
import dev.kokako.model.ThemeMode
import dev.kokako.ui.KokakoApp
import dev.kokako.ui.state.InspectorDetailTab
import dev.kokako.ui.state.NavSection
import dev.kokako.ui.state.SettingsCategory
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID

/**
 * Renders genuine Compose Multiplatform scenes of [KokakoApp] into crisp PNG screenshots
 * for documentation and visual QA verification.
 */
object ScreenshotCapture {
    private val json = Json { encodeDefaults = true }

    @OptIn(ExperimentalComposeUiApi::class)
    fun captureAll(
        outputDir: Path,
        appIcon: ImageBitmap?,
    ) {
        Files.createDirectories(outputDir)
        val tmpHome = Files.createTempDirectory("kokako-showcase-")
        val runtime = KokakoRuntime(homeDir = tmpHome, seedSampleMockData = false)
        runCatching { runtime.start(4272, 9090) }.getOrElse { runtime.start(0, 0) }
        seedRealisticShowcaseData(runtime)

        val controller = KokakoController(runtime, headlessDialogs = true)

        try {
            // 1. Inspector (Dark) showing live traffic + Diff comparison
            controller.selectSection(NavSection.INSPECTOR)
            controller.toggleDiffMode()
            controller.setBandwidth(BandwidthPreset.PRESETS.first { it.templateName == "3G" })
            val diffFlow =
                runtime.flowStore.flows.value
                    .firstOrNull { it.isDiff }
                    ?: runtime.flowStore.flows.value
                        .firstOrNull()
            controller.selectFlow(diffFlow?.id)
            controller.setInspectorDetailTab(InspectorDetailTab.DIFF)
            controller.setJsonPathQuery("$.items[*].title")
            Thread.sleep(150)
            controller.dismissToast()
            renderScene(controller, appIcon, outputDir.resolve("screenshot-inspector.png"))

            // 2. Data Manager (Dark)
            controller.selectSection(NavSection.DATA_MANAGER)
            val sampleItem = runtime.dataManager.getAllNodes().firstOrNull { !it.isGroup }
            if (sampleItem != null) controller.selectNode(sampleItem.id)
            Thread.sleep(100)
            controller.dismissToast()
            renderScene(controller, appIcon, outputDir.resolve("screenshot-datamanager.png"))

            // 3. Extensions Studio + Notice Center Drawer (Dark)
            controller.selectSection(NavSection.EXTENSIONS)
            controller.toggleNoticeDrawer(true)
            Thread.sleep(100)
            controller.dismissToast()
            renderScene(controller, appIcon, outputDir.resolve("screenshot-extensions.png"))
            controller.toggleNoticeDrawer(false)

            // 4. Settings -> Host Exclusion Manager (Dark)
            controller.selectSection(NavSection.SETTINGS)
            controller.selectSettingsCategory(SettingsCategory.EXCLUSIONS)
            Thread.sleep(100)
            controller.dismissToast()
            renderScene(controller, appIcon, outputDir.resolve("screenshot-settings.png"))

            // 5. Light Theme Inspector
            runtime.configManager.update { it.copy(themeMode = ThemeMode.LIGHT) }
            controller.selectSection(NavSection.INSPECTOR)
            controller.setInspectorDetailTab(InspectorDetailTab.RESP_BODY)
            Thread.sleep(150)
            controller.dismissToast()
            renderScene(controller, appIcon, outputDir.resolve("screenshot-light.png"))

            // 6. Welcome / Introduction Screen (Dark)
            runtime.configManager.update { it.copy(themeMode = ThemeMode.DARK) }
            controller.selectSection(NavSection.WELCOME)
            Thread.sleep(150)
            controller.dismissToast()
            renderScene(controller, appIcon, outputDir.resolve("screenshot-welcome.png"))

            // 7. Settings -> Keyboard Shortcuts (Dark) with realistic custom binding
            val isMac = controller.uiState.value.isMacOs
            controller.applyRecordedShortcut(
                ShortcutAction.TOGGLE_DIFF_MODE,
                ShortcutBinding(key = "D", ctrl = !isMac, meta = isMac, shift = true),
            )
            controller.selectSection(NavSection.SETTINGS)
            controller.selectSettingsCategory(SettingsCategory.SHORTCUTS)
            Thread.sleep(120)
            controller.dismissToast()
            renderScene(controller, appIcon, outputDir.resolve("screenshot-shortcuts.png"))
        } finally {
            controller.shutdown()
            runtime.shutdown()
            tmpHome.toFile().deleteRecursively()
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    private fun renderScene(
        controller: KokakoController,
        appIcon: ImageBitmap?,
        outFile: Path,
    ) {
        val scene =
            ImageComposeScene(
                width = 1800,
                height = 1125,
                density = Density(1.25f),
            ) {
                KokakoApp(
                    state = controller.uiState.value,
                    actions = controller,
                    appIcon = appIcon,
                )
            }
        try {
            // Pump initial layout & launched-effect frames
            val frameNanos = 16_666_666L
            scene.render(0L)
            scene.render(frameNanos)
            val surface = scene.render(frameNanos * 2)
            val data =
                surface.encodeToData(EncodedImageFormat.PNG)
                    ?: error("Failed to encode PNG for $outFile")
            Files.write(outFile, data.bytes)
        } finally {
            scene.close()
        }
    }

    private fun seedRealisticShowcaseData(runtime: KokakoRuntime) {
        val now = System.currentTimeMillis() / 1000.0

        // Mock groups
        val checkoutGroup =
            runtime.dataManager.addGroup(
                name = "Checkout Release v4.2",
                labels = listOf(MockLabel("Checkout", "#10B981"), MockLabel("Smoke", "#F59E0B")),
            )
        val baseGroup =
            runtime.dataManager.addGroup(
                name = "Auth & Session Base",
                labels = listOf(MockLabel("Auth", "#6366F1")),
            )
        runtime.dataManager.updateGroup(checkoutGroup.id, superId = baseGroup.id)

        val feedItem =
            MockDataItem(
                id = UUID.randomUUID().toString(),
                name = "GET /api/v2/catalog/featured",
                rule =
                    buildJsonObject {
                        put("request.url", JsonPrimitive("/api/v2/catalog/featured"))
                        put("request.method", JsonPrimitive("^GET$"))
                    },
                request = MockRequestSpec("https://api.shopstream.dev/api/v2/catalog/featured", "GET"),
                response =
                    MockResponseSpec(
                        code = 200,
                        headers = mapOf("Content-Type" to "application/json", "X-Env" to "mock-sandbox"),
                        data =
                            """
                            {
                              "status": "ok",
                              "experiment": "checkout_redesign_v2",
                              "items": [
                                { "id": "sku-901", "title": "Studio Noise-Cancelling Headphones", "priceCents": 18900, "inStock": true },
                                { "id": "sku-902", "title": "Mechanical Keyboard 75%", "priceCents": 14500, "inStock": true }
                              ],
                              "banner": "FREE_EXPRESS_SHIPPING"
                            }
                            """.trimIndent(),
                    ),
            )
        runtime.dataManager.addData(checkoutGroup.id, feedItem)
        runtime.dataManager.addData(
            checkoutGroup.id,
            MockDataItem(
                id = UUID.randomUUID().toString(),
                name = "POST /api/v2/cart/estimate",
                rule =
                    buildJsonObject {
                        put("request.url", JsonPrimitive("/api/v2/cart/estimate"))
                        put("request.method", JsonPrimitive("^POST$"))
                    },
                request =
                    MockRequestSpec(
                        "https://api.shopstream.dev/api/v2/cart/estimate",
                        "POST",
                        data = """{"currency":"USD","coupon":"KOKAKO10"}""",
                    ),
                response =
                    MockResponseSpec(
                        code = 200,
                        headers = mapOf("Content-Type" to "application/json"),
                        data = """{"subtotalCents":33400,"discountCents":3340,"totalCents":30060,"currency":"USD"}""",
                    ),
            ),
        )
        runtime.dataManager.addData(
            baseGroup.id,
            MockDataItem(
                id = UUID.randomUUID().toString(),
                name = "POST /api/v1/auth/refresh",
                rule = buildJsonObject { put("request.url", JsonPrimitive("/api/v1/auth/refresh")) },
                request = MockRequestSpec("https://auth.shopstream.dev/api/v1/auth/refresh", "POST"),
                response =
                    MockResponseSpec(
                        code = 200,
                        headers = mapOf("Content-Type" to "application/json"),
                        data = """{"accessToken":"kokako_jwt_{{uuid}}","expiresIn":3600}""",
                    ),
            ),
        )
        runtime.dataManager.activate(checkoutGroup.id)

        // Host exclusions
        HostExclusionMatcher.PRESET_APPLE.forEach { runtime.configManager.addExcludeHost(it.pattern, it.note) }
        runtime.configManager.addExcludeHost("pinning.bankvault.io:443", "Certificate-pinned banking SDK")
        runtime.configManager.addExcludeHost("regex:.*\\.telemetry\\.internal$", "Drop internal analytics noise")

        // Realistic captured flows (mock + diff, proxy, kill, error)
        val mockJsonBody = feedItem.response.data
        val realJsonBody =
            """
            {
              "status": "ok",
              "experiment": "checkout_redesign_v1",
              "items": [
                { "id": "sku-901", "title": "Studio Noise-Cancelling Headphones", "priceCents": 19900, "inStock": true },
                { "id": "sku-902", "title": "Mechanical Keyboard 75%", "priceCents": 14500, "inStock": false }
              ],
              "banner": "STANDARD_SHIPPING"
            }
            """.trimIndent()

        val flows =
            listOf(
                FlowRecord(
                    id = UUID.randomUUID().toString(),
                    size = mockJsonBody.length.toLong(),
                    durationSeconds = 0.042,
                    startTime = now - 2,
                    clientAddress = "192.168.1.48",
                    source = FlowSource.MOCK,
                    mockGroupId = checkoutGroup.id,
                    mockGroupName = checkoutGroup.name,
                    mockDataId = feedItem.id,
                    mockDataName = feedItem.name,
                    actions =
                        listOf(
                            FlowAction("mock", feedItem.name, "mock", checkoutGroup.id, feedItem.id, checkoutGroup.name),
                            FlowAction("mod-tag", "add_response_header.js", "modifier", detail = "on_response"),
                        ),
                    request =
                        FlowRequest(
                            url = "https://api.shopstream.dev/api/v2/catalog/featured?platform=ios&locale=en_US",
                            scheme = "https",
                            host = "api.shopstream.dev",
                            path = "/api/v2/catalog/featured",
                            params = "platform=ios&locale=en_US",
                            query = mapOf("platform" to "ios", "locale" to "en_US"),
                            method = "GET",
                            headers = mapOf("User-Agent" to "ShopStream/4.2 (iPhone; iOS 18.1)", "Accept" to "application/json"),
                        ),
                    response =
                        FlowResponse(
                            code = 200,
                            reason = "OK",
                            headers =
                                mapOf(
                                    "Content-Type" to "application/json",
                                    "isMocked" to "True",
                                    "X-Kokako-Tag" to "Kokako-Workbench",
                                ),
                            data = mockJsonBody,
                            mock = "mock",
                            size = mockJsonBody.length.toLong(),
                        ),
                    proxyResponse =
                        FlowResponse(
                            code = 200,
                            reason = "OK",
                            headers = mapOf("Content-Type" to "application/json"),
                            data = realJsonBody,
                            mock = "proxy",
                            size = realJsonBody.length.toLong(),
                        ),
                ),
                FlowRecord(
                    id = UUID.randomUUID().toString(),
                    size = 82,
                    durationSeconds = 0.018,
                    startTime = now - 5,
                    clientAddress = "192.168.1.48",
                    source = FlowSource.MOCK,
                    mockGroupId = checkoutGroup.id,
                    mockGroupName = checkoutGroup.name,
                    actions = listOf(FlowAction("mock", "POST /api/v2/cart/estimate", "mock")),
                    request =
                        FlowRequest(
                            url = "https://api.shopstream.dev/api/v2/cart/estimate",
                            scheme = "https",
                            host = "api.shopstream.dev",
                            path = "/api/v2/cart/estimate",
                            method = "POST",
                            data = """{"currency":"USD","coupon":"KOKAKO10","items":["sku-901","sku-902"]}""",
                        ),
                    response =
                        FlowResponse(
                            code = 200,
                            reason = "OK",
                            headers = mapOf("Content-Type" to "application/json", "isMocked" to "True"),
                            data = """{"subtotalCents":33400,"discountCents":3340,"totalCents":30060,"currency":"USD"}""",
                            mock = "mock",
                            size = 82,
                        ),
                ),
                FlowRecord(
                    id = UUID.randomUUID().toString(),
                    size = 412,
                    durationSeconds = 0.134,
                    startTime = now - 9,
                    clientAddress = "192.168.1.48",
                    source = FlowSource.PROXY,
                    request =
                        FlowRequest(
                            url = "https://api.shopstream.dev/api/v2/user/94821/profile",
                            scheme = "https",
                            host = "api.shopstream.dev",
                            path = "/api/v2/user/94821/profile",
                            method = "GET",
                        ),
                    response =
                        FlowResponse(
                            code = 200,
                            reason = "OK",
                            headers = mapOf("Content-Type" to "application/json", "lyrebird" to "proxy"),
                            data = """{"userId":94821,"tier":"PLUS","region":"us-west-2","mfaEnabled":true}""",
                            mock = "proxy",
                            size = 412,
                        ),
                ),
                FlowRecord(
                    id = UUID.randomUUID().toString(),
                    size = 640280,
                    durationSeconds = 0.285,
                    startTime = now - 14,
                    clientAddress = "192.168.1.48",
                    source = FlowSource.PROXY,
                    request =
                        FlowRequest(
                            url = "https://cdn.shopstream.dev/assets/hero-headphones-4k.png",
                            scheme = "https",
                            host = "cdn.shopstream.dev",
                            path = "/assets/hero-headphones-4k.png",
                            method = "GET",
                        ),
                    response =
                        FlowResponse(
                            code = 200,
                            reason = "OK",
                            headers = mapOf("Content-Type" to "image/png"),
                            data = "[Binary image/png: 640280 bytes]",
                            mock = "proxy",
                            isBinary = true,
                            size = 640280,
                        ),
                ),
                FlowRecord(
                    id = UUID.randomUUID().toString(),
                    size = 0,
                    durationSeconds = 0.003,
                    startTime = now - 18,
                    clientAddress = "192.168.1.48",
                    status = "kill",
                    source = FlowSource.KILL,
                    actions = listOf(FlowAction("mod-kill", "block_analytics.js", "modifier", detail = "killFlow")),
                    request =
                        FlowRequest(
                            url = "https://metrics.shopstream.dev/v1/telemetry/collect.gif",
                            scheme = "https",
                            host = "metrics.shopstream.dev",
                            path = "/v1/telemetry/collect.gif",
                            method = "POST",
                        ),
                    response = FlowResponse(code = 0, mock = "kill"),
                ),
                FlowRecord(
                    id = UUID.randomUUID().toString(),
                    size = 96,
                    durationSeconds = 0.091,
                    startTime = now - 25,
                    clientAddress = "192.168.1.48",
                    source = FlowSource.PROXY,
                    request =
                        FlowRequest(
                            url = "https://api.shopstream.dev/api/v2/payments/verify",
                            scheme = "https",
                            host = "api.shopstream.dev",
                            path = "/api/v2/payments/verify",
                            method = "PUT",
                        ),
                    response =
                        FlowResponse(
                            code = 503,
                            reason = "Service Unavailable",
                            headers = mapOf("Content-Type" to "application/json"),
                            data = """{"error":"UPSTREAM_TIMEOUT","retryAfterSec":5}""",
                            mock = "proxy",
                            size = 96,
                        ),
                ),
            )

        flows.asReversed().forEach { flow ->
            runtime.flowStore.add(flow)
            runtime.pluginManager.onFlow(flow)
            runtime.eventBus.emit(
                channel = "flow",
                content = json.encodeToString(flow),
                summary = "${flow.request.method} ${flow.request.url} -> ${flow.response.code} (${flow.source.label})",
                timestamp = flow.startTime,
            )
        }

        // Seed realistic notices
        runtime.noticeCenter.addNotice(
            title = "Oversized Image (625.3 KB)",
            message = "Image exceeded 500 KB threshold:\nURL: https://cdn.shopstream.dev/assets/hero-headphones-4k.png",
            sender = "img_size.js",
            level = NoticeLevel.WARNING,
        )
        runtime.noticeCenter.addNotice(
            title = "Duplicate Request Detected",
            message = "Repeated GET /api/v2/catalog/featured fired twice within 85 ms.",
            sender = "duplicate_requests.js",
            level = NoticeLevel.WARNING,
        )
        runtime.noticeCenter.addNotice(
            title = "Payment Gateway 503",
            message = "Upstream PUT /api/v2/payments/verify returned HTTP 503.",
            sender = "HTTP Monitor",
            level = NoticeLevel.ERROR,
        )
    }
}
