package com.omniconvert.app.domain.pipeline

import com.lowagie.text.Document
import com.lowagie.text.Element
import com.lowagie.text.Font
import com.lowagie.text.Image
import com.lowagie.text.Paragraph
import com.lowagie.text.Phrase
import com.lowagie.text.Rectangle
import com.lowagie.text.pdf.PdfPCell
import com.lowagie.text.pdf.PdfPTable
import com.lowagie.text.pdf.PdfWriter
import com.omniconvert.app.domain.engine.FontFallbackManager
import com.omniconvert.app.domain.model.DocBlock
import com.omniconvert.app.domain.model.DocumentIR
import com.omniconvert.app.domain.model.DocumentPageSpec
import com.omniconvert.app.domain.model.TableCellBlock
import com.omniconvert.app.domain.model.TextAlignment
import com.omniconvert.app.domain.model.TextRunSpec
import org.apache.poi.xwpf.usermodel.BodyElementType
import org.apache.poi.xwpf.usermodel.LineSpacingRule
import org.apache.poi.xwpf.usermodel.ParagraphAlignment
import org.apache.poi.xwpf.usermodel.XWPFDocument
import org.apache.poi.xwpf.usermodel.XWPFParagraph
import org.apache.poi.xwpf.usermodel.XWPFRun
import org.apache.poi.xwpf.usermodel.XWPFTable
import org.apache.poi.xwpf.usermodel.XWPFTableCell
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STLineSpacingRule
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STTblWidth
import java.awt.Color
import java.io.InputStream
import java.io.OutputStream
import kotlin.math.max
import kotlin.math.min

/**
 * Two-stage Word (.docx) → DocumentIR → Auto-Aligned PDF conversion pipeline.
 *
 * Stage 1 ([parseDocxToIR]): Parses `.docx` via Apache POI into [DocumentIR], preserving
 * page size & margins (twips → points), paragraph alignment (LEFT/CENTER/RIGHT/JUSTIFY),
 * first-line indentation, inline run styles, embedded images, and table column width weights.
 *
 * Stage 2 ([renderIRToPdf]): Renders [DocumentIR] via OpenPDF + [FontFallbackManager],
 * applying 1.35f × fontSize line leading, proportional table column widths against usable
 * page width, proportional image scaling, and pre-draw remaining height check to avoid
 * cross-page image clipping.
 */
