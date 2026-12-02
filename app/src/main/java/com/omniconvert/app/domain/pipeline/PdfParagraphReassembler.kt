package com.omniconvert.app.domain.pipeline

import com.omniconvert.app.domain.model.TextAlignment
import kotlin.math.abs

/**
 * Raw visual text line extracted from a PDF page via PDFTextStripper (sortByPosition = true).
 */
data class ExtractedPdfLine(
    val pageIndex: Int,
    val text: String,
    val minX: Float,
    val maxX: Float,
    val baselineY: Float,
    val fontSizePt: Float,
    val pageWidthPt: Float,
    val pageHeightPt: Float,
    val isBoldHint: Boolean = false
)

/**
 * Reassembled natural paragraph emitted after fragment-line merging & orphan page number filtering.
 */
data class ReassembledParagraph(
    val text: String,
    val fontSizePt: Float = 12f,
    val isBold: Boolean = false,
    val isHeading: Boolean = false,
    val alignment: TextAlignment = TextAlignment.LEFT,
    val firstLineIndentPt: Float = 0f,
    val pageIndex: Int = 0
)

/**
 * Pure-Kotlin intelligent paragraph reassembly engine for PDF → Word conversion.
 *
 * Responsibilities:
 * 1. Merge visual line fragments sharing the same horizontal baseline band.
 * 2. Filter orphan header/footer page numbers (`1`, `- 2 -`, `Page 3 of 10`, `第 3 页`, etc.).
 * 3. Reconstruct natural paragraphs from wrapped PDF lines using vertical line-gap heuristics,
 *    left-margin indentation shifts, sentence-terminal punctuation & line-fill ratio, and
 *    heading/list-item boundaries — joining CJK characters without bogus spaces and handling
 *    Latin word/hyphen continuation cleanly.
 */
object PdfParagraphReassembler {

    data class Config(
        val filterOrphanPageNumbers: Boolean = true,
        val smartReassembly: Boolean = true
    )

    data class ReassemblyResult(
        val paragraphs: List<ReassembledParagraph>,
        val filteredPageNumbersCount: Int,
        val mergedLinesCount: Int
    )

    private val PAGE_NUMBER_PATTERNS = listOf(
        Regex("""^\d{1,4}$"""),
        Regex("""^[-—–·•\s]*\d{1,4}[-—–·•\s]*$"""),
        Regex("""^\[\s*\d{1,4}\s*]$"""),
        Regex("""^\(\s*\d{1,4}\s*\)$"""),
        Regex("""^(?i)page\s*\d{1,4}(\s*(of|/)\s*\d{1,4})?$"""),
        Regex("""^第\s*\d{1,4}\s*页(\s*/\s*共\s*\d{1,4}\s*页)?$"""),
        Regex("""^共\s*\d{1,4}\s*页\s*第\s*\d{1,4}\s*页$"""),
        Regex("""^\d{1,4}\s*/\s*\d{1,4}$"""),
        Regex("""^(?i)[ivxlcdm]{1,6}$""")
    )

    private val LIST_ITEM_PREFIX = Regex(
        """^(?:[•●○▪▫◆◇▶\-–—*]|\d{1,3}[.、)）]|[(（]\d{1,3}[)）]|第[一二三四五六七八九十百千0-9]+[章节条款])\s*"""
    )

    private val SENTENCE_END_CHARS = setOf('。', '！', '？', '.', '!', '?', '；', ';', '：', ':', '”', '"', '）', ')')

