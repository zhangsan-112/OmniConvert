package com.omniconvert.app

import com.omniconvert.app.domain.engine.FontFallbackManager
import com.omniconvert.app.domain.model.DocBlock
import com.omniconvert.app.domain.model.DocumentPageSpec
import com.omniconvert.app.domain.model.OutputFileNameUtils
import com.omniconvert.app.domain.model.TableCellBlock
import com.omniconvert.app.domain.model.TextAlignment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class DocumentIRAndFontTest {

    @Before
    fun setUp() {
        FontFallbackManager.clearCache()
    }

    @Test
    fun `twips and points conversions match Word spec`() {
        assertEquals(72f, DocumentPageSpec.twipsToPoints(1440), 0.01f)
        assertEquals(1440L, DocumentPageSpec.pointsToTwips(72f))
        assertEquals(24f, DocumentPageSpec.twipsToPoints(480), 0.01f)

        val spec = DocumentPageSpec(
            widthPt = 595.28f,
            heightPt = 841.89f,
            marginTopPt = 72f,
            marginBottomPt = 72f,
            marginLeftPt = 90f,
            marginRightPt = 72f
        )
        assertEquals(433.28f, spec.usableWidthPt, 0.01f)
        assertEquals(697.89f, spec.usableHeightPt, 0.01f)
    }

    @Test
    fun `DocBlock subclasses implement structural equality properly`() {
        val t1 = DocBlock.TableBlock(
            columnWidthWeights = floatArrayOf(1f, 2f, 3f),
            rows = listOf(listOf(TableCellBlock.fromText("A"), TableCellBlock.fromText("B"), TableCellBlock.fromText("C")))
        )
        val t2 = DocBlock.TableBlock(
            columnWidthWeights = floatArrayOf(1f, 2f, 3f),
            rows = listOf(listOf(TableCellBlock.fromText("A"), TableCellBlock.fromText("B"), TableCellBlock.fromText("C")))
        )
        assertEquals(t1, t2)

        val img1 = DocBlock.ImageBlock(byteArrayOf(1, 2, 3), 100, 50, alignment = TextAlignment.CENTER)
        val img2 = DocBlock.ImageBlock(byteArrayOf(1, 2, 3), 100, 50, alignment = TextAlignment.CENTER)
        assertEquals(img1, img2)
    }

    @Test
    fun `FontFallbackManager caches BaseFont and processes mixed CJK, Latin, rare chars`() {
        // On Windows/Linux test hosts without /system/fonts, optionally register a local TTC/TTF if present
        listOf(
            "C:/Windows/Fonts/msyh.ttc,0",
            "C:/Windows/Fonts/simsun.ttc,0",
            "/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc,0"
        ).forEach { spec ->
            if (File(spec.substringBeforeLast(',')).exists()) {
                FontFallbackManager.registerAdditionalFont(spec)
            }
        }

        val fonts1 = FontFallbackManager.getOrderedBaseFonts()
        val fonts2 = FontFallbackManager.getOrderedBaseFonts()
        assertFalse("At least Helvetica fallback must be loaded", fonts1.isEmpty())
        assertEquals(fonts1.size, fonts2.size)
        assertTrue("Second call should hit cache", fonts1.first() === fonts2.first())

        val mixedText = "OmniConvert 测试：中文、生僻字「𠮷」、特殊符号 ★☆€¥αβγ"
        val phrase = FontFallbackManager.processText(mixedText, fontSizePt = 12f)
        assertNotNull(phrase)
        assertTrue(phrase.content.contains("OmniConvert"))
        assertTrue(phrase.content.contains("中文"))
    }

    @Test
    fun `OutputFileNameUtils sanitizes illegal characters, keeps internal dots, and extracts editable base`() {
        assertEquals(
            "季度汇报.v2",
            OutputFileNameUtils.sanitizeBaseName("季度汇报.v2.PDF", "pdf")
        )
        assertEquals(
            "目录_文件_名称",
            OutputFileNameUtils.sanitizeBaseName("目录/文件:名称?*<>|", "pdf")
        )
        assertEquals(
            "OmniConvert",
            OutputFileNameUtils.sanitizeBaseName("   ..///  ", "docx")
        )
        assertEquals(
            "报告草稿",
            OutputFileNameUtils.editableBaseNameFromDisplay("报告草稿_20261203_023000.pdf", "pdf")
        )
        assertEquals(
            "扫描件",
            OutputFileNameUtils.editableBaseNameFromDisplay("扫描件_p1_20261203_023000.png 等 3 张", "png")
        )
        assertEquals(
            "img_p1.png 等 2 张",
            OutputFileNameUtils.formatDisplayFileName(listOf("img_p1.png", "img_p2.png"))
        )
    }
}
