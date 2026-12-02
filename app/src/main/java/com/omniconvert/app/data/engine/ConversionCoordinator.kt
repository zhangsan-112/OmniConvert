package com.omniconvert.app.data.engine

import android.content.Context
import com.omniconvert.app.data.repository.ConversionHistoryRepository
import com.omniconvert.app.data.storage.DocumentFileHelper
import com.omniconvert.app.domain.model.ConversionHistoryItem
import com.omniconvert.app.domain.model.ConversionOptions
import com.omniconvert.app.domain.model.ConversionResultSummary
import com.omniconvert.app.domain.model.ConversionType
import com.omniconvert.app.domain.model.OutputFileNameUtils
import com.omniconvert.app.domain.model.PagePresetOption
import com.omniconvert.app.domain.model.SelectedInputFile
import com.omniconvert.app.domain.pipeline.DocxToPdfPipeline
import com.omniconvert.app.domain.pipeline.ImagesToPdfPipeline
import com.omniconvert.app.domain.pipeline.PdfToDocxPipeline
import com.omniconvert.app.domain.pipeline.PdfToolboxPipeline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileOutputStream
import java.util.UUID

/**
 * Coordinates local execution of all OmniConvert pipelines on [Dispatchers.IO],
 * saving outputs via [DocumentFileHelper] and appending entries to [ConversionHistoryRepository].
 */