    fun reassemble(
        rawLines: List<ExtractedPdfLine>,
        config: Config = Config()
    ): ReassemblyResult {
        if (rawLines.isEmpty()) {
            return ReassemblyResult(emptyList(), filteredPageNumbersCount = 0, mergedLinesCount = 0)
        }

        val pages = rawLines.groupBy { it.pageIndex }.toSortedMap()
        val allParagraphs = mutableListOf<ReassembledParagraph>()
        var filteredCount = 0
        var mergedCount = 0

        for ((_, pageLines) in pages) {
            val consolidated = consolidateSameBaselineFragments(pageLines)
            val filtered = mutableListOf<ExtractedPdfLine>()

            for (line in consolidated) {
                val trimmed = line.text.trim()
                if (trimmed.isEmpty()) continue
                if (config.filterOrphanPageNumbers && isOrphanPageNumber(line, consolidated)) {
                    filteredCount++
                    continue
                }
                filtered.add(line.copy(text = trimmed))
            }

            if (filtered.isEmpty()) continue

            if (!config.smartReassembly) {
                for (line in filtered) {
                    allParagraphs.add(
                        ReassembledParagraph(
                            text = line.text,
                            fontSizePt = line.fontSizePt.coerceIn(8f, 48f),
                            isBold = line.isBoldHint,
                            pageIndex = line.pageIndex
                        )
                    )
                }
                continue
            }

            val bodyFontSize = computeMedianFontSize(filtered)
            val bodyLeftMargin = computeBodyLeftMargin(filtered)
            val bodyRightEdge = filtered.maxOf { it.maxX }
            val bodyWidth = (bodyRightEdge - bodyLeftMargin).coerceAtLeast(100f)

            val buffer = StringBuilder(filtered.first().text)
            var currentStartLine = filtered.first()
            var previousLine = filtered.first()
            var currentIsHeading = isHeadingLine(currentStartLine, bodyFontSize)

            fun flushCurrentParagraph() {
                val text = buffer.toString().trim()
                if (text.isNotEmpty()) {
                    val indent = (currentStartLine.minX - bodyLeftMargin)
                        .takeIf { it > currentStartLine.fontSizePt * 0.9f && !currentIsHeading }
                        ?: 0f
                    val alignment = inferAlignment(currentStartLine, bodyLeftMargin, bodyRightEdge)
                    allParagraphs.add(
                        ReassembledParagraph(
                            text = text,
                            fontSizePt = currentStartLine.fontSizePt.coerceIn(8f, 48f),
                            isBold = currentStartLine.isBoldHint || currentIsHeading,
                            isHeading = currentIsHeading,
                            alignment = alignment,
                            firstLineIndentPt = indent.coerceIn(0f, 72f),
                            pageIndex = currentStartLine.pageIndex
                        )
                    )
                }
                buffer.setLength(0)
            }

            for (i in 1 until filtered.size) {
                val nextLine = filtered[i]
                val nextIsHeading = isHeadingLine(nextLine, bodyFontSize)

                if (shouldStartNewParagraph(
                        prev = previousLine,
                        next = nextLine,
                        bodyFontSize = bodyFontSize,
                        bodyLeftMargin = bodyLeftMargin,
                        bodyWidth = bodyWidth,
                        prevIsHeading = currentIsHeading,
                        nextIsHeading = nextIsHeading
                    )
                ) {
                    flushCurrentParagraph()
                    buffer.append(nextLine.text)
                    currentStartLine = nextLine
                    currentIsHeading = nextIsHeading
                } else {
                    appendJoinedText(buffer, nextLine.text)
                    mergedCount++
                }
                previousLine = nextLine
            }
            flushCurrentParagraph()
        }

        return ReassemblyResult(
            paragraphs = allParagraphs,
            filteredPageNumbersCount = filteredCount,
            mergedLinesCount = mergedCount
        )
    }

