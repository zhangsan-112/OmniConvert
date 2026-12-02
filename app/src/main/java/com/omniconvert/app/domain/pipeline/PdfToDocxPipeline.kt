package com.omniconvert.app.domain.pipeline

import android.content.Context
import com.omniconvert.app.domain.model.DocumentPageSpec
import com.omniconvert.app.domain.model.TextAlignment
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import org.apache.poi.xwpf.usermodel.LineSpacingRule
import org.apache.poi.xwpf.usermodel.ParagraphAlignment
import org.apache.poi.xwpf.usermodel.XWPFDocument
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.util.concurrent.atomic.AtomicBoolean

/**
 * PDF → Smart Paragraph Reassembly → Word (.docx) conversion pipeline.
 *
 * Uses PDFBox-Android (`PDFBoxResourceLoader.init(context)`) with `sortByPosition = true`
 * to extract text ordered by visual coordinates, merges fragmented line wraps into natural
 * paragraphs, filters orphan page numbers, and writes a clean `XWPFDocument`.
 */
class PdfToDocxPipeline(
    private val context: Context? = null
) {

    data class Options(
        val filterOrphanPageNumbers: Boolean = true,
        val smartParagraphReassembly: Boolean = true,
        val defaultFontFamily: String = "Noto Sans CJK SC"
    )

    data class ConversionReport(
        val pageCount: Int,
        val rawLineCount: Int,
        val paragraphCount: Int,
        val filteredPageNumbersCount: Int,
        val mergedLinesCount: Int
    )

    fun convert(
        pdfInputStream: InputStream,
        docxOutputStream: OutputStream,
        options: Options = Options(),
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): ConversionReport {
        val appContext = requireNotNull(context) {
            "Android Context is required to initialize PDFBoxResourceLoader"
        }
        ensurePdfBoxInitialized(appContext)
        PoiAndroidCompat.ensureConfigured()

        onProgress(0.15f, "正在初始化 PDFBox 并解析页面坐标…")
        val extraction = extractVisualLines(pdfInputStream) { fraction ->
            onProgress(0.15f + fraction * 0.45f, "正在按视觉坐标提取文本…")
        }

        onProgress(0.65f, "正在重组自然段并过滤孤立页码…")
        val reassembly = PdfParagraphReassembler.reassemble(
            rawLines = extraction.lines,
            config = PdfParagraphReassembler.Config(
                filterOrphanPageNumbers = options.filterOrphanPageNumbers,
                smartReassembly = options.smartParagraphReassembly
            )
        )

        onProgress(0.82f, "正在写入 Word (.docx) 文档…")
        writeReassembledToDocx(
            paragraphs = reassembly.paragraphs,
            pageWidthPt = extraction.firstPageWidthPt,
            pageHeightPt = extraction.firstPageHeightPt,
            docxOutputStream = docxOutputStream,
            fontFamily = options.defaultFontFamily
        )

        onProgress(1.0f, "转换完成")
        return ConversionReport(
            pageCount = extraction.pageCount,
            rawLineCount = extraction.lines.size,
            paragraphCount = reassembly.paragraphs.size,
            filteredPageNumbersCount = reassembly.filteredPageNumbersCount,
            mergedLinesCount = reassembly.mergedLinesCount
        )
    }

    private data class PdfExtractionOutput(
        val lines: List<ExtractedPdfLine>,
        val pageCount: Int,
        val firstPageWidthPt: Float,
        val firstPageHeightPt: Float
    )

    private fun extractVisualLines(
        pdfInputStream: InputStream,
        onPageProgress: (Float) -> Unit
    ): PdfExtractionOutput {
        PDDocument.load(pdfInputStream, MemoryUsageSetting.setupMixed(16L * 1024L * 1024L)).use { document ->
            if (document.isEncrypted) {
                throw IllegalStateException("该 PDF 文件受密码保护，暂不支持直接转换")
            }

            val totalPages = document.numberOfPages.coerceAtLeast(1)
            val firstMediaBox = document.getPage(0)?.mediaBox
            val firstW = firstMediaBox?.width ?: DocumentPageSpec.A4_WIDTH_PT
            val firstH = firstMediaBox?.height ?: DocumentPageSpec.A4_HEIGHT_PT

            val collectedLines = mutableListOf<ExtractedPdfLine>()

            val stripper = object : PDFTextStripper() {
                private val lineText = StringBuilder()
                private val linePositions = mutableListOf<TextPosition>()
                private var activePageWidth = firstW
                private var activePageHeight = firstH
                private var activePageIndex = 0

                init {
                    sortByPosition = true
                    lineSeparator = "\n"
                    wordSeparator = " "
                    // Prevent false-positive mid-word spaces on CJK/proportional IDENTITY_H fonts
                    spacingTolerance = 0.75f
                    averageCharTolerance = 0.45f
                }

                override fun startPage(page: PDPage) {
                    super.startPage(page)
                    activePageIndex = (currentPageNo - 1).coerceAtLeast(0)
                    val box = page.cropBox ?: page.mediaBox
                    activePageWidth = box?.width ?: DocumentPageSpec.A4_WIDTH_PT
                    activePageHeight = box?.height ?: DocumentPageSpec.A4_HEIGHT_PT
                }

                override fun writeString(text: String?, textPositions: MutableList<TextPosition>?) {
                    if (!text.isNullOrEmpty()) {
                        lineText.append(text)
                    }
                    if (!textPositions.isNullOrEmpty()) {
                        linePositions.addAll(textPositions)
                    }
                }

                override fun writeWordSeparator() {
                    if (lineText.isNotEmpty() && !lineText.endsWith(' ')) {
                        lineText.append(' ')
                    }
                }

                override fun writeLineSeparator() {
                    flushCurrentLine()
                }

                override fun endPage(page: PDPage) {
                    flushCurrentLine()
                    super.endPage(page)
                    onPageProgress((activePageIndex + 1).toFloat() / totalPages.toFloat())
                }

                private fun flushCurrentLine() {
                    val cleanText = reconstructCleanLineText(linePositions, lineText.toString())
                    val content = cleanText.trim()
                    if (content.isNotEmpty() && linePositions.isNotEmpty()) {
                        val nonSpacePositions = linePositions.filter { !it.unicode.isNullOrBlank() }
                        val metricPositions = if (nonSpacePositions.isNotEmpty()) nonSpacePositions else linePositions
                        val minX = metricPositions.minOf { it.xDirAdj }
                        val maxX = metricPositions.maxOf { it.xDirAdj + it.widthDirAdj }
                        val avgY = metricPositions.map { it.yDirAdj }.average().toFloat()
                        val fontSizes = metricPositions.mapNotNull { pos ->
                            pos.fontSizeInPt.takeIf { it in 4f..96f }
                        }
                        val avgFontSize = if (fontSizes.isNotEmpty()) {
                            fontSizes.average().toFloat()
                        } else {
                            12f
                        }
                        val boldRatio = metricPositions.count { pos ->
                            val fontName = pos.font?.name.orEmpty()
                            fontName.contains("Bold", ignoreCase = true) ||
                                fontName.contains("Black", ignoreCase = true) ||
                                fontName.contains("Heavy", ignoreCase = true)
                        }.toFloat() / metricPositions.size.toFloat()

                        collectedLines.add(
                            ExtractedPdfLine(
                                pageIndex = activePageIndex,
                                text = content,
                                minX = minX,
                                maxX = maxX.coerceAtLeast(minX),
                                baselineY = avgY,
                                fontSizePt = avgFontSize,
                                pageWidthPt = activePageWidth,
                                pageHeightPt = activePageHeight,
                                isBoldHint = boldRatio >= 0.6f
                            )
                        )
                    }
                    lineText.setLength(0)
                    linePositions.clear()
                }

                private fun reconstructCleanLineText(
                    positions: List<TextPosition>,
                    fallbackRaw: String
                ): String {
                    if (positions.isEmpty()) return fallbackRaw
                    val nonSpace = positions.filter { !it.unicode.isNullOrBlank() }
                    if (nonSpace.isEmpty()) return fallbackRaw

                    val sortedYs = nonSpace.map { it.yDirAdj }.sorted()
                    val dominantY = sortedYs[sortedYs.size / 2]

                    // Filter out phantom spacing glyphs emitted slightly off-baseline (e.g., OpenPDF spacingAfter)
                    // or overlapping preceding glyph boxes.
                    val sortedByX = positions.sortedWith(
                        compareBy<TextPosition> { it.xDirAdj }.thenBy { it.unicode.isNullOrBlank() }
                    )
                    val filtered = mutableListOf<TextPosition>()
                    var lastNonSpaceEnd = Float.NEGATIVE_INFINITY

                    for (tp in sortedByX) {
                        val uni = tp.unicode ?: continue
                        if (uni.isBlank()) {
                            val offBaseline = kotlin.math.abs(tp.yDirAdj - dominantY) > 1.5f
                            val overlapsPrev = tp.xDirAdj < lastNonSpaceEnd - 0.5f
                            if (!offBaseline && !overlapsPrev) {
                                filtered.add(tp)
                            }
                        } else {
                            filtered.add(tp)
                            lastNonSpaceEnd = maxOf(lastNonSpaceEnd, tp.xDirAdj + tp.widthDirAdj)
                        }
                    }

                    if (filtered.isEmpty()) return fallbackRaw

                    val sb = StringBuilder()
                    var prevEnd = Float.NEGATIVE_INFINITY
                    var prevWasSpace = false

                    for (tp in filtered) {
                        val uni = tp.unicode ?: continue
                        if (uni.isBlank()) {
                            if (sb.isNotEmpty() && !prevWasSpace) {
                                sb.append(' ')
                                prevWasSpace = true
                            }
                            prevEnd = maxOf(prevEnd, tp.xDirAdj + tp.widthDirAdj)
                            continue
                        }

                        if (sb.isNotEmpty() && !prevWasSpace && prevEnd.isFinite()) {
                            val gap = tp.xDirAdj - prevEnd
                            val spaceThreshold = maxOf(
                                tp.widthOfSpace * 0.55f,
                                tp.fontSizeInPt * 0.22f
                            )
                            val prevChar = sb.last()
                            val firstNew = uni.first()
                            val bothCjk = isCjkChar(prevChar) && isCjkChar(firstNew)
                            if (gap > spaceThreshold && (!bothCjk || gap > tp.fontSizeInPt * 0.6f)) {
                                sb.append(' ')
                            }
                        }

                        sb.append(uni)
                        prevWasSpace = false
                        prevEnd = maxOf(prevEnd, tp.xDirAdj + tp.widthDirAdj)
                    }
                    return sb.toString()
                }

                private fun isCjkChar(ch: Char): Boolean {
                    val code = ch.code
                    return code in 0x4E00..0x9FFF ||
                        code in 0x3400..0x4DBF ||
                        code in 0x3000..0x303F ||
                        code in 0xFF00..0xFFEF
                }
            }

            stripper.getText(document)

            return PdfExtractionOutput(
                lines = collectedLines,
                pageCount = document.numberOfPages,
                firstPageWidthPt = firstW,
                firstPageHeightPt = firstH
            )
        }
    }

    /**
     * Writes reassembled paragraphs into a standard OOXML `.docx` document via Apache POI.
     */
    fun writeReassembledToDocx(
        paragraphs: List<ReassembledParagraph>,
        pageWidthPt: Float = DocumentPageSpec.A4_WIDTH_PT,
        pageHeightPt: Float = DocumentPageSpec.A4_HEIGHT_PT,
        docxOutputStream: OutputStream,
        fontFamily: String = "Noto Sans CJK SC"
    ) {
        PoiAndroidCompat.ensureConfigured()

        XWPFDocument().use { document ->
            val body = document.document.body
            val sectPr = if (body.isSetSectPr) body.sectPr else body.addNewSectPr()
            val pgSz = if (sectPr.isSetPgSz) sectPr.pgSz else sectPr.addNewPgSz()
            pgSz.w = BigInteger.valueOf(DocumentPageSpec.pointsToTwips(pageWidthPt))
            pgSz.h = BigInteger.valueOf(DocumentPageSpec.pointsToTwips(pageHeightPt))

            val pgMar = if (sectPr.isSetPgMar) sectPr.pgMar else sectPr.addNewPgMar()
            val defaultMarginTwips = BigInteger.valueOf(DocumentPageSpec.pointsToTwips(DocumentPageSpec.DEFAULT_MARGIN_PT))
            pgMar.top = defaultMarginTwips
            pgMar.bottom = defaultMarginTwips
            pgMar.left = defaultMarginTwips
            pgMar.right = defaultMarginTwips

            if (paragraphs.isEmpty()) {
                val emptyP = document.createParagraph()
                emptyP.createRun().setText("")
            } else {
                for (item in paragraphs) {
                    val p = document.createParagraph()
                    p.alignment = when (item.alignment) {
                        TextAlignment.CENTER -> ParagraphAlignment.CENTER
                        TextAlignment.RIGHT -> ParagraphAlignment.RIGHT
                        TextAlignment.JUSTIFY -> ParagraphAlignment.BOTH
                        TextAlignment.LEFT -> ParagraphAlignment.LEFT
                    }
                    if (item.firstLineIndentPt > 0f) {
                        p.indentationFirstLine = DocumentPageSpec.pointsToTwips(item.firstLineIndentPt).toInt()
                    }
                    p.setSpacingBetween(1.35, LineSpacingRule.AUTO)
                    p.spacingAfter = if (item.isHeading) 160 else 120
                    if (item.isHeading) {
                        p.spacingBefore = 180
                    }

                    val run = p.createRun()
                    run.setText(item.text)
                    run.fontSize = item.fontSizePt.toInt().coerceIn(8, 48)
                    run.isBold = item.isBold
                    run.fontFamily = fontFamily
                }
            }

            document.write(docxOutputStream)
        }
    }

    companion object {
        private val pdfBoxInitialized = AtomicBoolean(false)

        fun ensurePdfBoxInitialized(context: Context) {
            if (pdfBoxInitialized.compareAndSet(false, true)) {
                PDFBoxResourceLoader.init(context.applicationContext)
            }
        }
    }
}
