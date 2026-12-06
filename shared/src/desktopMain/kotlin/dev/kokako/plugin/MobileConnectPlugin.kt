package dev.kokako.plugin

import dev.kokako.ca.CertificateAuthority
import dev.kokako.ca.QrCodeRenderer
import dev.kokako.ca.QrMatrix

class MobileConnectPlugin(
    private val ca: CertificateAuthority,
) : KokakoPlugin {
    override val id: String = "builtin.mobile-connect"
    override val name: String = "Mobile Connect & Cert Portal"
    override val version: String = "0.1.0"
    override val description: String = "QR onboarding and CA installation portal for iOS, Android, macOS, and Linux devices"

    fun certPortalUrl(
        ip: String,
        proxyPort: Int,
    ): String = "http://$ip:$proxyPort/ca.crt"

    fun directMockBaseUrl(
        ip: String,
        mockPort: Int,
    ): String = "http://$ip:$mockPort/mock/"

    fun buildQrMatrix(
        ip: String,
        proxyPort: Int,
    ): QrMatrix = QrCodeRenderer.encodeMatrix(certPortalUrl(ip, proxyPort))

    fun fingerprint(): String = ca.sha256Fingerprint()

    override fun statusBarText(): String = "CA Ready"
}
