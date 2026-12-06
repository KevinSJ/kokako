package dev.kokako.platform

import java.net.Inet4Address
import java.net.NetworkInterface
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

object PlatformInfo {
    val osName: String = System.getProperty("os.name").orEmpty()
    val isMacOs: Boolean = osName.contains("mac", ignoreCase = true) || osName.contains("darwin", ignoreCase = true)
    val isLinux: Boolean = osName.contains("linux", ignoreCase = true)
    val isWindows: Boolean = osName.contains("win", ignoreCase = true)

    val displayOs: String =
        when {
            isMacOs -> "macOS"
            isLinux -> "Linux"
            isWindows -> "Windows"
            else -> osName.ifBlank { "Desktop" }
        }

    val shortcutModifierLabel: String = if (isMacOs) "⌘" else "Ctrl+"

    fun defaultHomeDir(): Path {
        val home = Paths.get(System.getProperty("user.home"), ".kokako")
        if (!Files.exists(home)) {
            Files.createDirectories(home)
        }
        return home
    }

    fun detectLocalIpv4Addresses(): List<String> {
        val result = linkedSetOf<String>()
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        result += addr.hostAddress
                    }
                }
            }
        }
        if (result.isEmpty()) {
            result += "127.0.0.1"
        } else {
            result += "127.0.0.1"
        }
        return result.toList()
    }

    fun primaryLocalIp(): String = detectLocalIpv4Addresses().firstOrNull() ?: "127.0.0.1"

    fun macOsTrustCommand(certPath: String): String =
        "sudo security add-trusted-cert -d -r trustRoot -k /Library/Keychains/System.keychain \"$certPath\""

    fun linuxTrustCommand(certPath: String): String =
        "sudo cp \"$certPath\" /usr/local/share/ca-certificates/kokako-ca.crt && sudo update-ca-certificates"
}