    /**
     * Checks if a visual line is an isolated header/footer page number.
     */
    fun isOrphanPageNumber(
        line: ExtractedPdfLine,
        pageLines: List<ExtractedPdfLine>
    ): Boolean {
        val trimmed = line.text.trim()
        if (trimmed.isEmpty() || trimmed.length > 24) return false

        val matchesPattern = PAGE_NUMBER_PATTERNS.any { it.matches(trimmed) }
        if (!matchesPattern) return false

        val pageH = line.pageHeightPt.coerceAtLeast(100f)
        val inHeaderOrFooterZone = line.baselineY <= pageH * 0.14f || line.baselineY >= pageH * 0.86f
        val isSingleLineOnBand = pageLines.count { other ->
            abs(other.baselineY - line.baselineY) <= maxOf(4f, line.fontSizePt * 0.5f)
        } <= 1
        val isCenteredHorizontally = run {
            val center = (line.minX + line.maxX) / 2f
            abs(center - line.pageWidthPt / 2f) <= line.pageWidthPt * 0.22f
        }
        val isRoman = Regex("""^(?i)[ivxlcdm]{1,6}$""").matches(trimmed)
        if (isRoman && !inHeaderOrFooterZone) return false

        return (inHeaderOrFooterZone && isSingleLineOnBand) ||
            (isSingleLineOnBand && isCenteredHorizontally && trimmed.length <= 14)
    }

    /**
     * Merges fragments emitted at virtually the same Y coordinate by PDFBox into single visual lines.
     */
    private fun consolidateSameBaselineFragments(lines: List<ExtractedPdfLine>): List<ExtractedPdfLine> {
        val sorted = lines
            .filter { it.text.isNotBlank() }
            .sortedWith(compareBy<ExtractedPdfLine> { it.baselineY }.thenBy { it.minX })

        if (sorted.isEmpty()) return emptyList()

        val result = mutableListOf<ExtractedPdfLine>()
        var current = sorted.first()

        for (i in 1 until sorted.size) {
            val candidate = sorted[i]
            val yTolerance = maxOf(2.5f, minOf(current.fontSizePt, candidate.fontSizePt) * 0.42f)
            if (abs(candidate.baselineY - current.baselineY) <= yTolerance) {
                val gap = candidate.minX - current.maxX
                val separator = if (gap > candidate.fontSizePt * 0.22f && !endsWithCjk(current.text) && !startsWithCjk(candidate.text)) {
                    " "
                } else {
                    ""
                }
                current = current.copy(
                    text = current.text.trimEnd() + separator + candidate.text.trimStart(),
                    minX = minOf(current.minX, candidate.minX),
                    maxX = maxOf(current.maxX, candidate.maxX),
                    fontSizePt = (current.fontSizePt + candidate.fontSizePt) / 2f,
                    isBoldHint = current.isBoldHint && candidate.isBoldHint
                )
            } else {
                result.add(current)
                current = candidate
            }
        }
        result.add(current)
        return result
    }

    private fun shouldStartNewParagraph(
        prev: ExtractedPdfLine,
        next: ExtractedPdfLine,
        bodyFontSize: Float,
        bodyLeftMargin: Float,
        bodyWidth: Float,
        prevIsHeading: Boolean,
        nextIsHeading: Boolean
    ): Boolean {
        if (prevIsHeading || nextIsHeading) return true
        if (LIST_ITEM_PREFIX.containsMatchIn(next.text)) return true

        val avgFontSize = ((prev.fontSizePt + next.fontSizePt) / 2f).coerceAtLeast(8f)
        val verticalGap = next.baselineY - prev.baselineY

        // Large vertical paragraph gap (> 1.85x line height) or reverse jump
        if (verticalGap < -2f || verticalGap > avgFontSize * 1.85f) {
            return true
        }

        // First-line indent on the next line relative to page left margin
        val nextIndented = (next.minX - bodyLeftMargin) > avgFontSize * 1.15f
        if (nextIndented) {
            return true
        }

        // Previous line terminated well before the right margin AND ended with terminal punctuation
        val prevWidth = (prev.maxX - bodyLeftMargin).coerceAtLeast(0f)
        val prevEndedShort = prevWidth < bodyWidth * 0.74f
        val prevEndsSentence = prev.text.trimEnd().lastOrNull()?.let { it in SENTENCE_END_CHARS } == true
        if (prevEndedShort && prevEndsSentence) {
            return true
        }

        // Noticeable font size transition between consecutive lines
        if (abs(next.fontSizePt - prev.fontSizePt) >= maxOf(2f, bodyFontSize * 0.18f)) {
            return true
        }

        return false
    }

