package com.omniconvert.app.domain.model

/**
 * Supported local document & image conversion workflows in OmniConvert.
 */
enum class ConversionType(
    val title: String,
    val subtitle: String,
    val inputExtensionLabel: String,
    val outputExtension: String
) {
    DOCX_TO_PDF(
        title = "Word 转 PDF",
        subtitle = "DOCX → DocumentIR → 自动对齐排版 PDF",
        inputExtensionLabel = ".docx",
        outputExtension = "pdf"
    ),
    PDF_TO_DOCX(
        title = "PDF 转 Word",
        subtitle = "PDFBox 坐标提取 · 智能段落重组 · 过滤页码",
        inputExtensionLabel = ".pdf",
        outputExtension = "docx"
    ),
    IMAGES_TO_PDF(
        title = "图片转 PDF",
        subtitle = "多图排序合成 · 页边距与等比自适应",
        inputExtensionLabel = "JPG / PNG / WebP",
        outputExtension = "pdf"
    ),
    PDF_TO_IMAGES(
        title = "PDF 转图片",
        subtitle = "高清晰度逐页渲染为 PNG 图像",
        inputExtensionLabel = ".pdf",
        outputExtension = "png"
    ),
    TEXT_TO_PDF(
        title = "文本 / MD 转 PDF",
        subtitle = "多字体回退渲染 · 支持生僻字与特殊符号",
        inputExtensionLabel = ".txt / .md",
        outputExtension = "pdf"
    ),
    MERGE_PDF(
        title = "合并 PDF",
        subtitle = "多份 PDF 无损顺序合并",
        inputExtensionLabel = "多个 .pdf",
        outputExtension = "pdf"
    ),
    SPLIT_PDF(
        title = "拆分 PDF",
        subtitle = "按页码范围提取生成新 PDF",
        inputExtensionLabel = ".pdf",
        outputExtension = "pdf"
    )
}

enum class PagePresetOption(val label: String, val spec: DocumentPageSpec) {
    ORIGINAL("跟随原文档", DocumentPageSpec.A4),
    A4("A4 (210×297mm)", DocumentPageSpec.A4),
    LETTER("Letter (8.5×11in)", DocumentPageSpec.LETTER),
    A5("A5 (148×210mm)", DocumentPageSpec.A5)
}

enum class ImageScaleMode(val label: String) {
    FIT_MARGIN("留白等比适应"),
    FILL_WIDTH("撑满可用宽度")
}

data class ConversionOptions(
    val pagePreset: PagePresetOption = PagePresetOption.ORIGINAL,
    val enforceLineSpacing135: Boolean = true,
    val filterOrphanPageNumbers: Boolean = true,
    val smartParagraphReassembly: Boolean = true,
    val imageScaleMode: ImageScaleMode = ImageScaleMode.FIT_MARGIN,
    val imageQualityPercent: Int = 90,
    val pdfRenderDpi: Int = 200,
    val splitPageRangeExpression: String = "1-3",
    val customOutputName: String = ""
)

data class SelectedInputFile(
    val uriString: String,
    val displayName: String,
    val sizeBytes: Long,
    val mimeType: String? = null
)

data class ConversionResultSummary(
    val outputUriString: String,
    val outputFileName: String,
    val outputSizeBytes: Long,
    val durationMs: Long,
    val detailNote: String,
    val extraOutputUris: List<String> = emptyList(),
    val historyItemId: String = ""
)

sealed interface ConversionTaskState {
    data object Idle : ConversionTaskState
    data class Running(val progress: Float, val stageMessage: String) : ConversionTaskState
    data class Success(val result: ConversionResultSummary) : ConversionTaskState
    data class Error(val message: String, val technicalDetail: String? = null) : ConversionTaskState
}

data class ConversionHistoryItem(
    val id: String,
    val conversionType: ConversionType,
    val sourceFileName: String,
    val outputFileName: String,
    val outputUriString: String,
    val outputSizeBytes: Long,
    val durationMs: Long,
    val timestampMs: Long,
    val detailNote: String,
    val extraOutputUris: List<String> = emptyList()
)

enum class ThemeMode(val label: String) {
    SYSTEM("跟随系统"),
    LIGHT("浅色"),
    DARK("深色")
}

/**
 * Pure Kotlin helpers for sanitizing, formatting, and editing exported file names.
 */
object OutputFileNameUtils {

    private val ILLEGAL_FILENAME_CHARS = Regex("""[/\\:*?"<>|\x00-\x1F]+""")
    private val MULTI_PAGE_SUFFIX = Regex(""" 等 \d+ 张$""")
    private val PAGE_INDEX_SUFFIX = Regex("""_p\d+(?:_\d{8}_\d{6})?$""")
    private val TIMESTAMP_SUFFIX = Regex("""_\d{8}_\d{6}$""")

    fun stripMatchingExtension(rawName: String, expectedExtension: String): String {
        val trimmed = rawName.trim()
        val cleanExt = expectedExtension.trim().trimStart('.')
        return if (cleanExt.isNotEmpty() && trimmed.endsWith(".$cleanExt", ignoreCase = true)) {
            trimmed.dropLast(cleanExt.length + 1)
        } else {
            trimmed
        }
    }

    fun sanitizeBaseName(
        rawName: String,
        expectedExtension: String = "",
        fallback: String = "OmniConvert"
    ): String {
        val withoutExt = stripMatchingExtension(rawName, expectedExtension)
        val cleaned = withoutExt
            .replace(ILLEGAL_FILENAME_CHARS, "_")
            .replace("..", "_")
            .replace(Regex("""\s+"""), " ")
            .trim(' ', '.', '_')
        return cleaned.ifBlank { fallback }
    }

    fun formatDisplayFileName(fileNames: List<String>): String = when {
        fileNames.isEmpty() -> ""
        fileNames.size == 1 -> fileNames.first()
        else -> "${fileNames.first()} 等 ${fileNames.size} 张"
    }

    fun editableBaseNameFromDisplay(displayName: String, expectedExtension: String): String {
        val singlePart = displayName.replace(MULTI_PAGE_SUFFIX, "").trim()
        val withoutExt = stripMatchingExtension(singlePart, expectedExtension)
        val stripped = if (displayName != singlePart) {
            withoutExt.replace(PAGE_INDEX_SUFFIX, "")
        } else {
            withoutExt.replace(TIMESTAMP_SUFFIX, "")
        }
        return stripped.trim().ifBlank { withoutExt.ifBlank { "OmniConvert" } }
    }
}
