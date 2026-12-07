package dev.kokako

import com.github.luben.zstd.Zstd
import dev.kokako.encoding.ContentCodec
import dev.kokako.proxy.KokakoProxyServer
import java.io.ByteArrayOutputStream
import java.util.zip.DeflaterOutputStream
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PropertyFuzzDesktopTest {
    private val labelChars = "abcdefghijklmnopqrstuvwxyz0123456789-"
    private val fuzzChars = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789.:[]-/%@ \t"

    private fun randomLabel(
        rnd: Random,
        range: IntRange,
    ): String {
        val len = rnd.nextInt(range.first, range.last + 1)
        return buildString(len) {
            repeat(len) { append(labelChars[rnd.nextInt(labelChars.length)]) }
        }
    }

    private fun randomIpv6(rnd: Random): String =
        when (rnd.nextInt(4)) {
            0 -> "::1"
            1 -> "2001:db8::${rnd.nextInt(1, 9999).toString(16)}"
            2 -> "fe80::${rnd.nextInt(1, 9999).toString(16)}:${rnd.nextInt(1, 9999).toString(16)}"
            else -> List(8) { rnd.nextInt(0, 0x10000).toString(16) }.joinToString(":")
        }

    /**
     * Produces a valid RFC 7932 uncompressed Brotli stream for payloads up to 65536 bytes.
     */
    private fun encodeBrotliUncompressed(bytes: ByteArray): ByteArray {
        require(bytes.size <= 65536)
        if (bytes.isEmpty()) {
            // WBITS=16 (0), ISLAST=1 (1), ISLASTEMPTY=1 (1) -> 0b00000110 = 0x06
            return byteArrayOf(0x06)
        }
        val m = bytes.size - 1
        val out = ByteArrayOutputStream(bytes.size + 4)
        out.write((m and 0x0F) shl 4)
        out.write((m ushr 4) and 0xFF)
        out.write(((m ushr 12) and 0x0F) or 0x10)
        out.write(bytes)
        out.write(0x03) // Final empty meta-block: ISLAST=1, ISLASTEMPTY=1
        return out.toByteArray()
    }

    private fun compressDeflate(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        DeflaterOutputStream(out).use { it.write(bytes) }
        return out.toByteArray()
    }

    @Test
    fun parseAuthorityHandlesRandomDomainsIpv4AndIpv6() {
        val rnd = Random(0x5EED_0004L)
        repeat(300) {
            val defaultPort = if (rnd.nextBoolean()) 443 else 80
            val port = rnd.nextInt(1, 65536)

            val domain = "${randomLabel(rnd, 3..10)}.${randomLabel(rnd, 2..6)}.test"
            assertEquals(domain to port, KokakoProxyServer.parseAuthority("$domain:$port", defaultPort))
            assertEquals(domain to defaultPort, KokakoProxyServer.parseAuthority(domain, defaultPort))
            assertEquals(domain to defaultPort, KokakoProxyServer.parseAuthority("$domain:notaport", defaultPort))

            val ipv4 = "${rnd.nextInt(1, 255)}.${rnd.nextInt(0, 256)}.${rnd.nextInt(0, 256)}.${rnd.nextInt(1, 255)}"
            assertEquals(ipv4 to port, KokakoProxyServer.parseAuthority("$ipv4:$port", defaultPort))
            assertEquals(ipv4 to defaultPort, KokakoProxyServer.parseAuthority(ipv4, defaultPort))

            val ipv6 = randomIpv6(rnd)
            assertEquals(ipv6 to port, KokakoProxyServer.parseAuthority("[$ipv6]:$port", defaultPort))
            assertEquals(ipv6 to defaultPort, KokakoProxyServer.parseAuthority("[$ipv6]", defaultPort))
            assertEquals(ipv6 to defaultPort, KokakoProxyServer.parseAuthority("[$ipv6]:abc", defaultPort))
        }
    }

    @Test
    fun parseAuthorityFuzzArbitraryInputsNeverThrows() {
        val rnd = Random(0x5EED_0004L)
        val edgeCases = listOf("", ":", "[]", "[]:", ":::", "[[::1]]:443", "host:", ":443")
        edgeCases.forEach { KokakoProxyServer.parseAuthority(it, 443) }

        repeat(500) {
            val len = rnd.nextInt(0, 64)
            val raw =
                buildString(len) {
                    repeat(len) { append(fuzzChars[rnd.nextInt(fuzzChars.length)]) }
                }
            val (host, port) = KokakoProxyServer.parseAuthority(raw, 443)
            assertTrue(port == 443 || port in Int.MIN_VALUE..Int.MAX_VALUE)
            assertTrue(host.length <= raw.length)
        }
    }

    @Test
    fun contentCodecRoundTripsGzipDeflateBrotliAndZstd() {
        val rnd = Random(0x5EED_0005L)
        repeat(50) { iter ->
            val len =
                when (iter) {
                    0 -> 0
                    1 -> 1
                    else -> rnd.nextInt(2, 8192)
                }
            val payload =
                if (iter % 2 == 0) {
                    "kokako-payload-$iter-${"abc123 ".repeat(len / 7 + 1)}".take(len).toByteArray(Charsets.UTF_8)
                } else {
                    ByteArray(len).also { rnd.nextBytes(it) }
                }

            val gz = ContentCodec.compressGzip(payload)
            assertContentEquals(payload, ContentCodec.decompress(gz, "gzip"))
            assertContentEquals(payload, ContentCodec.decompress(gz, " GZIP "))
            assertContentEquals(payload, ContentCodec.decompress(gz, "x-gzip"))

            val deflated = compressDeflate(payload)
            assertContentEquals(payload, ContentCodec.decompress(deflated, "deflate"))

            val zstdCompressed = Zstd.compress(payload)
            assertContentEquals(payload, ContentCodec.decompress(zstdCompressed, "zstd"))

            val brotliCompressed = encodeBrotliUncompressed(payload)
            assertContentEquals(payload, ContentCodec.decompress(brotliCompressed, "br"))
        }
    }

    @Test
    fun contentCodecFuzzGarbageAndTruncatedInputsNeverThrowOrHang() {
        val rnd = Random(0x5EED_0005L)
        val encodings = listOf("gzip", "deflate", "br", "zstd", "identity", "unknown", "", null)
        val validSample = "hello kokako compression fuzz test payload 1234567890".toByteArray(Charsets.UTF_8)
        val validCompressedByEnc =
            mapOf(
                "gzip" to ContentCodec.compressGzip(validSample),
                "deflate" to compressDeflate(validSample),
                "br" to encodeBrotliUncompressed(validSample),
                "zstd" to Zstd.compress(validSample),
            )

        for (enc in encodings) {
            repeat(100) {
                val garbage = ByteArray(rnd.nextInt(0, 512)).also { rnd.nextBytes(it) }
                val res = ContentCodec.decompress(garbage, enc)
                assertTrue(res.isNotEmpty() || garbage.isEmpty())
            }

            val valid = validCompressedByEnc[enc]
            if (valid != null && valid.size > 2) {
                repeat(20) {
                    val truncated = valid.copyOf(rnd.nextInt(1, valid.size))
                    ContentCodec.decompress(truncated, enc)

                    val corrupted = valid.copyOf()
                    val idx = rnd.nextInt(corrupted.size)
                    corrupted[idx] = (corrupted[idx].toInt() xor (1 shl rnd.nextInt(8))).toByte()
                    ContentCodec.decompress(corrupted, enc)
                }
            }
        }

        val contentTypes = listOf(null, "", "application/json", "text/plain", "image/png", "application/octet-stream")
        repeat(100) {
            val sample = ByteArray(rnd.nextInt(0, 1024)).also { rnd.nextBytes(it) }
            ContentCodec.isProbablyText(contentTypes[rnd.nextInt(contentTypes.size)], sample)
        }
    }
}
