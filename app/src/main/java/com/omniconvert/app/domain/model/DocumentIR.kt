package com.omniconvert.app.domain.model

import kotlin.math.roundToLong

/**
 * Page dimensions and margins measured in PDF points (1 inch = 72 pt, 1 pt = 20 twips).
 */
data class DocumentPageSpec(
    val widthPt: Float = A4_WIDTH_PT,
    val heightPt: Float = A4_HEIGHT_PT,
    val marginTopPt: Float = DEFAULT_MARGIN_PT,
    val marginBottomPt: Float = DEFAULT_MARGIN_PT,
    val marginLeftPt: Float = DEFAULT_MARGIN_PT,
    val marginRightPt: Float = DEFAULT_MARGIN_PT
) {
    val usableWidthPt: Float
        get() = (widthPt - marginLeftPt - marginRightPt).coerceAtLeast(36f)

    val usableHeightPt: Float
        get() = (heightPt - marginTopPt - marginBottomPt).coerceAtLeast(36f)

    companion object {
        const val A4_WIDTH_PT = 595.28f
        const val A4_HEIGHT_PT = 841.89f
        const val LETTER_WIDTH_PT = 612f
        const val LETTER_HEIGHT_PT = 792f
        const val A5_WIDTH_PT = 419.53f
        const val A5_HEIGHT_PT = 595.28f
        const val DEFAULT_MARGIN_PT = 72f // 1 inch = 1440 twips
        const val TWIPS_PER_POINT = 20f

        val A4 = DocumentPageSpec()
        val LETTER = DocumentPageSpec(widthPt = LETTER_WIDTH_PT, heightPt = LETTER_HEIGHT_PT)
        val A5 = DocumentPageSpec(
            widthPt = A5_WIDTH_PT,
            heightPt = A5_HEIGHT_PT,
            marginTopPt = 48f,
            marginBottomPt = 48f,
            marginLeftPt = 48f,
            marginRightPt = 48f
        )

        fun twipsToPoints(twips: Number): Float = twips.toFloat() / TWIPS_PER_POINT

        fun pointsToTwips(points: Float): Long = (points * TWIPS_PER_POINT).roundToLong()
    }
}

enum class TextAlignment {
    LEFT,
    CENTER,
    RIGHT,
    JUSTIFY
}

/**
 * Inline formatted text run inside a [DocBlock.ParagraphBlock].
 */
data class TextRunSpec(
    val text: String,
    val fontSizePt: Float = 12f,
    val textColorHex: String = "#1A1A1A",
    val isBold: Boolean = false,
    val isItalic: Boolean = false,
    val isUnderline: Boolean = false
)

/**
 * Single cell inside a [DocBlock.TableBlock].
 */
data class TableCellBlock(
    val paragraphs: List<DocBlock.ParagraphBlock> = emptyList(),
    val backgroundColorHex: String? = null,
    val borderColorHex: String = "#CFD8DC",
    val colSpan: Int = 1,
    val rowSpan: Int = 1,
    val isHeader: Boolean = false,
    val paddingPt: Float = 6f,
    val alignment: TextAlignment = TextAlignment.LEFT
) {
    val plainText: String
        get() = paragraphs.joinToString(separator = "\n") { it.text }

    companion object {
        fun fromText(
            text: String,
            fontSizePt: Float = 10.5f,
            isBold: Boolean = false,
            isHeader: Boolean = false,
            alignment: TextAlignment = TextAlignment.LEFT,
            backgroundColorHex: String? = null
        ): TableCellBlock = TableCellBlock(
            paragraphs = listOf(
                DocBlock.ParagraphBlock(
                    text = text,
                    alignment = alignment,
                    fontSizePt = fontSizePt,
                    isBold = isBold,
                    spacingAfterPt = 2f
                )
            ),
            backgroundColorHex = backgroundColorHex,
            isHeader = isHeader,
            alignment = alignment
        )
    }
}

/**
 * Intermediate document block representation shared across format conversion pipelines.
 */
sealed class DocBlock {

    data class ParagraphBlock(
        val text: String,
        val alignment: TextAlignment = TextAlignment.LEFT,
        val firstLineIndentPt: Float = 0f,
        val lineSpacingMultiplier: Float = 1.35f,
        val fontSizePt: Float = 12f,
        val textColorHex: String = "#1A1A1A",
        val isBold: Boolean = false,
        val isItalic: Boolean = false,
        val spacingBeforePt: Float = 0f,
        val spacingAfterPt: Float = 6f,
        val runs: List<TextRunSpec> = emptyList()
    ) : DocBlock()

    data class TableBlock(
        val columnWidthWeights: FloatArray,
        val rows: List<List<TableCellBlock>>,
        val widthPercentage: Float = 100f,
        val spacingBeforePt: Float = 6f,
        val spacingAfterPt: Float = 8f
    ) : DocBlock() {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is TableBlock) return false
            return columnWidthWeights.contentEquals(other.columnWidthWeights) &&
                rows == other.rows &&
                widthPercentage == other.widthPercentage &&
                spacingBeforePt == other.spacingBeforePt &&
                spacingAfterPt == other.spacingAfterPt
        }

        override fun hashCode(): Int {
            var result = columnWidthWeights.contentHashCode()
            result = 31 * result + rows.hashCode()
            result = 31 * result + widthPercentage.hashCode()
            result = 31 * result + spacingBeforePt.hashCode()
            result = 31 * result + spacingAfterPt.hashCode()
            return result
        }
    }

    data class ImageBlock(
        val imageBytes: ByteArray,
        val originalWidthPx: Int,
        val originalHeightPx: Int,
        val displayWidthPt: Float? = null,
        val displayHeightPt: Float? = null,
        val alignment: TextAlignment = TextAlignment.CENTER,
        val mimeType: String? = null,
        val spacingBeforePt: Float = 6f,
        val spacingAfterPt: Float = 8f
    ) : DocBlock() {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is ImageBlock) return false
            return imageBytes.contentEquals(other.imageBytes) &&
                originalWidthPx == other.originalWidthPx &&
                originalHeightPx == other.originalHeightPx &&
                displayWidthPt == other.displayWidthPt &&
                displayHeightPt == other.displayHeightPt &&
                alignment == other.alignment &&
                mimeType == other.mimeType
        }

        override fun hashCode(): Int {
            var result = imageBytes.contentHashCode()
            result = 31 * result + originalWidthPx
            result = 31 * result + originalHeightPx
            result = 31 * result + (displayWidthPt?.hashCode() ?: 0)
            result = 31 * result + (displayHeightPt?.hashCode() ?: 0)
            result = 31 * result + alignment.hashCode()
            result = 31 * result + (mimeType?.hashCode() ?: 0)
            return result
        }
    }

    data object PageBreakBlock : DocBlock()
}

/**
 * Full intermediate representation of a normalized document ready for PDF/DOCX emission.
 */
data class DocumentIR(
    val pageSpec: DocumentPageSpec = DocumentPageSpec.A4,
    val blocks: List<DocBlock> = emptyList(),
    val title: String? = null,
    val sourceFormat: String = "docx"
)
