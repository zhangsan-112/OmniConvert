package com.omniconvert.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lowagie.text.Document
import com.lowagie.text.Element
import com.lowagie.text.PageSize
import com.lowagie.text.Paragraph
import com.lowagie.text.pdf.PdfReader
import com.lowagie.text.pdf.PdfWriter
import com.omniconvert.app.domain.engine.FontFallbackManager
import com.omniconvert.app.domain.model.ConversionOptions
import com.omniconvert.app.domain.model.ConversionType
import com.omniconvert.app.domain.model.SelectedInputFile
import com.omniconvert.app.domain.pipeline.PoiAndroidCompat
import kotlinx.coroutines.runBlocking
import org.apache.poi.util.Units
import org.apache.poi.xwpf.usermodel.ParagraphAlignment
import org.apache.poi.xwpf.usermodel.XWPFDocument
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.math.BigInteger

@RunWith(AndroidJUnit4::class)
class OmniConvertInstrumentedTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    private fun appContext(): Context = ApplicationProvider.getApplicationContext()

    private fun appContainer(): OmniConvertContainer =
        (appContext() as OmniConvertApplication).container

    private fun stageTempFile(name: String, writer: (File) -> Unit): SelectedInputFile {
        val dir = File(appContext().cacheDir, "omni_work").apply { mkdirs() }
        val file = File(dir, name)
        writer(file)
        val uri = FileProvider.getUriForFile(
            appContext(),
            "${appContext().packageName}.fileprovider",
            file
        )
        return SelectedInputFile(
            uriString = uri.toString(),
            displayName = name,
            sizeBytes = file.length()
        )
    }

    private fun createSamplePngBytes(width: Int, height: Int, colorInt: Int): ByteArray {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(colorInt)
        val paint = Paint().apply {
            color = Color.WHITE
            textSize = 36f
            isAntiAlias = true
        }
        canvas.drawText("OmniConvert Test", 30f, height / 2f, paint)
        return ByteArrayOutputStream().also { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            bmp.recycle()
        }.toByteArray()
    }

    @Test
    fun uiNavigationAndFontDiagnosticsRenderOnDevice() {
        composeRule.onNodeWithText("OmniConvert").assertIsDisplayed()
        composeRule.onNodeWithText("Word 转 PDF").assertIsDisplayed()
        composeRule.onNodeWithText("PDF 转 Word").assertIsDisplayed()

        // Navigate to Settings tab and verify FontFallbackManager diagnostic rows
        composeRule.onNodeWithText("设置").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("/system/fonts/NotoSansCJK-Regular.ttc,0")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("/system/fonts/NotoSansCJK-Regular.ttc,0")
            .performScrollTo()
            .assertIsDisplayed()

        // Navigate to History tab and back to Home
        composeRule.onNodeWithText("历史").performClick()
        composeRule.onNodeWithText("转换台").performClick()

        // Open Word -> PDF workspace
        composeRule.onNodeWithText("Word 转 PDF").performClick()
        composeRule.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasText("强制 1.35 倍舒适行距"))
        composeRule.onNodeWithText("强制 1.35 倍舒适行距").assertIsDisplayed()
        composeRule.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasText("自定义导出文件名（可选）"))
        composeRule.onNodeWithText("自定义导出文件名（可选）").assertIsDisplayed()
        composeRule.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasText("开始高保真转换"))
        composeRule.onNodeWithText("开始高保真转换").assertIsDisplayed()

        // Return to Home
        composeRule.onNodeWithContentDescription("返回").performClick()
        composeRule.onNodeWithText("高保真文档双向引擎").assertIsDisplayed()
    }

    @Test
    fun e2eDocxToPdfConversionWithRealAndroidSystemFonts() = runBlocking {
        PoiAndroidCompat.ensureConfigured()
        val pngBytes = createSamplePngBytes(900, 360, Color.rgb(40, 85, 184))

        val docxInput = stageTempFile("e2e_input.docx") { target ->
            XWPFDocument().use { doc ->
                val body = doc.document.body
                val sect = body.addNewSectPr()
                sect.addNewPgSz().apply {
                    w = BigInteger.valueOf(11906)
                    h = BigInteger.valueOf(16838)
                }
                sect.addNewPgMar().apply {
                    top = BigInteger.valueOf(1440)
                    bottom = BigInteger.valueOf(1440)
                    left = BigInteger.valueOf(1440)
                    right = BigInteger.valueOf(1440)
                }

                doc.createParagraph().apply {
                    alignment = ParagraphAlignment.CENTER
                    createRun().apply {
                        setText("OmniConvert 真机端到端测试报告")
                        isBold = true
                        fontSize = 18
                        color = "2855B8"
                    }
                }
                doc.createParagraph().apply {
                    alignment = ParagraphAlignment.BOTH
                    indentationFirstLine = 480
                    createRun().apply {
                        setText("中文、生僻字「𠮷」以及特殊符号 ★☆€¥αβγ 混排排版验证。")
                        fontSize = 12
                    }
                }

                val table = doc.createTable(2, 3)
                val grid = table.ctTbl.addNewTblGrid()
                listOf(2000L, 5000L, 3000L).forEach { grid.addNewGridCol().w = BigInteger.valueOf(it) }
                table.getRow(0).getCell(0).text = "列1"
                table.getRow(0).getCell(1).text = "列2（加宽）"
                table.getRow(0).getCell(2).text = "列3"
                table.getRow(1).getCell(0).text = "IR"
                table.getRow(1).getCell(1).text = "DocumentPageSpec + TableBlock"
                table.getRow(1).getCell(2).text = "OK"

                doc.createParagraph().createRun().addPicture(
                    ByteArrayInputStream(pngBytes),
                    XWPFDocument.PICTURE_TYPE_PNG,
                    "chart.png",
                    Units.toEMU(400.0),
                    Units.toEMU(160.0)
                )

                FileOutputStream(target).use { doc.write(it) }
            }
        }

        val stages = mutableListOf<String>()
        val result = appContainer().conversionCoordinator.execute(
            type = ConversionType.DOCX_TO_PDF,
            inputs = listOf(docxInput),
            options = ConversionOptions(enforceLineSpacing135 = true)
        ) { _, msg -> stages.add(msg) }

        assertTrue(result.outputSizeBytes > 1000L)
        assertTrue(stages.isNotEmpty())

        val pdfBytes = appContext().contentResolver.openInputStream(Uri.parse(result.outputUriString))!!
            .use { it.readBytes() }
        val reader = PdfReader(pdfBytes)
        assertTrue(reader.numberOfPages >= 1)
        reader.close()

        // Verify Android PdfRenderer actually renders the generated PDF into non-blank pixels
        val tempPdf = File(appContext().cacheDir, "verify_render.pdf").apply { writeBytes(pdfBytes) }
        try {
            val pfd = android.os.ParcelFileDescriptor.open(tempPdf, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
            pfd.use {
                PdfRenderer(it).use { renderer ->
                    assertTrue(renderer.pageCount >= 1)
                    renderer.openPage(0).use { page ->
                        val bmp = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
                        Canvas(bmp).drawColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        var nonWhitePixels = 0
                        for (x in 0 until bmp.width step 10) {
                            for (y in 0 until bmp.height step 10) {
                                if (bmp.getPixel(x, y) != Color.WHITE) nonWhitePixels++
                            }
                        }
                        bmp.recycle()
                        assertTrue("Rendered PDF page should contain visible content", nonWhitePixels > 50)
                    }
                }
            }
        } finally {
            tempPdf.delete()
        }
    }

    @Test
    fun e2ePdfToDocxAndToolboxPipelinesOnAndroidDevice() = runBlocking {
        // Build a test PDF containing orphan page numbers and wrapped Chinese + English text
        val samplePdf = stageTempFile("e2e_source.pdf") { target ->
            val doc = Document(PageSize.A4, 72f, 72f, 72f, 72f)
            PdfWriter.getInstance(doc, FileOutputStream(target))
            doc.open()
            doc.add(Paragraph().apply {
                alignment = Element.ALIGN_CENTER
                add(FontFallbackManager.processText("第 1 页", 10f))
            })
            doc.add(Paragraph().apply {
                alignment = Element.ALIGN_CENTER
                add(FontFallbackManager.processText("OmniConvert 自动化端到端测试", 18f))
            })
            doc.add(Paragraph().apply {
                firstLineIndent = 24f
                setLeading(16.2f, 0f)
                add(
                    FontFallbackManager.processText(
                        "这是一段测试 PDFBox 视觉坐标提取与自然段重组的中文长文本，即使自动折行也会在生成的 Word 文档中重新合并为完整自然段。",
                        12f
                    )
                )
            })
            doc.add(Paragraph().apply {
                firstLineIndent = 24f
                setLeading(16.2f, 0f)
                add(
                    FontFallbackManager.processText(
                        "Second paragraph verifies English extraction and orphan page filtering across pages.",
                        12f
                    )
                )
            })
            doc.newPage()
            doc.add(Paragraph().apply {
                add(FontFallbackManager.processText("第二页正文内容用于测试拆分与转图片功能。", 12f))
            })
            doc.close()
        }

        // 1. PDF -> DOCX
        val pdfToDocxResult = appContainer().conversionCoordinator.execute(
            type = ConversionType.PDF_TO_DOCX,
            inputs = listOf(samplePdf),
            options = ConversionOptions(filterOrphanPageNumbers = true, smartParagraphReassembly = true)
        ) { _, _ -> }

        assertTrue(pdfToDocxResult.outputSizeBytes > 1000L)
        appContext().contentResolver.openInputStream(Uri.parse(pdfToDocxResult.outputUriString))!!.use { stream ->
            XWPFDocument(stream).use { docx ->
                val text = docx.paragraphs.joinToString("\n") { it.text }
                assertTrue("Expected Chinese title in reassembled DOCX:\n$text", text.contains("OmniConvert"))
                assertTrue("Expected English body in reassembled DOCX:\n$text", text.contains("English extraction"))
                assertFalse("Orphan page number should be filtered", docx.paragraphs.any { it.text.trim() == "第 1 页" })
            }
        }

        // 2. PDF -> PNG Images
        val pdfToImgResult = appContainer().conversionCoordinator.execute(
            type = ConversionType.PDF_TO_IMAGES,
            inputs = listOf(samplePdf),
            options = ConversionOptions(pdfRenderDpi = 144)
        ) { _, _ -> }
        assertEquals(2, pdfToImgResult.extraOutputUris.size)
        val decodedBmp = appContext().contentResolver.openInputStream(Uri.parse(pdfToImgResult.extraOutputUris.first()))!!.use {
            BitmapFactory.decodeStream(it)
        }
        assertNotNull(decodedBmp)
        assertTrue(decodedBmp.width > 100)
        decodedBmp.recycle()

        // 3. Split PDF (page 2 only)
        val splitResult = appContainer().conversionCoordinator.execute(
            type = ConversionType.SPLIT_PDF,
            inputs = listOf(samplePdf),
            options = ConversionOptions(splitPageRangeExpression = "2")
        ) { _, _ -> }
        appContext().contentResolver.openInputStream(Uri.parse(splitResult.outputUriString))!!.use { stream ->
            val reader = PdfReader(stream)
            assertEquals(1, reader.numberOfPages)
            reader.close()
        }

        // 4. Merge PDF
        val mergeResult = appContainer().conversionCoordinator.execute(
            type = ConversionType.MERGE_PDF,
            inputs = listOf(samplePdf, SelectedInputFile(splitResult.outputUriString, splitResult.outputFileName, splitResult.outputSizeBytes)),
            options = ConversionOptions()
        ) { _, _ -> }
        appContext().contentResolver.openInputStream(Uri.parse(mergeResult.outputUriString))!!.use { stream ->
            val reader = PdfReader(stream)
            assertEquals(3, reader.numberOfPages)
            reader.close()
        }

        // 5. Images -> PDF
        val imgFile = stageTempFile("sample_img.png") { f ->
            f.writeBytes(createSamplePngBytes(800, 500, Color.rgb(13, 107, 104)))
        }
        val imgToPdfResult = appContainer().conversionCoordinator.execute(
            type = ConversionType.IMAGES_TO_PDF,
            inputs = listOf(imgFile),
            options = ConversionOptions()
        ) { _, _ -> }
        appContext().contentResolver.openInputStream(Uri.parse(imgToPdfResult.outputUriString))!!.use { stream ->
            val reader = PdfReader(stream)
            assertEquals(1, reader.numberOfPages)
            reader.close()
        }

        // 6. Text / Markdown -> PDF
        val txtFile = stageTempFile("sample_note.md") { f ->
            f.writeText("# OmniConvert Markdown 测试\n\n支持中文、生僻字「𠮷」与符号 ★☆€¥。", Charsets.UTF_8)
        }
        val txtToPdfResult = appContainer().conversionCoordinator.execute(
            type = ConversionType.TEXT_TO_PDF,
            inputs = listOf(txtFile),
            options = ConversionOptions()
        ) { _, _ -> }
        assertTrue(txtToPdfResult.outputSizeBytes > 1000L)

        // Verify ConversionHistoryRepository persisted records
        assertTrue(appContainer().historyRepository.history.value.size >= 6)
    }

    @Test
    fun e2eCustomOutputNameAndRenameFlowOnDeviceAndUi() = runBlocking {
        val samplePdf = stageTempFile("rename_src.pdf") { target ->
            val doc = Document(PageSize.A4, 72f, 72f, 72f, 72f)
            PdfWriter.getInstance(doc, FileOutputStream(target))
            doc.open()
            doc.add(Paragraph().apply { add(FontFallbackManager.processText("Page One", 14f)) })
            doc.newPage()
            doc.add(Paragraph().apply { add(FontFallbackManager.processText("Page Two", 14f)) })
            doc.close()
        }

        val container = appContainer()
        // 1. Pre-conversion custom output name + non-colliding second export
        val splitCustom1 = container.conversionCoordinator.execute(
            type = ConversionType.SPLIT_PDF,
            inputs = listOf(samplePdf),
            options = ConversionOptions(
                splitPageRangeExpression = "1",
                customOutputName = "自定义归档报告.pdf"
            )
        ) { _, _ -> }
        assertEquals("自定义归档报告.pdf", splitCustom1.outputFileName)

        val splitCustom2 = container.conversionCoordinator.execute(
            type = ConversionType.SPLIT_PDF,
            inputs = listOf(samplePdf),
            options = ConversionOptions(
                splitPageRangeExpression = "2",
                customOutputName = "自定义归档报告"
            )
        ) { _, _ -> }
        assertEquals("自定义归档报告_1.pdf", splitCustom2.outputFileName)

        // 2. Post-conversion multi-page PNG rename via DocumentFileHelper
        val pdfToImg = container.conversionCoordinator.execute(
            type = ConversionType.PDF_TO_IMAGES,
            inputs = listOf(samplePdf),
            options = ConversionOptions(pdfRenderDpi = 144, customOutputName = "扫描件")
        ) { _, _ -> }
        assertEquals("扫描件_p1.png 等 2 张", pdfToImg.outputFileName)
        assertEquals(2, pdfToImg.extraOutputUris.size)

        val renamedImages = container.fileHelper.renameOutputFiles(
            sourceUris = pdfToImg.extraOutputUris,
            newRawName = "重命名图片集",
            extension = "png"
        )
        assertEquals("重命名图片集_p1.png 等 2 张", renamedImages.displayFileName)
        assertEquals(2, renamedImages.allUris.size)
        val page2Bmp = appContext().contentResolver.openInputStream(Uri.parse(renamedImages.allUris[1]))!!.use {
            BitmapFactory.decodeStream(it)
        }
        assertNotNull(page2Bmp)
        page2Bmp.recycle()

        // 3. UI History rename flow: rename newest single-file PDF from UI dialog and assert persisted update
        val targetRecord = container.conversionCoordinator.execute(
            type = ConversionType.SPLIT_PDF,
            inputs = listOf(samplePdf),
            options = ConversionOptions(
                splitPageRangeExpression = "1-2",
                customOutputName = "待改名测试PDF"
            )
        ) { _, _ -> }
        assertEquals("待改名测试PDF.pdf", targetRecord.outputFileName)

        composeRule.onNodeWithText("历史").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("待改名测试PDF.pdf").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onAllNodesWithContentDescription("重命名").onFirst().performClick()
        composeRule.onNodeWithText("重命名导出文件").assertIsDisplayed()
        composeRule.onNodeWithText("新文件名").performTextReplacement("界面改名完成")
        composeRule.onNodeWithText("确定").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("界面改名完成.pdf").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("界面改名完成.pdf").assertIsDisplayed()

        val persisted = container.historyRepository.history.value.firstOrNull { it.id == targetRecord.historyItemId }
        assertNotNull(persisted)
        assertEquals("界面改名完成.pdf", persisted?.outputFileName)
        appContext().contentResolver.openInputStream(Uri.parse(persisted!!.outputUriString))!!.use { stream ->
            val reader = PdfReader(stream)
            assertEquals(2, reader.numberOfPages)
            reader.close()
        }
    }
}
