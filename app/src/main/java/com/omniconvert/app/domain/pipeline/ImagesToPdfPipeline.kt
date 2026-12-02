package com.omniconvert.app.domain.pipeline

import com.lowagie.text.Document
import com.lowagie.text.Image
import com.lowagie.text.Rectangle
import com.lowagie.text.pdf.PdfWriter
import com.omniconvert.app.domain.model.DocumentPageSpec
import com.omniconvert.app.domain.model.ImageScaleMode
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.min

/**
 * Multi-image → PDF conversion engine inspired by Swati4star/Images-to-PDF.
 */
class ImagesToPdfPipeline(
    private val imageNormalizer: ImageByteNormalizer? = null
) {

    data class Options(
        val pageSpec: DocumentPageSpec = DocumentPageSpec.A4,
        val scaleMode: ImageScaleMode = ImageScaleMode.FIT_MARGIN
    )

    data class ConversionReport(
        val pageCount: Int
    )

    fun convert(
        imageStreams: List<Pair<String?, InputStream>>,
        pdfOutputStream: OutputStream,
        options: Options = Options(),
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): ConversionReport {
        require(imageStreams.isNotEmpty()) { "请至少选择一张图片" }

        val spec = options.pageSpec
        val pdfDoc = Document(
            Rectangle(spec.widthPt, spec.heightPt),
            spec.marginLeftPt,
            spec.marginRightPt,
            spec.marginTopPt,
            spec.marginBottomPt
        )
        PdfWriter.getInstance(pdfDoc, pdfOutputStream)
        pdfDoc.open()

        var pagesWritten = 0
        try {
            val total = imageStreams.size
            imageStreams.forEachIndexed { index, (mime, stream) ->
                onProgress((index + 0.3f) / total, "正在处理第 ${index + 1}/$total 张图片…")
                val rawBytes = stream.use { it.readBytes() }
                if (rawBytes.isEmpty()) return@forEachIndexed

                val normalized = imageNormalizer?.normalizeForPdf(rawBytes, mime) ?: rawBytes
                val image = runCatching { Image.getInstance(normalized) }.getOrNull()
                    ?: return@forEachIndexed

                if (pagesWritten > 0) {
                    pdfDoc.newPage()
                }

                val targetW = spec.usableWidthPt
                val targetH = spec.usableHeightPt
                val origW = image.plainWidth.coerceAtLeast(1f)
                val origH = image.plainHeight.coerceAtLeast(1f)

                val scale = when (options.scaleMode) {
                    ImageScaleMode.FIT_MARGIN -> min(targetW / origW, targetH / origH)
                    ImageScaleMode.FILL_WIDTH -> {
                        val widthScale = targetW / origW
                        if (origH * widthScale <= targetH) widthScale else min(widthScale, targetH / origH)
                    }
                }

                val drawW = origW * scale
                val drawH = origH * scale
                image.scaleAbsolute(drawW, drawH)

                val xPos = spec.marginLeftPt + (targetW - drawW) / 2f
                val yPos = spec.marginBottomPt + (targetH - drawH) / 2f
                image.setAbsolutePosition(xPos, yPos)

                pdfDoc.add(image)
                pagesWritten++
                onProgress((index + 1f) / total, "已合成第 $pagesWritten 页…")
            }

            if (pagesWritten == 0) {
                throw IllegalStateException("所选图片均无法解码为有效图像")
            }
        } finally {
            if (pdfDoc.isOpen) {
                pdfDoc.close()
            }
        }

        onProgress(1f, "PDF 合成完成")
        return ConversionReport(pageCount = pagesWritten)
    }
}
