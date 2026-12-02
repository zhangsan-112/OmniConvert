package com.omniconvert.app

import com.omniconvert.app.domain.model.TextAlignment
import com.omniconvert.app.domain.pipeline.ExtractedPdfLine
import com.omniconvert.app.domain.pipeline.PdfParagraphReassembler
import com.omniconvert.app.domain.pipeline.PdfToolboxPipeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfParagraphReassemblerTest {

    @Test
    fun `filters orphan page numbers and merges fragmented CJK and Latin paragraph lines`() {
        val pageW = 595f
        val pageH = 842f

        val lines = listOf(
            // Top centered header page number -> should be filtered
            ExtractedPdfLine(0, "第 1 页", 275f, 320f, 40f, 10f, pageW, pageH),
            // Centered bold heading
            ExtractedPdfLine(0, "文档排版引擎设计规范", 210f, 385f, 100f, 18f, pageW, pageH, isBoldHint = true),
            // Indented Chinese paragraph across 2 wrapped lines
            ExtractedPdfLine(0, "OmniConvert 通过构建标准化的文档中", 96f, 520f, 140f, 12f, pageW, pageH),
            ExtractedPdfLine(0, "间模型，实现高还原度的本地格式转换。", 72f, 290f, 158f, 12f, pageW, pageH),
            // Second paragraph starting with indentation + English hyphenated wrap
            ExtractedPdfLine(0, "The conversion engine supports intelli-", 96f, 515f, 185f, 12f, pageW, pageH),
            ExtractedPdfLine(0, "gent layout preservation.", 72f, 210f, 203f, 12f, pageW, pageH),
            // Bottom footer page number -> should be filtered
            ExtractedPdfLine(0, "- 1 -", 285f, 310f, 800f, 10f, pageW, pageH)
        )

        val result = PdfParagraphReassembler.reassemble(lines)

        assertEquals(2, result.filteredPageNumbersCount)
        assertEquals(3, result.paragraphs.size)

        val heading = result.paragraphs[0]
        assertTrue(heading.isHeading)
        assertEquals(TextAlignment.CENTER, heading.alignment)
        assertEquals("文档排版引擎设计规范", heading.text)

        val cjkPara = result.paragraphs[1]
        assertEquals("OmniConvert 通过构建标准化的文档中间模型，实现高还原度的本地格式转换。", cjkPara.text)
        assertTrue(cjkPara.firstLineIndentPt > 0f)

        val englishPara = result.paragraphs[2]
        assertEquals("The conversion engine supports intelligent layout preservation.", englishPara.text)
        assertFalse(englishPara.text.contains("- "))
    }

    @Test
    fun `parses split page range expressions safely`() {
        assertEquals(listOf(1, 2, 3, 5, 7, 8), PdfToolboxPipeline.parsePageRangeExpression("1-3, 5, 8-7", maxPages = 10))
        assertEquals(listOf(9, 10), PdfToolboxPipeline.parsePageRangeExpression("9-20", maxPages = 10))
        assertTrue(PdfToolboxPipeline.parsePageRangeExpression("invalid", maxPages = 10).isEmpty())
    }
}
