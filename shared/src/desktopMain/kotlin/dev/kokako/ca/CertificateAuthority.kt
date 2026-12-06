package dev.kokako.ca

import io.netty.handler.ssl.SslContext
import io.netty.handler.ssl.SslContextBuilder
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.BasicConstraints
import org.bouncycastle.asn1.x509.ExtendedKeyUsage
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.GeneralName
import org.bouncycastle.asn1.x509.GeneralNames
import org.bouncycastle.asn1.x509.KeyPurposeId
import org.bouncycastle.asn1.x509.KeyUsage
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509ExtensionUtils
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.openssl.PEMKeyPair
import org.bouncycastle.openssl.PEMParser
import org.bouncycastle.openssl.jcajce.JcaPEMKeyConverter
import org.bouncycastle.openssl.jcajce.JcaPEMWriter
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.StringReader
import java.io.StringWriter
import java.math.BigInteger
import java.net.InetAddress
import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Security
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Collections
import java.util.Date
import java.util.LinkedHashMap

/**
 * Self-contained BouncyCastle X.509 Certificate Authority for HTTPS MITM interception.
 * Eliminates any external `mitmproxy` dependency while maintaining `mitm.it` / `kokako.ca` onboarding.
 */
class CertificateAuthority(
    val caDir: Path,
) {
    companion object {
        init {
            if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
                Security.addProvider(BouncyCastleProvider())
            }
        }
    }

    val pemCertPath: Path = caDir.resolve("kokako-ca.crt")
    val pemKeyPath: Path = caDir.resolve("kokako-ca.key")
    val derCertPath: Path = caDir.resolve("kokako-ca.der")

    private val random = SecureRandom()
    private val leafCache: MutableMap<String, SslContext> =
        Collections.synchronizedMap(
            object : LinkedHashMap<String, SslContext>(256, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SslContext>?): Boolean = size > 512
            },
        )

    @Volatile
    lateinit var rootCert: X509Certificate
        private set

    @Volatile
    lateinit var rootKeyPair: KeyPair
        private set

    init {
        loadOrGenerateRootCa()
    }

    @Synchronized
    fun loadOrGenerateRootCa() {
        Files.createDirectories(caDir)
        if (Files.exists(pemCertPath) && Files.exists(pemKeyPath)) {
            val loaded =
                runCatching {
                    val cf = CertificateFactory.getInstance("X.509")
                    val cert = Files.newInputStream(pemCertPath).use { cf.generateCertificate(it) as X509Certificate }
                    val pemParser = PEMParser(StringReader(Files.readString(pemKeyPath)))
                    val obj = pemParser.readObject()
                    pemParser.close()
                    val converter = JcaPEMKeyConverter().setProvider("BC")
                    val kp =
                        when (obj) {
                            is PEMKeyPair -> converter.getKeyPair(obj)
                            else -> throw IllegalStateException("Unexpected PEM key object: $obj")
                        }
                    cert to kp
                }.getOrNull()

            if (loaded != null) {
                rootCert = loaded.first
                rootKeyPair = loaded.second
                if (!Files.exists(derCertPath)) {
                    Files.write(derCertPath, rootCert.encoded)
                }
                return
            }
        }
        regenerateRootCa()
    }

    @Synchronized
    fun regenerateRootCa() {
        Files.createDirectories(caDir)
        leafCache.clear()

        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(2048, random)
        val kp = kpg.generateKeyPair()

        val now = System.currentTimeMillis()
        val notBefore = Date(now - 24L * 3600L * 1000L)
        val notAfter = Date(now + 3650L * 24L * 3600L * 1000L)
        val issuer = X500Name("CN=Kokako Proxy CA, O=Kokako Workbench, OU=Mobile Testing, C=US")
        val serial = BigInteger(64, random).abs().max(BigInteger.ONE)

        val builder = JcaX509v3CertificateBuilder(issuer, serial, notBefore, notAfter, issuer, kp.public)
        val extUtils = JcaX509ExtensionUtils()
        builder.addExtension(Extension.basicConstraints, true, BasicConstraints(true))
        builder.addExtension(Extension.keyUsage, true, KeyUsage(KeyUsage.keyCertSign or KeyUsage.cRLSign))
        builder.addExtension(Extension.subjectKeyIdentifier, false, extUtils.createSubjectKeyIdentifier(kp.public))

        val signer = JcaContentSignerBuilder("SHA256WithRSA").setProvider("BC").build(kp.private)
        val cert = JcaX509CertificateConverter().setProvider("BC").getCertificate(builder.build(signer))

        Files.writeString(pemCertPath, toPem(cert))
        Files.writeString(pemKeyPath, toPem(kp.private))
        Files.write(derCertPath, cert.encoded)

        rootCert = cert
        rootKeyPair = kp
    }

    fun getSslContextForHost(host: String): SslContext {
        val normalized =
            host
                .trim()
                .lowercase()
                .removePrefix("[")
                .removeSuffix("]")
        leafCache[normalized]?.let { return it }

        val (leafCert, leafPrivateKey) = issueLeafCertificate(normalized)
        val ctx =
            SslContextBuilder
                .forServer(leafPrivateKey, leafCert, rootCert)
                .protocols("TLSv1.3", "TLSv1.2")
                .build()
        leafCache[normalized] = ctx
        return ctx
    }

    private fun issueLeafCertificate(host: String): Pair<X509Certificate, PrivateKey> {
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(2048, random)
        val leafKp = kpg.generateKeyPair()

        val now = System.currentTimeMillis()
        val notBefore = Date(now - 24L * 3600L * 1000L)
        val notAfter = Date(now + 395L * 24L * 3600L * 1000L)
        val issuer = X500Name.getInstance(rootCert.subjectX500Principal.encoded)
        val subject = X500Name("CN=$host, O=Kokako Proxied Host")
        val serial = BigInteger(64, random).abs().max(BigInteger.ONE)

        val builder = JcaX509v3CertificateBuilder(issuer, serial, notBefore, notAfter, subject, leafKp.public)
        val extUtils = JcaX509ExtensionUtils()
        builder.addExtension(Extension.basicConstraints, true, BasicConstraints(false))
        builder.addExtension(Extension.keyUsage, true, KeyUsage(KeyUsage.digitalSignature or KeyUsage.keyEncipherment))
        builder.addExtension(
            Extension.extendedKeyUsage,
            false,
            ExtendedKeyUsage(arrayOf(KeyPurposeId.id_kp_serverAuth)),
        )
        builder.addExtension(Extension.authorityKeyIdentifier, false, extUtils.createAuthorityKeyIdentifier(rootCert.publicKey))
        builder.addExtension(Extension.subjectKeyIdentifier, false, extUtils.createSubjectKeyIdentifier(leafKp.public))

        val generalName =
            if (isIpAddressLiteral(host)) {
                GeneralName(GeneralName.iPAddress, host)
            } else {
                GeneralName(GeneralName.dNSName, host)
            }
        builder.addExtension(Extension.subjectAlternativeName, false, GeneralNames(generalName))

        val signer = JcaContentSignerBuilder("SHA256WithRSA").setProvider("BC").build(rootKeyPair.private)
        val leafCert = JcaX509CertificateConverter().setProvider("BC").getCertificate(builder.build(signer))
        return leafCert to leafKp.private
    }

    private fun isIpAddressLiteral(host: String): Boolean {
        if (host.contains(":")) return true
        val parts = host.split('.')
        return parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 } &&
            runCatching { InetAddress.getByName(host) }.isSuccess
    }

    fun exportPemBytes(): ByteArray = toPem(rootCert).toByteArray(Charsets.UTF_8)

    fun exportDerBytes(): ByteArray = rootCert.encoded

    fun sha256Fingerprint(): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(rootCert.encoded)
        return digest.joinToString(":") { "%02X".format(it) }
    }

    private fun toPem(obj: Any): String {
        val sw = StringWriter()
        JcaPEMWriter(sw).use { it.writeObject(obj) }
        return sw.toString()
    }
}
