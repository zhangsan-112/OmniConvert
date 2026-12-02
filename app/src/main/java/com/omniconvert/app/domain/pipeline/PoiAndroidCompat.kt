package com.omniconvert.app.domain.pipeline

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Configures Apache POI's StAX XML factories to use Aalto XML on Android when present,
 * avoiding Android Dalvik/ART StAX provider lookup crashes while remaining safe in JVM tests.
 */
object PoiAndroidCompat {
    private val configured = AtomicBoolean(false)

    fun ensureConfigured() {
        if (configured.compareAndSet(false, true)) {
            val aaltoAvailable = runCatching {
                Class.forName("com.fasterxml.aalto.stax.InputFactoryImpl")
                true
            }.getOrDefault(false)

            if (aaltoAvailable) {
                System.setProperty(
                    "org.apache.poi.javax.xml.stream.XMLInputFactory",
                    "com.fasterxml.aalto.stax.InputFactoryImpl"
                )
                System.setProperty(
                    "org.apache.poi.javax.xml.stream.XMLOutputFactory",
                    "com.fasterxml.aalto.stax.OutputFactoryImpl"
                )
                System.setProperty(
                    "org.apache.poi.javax.xml.stream.XMLEventFactory",
                    "com.fasterxml.aalto.stax.EventFactoryImpl"
                )
            }
        }
    }
}

/**
 * Pure-JVM image header reader for PNG, JPEG, GIF, and BMP byte arrays so DocumentIR
 * accurately captures original pixel dimensions without requiring android.graphics.Bitmap.
 */
object ImageHeaderInspector {

    data class Dimensions(val widthPx: Int, val heightPx: Int, val mimeType: String?)

    fun inspect(bytes: ByteArray): Dimensions {
        if (bytes.size < 10) return Dimensions(0, 0, null)

        // PNG: 8-byte signature + IHDR chunk (width at offset 16, height at offset 20)
        if (bytes.size >= 24 &&
            bytes[0] == 0x89.toByte() &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() &&
            bytes[3] == 0x47.toByte()
        ) {
            val buf = ByteBuffer.wrap(bytes, 16, 8).order(ByteOrder.BIG_ENDIAN)
            return Dimensions(
                widthPx = buf.int.coerceAtLeast(0),
                heightPx = buf.int.coerceAtLeast(0),
                mimeType = "image/png"
            )
        }

        // GIF: "GIF87a" / "GIF89a"
        if (bytes.size >= 10 &&
            bytes[0] == 'G'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte()
        ) {
            val w = (bytes[6].toInt() and 0xFF) or ((bytes[7].toInt() and 0xFF) shl 8)
            val h = (bytes[8].toInt() and 0xFF) or ((bytes[9].toInt() and 0xFF) shl 8)
            return Dimensions(w, h, "image/gif")
        }

        // BMP: "BM"
        if (bytes.size >= 26 && bytes[0] == 'B'.code.toByte() && bytes[1] == 'M'.code.toByte()) {
            val buf = ByteBuffer.wrap(bytes, 18, 8).order(ByteOrder.LITTLE_ENDIAN)
            val w = kotlin.math.abs(buf.int)
            val h = kotlin.math.abs(buf.int)
            return Dimensions(w, h, "image/bmp")
        }

        // JPEG: scan SOF0..SOF15 markers (0xFF 0xC0..0xCF excluding DHT/DAC)
        if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()) {
            var pos = 2
            while (pos + 9 < bytes.size) {
                while (pos < bytes.size && bytes[pos] != 0xFF.toByte()) {
                    pos++
                }
                while (pos < bytes.size && bytes[pos] == 0xFF.toByte()) {
                    pos++
                }
                if (pos >= bytes.size) break
                val marker = bytes[pos].toInt() and 0xFF
                pos++
                if (marker == 0xD9 || marker == 0xDA) break // EOI or SOS
                if (marker == 0x00 || marker == 0x01 || marker in 0xD0..0xD8) continue

                if (pos + 2 > bytes.size) break
                val segmentLen = ((bytes[pos].toInt() and 0xFF) shl 8) or (bytes[pos + 1].toInt() and 0xFF)
                if (segmentLen < 2 || pos + segmentLen > bytes.size) break

                val isSof = marker in listOf(0xC0, 0xC1, 0xC2, 0xC3, 0xC5, 0xC6, 0xC7, 0xC9, 0xCA, 0xCB, 0xCD, 0xCE, 0xCF)
                if (isSof && pos + 7 < bytes.size) {
                    val h = ((bytes[pos + 3].toInt() and 0xFF) shl 8) or (bytes[pos + 4].toInt() and 0xFF)
                    val w = ((bytes[pos + 5].toInt() and 0xFF) shl 8) or (bytes[pos + 6].toInt() and 0xFF)
                    return Dimensions(w, h, "image/jpeg")
                }
                pos += segmentLen
            }
            return Dimensions(0, 0, "image/jpeg")
        }

        // WebP: "RIFF....WEBP"
        if (bytes.size >= 30 &&
            bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte()
        ) {
            return Dimensions(0, 0, "image/webp")
        }

        return Dimensions(0, 0, null)
    }
}

/**
 * Platform callback to convert/normalize image bytes (e.g., WebP/HEIC/oversized bitmaps)
 * into clean PNG or JPEG bytes compatible with OpenPDF.
 */
fun interface ImageByteNormalizer {
    fun normalizeForPdf(rawBytes: ByteArray, mimeType: String?): ByteArray?
}
