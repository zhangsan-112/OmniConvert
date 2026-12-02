package com.omniconvert.app

import com.lowagie.text.pdf.PdfReader
import com.omniconvert.app.domain.engine.FontFallbackManager
import com.omniconvert.app.domain.model.DocBlock
import com.omniconvert.app.domain.model.DocumentPageSpec
import com.omniconvert.app.domain.model.TextAlignment
import com.omniconvert.app.domain.pipeline.DocxToPdfPipeline
import org.apache.poi.util.Units
import org.apache.poi.xwpf.usermodel.ParagraphAlignment
import org.apache.poi.xwpf.usermodel.XWPFDocument
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigInteger
import javax.imageio.ImageIO

class DocxToPdfPipelineTest {

    private fun createSamplePngBytes(width: Int, height: Int): ByteArray {
        val img = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.color = Color(40, 85, 184)
        g.fillRect(0, 0, width, height)
        g.dispose()
        return ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()
    }

    @Test
    fun `docx parses margins, alignments, table weights, and renders aligned PDF preventing cross-page image cut`() {
        listOf("C:/Windows/Fonts/msyh.ttc,0", "C:/Windows/Fonts/simsun.ttc,0").forEach { spec ->
            if (File(spec.substringBeforeLast(',')).exists()) {
                FontFallbackManager.registerAdditionalFont(spec)
            }
        }

        val docxBytes = ByteArrayOutputStream().also { out ->
            XWPFDocument().use { doc ->
                val body = doc.document.body
                val sectPr = body.addNewSectPr()
                sectPr.addNewPgSz().apply {
                    w = BigInteger.valueOf(11906) // A4 width
                    h = BigInteger.valueOf(16838) // A4 height
                }
                sectPr.addNewPgMar().apply {
                    top = BigInteger.valueOf(1440)    // 72pt
                    bottom = BigInteger.valueOf(1080) // 54pt
                    left = BigInteger.valueOf(1800)   // 90pt
                    right = BigInteger.valueOf(1440)  // 72pt
                }

                // Centered title
                doc.createParagraph().apply {
                    alignment = ParagraphAlignment.CENTER
                    createRun().apply {
                        setText("OmniConvert Conversion Specification 测试报告")
                        fontSize = 18
                        isBold = true
                        color = "2855B8"
                    }
                }

                // Justified body with first line indent (480 twips = 24pt)
                doc.createParagraph().apply {
                    alignment = ParagraphAlignment.BOTH
                    indentationFirstLine = 480
                    createRun().apply {
                        setText("First paragraph verifying twips margin preservation, 1.35x line leading, and justified layout across multiple lines of text.")
                        fontSize = 12
                    }
                }

                // Right-aligned paragraph
                doc.createParagraph().apply {
                    alignment = ParagraphAlignment.RIGHT
                    createRun().setText("Right-aligned signature line")
                }

                // Table with 2:5:3 column grid
                val table = doc.createTable(2, 3)
                val grid = table.ctTbl.addNewTblGrid()
                listOf(2000L, 5000L, 3000L).forEach { w ->
                    grid.addNewGridCol().w = BigInteger.valueOf(w)
                }
                table.getRow(0).getCell(0).text = "Col 1"
                table.getRow(0).getCell(1).text = "Col 2 (Wide)"
                table.getRow(0).getCell(2).text = "Col 3"
                table.getRow(1).getCell(0).text = "A"
                table.getRow(1).getCell(1).text = "B"
                table.getRow(1).getCell(2).text = "C"

                // Add tall text filler so the subsequent tall image does NOT fit remaining height on page 1
                repeat(18) { idx ->
                    doc.createParagraph().apply {
                        createRun().setText("Filler line #$idx to push cursor down toward page bottom margin.")
                    }
                }

                // Oversized 1200x600 image (natural 900pt x 450pt -> scaled down to fit usableWidth ~433pt)
                val pngBytes = createSamplePngBytes(1200, 600)
                doc.createParagraph().createRun().addPicture(
                    ByteArrayInputStream(pngBytes),
                    XWPFDocument.PICTURE_TYPE_PNG,
                    "diagram.png",
                    Units.toEMU(800.0),
                    Units.toEMU(400.0)
                )

                doc.write(out)
            }
        }.toByteArray()

        val pipeline = DocxToPdfPipeline()
        val ir = pipeline.parseDocxToIR(ByteArrayInputStream(docxBytes))

        // Verify Stage 1 DocumentIR fidelity
        assertEquals(72f, ir.pageSpec.marginTopPt, 0.5f)
        assertEquals(54f, ir.pageSpec.marginBottomPt, 0.5f)
        assertEquals(90f, ir.pageSpec.marginLeftPt, 0.5f)
        assertEquals(72f, ir.pageSpec.marginRightPt, 0.5f)

        val paragraphs = ir.blocks.filterIsInstance<DocBlock.ParagraphBlock>()
        assertEquals(TextAlignment.CENTER, paragraphs[0].alignment)
        assertEquals(TextAlignment.JUSTIFY, paragraphs[1].alignment)
        assertEquals(24f, paragraphs[1].firstLineIndentPt, 0.5f)
        assertEquals(TextAlignment.RIGHT, paragraphs[2].alignment)

        val table = ir.blocks.filterIsInstance<DocBlock.TableBlock>().single()
        assertEquals(3, table.columnWidthWeights.size)
        assertEquals(2000f, table.columnWidthWeights[0], 0.1f)
        assertEquals(5000f, table.columnWidthWeights[1], 0.1f)
        assertEquals(3000f, table.columnWidthWeights[2], 0.1f)

        val image = ir.blocks.filterIsInstance<DocBlock.ImageBlock>().single()
        assertEquals(1200, image.originalWidthPx)
        assertEquals(600, image.originalHeightPx)

        // Verify Stage 2 PDF emission
        val pdfOut = ByteArrayOutputStream()
        val report = pipeline.convert(ByteArrayInputStream(docxBytes), pdfOut)
        assertTrue("Expected multi-page PDF because image moves to page 2 without clipping", report.pageCount >= 2)

        val reader = PdfReader(pdfOut.toByteArray())
        assertEquals(report.pageCount, reader.numberOfPages)
        assertEquals(DocumentPageSpec.A4_WIDTH_PT, reader.getPageSize(1).width, 1f)
        reader.close()
    }
}