    private fun appendJoinedText(buffer: StringBuilder, nextText: String) {
        val prevTrimmed = buffer.toString().trimEnd()
        val nextTrimmed = nextText.trimStart()
        if (prevTrimmed.isEmpty()) {
            buffer.append(nextTrimmed)
            return
        }
        if (nextTrimmed.isEmpty()) return

        // Handle soft English hyphenation at line break (e.g., "convert-\ning" -> "converting")
        if (prevTrimmed.endsWith('-') &&
            prevTrimmed.length >= 2 &&
            prevTrimmed[prevTrimmed.length - 2].isLetter() &&
            nextTrimmed.first().isLowerCase()
        ) {
            buffer.setLength(prevTrimmed.length - 1)
            buffer.append(nextTrimmed)
            return
        }

        val lastChar = prevTrimmed.last()
        val firstChar = nextTrimmed.first()
        val needSpace = !isCjkOrFullWidth(lastChar) && !isCjkOrFullWidth(firstChar)

        buffer.setLength(prevTrimmed.length)
        if (needSpace) buffer.append(' ')
        buffer.append(nextTrimmed)
    }

    private fun computeMedianFontSize(lines: List<ExtractedPdfLine>): Float {
        val sorted = lines.map { it.fontSizePt }.filter { it > 0f }.sorted()
        if (sorted.isEmpty()) return 12f
        return sorted[sorted.size / 2]
    }

    private fun computeBodyLeftMargin(lines: List<ExtractedPdfLine>): Float {
        val sortedX = lines.map { it.minX }.sorted()
        if (sortedX.isEmpty()) return 72f
        // Take the 15th percentile so isolated centered titles don't skew left margin
        val idx = (sortedX.size * 0.15f).toInt().coerceIn(0, sortedX.lastIndex)
        return sortedX[idx]
    }

    private fun isHeadingLine(line: ExtractedPdfLine, bodyFontSize: Float): Boolean {
        val sizeRatio = line.fontSizePt / bodyFontSize.coerceAtLeast(1f)
        if (sizeRatio >= 1.22f) return true
        if (line.isBoldHint && line.text.length <= 48 && !line.text.endsWith('。') && !line.text.endsWith('.')) {
            return true
        }
        return false
    }

    private fun inferAlignment(
        line: ExtractedPdfLine,
        bodyLeftMargin: Float,
        bodyRightEdge: Float
    ): TextAlignment {
        val lineCenter = (line.minX + line.maxX) / 2f
        val pageCenter = line.pageWidthPt / 2f
        val lineWidth = (line.maxX - line.minX).coerceAtLeast(0f)
        val bodyWidth = (bodyRightEdge - bodyLeftMargin).coerceAtLeast(100f)

        if (lineWidth < bodyWidth * 0.72f && abs(lineCenter - pageCenter) <= line.pageWidthPt * 0.08f) {
            return TextAlignment.CENTER
        }
        if (lineWidth < bodyWidth * 0.55f && abs(line.maxX - bodyRightEdge) <= 12f && (line.minX - bodyLeftMargin) > bodyWidth * 0.35f) {
            return TextAlignment.RIGHT
        }
        return TextAlignment.LEFT
    }

    private fun endsWithCjk(text: String): Boolean =
        text.trimEnd().lastOrNull()?.let { isCjkOrFullWidth(it) } == true

    private fun startsWithCjk(text: String): Boolean =
        text.trimStart().firstOrNull()?.let { isCjkOrFullWidth(it) } == true

    private fun isCjkOrFullWidth(ch: Char): Boolean {
        val code = ch.code
        return code in 0x4E00..0x9FFF ||
            code in 0x3400..0x4DBF ||
            code in 0x3000..0x303F ||
            code in 0xFF00..0xFFEF ||
            code in 0x2E80..0x2EFF
    }
}
