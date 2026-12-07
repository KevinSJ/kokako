package dev.kokako.ui.components

import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Image
import java.util.Base64

actual fun decodeBase64Image(
    base64: String,
    contentType: String?,
): DecodedImage? =
    runCatching {
        val bytes = Base64.getDecoder().decode(base64.trim())
        if (bytes.isEmpty()) return null
        val skiaImage = Image.makeFromEncoded(bytes)
        val bitmap = skiaImage.toComposeImageBitmap()
        DecodedImage(
            bitmap = bitmap,
            width = skiaImage.width,
            height = skiaImage.height,
            byteSize = bytes.size,
            formatLabel = detectImageFormatLabel(bytes, contentType),
        )
    }.getOrNull()

private fun detectImageFormatLabel(
    bytes: ByteArray,
    contentType: String?,
): String {
    if (bytes.size >= 8 &&
        bytes[0] == 0x89.toByte() &&
        bytes[1] == 0x50.toByte() &&
        bytes[2] == 0x4E.toByte() &&
        bytes[3] == 0x47.toByte()
    ) {
        return "PNG"
    }
    if (bytes.size >= 3 &&
        bytes[0] == 0xFF.toByte() &&
        bytes[1] == 0xD8.toByte() &&
        bytes[2] == 0xFF.toByte()
    ) {
        return "JPEG"
    }
    if (bytes.size >= 6 &&
        bytes[0] == 'G'.code.toByte() &&
        bytes[1] == 'I'.code.toByte() &&
        bytes[2] == 'F'.code.toByte()
    ) {
        return "GIF"
    }
    if (bytes.size >= 12 &&
        bytes[0] == 'R'.code.toByte() &&
        bytes[1] == 'I'.code.toByte() &&
        bytes[2] == 'F'.code.toByte() &&
        bytes[3] == 'F'.code.toByte() &&
        bytes[8] == 'W'.code.toByte() &&
        bytes[9] == 'E'.code.toByte() &&
        bytes[10] == 'B'.code.toByte() &&
        bytes[11] == 'P'.code.toByte()
    ) {
        return "WEBP"
    }
    if (bytes.size >= 2 && bytes[0] == 'B'.code.toByte() && bytes[1] == 'M'.code.toByte()) {
        return "BMP"
    }
    val ct =
        contentType
            ?.substringBefore(';')
            ?.trim()
            ?.lowercase()
            .orEmpty()
    return when {
        ct.contains("png") -> "PNG"
        ct.contains("jpeg") || ct.contains("jpg") -> "JPEG"
        ct.contains("gif") -> "GIF"
        ct.contains("webp") -> "WEBP"
        ct.contains("bmp") -> "BMP"
        else -> "IMAGE"
    }
}
