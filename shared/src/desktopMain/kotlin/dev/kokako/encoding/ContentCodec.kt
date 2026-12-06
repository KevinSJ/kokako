package dev.kokako.encoding

import com.github.luben.zstd.Zstd
import org.brotli.dec.BrotliInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.InflaterInputStream

object ContentCodec {
    fun decompress(
        bytes: ByteArray,
        contentEncoding: String?,
    ): ByteArray {
        if (bytes.isEmpty() || contentEncoding.isNullOrBlank()) return bytes
        val enc = contentEncoding.lowercase().trim()
        return runCatching {
            when {
                enc.contains("gzip") -> GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }
                enc.contains("deflate") -> InflaterInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }
                enc.contains("br") -> BrotliInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }
                enc.contains("zstd") -> Zstd.decompress(bytes, maxOf(bytes.size * 10, 1024 * 1024))
                else -> bytes
            }
        }.getOrDefault(bytes)
    }

    fun compressGzip(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(bytes) }
        return out.toByteArray()
    }

    fun isProbablyText(
        contentType: String?,
        bytes: ByteArray,
    ): Boolean {
        val ct = contentType?.lowercase().orEmpty()
        if (ct.contains("json") || ct.contains("text") || ct.contains("xml") ||
            ct.contains("javascript") || ct.contains("x-www-form-urlencoded") || ct.contains("svg")
        ) {
            return true
        }
        if (ct.startsWith("image/") || ct.startsWith("video/") || ct.startsWith("audio/") ||
            ct.contains("octet-stream") || ct.contains("protobuf") || ct.contains("pdf")
        ) {
            return false
        }
        if (bytes.isEmpty()) return true
        val sampleSize = minOf(bytes.size, 512)
        var nonPrintable = 0
        for (i in 0 until sampleSize) {
            val b = bytes[i].toInt() and 0xFF
            if (b == 0) return false
            if (b < 0x09 || (b in 0x0E..0x1F)) nonPrintable++
        }
        return nonPrintable.toDouble() / sampleSize < 0.05
    }
}
