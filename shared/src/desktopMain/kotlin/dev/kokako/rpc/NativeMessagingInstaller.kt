package dev.kokako.rpc

import dev.kokako.platform.PlatformInfo
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.attribute.PosixFilePermission

data class NativeHostInstallResult(
    val hostName: String,
    val launcherPath: Path,
    val manifestPaths: List<Path>,
    val extensionId: String,
)

/**
 * Installs Chrome/Chromium/Brave/Edge Native Messaging host manifest (`dev.kokako.native_host.json`)
 * and launcher script so the Kokako Companion extension can talk via `chrome.runtime.sendNativeMessage`.
 */
object NativeMessagingInstaller {
    const val HOST_NAME = "dev.kokako.native_host"

    private val prettyJson = Json { prettyPrint = true }

    fun normalizeExtensionId(raw: String): String {
        val clean =
            raw
                .trim()
                .removePrefix("chrome-extension://")
                .removeSuffix("/")
        require(clean.isNotEmpty()) { "Chrome Extension ID must not be empty" }
        require(clean.matches(Regex("[A-Za-z0-9_-]{8,64}"))) {
            "Invalid Chrome Extension ID '$clean'. Copy the ID shown on chrome://extensions or in the Kokako Companion popup."
        }
        return clean
    }

    fun browserNativeHostDirectories(userHome: Path = Paths.get(System.getProperty("user.home"))): List<Path> =
        if (PlatformInfo.isMacOs) {
            val appSupport = userHome.resolve("Library/Application Support")
            listOf(
                appSupport.resolve("Google/Chrome/NativeMessagingHosts"),
                appSupport.resolve("Chromium/NativeMessagingHosts"),
                appSupport.resolve("BraveSoftware/Brave-Browser/NativeMessagingHosts"),
                appSupport.resolve("Microsoft Edge/NativeMessagingHosts"),
            )
        } else {
            val config = userHome.resolve(".config")
            listOf(
                config.resolve("google-chrome/NativeMessagingHosts"),
                config.resolve("chromium/NativeMessagingHosts"),
                config.resolve("BraveSoftware/Brave-Browser/NativeMessagingHosts"),
                config.resolve("microsoft-edge/NativeMessagingHosts"),
            )
        }

    fun install(
        extensionId: String,
        homeDir: Path = PlatformInfo.defaultHomeDir(),
        userHome: Path = Paths.get(System.getProperty("user.home")),
        executablePath: String? = detectCurrentNativeExecutable(),
    ): NativeHostInstallResult {
        val cleanId = normalizeExtensionId(extensionId)
        val nativeDir = homeDir.resolve("native-host")
        Files.createDirectories(nativeDir)

        val bridgePyPath = nativeDir.resolve("kokako_bridge.py")
        Files.writeString(bridgePyPath, EMBEDDED_PYTHON_BRIDGE)
        setExecutablePermissions(bridgePyPath)

        val launcherPath = nativeDir.resolve("kokako-native-host.sh")
        val exeLine =
            if (!executablePath.isNullOrBlank()) {
                val escapedExe = executablePath.replace("\"", "\\\"")
                """
                if [ -x "$escapedExe" ]; then
                  exec "$escapedExe" --native-messaging-host
                fi
                """.trimIndent()
            } else {
                ""
            }

        val launcherScript =
            buildString {
                appendLine("#!/usr/bin/env bash")
                appendLine("set -euo pipefail")
                if (exeLine.isNotEmpty()) {
                    appendLine(exeLine)
                }
                appendLine("exec python3 \"${bridgePyPath.toAbsolutePath()}\"")
            }
        Files.writeString(launcherPath, launcherScript)
        setExecutablePermissions(launcherPath)

        val manifestJson =
            prettyJson.encodeToString(
                buildJsonObject {
                    put("name", HOST_NAME)
                    put("description", "Kokako Native Messaging Host (Chrome Companion RPC Bridge)")
                    put("path", launcherPath.toAbsolutePath().toString())
                    put("type", "stdio")
                    put(
                        "allowed_origins",
                        buildJsonArray {
                            add(kotlinx.serialization.json.JsonPrimitive("chrome-extension://$cleanId/"))
                        },
                    )
                },
            ) + "\n"

        val allDirs = browserNativeHostDirectories(userHome)
        val targetDirs =
            allDirs.filterIndexed { idx, dir ->
                idx < 2 || Files.exists(dir.parent)
            }
        val written = mutableListOf<Path>()
        for (dir in targetDirs) {
            Files.createDirectories(dir)
            val manifestFile = dir.resolve("$HOST_NAME.json")
            Files.writeString(manifestFile, manifestJson)
            written.add(manifestFile)
        }

        return NativeHostInstallResult(
            hostName = HOST_NAME,
            launcherPath = launcherPath,
            manifestPaths = written,
            extensionId = cleanId,
        )
    }

