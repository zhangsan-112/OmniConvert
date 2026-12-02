package com.omniconvert.app.data.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import com.omniconvert.app.domain.pipeline.ImageByteNormalizer
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.math.max

/**
 * Android bitmap normalizer ensuring WebP/HEIC/EXIF-rotated or oversized images are safely
 * downsampled, oriented, and encoded as JPEG/PNG bytes for OpenPDF without hitting AWT ImageIO paths.
 */
class AndroidImageNormalizer(
    private val maxDimensionPx: Int = 2480,
    private val jpegQuality: Int = 90
) : ImageByteNormalizer {

    override fun normalizeForPdf(rawBytes: ByteArray, mimeType: String?): ByteArray? {
        if (rawBytes.isEmpty()) return null

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val sampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxDimensionPx)
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts)
            ?: return null

        val oriented = applyExifOrientation(rawBytes, decoded)
        return try {
            val out = ByteArrayOutputStream()
            val hasAlpha = oriented.hasAlpha()
            if (hasAlpha) {
                oriented.compress(Bitmap.CompressFormat.PNG, 100, out)
            } else {
                oriented.compress(Bitmap.CompressFormat.JPEG, jpegQuality.coerceIn(40, 100), out)
            }
            out.toByteArray()
        } finally {
            if (oriented !== decoded && !decoded.isRecycled) {
                decoded.recycle()
            }
            if (!oriented.isRecycled) {
                oriented.recycle()
            }
        }
    }

    private fun computeInSampleSize(width: Int, height: Int, maxDim: Int): Int {
        var inSampleSize = 1
        val largest = max(width, height)
        while (largest / inSampleSize > maxDim * 2) {
            inSampleSize *= 2
        }
        return inSampleSize
    }

    private fun applyExifOrientation(rawBytes: ByteArray, bitmap: Bitmap): Bitmap {
        val orientation = runCatching {
            ByteArrayInputStream(rawBytes).use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }
}