class DocxToPdfPipeline(
    private val imageNormalizer: ImageByteNormalizer? = null
) {

    data class Options(
        val overridePageSpec: DocumentPageSpec? = null,
        val defaultLineSpacingMultiplier: Float = DEFAULT_LINE_SPACING_MULTIPLIER,
        val enforceMinimumLineSpacing135: Boolean = true
    )

    data class ConversionReport(
        val documentIR: DocumentIR,
        val paragraphCount: Int,
        val tableCount: Int,
        val imageCount: Int,
        val pageCount: Int
    )

    fun convert(
        docxInputStream: InputStream,
        pdfOutputStream: OutputStream,
        options: Options = Options(),
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): ConversionReport {
        onProgress(0.15f, "正在解析 Word 文档结构…")
        val parsedIr = parseDocxToIR(docxInputStream, options)
        val effectiveIr = if (options.overridePageSpec != null) {
            parsedIr.copy(pageSpec = options.overridePageSpec)
        } else {
            parsedIr
        }

        onProgress(0.55f, "正在构建多字体回退链并排版 PDF…")
        val pageCount = renderIRToPdf(effectiveIr, pdfOutputStream, options) { renderFraction ->
            onProgress(0.55f + renderFraction * 0.42f, "正在渲染页面元素…")
        }

        onProgress(1.0f, "转换完成")
        return ConversionReport(
            documentIR = effectiveIr,
            paragraphCount = effectiveIr.blocks.count { it is DocBlock.ParagraphBlock },
            tableCount = effectiveIr.blocks.count { it is DocBlock.TableBlock },
            imageCount = effectiveIr.blocks.count { it is DocBlock.ImageBlock },
            pageCount = pageCount
        )
    }

    /**
     * Stage 1: Parse `.docx` into standardized [DocumentIR] via Apache POI.
     */
    fun parseDocxToIR(
        inputStream: InputStream,
        options: Options = Options()
    ): DocumentIR {
        PoiAndroidCompat.ensureConfigured()

        XWPFDocument(inputStream).use { document ->
            val pageSpec = extractPageSpec(document)
            val blocks = mutableListOf<DocBlock>()

            for (element in document.bodyElements) {
                when (element.elementType) {
                    BodyElementType.PARAGRAPH -> {
                        val paragraph = element as XWPFParagraph
                        extractParagraphAndImages(paragraph, document, options, blocks)
                    }
                    BodyElementType.TABLE -> {
                        val table = element as XWPFTable
                        blocks.add(extractTableBlock(table, document, options))
                    }
                    else -> Unit
                }
            }

            return DocumentIR(
                pageSpec = pageSpec,
                blocks = blocks,
                title = document.properties?.coreProperties?.title,
                sourceFormat = "docx"
            )
        }
    }

    /**
     * Stage 2: Render [DocumentIR] into an aligned PDF using OpenPDF.
     * Returns the total rendered PDF page count.
     */
    fun renderIRToPdf(
        documentIR: DocumentIR,
        outputStream: OutputStream,
        options: Options = Options(),
        onProgress: (Float) -> Unit = {}
    ): Int {
        val spec = documentIR.pageSpec
        val pageSize = Rectangle(spec.widthPt, spec.heightPt)
        val pdfDoc = Document(
            pageSize,
            spec.marginLeftPt,
            spec.marginRightPt,
            spec.marginTopPt,
            spec.marginBottomPt
        )

        val writer = PdfWriter.getInstance(pdfDoc, outputStream)
        pdfDoc.open()

        var renderedPages = 1
        try {
            val total = documentIR.blocks.size.coerceAtLeast(1)
            documentIR.blocks.forEachIndexed { index, block ->
                when (block) {
                    is DocBlock.ParagraphBlock -> renderParagraphBlock(pdfDoc, block, options)
                    is DocBlock.TableBlock -> renderTableBlock(pdfDoc, spec, block, options)
                    is DocBlock.ImageBlock -> renderImageBlock(pdfDoc, writer, spec, block)
                    DocBlock.PageBreakBlock -> pdfDoc.newPage()
                }
                onProgress((index + 1).toFloat() / total.toFloat())
            }

            // Ensure OpenPDF creates at least one valid page even for an empty document.
            if (documentIR.blocks.isEmpty()) {
                pdfDoc.add(Paragraph(" "))
            }
            renderedPages = writer.pageNumber.coerceAtLeast(1)
        } finally {
            if (pdfDoc.isOpen) {
                pdfDoc.close()
            }
        }
        return renderedPages
    }

    private fun extractPageSpec(document: XWPFDocument): DocumentPageSpec {
        val body = document.document?.body ?: return DocumentPageSpec.A4
        val sectPr = if (body.isSetSectPr) body.sectPr else return DocumentPageSpec.A4

        var widthPt = DocumentPageSpec.A4_WIDTH_PT
        var heightPt = DocumentPageSpec.A4_HEIGHT_PT
        if (sectPr.isSetPgSz) {
            val pgSz = sectPr.pgSz
            val rawW = (pgSz.w as? Number)?.let { DocumentPageSpec.twipsToPoints(it) }
            val rawH = (pgSz.h as? Number)?.let { DocumentPageSpec.twipsToPoints(it) }
            if (rawW != null && rawW > 72f) widthPt = rawW
            if (rawH != null && rawH > 72f) heightPt = rawH
        }

        var marginTopPt = DocumentPageSpec.DEFAULT_MARGIN_PT
        var marginBottomPt = DocumentPageSpec.DEFAULT_MARGIN_PT
        var marginLeftPt = DocumentPageSpec.DEFAULT_MARGIN_PT
        var marginRightPt = DocumentPageSpec.DEFAULT_MARGIN_PT
        if (sectPr.isSetPgMar) {
            val pgMar = sectPr.pgMar
            (pgMar.top as? Number)?.let {
                val pt = DocumentPageSpec.twipsToPoints(it)
                if (pt >= 0f) marginTopPt = pt
            }
            (pgMar.bottom as? Number)?.let {
                val pt = DocumentPageSpec.twipsToPoints(it)
                if (pt >= 0f) marginBottomPt = pt
            }
            (pgMar.left as? Number)?.let {
                val pt = DocumentPageSpec.twipsToPoints(it)
                if (pt >= 0f) marginLeftPt = pt
            }
            (pgMar.right as? Number)?.let {
                val pt = DocumentPageSpec.twipsToPoints(it)
                if (pt >= 0f) marginRightPt = pt
            }
        }

        return DocumentPageSpec(
            widthPt = widthPt,
            heightPt = heightPt,
            marginTopPt = marginTopPt,
            marginBottomPt = marginBottomPt,
            marginLeftPt = marginLeftPt,
            marginRightPt = marginRightPt
        )
    }

    private fun extractParagraphAndImages(
        paragraph: XWPFParagraph,
        document: XWPFDocument,
        options: Options,
        outBlocks: MutableList<DocBlock>
    ) {
        val alignment = mapParagraphAlignment(paragraph.alignment)
        val firstLineIndentPt = extractFirstLineIndentPt(paragraph)
        val lineSpacingMultiplier = extractLineSpacingMultiplier(paragraph, options)
        val (spacingBeforePt, spacingAfterPt) = extractParagraphSpacingsPt(paragraph)
        val baseStyleFontSize = resolveStyleFontSizePt(paragraph, document)

        val runs = mutableListOf<TextRunSpec>()
        val extractedImages = mutableListOf<DocBlock.ImageBlock>()
        var hasPageBreak = false

        for (run in paragraph.runs) {
            if (run.ctr?.brList?.any { it.type?.toString() == "page" } == true) {
                hasPageBreak = true
            }

            // Extract inline/anchored embedded pictures from the run.
            for (picture in run.embeddedPictures) {
                val picData = picture.pictureData ?: continue
                val rawBytes = picData.data ?: continue
                if (rawBytes.isEmpty()) continue

                val headerDims = ImageHeaderInspector.inspect(rawBytes)
                val suggestedExt = picData.suggestFileExtension()?.lowercase()
                val mime = headerDims.mimeType ?: when (suggestedExt) {
                    "png" -> "image/png"
                    "jpg", "jpeg" -> "image/jpeg"
                    "gif" -> "image/gif"
                    "bmp" -> "image/bmp"
                    "webp" -> "image/webp"
                    else -> null
                }

                // Read EMU display dimensions if available from picture CTProperties.
                val (emuWidthPt, emuHeightPt) = extractPictureDisplayPoints(picture)
                extractedImages.add(
                    DocBlock.ImageBlock(
                        imageBytes = rawBytes,
                        originalWidthPx = headerDims.widthPx,
                        originalHeightPx = headerDims.heightPx,
                        displayWidthPt = emuWidthPt,
                        displayHeightPt = emuHeightPt,
                        alignment = alignment,
                        mimeType = mime
                    )
                )
            }

            val runText = extractRunText(run)
            if (runText.isNotEmpty()) {
                val fontSize = run.fontSizeAsDouble?.toFloat()?.takeIf { it > 0f } ?: baseStyleFontSize
                val colorHex = normalizeHexColor(run.color) ?: "#1A1A1A"
                runs.add(
                    TextRunSpec(
                        text = runText,
                        fontSizePt = fontSize,
                        textColorHex = colorHex,
                        isBold = run.isBold,
                        isItalic = run.isItalic,
                        isUnderline = run.underline != org.apache.poi.xwpf.usermodel.UnderlinePatterns.NONE
                    )
                )
            }
        }

        if (hasPageBreak) {
            outBlocks.add(DocBlock.PageBreakBlock)
        }

        val combinedText = runs.joinToString(separator = "") { it.text }.ifEmpty { paragraph.text.orEmpty() }
        if (combinedText.isNotEmpty() || extractedImages.isEmpty()) {
            val primarySize = runs.firstOrNull()?.fontSizePt ?: baseStyleFontSize
            val primaryColor = runs.firstOrNull()?.textColorHex ?: "#1A1A1A"
            val isHeadingBold = paragraph.styleID?.contains("Heading", ignoreCase = true) == true
            outBlocks.add(
                DocBlock.ParagraphBlock(
                    text = combinedText,
                    alignment = alignment,
                    firstLineIndentPt = firstLineIndentPt,
                    lineSpacingMultiplier = lineSpacingMultiplier,
                    fontSizePt = primarySize,
                    textColorHex = primaryColor,
                    isBold = isHeadingBold || (runs.isNotEmpty() && runs.all { it.isBold }),
                    isItalic = runs.isNotEmpty() && runs.all { it.isItalic },
                    spacingBeforePt = spacingBeforePt,
                    spacingAfterPt = spacingAfterPt,
                    runs = runs
                )
            )
        }

        outBlocks.addAll(extractedImages)
    }

    private fun extractTableBlock(
        table: XWPFTable,
        document: XWPFDocument,
        options: Options
    ): DocBlock.TableBlock {
        val rawRows = table.rows
        val maxColsFromRows = rawRows.maxOfOrNull { row ->
            row.tableCells.sumOf { cell ->
                cell.ctTc?.tcPr?.gridSpan?.`val`?.toInt()?.coerceAtLeast(1) ?: 1
            }
        } ?: 1

        val gridCols = table.ctTbl?.tblGrid?.gridColList.orEmpty()
        val columnCount = max(maxColsFromRows, gridCols.size).coerceAtLeast(1)

        val columnWidthWeights = extractTableColumnWeights(table, columnCount)

        val cellRows = rawRows.mapIndexed { rowIndex, row ->
            val isHeaderRow = rowIndex == 0 || row.ctRow?.trPr?.tblHeaderList?.isNotEmpty() == true
            row.tableCells.map { cell ->
                extractTableCell(cell, document, options, isHeaderRow)
            }
        }

        val widthPct = extractTableWidthPercentage(table)

        return DocBlock.TableBlock(
            columnWidthWeights = columnWidthWeights,
            rows = cellRows,
            widthPercentage = widthPct
        )
    }

    private fun extractTableColumnWeights(table: XWPFTable, columnCount: Int): FloatArray {
        val gridCols = table.ctTbl?.tblGrid?.gridColList
        if (!gridCols.isNullOrEmpty()) {
            val weights = FloatArray(columnCount) { idx ->
                val raw = gridCols.getOrNull(idx)?.w as? Number
                raw?.toFloat()?.takeIf { it > 0f } ?: 0f
            }
            if (weights.any { it > 0f }) {
                val avg = weights.filter { it > 0f }.average().toFloat().coerceAtLeast(1f)
                return FloatArray(columnCount) { idx ->
                    if (weights[idx] > 0f) weights[idx] else avg
                }
            }
        }

        // Fallback: inspect first row's tcW values
        val firstRow = table.rows.firstOrNull()
        if (firstRow != null && firstRow.tableCells.isNotEmpty()) {
            val cellWeights = mutableListOf<Float>()
            for (cell in firstRow.tableCells) {
                val tcPr = cell.ctTc?.tcPr
                val span = tcPr?.gridSpan?.`val`?.toInt()?.coerceAtLeast(1) ?: 1
                val tcW = tcPr?.tcW
                val rawW = (tcW?.w as? Number)?.toFloat()?.takeIf { it > 0f } ?: 100f
                val perCol = rawW / span.toFloat()
                repeat(span) { cellWeights.add(perCol) }
            }
            if (cellWeights.size == columnCount && cellWeights.all { it > 0f }) {
                return cellWeights.toFloatArray()
            }
        }

        return FloatArray(columnCount) { 1f }
    }

    private fun extractTableWidthPercentage(table: XWPFTable): Float {
        val tblW = table.ctTbl?.tblPr?.tblW ?: return 100f
        if (tblW.type == STTblWidth.PCT) {
            val raw = (tblW.w as? Number)?.toFloat() ?: return 100f
            // In OOXML, STTblWidth.PCT uses 50ths of a percent (5000 = 100%).
            val pct = if (raw > 100f) raw / 50f else raw
            return pct.coerceIn(10f, 100f)
        }
        return 100f
    }

    private fun extractTableCell(
        cell: XWPFTableCell,
        document: XWPFDocument,
        options: Options,
        isHeaderRow: Boolean
    ): TableCellBlock {
        val cellParagraphs = mutableListOf<DocBlock.ParagraphBlock>()
        for (p in cell.paragraphs) {
            val tmpBlocks = mutableListOf<DocBlock>()
            extractParagraphAndImages(p, document, options, tmpBlocks)
            tmpBlocks.filterIsInstance<DocBlock.ParagraphBlock>().forEach { cellParagraphs.add(it) }
        }
        if (cellParagraphs.isEmpty()) {
            cellParagraphs.add(
                DocBlock.ParagraphBlock(
                    text = cell.text.orEmpty(),
                    fontSizePt = 10.5f,
                    lineSpacingMultiplier = options.defaultLineSpacingMultiplier,
                    spacingAfterPt = 2f
                )
            )
        }

        val tcPr = cell.ctTc?.tcPr
        val bgHex = normalizeHexColor(tcPr?.shd?.fill?.toString())
        val colSpan = tcPr?.gridSpan?.`val`?.toInt()?.coerceAtLeast(1) ?: 1
        val alignment = cellParagraphs.firstOrNull()?.alignment ?: TextAlignment.LEFT

        return TableCellBlock(
            paragraphs = cellParagraphs,
            backgroundColorHex = bgHex,
            colSpan = colSpan,
            isHeader = isHeaderRow,
            alignment = alignment
        )
    }

    private fun renderParagraphBlock(
        pdfDoc: Document,
        block: DocBlock.ParagraphBlock,
        options: Options
    ) {
        val effectiveFontSize = block.fontSizePt.coerceIn(6f, 96f)
        val multiplier = if (options.enforceMinimumLineSpacing135) {
            max(block.lineSpacingMultiplier, DEFAULT_LINE_SPACING_MULTIPLIER)
        } else {
            block.lineSpacingMultiplier.coerceAtLeast(1.0f)
        }

        val paragraph = Paragraph()
        paragraph.alignment = toOpenPdfAlignment(block.alignment)
        paragraph.firstLineIndent = block.firstLineIndentPt.coerceAtLeast(0f)
        paragraph.spacingBefore = block.spacingBeforePt.coerceAtLeast(0f)
        paragraph.spacingAfter = block.spacingAfterPt.coerceAtLeast(0f)

        val maxRunSize = block.runs.maxOfOrNull { it.fontSizePt }?.coerceIn(6f, 96f) ?: effectiveFontSize
        // Explicit leading = fontSize * 1.35f (or multiplied effective factor)
        paragraph.setLeading(maxRunSize * multiplier, 0f)

        if (block.runs.isNotEmpty()) {
            for (run in block.runs) {
                val style = resolveFontStyle(run.isBold, run.isItalic, run.isUnderline)
                val color = parseAwtColor(run.textColorHex)
                val phrase = FontFallbackManager.processText(
                    text = run.text,
                    fontSizePt = run.fontSizePt.coerceIn(6f, 96f),
                    style = style,
                    color = color
                )
                paragraph.add(phrase)
            }
        } else {
            val content = block.text.ifEmpty { " " }
            val style = resolveFontStyle(block.isBold, block.isItalic, isUnderline = false)
            val color = parseAwtColor(block.textColorHex)
            paragraph.add(
                FontFallbackManager.processText(
                    text = content,
                    fontSizePt = effectiveFontSize,
                    style = style,
                    color = color
                )
            )
        }

        pdfDoc.add(paragraph)
    }

    private fun renderTableBlock(
        pdfDoc: Document,
        pageSpec: DocumentPageSpec,
        block: DocBlock.TableBlock,
        options: Options
    ) {
        if (block.rows.isEmpty() || block.columnWidthWeights.isEmpty()) return

        val colCount = block.columnWidthWeights.size.coerceAtLeast(1)
        val usableWidth = (pageSpec.usableWidthPt * (block.widthPercentage / 100f))
            .coerceIn(36f, pageSpec.usableWidthPt)

        val safeWeights = FloatArray(colCount) { idx ->
            block.columnWidthWeights.getOrElse(idx) { 1f }.takeIf { it > 0f } ?: 1f
        }
        val totalWeight = safeWeights.sum().coerceAtLeast(1f)
        val allocatedWidthsPt = FloatArray(colCount) { idx ->
            (safeWeights[idx] / totalWeight) * usableWidth
        }

        val pdfTable = PdfPTable(colCount).apply {
            setTotalWidth(allocatedWidthsPt)
            isLockedWidth = true
            setSpacingBefore(block.spacingBeforePt.coerceAtLeast(0f))
            setSpacingAfter(block.spacingAfterPt.coerceAtLeast(0f))
        }

        for (row in block.rows) {
            var remainingColsInRow = colCount
            for (cell in row) {
                val effectiveSpan = cell.colSpan.coerceIn(1, remainingColsInRow.coerceAtLeast(1))
                val pdfCell = PdfPCell().apply {
                    colspan = effectiveSpan
                    setPadding(cell.paddingPt)
                    horizontalAlignment = toOpenPdfAlignment(cell.alignment)
                    borderColor = parseAwtColor(cell.borderColorHex, Color(207, 216, 220))
                    borderWidth = 0.6f
                    val bg = cell.backgroundColorHex?.let { parseAwtColorOrNull(it) }
                        ?: if (cell.isHeader) Color(241, 245, 249) else null
                    if (bg != null) {
                        backgroundColor = bg
                    }
                }

                for (p in cell.paragraphs) {
                    val cellPara = Paragraph().apply {
                        alignment = toOpenPdfAlignment(p.alignment)
                        val multiplier = if (options.enforceMinimumLineSpacing135) {
                            max(p.lineSpacingMultiplier, DEFAULT_LINE_SPACING_MULTIPLIER)
                        } else {
                            p.lineSpacingMultiplier
                        }
                        val size = p.fontSizePt.coerceIn(6f, 48f)
                        setLeading(size * multiplier, 0f)
                        spacingAfter = p.spacingAfterPt.coerceAtLeast(1f)
                    }
                    if (p.runs.isNotEmpty()) {
                        for (run in p.runs) {
                            cellPara.add(
                                FontFallbackManager.processText(
                                    text = run.text,
                                    fontSizePt = run.fontSizePt.coerceIn(6f, 48f),
                                    style = resolveFontStyle(run.isBold || cell.isHeader, run.isItalic, run.isUnderline),
                                    color = parseAwtColor(run.textColorHex)
                                )
                            )
                        }
                    } else {
                        cellPara.add(
                            FontFallbackManager.processText(
                                text = p.text.ifEmpty { " " },
                                fontSizePt = p.fontSizePt.coerceIn(6f, 48f),
                                style = resolveFontStyle(p.isBold || cell.isHeader, p.isItalic, false),
                                color = parseAwtColor(p.textColorHex)
                            )
                        )
                    }
                    pdfCell.addElement(cellPara)
                }
                pdfTable.addCell(pdfCell)
                remainingColsInRow -= effectiveSpan
            }
            // Pad incomplete rows so OpenPDF never drops the trailing row
            repeat(remainingColsInRow.coerceAtLeast(0)) {
                pdfTable.addCell(PdfPCell(Phrase("")))
            }
        }

        pdfDoc.add(pdfTable)
    }

    private fun renderImageBlock(
        pdfDoc: Document,
        writer: PdfWriter,
        pageSpec: DocumentPageSpec,
        block: DocBlock.ImageBlock
    ) {
        val candidateBytes = if (block.mimeType == "image/webp" || block.mimeType == null) {
            imageNormalizer?.normalizeForPdf(block.imageBytes, block.mimeType) ?: block.imageBytes
        } else {
            block.imageBytes
        }

        val pdfImage = runCatching { Image.getInstance(candidateBytes) }.getOrElse {
            val transcoded = imageNormalizer?.normalizeForPdf(block.imageBytes, block.mimeType)
                ?: return
            runCatching { Image.getInstance(transcoded) }.getOrNull() ?: return
        }

        val naturalW = when {
            block.displayWidthPt != null && block.displayWidthPt > 0f -> block.displayWidthPt
            block.originalWidthPx > 0 -> block.originalWidthPx * 72f / 96f
            pdfImage.plainWidth > 0f -> pdfImage.plainWidth
            else -> pageSpec.usableWidthPt * 0.6f
        }
        val naturalH = when {
            block.displayHeightPt != null && block.displayHeightPt > 0f -> block.displayHeightPt
            block.originalHeightPx > 0 -> block.originalHeightPx * 72f / 96f
            pdfImage.plainHeight > 0f -> pdfImage.plainHeight
            else -> naturalW * 0.75f
        }

        val usableW = pageSpec.usableWidthPt
        val usableH = pageSpec.usableHeightPt

        // Proportional scaling whenever image exceeds usable page width (or usable page height)
        var scaleFactor = 1f
        if (naturalW > usableW) {
            scaleFactor = min(scaleFactor, usableW / naturalW)
        }
        if (naturalH * scaleFactor > usableH) {
            scaleFactor = min(scaleFactor, usableH / naturalH)
        }

        val targetW = (naturalW * scaleFactor).coerceAtLeast(1f)
        val targetH = (naturalH * scaleFactor).coerceAtLeast(1f)
        pdfImage.scaleAbsolute(targetW, targetH)
        pdfImage.spacingBefore = block.spacingBeforePt.coerceAtLeast(0f)
        pdfImage.spacingAfter = block.spacingAfterPt.coerceAtLeast(0f)
        pdfImage.alignment = when (block.alignment) {
            TextAlignment.LEFT -> Image.LEFT
            TextAlignment.RIGHT -> Image.RIGHT
            TextAlignment.CENTER, TextAlignment.JUSTIFY -> Image.MIDDLE
        }

        // Pre-draw remaining page height check to prevent cross-page image clipping
        val currentY = writer.getVerticalPosition(true)
        val remainingHeight = currentY - pdfDoc.bottom()
        val pageTopContentY = pageSpec.heightPt - pageSpec.marginTopPt
        val hasContentAbove = currentY < (pageTopContentY - 4f)
        if (hasContentAbove && remainingHeight < (targetH + block.spacingBeforePt)) {
            pdfDoc.newPage()
        }

        pdfDoc.add(pdfImage)
    }

    private fun extractFirstLineIndentPt(paragraph: XWPFParagraph): Float {
        val indentTwips = paragraph.indentationFirstLine
        if (indentTwips > 0) {
            return DocumentPageSpec.twipsToPoints(indentTwips)
        }
        val firstLineChars = paragraph.ctp?.pPr?.ind?.firstLineChars as? Number
        if (firstLineChars != null && firstLineChars.toInt() > 0) {
            // OOXML stores firstLineChars in 1/100th of a character width (~12pt per CJK char)
            return (firstLineChars.toFloat() / 100f) * 12f
        }
        return 0f
    }

    private fun extractLineSpacingMultiplier(paragraph: XWPFParagraph, options: Options): Float {
        val spacing = paragraph.ctp?.pPr?.spacing
        if (spacing != null && spacing.isSetLine) {
            val lineRule = spacing.lineRule
            val rawLine = (spacing.line as? Number)?.toFloat() ?: 0f
            if (rawLine > 0f && (lineRule == null || lineRule == STLineSpacingRule.AUTO)) {
                val mult = rawLine / 240f
                if (mult in 1.0f..3.0f) {
                    return if (options.enforceMinimumLineSpacing135) {
                        max(mult, DEFAULT_LINE_SPACING_MULTIPLIER)
                    } else {
                        mult
                    }
                }
            }
        }
        val highLevel = paragraph.spacingBetween
        if (paragraph.spacingLineRule == LineSpacingRule.AUTO && highLevel > 0.8 && highLevel <= 3.0) {
            val mult = highLevel.toFloat()
            return if (options.enforceMinimumLineSpacing135) {
                max(mult, DEFAULT_LINE_SPACING_MULTIPLIER)
            } else {
                mult
            }
        }
        return options.defaultLineSpacingMultiplier
    }

    private fun extractParagraphSpacingsPt(paragraph: XWPFParagraph): Pair<Float, Float> {
        val beforeTwips = paragraph.spacingBefore.takeIf { it > 0 } ?: 0
        val afterTwips = paragraph.spacingAfter.takeIf { it >= 0 } ?: 120 // default 6pt
        return DocumentPageSpec.twipsToPoints(beforeTwips) to DocumentPageSpec.twipsToPoints(afterTwips)
    }

    private fun resolveStyleFontSizePt(paragraph: XWPFParagraph, document: XWPFDocument): Float {
        val styleId = paragraph.styleID ?: return 12f
        val style = runCatching { document.styles?.getStyle(styleId) }.getOrNull()
        val styleSz = style?.ctStyle?.rPr?.szList?.firstOrNull()?.`val` as? Number
        if (styleSz != null && styleSz.toFloat() > 0f) {
            // Word half-points -> points
            return styleSz.toFloat() / 2f
        }
        return when {
            styleId.contains("Title", ignoreCase = true) -> 20f
            styleId.contains("Heading1", ignoreCase = true) -> 18f
            styleId.contains("Heading2", ignoreCase = true) -> 15f
            styleId.contains("Heading3", ignoreCase = true) -> 13f
            else -> 12f
        }
    }

    private fun extractPictureDisplayPoints(picture: org.apache.poi.xwpf.usermodel.XWPFPicture): Pair<Float?, Float?> {
        val extent = picture.ctPicture?.spPr?.xfrm?.ext ?: return null to null
        val cx = extent.cx
        val cy = extent.cy
        if (cx <= 0L || cy <= 0L) return null to null
        // 1 PDF point = 12,700 EMUs
        val wPt = cx.toFloat() / 12_700f
        val hPt = cy.toFloat() / 12_700f
        return wPt to hPt
    }

    private fun extractRunText(run: XWPFRun): String {
        val sb = StringBuilder()
        val ctr = run.ctr ?: return run.text().orEmpty()
        for (textElem in ctr.tList) {
            sb.append(textElem.stringValue.orEmpty())
        }
        if (ctr.tabList.isNotEmpty()) {
            sb.append("    ")
        }
        if (ctr.brList.any { it.type == null || it.type.toString() == "textWrapping" }) {
            sb.append('\n')
        }
        return sb.toString()
    }

    private fun mapParagraphAlignment(alignment: ParagraphAlignment?): TextAlignment = when (alignment) {
        ParagraphAlignment.CENTER -> TextAlignment.CENTER
        ParagraphAlignment.RIGHT, ParagraphAlignment.END -> TextAlignment.RIGHT
        ParagraphAlignment.BOTH, ParagraphAlignment.DISTRIBUTE -> TextAlignment.JUSTIFY
        else -> TextAlignment.LEFT
    }

    private fun toOpenPdfAlignment(alignment: TextAlignment): Int = when (alignment) {
        TextAlignment.LEFT -> Element.ALIGN_LEFT
        TextAlignment.CENTER -> Element.ALIGN_CENTER
        TextAlignment.RIGHT -> Element.ALIGN_RIGHT
        TextAlignment.JUSTIFY -> Element.ALIGN_JUSTIFIED
    }

    private fun resolveFontStyle(isBold: Boolean, isItalic: Boolean, isUnderline: Boolean): Int {
        var style = Font.NORMAL
        if (isBold && isItalic) {
            style = Font.BOLDITALIC
        } else if (isBold) {
            style = Font.BOLD
        } else if (isItalic) {
            style = Font.ITALIC
        }
        if (isUnderline) {
            style = style or Font.UNDERLINE
        }
        return style
    }

    private fun normalizeHexColor(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim().removePrefix("#")
        if (cleaned.equals("auto", ignoreCase = true)) return null
        return if (cleaned.length == 6 && cleaned.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) {
            "#${cleaned.uppercase()}"
        } else {
            null
        }
    }

    private fun parseAwtColor(hex: String, defaultColor: Color = Color(26, 26, 26)): Color =
        parseAwtColorOrNull(hex) ?: defaultColor

    private fun parseAwtColorOrNull(hex: String): Color? {
        val clean = hex.trim().removePrefix("#")
        if (clean.length != 6) return null
        return runCatching {
            val rgb = clean.toInt(16)
            Color((rgb shr 16) and 0xFF, (rgb shr 8) and 0xFF, rgb and 0xFF)
        }.getOrNull()
    }

    companion object {
        const val DEFAULT_LINE_SPACING_MULTIPLIER = 1.35f
    }
}