class ConversionCoordinator(
    private val context: Context,
    private val fileHelper: DocumentFileHelper,
    private val historyRepository: ConversionHistoryRepository
) {

    suspend fun execute(
        type: ConversionType,
        inputs: List<SelectedInputFile>,
        options: ConversionOptions,
        onProgress: (Float, String) -> Unit
    ): ConversionResultSummary = withContext(Dispatchers.IO) {
        require(inputs.isNotEmpty()) { "请先选择需要转换的文件" }

        val startedAt = System.currentTimeMillis()
        val normalizer = AndroidImageNormalizer(jpegQuality = options.imageQualityPercent)
        val docxToPdfPipeline = DocxToPdfPipeline(imageNormalizer = normalizer)
        val pdfToDocxPipeline = PdfToDocxPipeline(context = context)
        val imagesToPdfPipeline = ImagesToPdfPipeline(imageNormalizer = normalizer)
        val toolboxPipeline = PdfToolboxPipeline(context = context, docxToPdfPipeline = docxToPdfPipeline)

        val primaryInput = inputs.first()
        val historyId = UUID.randomUUID().toString()

        val result = when (type) {
            ConversionType.DOCX_TO_PDF -> {
                val outFile = fileHelper.createOutputFile(primaryInput.displayName, "pdf", options.customOutputName)
                val overrideSpec = if (options.pagePreset == PagePresetOption.ORIGINAL) null else options.pagePreset.spec
                val report = fileHelper.openInputStream(primaryInput.uriString).use { input ->
                    FileOutputStream(outFile).use { output ->
                        docxToPdfPipeline.convert(
                            docxInputStream = input,
                            pdfOutputStream = output,
                            options = DocxToPdfPipeline.Options(
                                overridePageSpec = overrideSpec,
                                enforceMinimumLineSpacing135 = options.enforceLineSpacing135
                            ),
                            onProgress = onProgress
                        )
                    }
                }
                val shareUri = fileHelper.getShareableUri(outFile).toString()
                ConversionResultSummary(
                    outputUriString = shareUri,
                    outputFileName = outFile.name,
                    outputSizeBytes = outFile.length(),
                    durationMs = System.currentTimeMillis() - startedAt,
                    detailNote = "${report.pageCount} 页 · ${report.paragraphCount} 段落 · ${report.tableCount} 表格 · ${report.imageCount} 图片"
                )
            }

            ConversionType.PDF_TO_DOCX -> {
                val outFile = fileHelper.createOutputFile(primaryInput.displayName, "docx", options.customOutputName)
                val report = fileHelper.openInputStream(primaryInput.uriString).use { input ->
                    FileOutputStream(outFile).use { output ->
                        pdfToDocxPipeline.convert(
                            pdfInputStream = input,
                            docxOutputStream = output,
                            options = PdfToDocxPipeline.Options(
                                filterOrphanPageNumbers = options.filterOrphanPageNumbers,
                                smartParagraphReassembly = options.smartParagraphReassembly
                            ),
                            onProgress = onProgress
                        )
                    }
                }
                val shareUri = fileHelper.getShareableUri(outFile).toString()
                ConversionResultSummary(
                    outputUriString = shareUri,
                    outputFileName = outFile.name,
                    outputSizeBytes = outFile.length(),
                    durationMs = System.currentTimeMillis() - startedAt,
                    detailNote = "${report.pageCount} 页 · 重组 ${report.paragraphCount} 自然段 · 合并 ${report.mergedLinesCount} 断行 · 过滤 ${report.filteredPageNumbersCount} 页码"
                )
            }

            ConversionType.IMAGES_TO_PDF -> {
                val baseName = if (inputs.size == 1) primaryInput.displayName else "Images_${inputs.size}"
                val outFile = fileHelper.createOutputFile(baseName, "pdf", options.customOutputName)
                val streams = inputs.map { it.mimeType to fileHelper.openInputStream(it.uriString) }
                val report = try {
                    FileOutputStream(outFile).use { output ->
                        imagesToPdfPipeline.convert(
                            imageStreams = streams,
                            pdfOutputStream = output,
                            options = ImagesToPdfPipeline.Options(
                                pageSpec = options.pagePreset.spec,
                                scaleMode = options.imageScaleMode
                            ),
                            onProgress = onProgress
                        )
                    }
                } finally {
                    streams.forEach { runCatching { it.second.close() } }
                }
                val shareUri = fileHelper.getShareableUri(outFile).toString()
                ConversionResultSummary(
                    outputUriString = shareUri,
                    outputFileName = outFile.name,
                    outputSizeBytes = outFile.length(),
                    durationMs = System.currentTimeMillis() - startedAt,
                    detailNote = "共合成 ${report.pageCount} 页 PDF"
                )
            }

            ConversionType.PDF_TO_IMAGES -> {
                val tempPdf = fileHelper.copyUriToTempFile(primaryInput.uriString, "render_", ".pdf")
                try {
                    val generatedUris = mutableListOf<String>()
                    val generatedNames = mutableListOf<String>()
                    var totalSize = 0L
                    val customBase = if (options.customOutputName.isNotBlank()) {
                        OutputFileNameUtils.sanitizeBaseName(options.customOutputName, "png")
                    } else {
                        ""
                    }
                    val pageCount = toolboxPipeline.pdfToImages(
                        pdfFile = tempPdf,
                        dpi = options.pdfRenderDpi,
                        onPageRendered = { pageNum, _, pngWriter ->
                            val outImg = fileHelper.createOutputFile(
                                "${primaryInput.displayName.substringBeforeLast('.')}_p$pageNum",
                                "png",
                                if (customBase.isNotBlank()) "${customBase}_p$pageNum" else ""
                            )
                            fileHelper.writeStream(outImg, pngWriter)
                            generatedNames.add(outImg.name)
                            totalSize += outImg.length()
                            generatedUris.add(fileHelper.getShareableUri(outImg).toString())
                        },
                        onProgress = onProgress
                    )
                    require(generatedUris.isNotEmpty()) { "未能从 PDF 渲染出图片页面" }
                    ConversionResultSummary(
                        outputUriString = generatedUris.first(),
                        outputFileName = OutputFileNameUtils.formatDisplayFileName(generatedNames),
                        outputSizeBytes = totalSize,
                        durationMs = System.currentTimeMillis() - startedAt,
                        detailNote = "已导出 $pageCount 张 PNG（${options.pdfRenderDpi} DPI）",
                        extraOutputUris = generatedUris
                    )
                } finally {
                    tempPdf.delete()
                }
            }

            ConversionType.TEXT_TO_PDF -> {
                val outFile = fileHelper.createOutputFile(primaryInput.displayName, "pdf", options.customOutputName)
                val pageCount = fileHelper.openInputStream(primaryInput.uriString).use { input ->
                    FileOutputStream(outFile).use { output ->
                        toolboxPipeline.textToPdf(
                            textInputStream = input,
                            pageSpec = options.pagePreset.spec,
                            pdfOutputStream = output,
                            onProgress = onProgress
                        )
                    }
                }
                val shareUri = fileHelper.getShareableUri(outFile).toString()
                ConversionResultSummary(
                    outputUriString = shareUri,
                    outputFileName = outFile.name,
                    outputSizeBytes = outFile.length(),
                    durationMs = System.currentTimeMillis() - startedAt,
                    detailNote = "文本排版完成 · 共 $pageCount 页"
                )
            }

            ConversionType.MERGE_PDF -> {
                val outFile = fileHelper.createOutputFile("Merged_${inputs.size}_PDFs", "pdf", options.customOutputName)
                val streams = inputs.map { fileHelper.openInputStream(it.uriString) }
                val mergedDocs = try {
                    FileOutputStream(outFile).use { output ->
                        toolboxPipeline.mergePdfs(streams, output, onProgress)
                    }
                } finally {
                    streams.forEach { runCatching { it.close() } }
                }
                val shareUri = fileHelper.getShareableUri(outFile).toString()
                ConversionResultSummary(
                    outputUriString = shareUri,
                    outputFileName = outFile.name,
                    outputSizeBytes = outFile.length(),
                    durationMs = System.currentTimeMillis() - startedAt,
                    detailNote = "已合并 $mergedDocs 份 PDF 文档"
                )
            }

            ConversionType.SPLIT_PDF -> {
                val outFile = fileHelper.createOutputFile("${primaryInput.displayName.substringBeforeLast('.')}_split", "pdf", options.customOutputName)
                val extractedCount = fileHelper.openInputStream(primaryInput.uriString).use { input ->
                    FileOutputStream(outFile).use { output ->
                        toolboxPipeline.splitPdf(
                            pdfInputStream = input,
                            rangeExpression = options.splitPageRangeExpression,
                            outputStream = output,
                            onProgress = onProgress
                        )
                    }
                }
                val shareUri = fileHelper.getShareableUri(outFile).toString()
                ConversionResultSummary(
                    outputUriString = shareUri,
                    outputFileName = outFile.name,
                    outputSizeBytes = outFile.length(),
                    durationMs = System.currentTimeMillis() - startedAt,
                    detailNote = "按范围「${options.splitPageRangeExpression}」提取 $extractedCount 页"
                )
            }
        }

        val finalResult = result.copy(historyItemId = historyId)

        val sourceLabel = if (inputs.size == 1) {
            primaryInput.displayName
        } else {
            "${primaryInput.displayName} 等 ${inputs.size} 个文件"
        }

        historyRepository.addRecord(
            ConversionHistoryItem(
                id = historyId,
                conversionType = type,
                sourceFileName = sourceLabel,
                outputFileName = finalResult.outputFileName,
                outputUriString = finalResult.outputUriString,
                outputSizeBytes = finalResult.outputSizeBytes,
                durationMs = finalResult.durationMs,
                timestampMs = System.currentTimeMillis(),
                detailNote = finalResult.detailNote,
                extraOutputUris = finalResult.extraOutputUris
            )
        )

        finalResult
    }
}
