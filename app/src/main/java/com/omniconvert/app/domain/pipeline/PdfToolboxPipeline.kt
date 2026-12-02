package com.omniconvert.app.domain.pipeline

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.omniconvert.app.domain.model.DocBlock
import com.omniconvert.app.domain.model.DocumentIR
import com.omniconvert.app.domain.model.DocumentPageSpec
import com.omniconvert.app.domain.model.TextAlignment
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.roundToInt

/**
 * Complementary local PDF & text utilities inspired by Swati4star/Images-to-PDF:
 * - Text / Markdown → DocumentIR → PDF (using [FontFallbackManager] & [DocxToPdfPipeline])
 * - PDF → PNG Images (via Android [PdfRenderer])
 * - Merge multiple PDFs (via PDFBox-Android [PDFMergerUtility])
 * - Split PDF by page range expression (e.g., `"1-3, 5"`)
 */
class PdfToolboxPipeline(
    private val context: Context? = null,
    private val docxToPdfPipeline: DocxToPdfPipeline = DocxToPdfPipeline()
) {

    fun textToPdf(
        textInputStream: InputStream,
        pageSpec: DocumentPageSpec = DocumentPageSpec.A4,
        pdfOutputStream: OutputStream,
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): Int {
        onProgress(0.2f, "正在解析文本与 Markdown 标题结构…")
        val rawText = textInputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        val lines = rawText.replace("\r\n", "\n").split('\n')

        val blocks = mutableListOf<DocBlock>()
        for (line in lines) {
            val trimmed = line.trimEnd()
            if (trimmed.isBlank()) {
                blocks.add(
                    DocBlock.ParagraphBlock(
                        text = " ",
                        fontSizePt = 10f,
                        lineSpacingMultiplier = 1.35f,
                        spacingAfterPt = 4f
                    )
                )
                continue
            }

            val block = when {
                trimmed.startsWith("# ") -> DocBlock.ParagraphBlock(
                    text = trimmed.removePrefix("# ").trim(),
                    fontSizePt = 20f,
                    isBold = true,
                    lineSpacingMultiplier = 1.35f,
                    spacingBeforePt = 8f,
                    spacingAfterPt = 8f
                )
                trimmed.startsWith("## ") -> DocBlock.ParagraphBlock(
                    text = trimmed.removePrefix("## ").trim(),
                    fontSizePt = 16f,
                    isBold = true,
                    lineSpacingMultiplier = 1.35f,
                    spacingBeforePt = 6f,
                    spacingAfterPt = 6f
                )
                trimmed.startsWith("### ") -> DocBlock.ParagraphBlock(
                    text = trimmed.removePrefix("### ").trim(),
                    fontSizePt = 13.5f,
                    isBold = true,
                    lineSpacingMultiplier = 1.35f,
                    spacingBeforePt = 4f,
                    spacingAfterPt = 5f
                )
                else -> DocBlock.ParagraphBlock(
                    text = trimmed,
                    alignment = TextAlignment.LEFT,
                    fontSizePt = 12f,
                    lineSpacingMultiplier = 1.35f,
                    spacingAfterPt = 5f
                )
            }
            blocks.add(block)
        }

        val ir = DocumentIR(
            pageSpec = pageSpec,
            blocks = blocks,
            sourceFormat = "text"
        )
        onProgress(0.6f, "正在渲染多字体回退 PDF…")
        val pageCount = docxToPdfPipeline.renderIRToPdf(ir, pdfOutputStream) { fraction ->
            onProgress(0.6f + fraction * 0.38f, "正在生成 PDF 页面…")
        }
        onProgress(1f, "文本转 PDF 完成")
        return pageCount
    }

    fun mergePdfs(
        pdfStreams: List<InputStream>,
        outputStream: OutputStream,
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): Int {
        val appContext = requireNotNull(context) { "Android Context is required for PDF merge" }
        PdfToDocxPipeline.ensurePdfBoxInitialized(appContext)
        require(pdfStreams.size >= 2) { "请至少选择两份 PDF 进行合并" }

        onProgress(0.2f, "正在加载待合并的 PDF 文档…")
        val merger = PDFMergerUtility()
        merger.destinationStream = outputStream
        pdfStreams.forEach { merger.addSource(it) }
        onProgress(0.65f, "正在合并文档页面…")
        merger.mergeDocuments(MemoryUsageSetting.setupMixed(16L * 1024L * 1024L))
        onProgress(1f, "PDF 合并完成")
        return pdfStreams.size
    }

    fun splitPdf(
        pdfInputStream: InputStream,
        rangeExpression: String,
        outputStream: OutputStream,
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): Int {
        val appContext = requireNotNull(context) { "Android Context is required for PDF split" }
        PdfToDocxPipeline.ensurePdfBoxInitialized(appContext)

        onProgress(0.2f, "正在读取 PDF 页数与拆分范围…")
        PDDocument.load(pdfInputStream).use { sourceDoc ->
            if (sourceDoc.isEncrypted) {
                throw IllegalStateException("该 PDF 文件受密码保护，无法拆分")
            }
            val totalPages = sourceDoc.numberOfPages
            val selectedPages = parsePageRangeExpression(rangeExpression, totalPages)
            require(selectedPages.isNotEmpty()) {
                "页码范围无效（当前 PDF 共 $totalPages 页，请输入如 1-3, 5）"
            }

            PDDocument().use { targetDoc ->
                selectedPages.forEachIndexed { idx, oneBasedPage ->
                    val page = sourceDoc.getPage(oneBasedPage - 1)
                    targetDoc.importPage(page)
                    onProgress(
                        0.3f + ((idx + 1).toFloat() / selectedPages.size) * 0.6f,
                        "正在提取第 $oneBasedPage 页…"
                    )
                }
                targetDoc.save(outputStream)
            }
            onProgress(1f, "PDF 拆分完成")
            return selectedPages.size
        }
    }

    fun pdfToImages(
        pdfFile: File,
        dpi: Int = 200,
        onPageRendered: (pageNumber: Int, totalPages: Int, pngWriter: (OutputStream) -> Unit) -> Unit,
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): Int {
        val pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
        pfd.use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                val total = renderer.pageCount.coerceAtLeast(1)
                val scale = (dpi.coerceIn(72, 360) / 72f)
                for (index in 0 until renderer.pageCount) {
                    onProgress((index + 0.3f) / total, "正在渲染第 ${index + 1}/$total 页…")
                    renderer.openPage(index).use { page ->
                        val widthPx = (page.width * scale).roundToInt().coerceIn(100, 4096)
                        val heightPx = (page.height * scale).roundToInt().coerceIn(100, 4096)
                        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
                        try {
                            Canvas(bitmap).drawColor(Color.WHITE)
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            onPageRendered(index + 1, renderer.pageCount) { out ->
                                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                            }
                        } finally {
                            bitmap.recycle()
                        }
                    }
                }
                onProgress(1f, "全部页面已导出为 PNG")
                return renderer.pageCount
            }
        }
    }

    companion object {
        /**
         * Parses 1-based page expressions such as `"1-3, 5, 8-10"` into ordered distinct page indices.
         */
        fun parsePageRangeExpression(expression: String, maxPages: Int): List<Int> {
            if (maxPages <= 0) return emptyList()
            val result = linkedSetOf<Int>()
            val tokens = expression.split(',', '，', ';', ' ')
                .map { it.trim() }
                .filter { it.isNotEmpty() }

            for (token in tokens) {
                if ('-' in token) {
                    val parts = token.split('-')
                    if (parts.size == 2) {
                        val start = parts[0].trim().toIntOrNull()
                        val end = parts[1].trim().toIntOrNull()
                        if (start != null && end != null) {
                            val lo = minOf(start, end).coerceIn(1, maxPages)
                            val hi = maxOf(start, end).coerceIn(1, maxPages)
                            for (p in lo..hi) {
                                result.add(p)
                            }
                        }
                    }
                } else {
                    val single = token.toIntOrNull()
                    if (single != null && single in 1..maxPages) {
                        result.add(single)
                    }
                }
            }
            return result.toList()
        }
    }
}
