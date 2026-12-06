package dev.kokako

import dev.kokako.extension.ExtensionEngine
import dev.kokako.extension.HookPhase
import dev.kokako.model.EventRecord
import dev.kokako.model.FlowRecord
import dev.kokako.model.FlowRequest
import dev.kokako.model.FlowResponse
import dev.kokako.store.NoticeCenter
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ExtensionEngineTest {
    @Test
    fun jsModifiersCheckersAndKillFlowExecuteCleanly() {
        val dir = Files.createTempDirectory("kokako-ext-test-")
        val noticeCenter = NoticeCenter()
        val engine = ExtensionEngine(dir, noticeCenter)

        try {
            // Enable add_request_param.js and block_analytics.js
            engine.toggleScript("add_request_param.js", enabled = true)
            engine.toggleScript("block_analytics.js", enabled = true)

            val apiFlow =
                FlowRecord(
                    id = "f-api",
                    request =
                        FlowRequest(
                            url = "https://shop.demo.dev/api/feed",
                            host = "shop.demo.dev",
                            path = "/api/feed",
                            method = "GET",
                        ),
                    response =
                        FlowResponse(
                            code = 200,
                            headers = mapOf("Content-Type" to "image/png"),
                            data = "ok",
                        ),
                    size = 650_000L,
                )

            val afterReq = engine.runFlowHooks(HookPhase.ON_REQUEST, apiFlow)
            assertTrue(afterReq.request.url.contains("kokako_trace=1"))

            val afterResp = engine.runFlowHooks(HookPhase.ON_RESPONSE, afterReq)
            assertEquals("Kokako-Workbench", afterResp.response.headers["X-Kokako-Tag"])

            // Event checker img_size.js should raise a notice on >500KB image
            engine.dispatchEvent(
                EventRecord(eventId = "e1", channel = "flow", content = "{}", timestamp = 1.0),
                flow = afterResp,
            )
            assertTrue(noticeCenter.notices.value.any { it.title.contains("Oversized Image") })

            // Kill telemetry flow via block_analytics.js
            val beaconFlow =
                FlowRecord(
                    id = "f-beacon",
                    request = FlowRequest(url = "https://logs.demo.dev/collect.gif", host = "logs.demo.dev", path = "/collect.gif"),
                )
            val killed = engine.runFlowHooks(HookPhase.ON_REQUEST, beaconFlow)
            assertTrue(killed.isKilled)
            assertEquals("kill", killed.status)
        } finally {
            dir.toFile().deleteRecursively()
        }
    }
}
