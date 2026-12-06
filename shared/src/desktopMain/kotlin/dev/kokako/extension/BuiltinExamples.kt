package dev.kokako.extension

data class BuiltinExampleSpec(
    val fileName: String,
    val content: String,
    val defaultEnabled: Boolean,
)

object BuiltinExamples {
    val ALL: List<BuiltinExampleSpec> =
        listOf(
            BuiltinExampleSpec(
                fileName = "img_size.js",
                defaultEnabled = true,
                content =
                    """
                    // @title <Example> Image Size Checker
                    // @category Checker
                    // Warns in Notice Center when an image response exceeds 500 KB.

                    const THRESHOLD_KB = 500;

                    onEvent("flow", function(evt) {
                      var flow = evt.flow;
                      if (!flow || !flow.response || !flow.response.headers) return;
                      var ct = String(flow.response.headers["Content-Type"] || flow.response.headers["content-type"] || "");
                      if (ct.indexOf("image") === -1) return;
                      var sizeKb = (flow.size || 0) / 1024.0;
                      if (sizeKb > THRESHOLD_KB) {
                        issue(
                          "Oversized Image (" + sizeKb.toFixed(1) + " KB)",
                          "Image exceeded " + THRESHOLD_KB + " KB threshold:\nURL: " + flow.request.url + "\nActual: " + sizeKb.toFixed(1) + " KB",
                          "WARNING",
                          flow.id
                        );
                      }
                    });
                    """.trimIndent(),
            ),
            BuiltinExampleSpec(
                fileName = "duplicate_requests.js",
                defaultEnabled = true,
                content =
                    """
                    // @title <Example> Duplicate Request Detector
                    // @category Checker
                    // Alerts when identical method + URL requests fire within 250ms.

                    var lastSeen = {};
                    var THRESHOLD_MS = 250;

                    onEvent("flow", function(evt) {
                      var flow = evt.flow;
                      if (!flow || !flow.request) return;
                      var key = flow.request.method + " " + flow.request.url;
                      var now = Date.now();
                      if (lastSeen[key] && (now - lastSeen[key]) < THRESHOLD_MS) {
                        issue(
                          "Duplicate Request Detected",
                          "Repeated call within " + (now - lastSeen[key]) + " ms:\n" + key,
                          "WARNING",
                          flow.id
                        );
                      }
                      lastSeen[key] = now;
                    });
                    """.trimIndent(),
            ),
            BuiltinExampleSpec(
                fileName = "add_request_param.js",
                defaultEnabled = false,
                content =
                    """
                    // @title <Example> Add Query Param to Request
                    // @category Modifier
                    // Appends `&kokako_trace=1` to matching requests before forwarding.

                    onRequest({ "request.url": "api/" }, function(flow) {
                      if (flow.request.url.indexOf("kokako_trace=") !== -1) return;
                      flow.request.url += (flow.request.url.indexOf("?") === -1 ? "?" : "&") + "kokako_trace=1";
                      log("Injected kokako_trace=1 on " + flow.request.url);
                    });
                    """.trimIndent(),
            ),
            BuiltinExampleSpec(
                fileName = "add_response_header.js",
                defaultEnabled = true,
                content =
                    """
                    // @title <Example> Tag Response Headers
                    // @category Modifier
                    // Adds X-Kokako-Tag header on intercepted API responses.

                    onResponse({ "request.url": ".*" }, function(flow) {
                      flow.response.headers["X-Kokako-Tag"] = "Kokako-Workbench";
                    });
                    """.trimIndent(),
            ),
            BuiltinExampleSpec(
                fileName = "block_analytics.js",
                defaultEnabled = false,
                content =
                    """
                    // @title <Example> Kill Telemetry / Analytics Beacons
                    // @category Modifier
                    // Drops noisy tracking requests using killFlow(flow) (Lyrebird kill parity).

                    onRequest({ "request.url": "(telemetry|beacon|collect\\.gif)" }, function(flow) {
                      log("Killed telemetry beacon: " + flow.request.url);
                      killFlow(flow);
                    });
                    """.trimIndent(),
            ),
        )
}