    private fun detectCurrentNativeExecutable(): String? =
        runCatching {
            val cmd =
                ProcessHandle
                    .current()
                    .info()
                    .command()
                    .orElse(null) ?: return null
            val name =
                Paths
                    .get(cmd)
                    .fileName
                    ?.toString()
                    .orEmpty()
            if (name.equals("java", ignoreCase = true) || name.equals("javaw", ignoreCase = true)) {
                null
            } else {
                cmd
            }
        }.getOrNull()

    private fun setExecutablePermissions(path: Path) {
        runCatching {
            val perms =
                setOf(
                    PosixFilePermission.OWNER_READ,
                    PosixFilePermission.OWNER_WRITE,
                    PosixFilePermission.OWNER_EXECUTE,
                    PosixFilePermission.GROUP_READ,
                    PosixFilePermission.GROUP_EXECUTE,
                    PosixFilePermission.OTHERS_READ,
                    PosixFilePermission.OTHERS_EXECUTE,
                )
            Files.setPosixFilePermissions(path, perms)
        }.onFailure {
            path.toFile().setExecutable(true, false)
        }
    }

    private val EMBEDDED_PYTHON_BRIDGE =
        """
        #!/usr/bin/env python3
        import json
        import os
        import struct
        import sys
        import urllib.error
        import urllib.request


        def resolve_rpc_url():
            conf_path = os.path.expanduser("~/.kokako/conf.json")
            port = 9090
            try:
                with open(conf_path, "r", encoding="utf-8") as fh:
                    cfg = json.load(fh)
                    p = int(cfg.get("mockPort") or 9090)
                    if p > 0:
                        port = p
            except Exception:
                pass
            return f"http://127.0.0.1:{port}/api/rpc"


        def read_frame():
            header = sys.stdin.buffer.read(4)
            if not header or len(header) < 4:
                return None
            length = struct.unpack("<I", header)[0]
            if length == 0:
                return None
            payload = sys.stdin.buffer.read(length)
            if len(payload) < length:
                return None
            return payload.decode("utf-8")


        def write_frame(text):
            data = text.encode("utf-8")
            sys.stdout.buffer.write(struct.pack("<I", len(data)))
            sys.stdout.buffer.write(data)
            sys.stdout.buffer.flush()


        def main():
            rpc_url = resolve_rpc_url()
            while True:
                raw = read_frame()
                if raw is None:
                    break
                req_id = None
                try:
                    req_id = json.loads(raw).get("id")
                except Exception:
                    pass
                try:
                    req = urllib.request.Request(
                        rpc_url,
                        data=raw.encode("utf-8"),
                        headers={"Content-Type": "application/json"},
                        method="POST",
                    )
                    with urllib.request.urlopen(req, timeout=10) as resp:
                        write_frame(resp.read().decode("utf-8"))
                except Exception as exc:
                    err_obj = {
                        "jsonrpc": "2.0",
                        "id": req_id,
                        "error": {
                            "code": -32001,
                            "message": f"Kokako desktop app unreachable at {rpc_url}: {exc}",
                        },
                    }
                    write_frame(json.dumps(err_obj))


        if __name__ == "__main__":
            main()
        """.trimIndent() + "\n"
}
