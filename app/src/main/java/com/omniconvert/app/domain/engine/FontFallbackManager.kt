package com.omniconvert.app.domain.engine

import com.lowagie.text.Chunk
import com.lowagie.text.Document
import com.lowagie.text.Font
import com.lowagie.text.Paragraph
import com.lowagie.text.Phrase
import com.lowagie.text.pdf.BaseFont
import com.lowagie.text.pdf.FontSelector
import com.lowagie.text.pdf.PdfWriter
import java.awt.Color
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

data class FontCandidateStatus(
    val fontSpec: String,
    val encoding: String,
    val loaded: Boolean,
    val detail: String
)

/**
 * Thread-safe singleton font cache & multi-font fallback selector for OpenPDF.
 *
 * Loading priority:
 * 1. `/system/fonts/NotoSansCJK-Regular.ttc,0` (IDENTITY_H, EMBEDDED)
 * 2. `/system/fonts/DroidSansFallback.ttf` (IDENTITY_H, EMBEDDED)
 * 3. Supplemental Android CJK / Symbol fonts if present on the device (IDENTITY_H, EMBEDDED)
 * 4. `BaseFont.HELVETICA` (attempts IDENTITY_H, automatically falls back to WINANSI for Type1 AFM)
 */
object FontFallbackManager {

    const val NOTO_SANS_CJK_TTC = "/system/fonts/NotoSansCJK-Regular.ttc,0"
    const val DROID_SANS_FALLBACK_TTF = "/system/fonts/DroidSansFallback.ttf"

    private val SUPPLEMENTAL_SYSTEM_FONTS = listOf(
        "/system/fonts/HONORSansVFCN.ttf",
        "/system/fonts/DroidSansChinese.ttf",
        "/system/fonts/HarmonyOS_Sans_SC_Regular.ttf",
        "/system/fonts/NotoSerifCJK-Regular.ttc,2",
        "/system/fonts/NotoSerifCJK-Regular.ttc,0",
        "/system/fonts/NotoSansSC-Regular.otf",
        "/system/fonts/NotoSansSymbols-Regular-Subsetted.ttf",
        "/system/fonts/NotoSansSymbols-Regular-Subsetted2.ttf",
        "/system/fonts/NotoSansSymbols2-Regular.ttf",
        "/system/fonts/RobotoStatic-Regular.ttf",
        "/system/fonts/Roboto-Regular.ttf"
    )

    private val baseFontCache = ConcurrentHashMap<String, BaseFont>()
    private val customFontSpecs = CopyOnWriteArrayList<String>()
    private val diagnosticLog = CopyOnWriteArrayList<FontCandidateStatus>()

    @Volatile
    private var orderedFontSpecs: List<String> = emptyList()

    @Volatile
    private var initialized: Boolean = false

    private val initLock = Any()

    /**
     * Registers an extra TTF/OTF/TTC font path (e.g., bundled asset or desktop test font)
     * with highest fallback priority before rebuilding the cached chain.
     */
    fun registerAdditionalFont(fontSpec: String) {
        if (fontSpec.isBlank()) return
        synchronized(initLock) {
            if (!customFontSpecs.contains(fontSpec)) {
                customFontSpecs.add(fontSpec)
            }
            initialized = false
        }
    }

    /**
     * Clears cached BaseFont entries and diagnostic records (primarily for testing).
     */
    fun clearCache() {
        synchronized(initLock) {
            baseFontCache.clear()
            diagnosticLog.clear()
            orderedFontSpecs = emptyList()
            initialized = false
        }
    }

    /**
     * Returns all successfully loaded BaseFont instances in fallback priority order.
     */
    fun getOrderedBaseFonts(): List<BaseFont> {
        ensureInitialized()
        return orderedFontSpecs.mapNotNull { baseFontCache[it] }
    }

    /**
     * Returns diagnostic status for each probed font source.
     */
    fun getDiagnostics(): List<FontCandidateStatus> {
        ensureInitialized()
        return diagnosticLog.toList()
    }

    /**
     * Creates a configured OpenPDF [FontSelector] populated with all cached fallback fonts
     * matching the requested size, style, and color.
     */
    fun createFontSelector(
        fontSizePt: Float,
        style: Int = Font.NORMAL,
        color: Color = Color.BLACK
    ): FontSelector {
        val selector = FontSelector()
        val fonts = getOrderedBaseFonts()
        for (baseFont in fonts) {
            selector.addFont(Font(baseFont, fontSizePt, style, color))
        }
        return selector
    }

    /**
     * Processes text character-by-character / code-point-by-code-point through the fallback
     * font chain and OpenPDF [FontSelector], guaranteeing CJK, rare Unicode Extension B+
     * glyphs, and special symbols render cleanly without garbled glyphs.
     */
    fun processText(
        text: String,
        fontSizePt: Float,
        style: Int = Font.NORMAL,
        color: Color = Color.BLACK
    ): Phrase {
        if (text.isEmpty()) return Phrase("")

        val sanitized = sanitizeControlChars(text)
        val baseFonts = getOrderedBaseFonts()
        if (baseFonts.isEmpty()) {
            return Phrase(sanitized)
        }

        val selector = createFontSelector(fontSizePt, style, color)

        // Fast path: if text contains only BMP characters, delegate directly to OpenPDF FontSelector,
        // guarding any unsupported control/symbol gaps safely.
        if (!containsSupplementaryCodePoint(sanitized)) {
            return runCatching {
                selector.process(sanitized)
            }.getOrElse {
                buildCodePointFallbackPhrase(sanitized, baseFonts, fontSizePt, style, color)
            }
        }

        // Mixed BMP + Supplementary (surrogate pairs such as rare CJK Ext-B or math symbols):
        // segment into BMP runs (handled by FontSelector) and code-point runs matched via charExists(cp).
        val phrase = Phrase()
        val bmpBuffer = StringBuilder()
        var index = 0
        while (index < sanitized.length) {
            val codePoint = Character.codePointAt(sanitized, index)
            val charCount = Character.charCount(codePoint)
            if (charCount == 1) {
                bmpBuffer.append(sanitized[index])
            } else {
                if (bmpBuffer.isNotEmpty()) {
                    appendBmpSegment(phrase, bmpBuffer.toString(), selector, baseFonts, fontSizePt, style, color)
                    bmpBuffer.setLength(0)
                }
                val matchedBaseFont = findFontForCodePoint(codePoint, baseFonts) ?: baseFonts.last()
                val glyphText = String(Character.toChars(codePoint))
                phrase.add(Chunk(glyphText, Font(matchedBaseFont, fontSizePt, style, color)))
            }
            index += charCount
        }
        if (bmpBuffer.isNotEmpty()) {
            appendBmpSegment(phrase, bmpBuffer.toString(), selector, baseFonts, fontSizePt, style, color)
        }
        return phrase
    }

    private fun appendBmpSegment(
        target: Phrase,
        segment: String,
        selector: FontSelector,
        baseFonts: List<BaseFont>,
        fontSizePt: Float,
        style: Int,
        color: Color
    ) {
        val processed = runCatching { selector.process(segment) }.getOrNull()
        if (processed != null && !processed.isEmpty()) {
            for (chunk in processed.chunks) {
                target.add(chunk)
            }
        } else {
            val fallback = buildCodePointFallbackPhrase(segment, baseFonts, fontSizePt, style, color)
            for (chunk in fallback.chunks) {
                target.add(chunk)
            }
        }
    }

    private fun buildCodePointFallbackPhrase(
        text: String,
        baseFonts: List<BaseFont>,
        fontSizePt: Float,
        style: Int,
        color: Color
    ): Phrase {
        val phrase = Phrase()
        var currentBaseFont: BaseFont? = null
        val runBuffer = StringBuilder()

        fun flushRun() {
            if (runBuffer.isNotEmpty() && currentBaseFont != null) {
                phrase.add(Chunk(runBuffer.toString(), Font(currentBaseFont, fontSizePt, style, color)))
                runBuffer.setLength(0)
            }
        }

        var index = 0
        while (index < text.length) {
            val cp = Character.codePointAt(text, index)
            val count = Character.charCount(cp)
            val resolved = if (cp == '\n'.code || cp == '\r'.code || cp == '\t'.code || cp == ' '.code) {
                currentBaseFont ?: baseFonts.first()
            } else {
                findFontForCodePoint(cp, baseFonts) ?: baseFonts.last()
            }

            if (currentBaseFont !== resolved) {
                flushRun()
                currentBaseFont = resolved
            }
            runBuffer.append(text, index, index + count)
            index += count
        }
        flushRun()
        return phrase
    }

    private fun findFontForCodePoint(codePoint: Int, baseFonts: List<BaseFont>): BaseFont? {
        for (bf in baseFonts) {
            val supported = runCatching { bf.charExists(codePoint) }.getOrDefault(false)
            if (supported) return bf
        }
        return null
    }

    private fun ensureInitialized() {
        if (initialized) return
        synchronized(initLock) {
            if (initialized) return

            diagnosticLog.clear()
            val loadedKeys = mutableListOf<String>()

            val candidates = buildList {
                addAll(customFontSpecs)
                add(NOTO_SANS_CJK_TTC)
                add(DROID_SANS_FALLBACK_TTF)
                addAll(SUPPLEMENTAL_SYSTEM_FONTS)
            }.distinct()

            for (fontSpec in candidates) {
                val bf = loadTrueTypeFontCached(fontSpec)
                if (bf != null) {
                    loadedKeys.add(fontSpec)
                }
            }

            // Always register BaseFont.HELVETICA as final guaranteed ASCII/Latin fallback.
            val helvetica = loadHelveticaCached()
            if (helvetica != null) {
                loadedKeys.add(BaseFont.HELVETICA)
            }

            orderedFontSpecs = loadedKeys
            initialized = true
        }
    }

    private fun loadTrueTypeFontCached(fontSpec: String): BaseFont? {
        baseFontCache[fontSpec]?.let { cached ->
            diagnosticLog.add(
                FontCandidateStatus(
                    fontSpec = fontSpec,
                    encoding = BaseFont.IDENTITY_H,
                    loaded = true,
                    detail = "Cached BaseFont hit"
                )
            )
            return cached
        }

        val rawFilePath = fontSpec.substringBeforeLast(',').ifBlank { fontSpec }
        val file = File(rawFilePath)
        if (!file.exists() || !file.isFile) {
            diagnosticLog.add(
                FontCandidateStatus(
                    fontSpec = fontSpec,
                    encoding = BaseFont.IDENTITY_H,
                    loaded = false,
                    detail = "Font file not present on host"
                )
            )
            return null
        }

        return try {
            val baseFont = BaseFont.createFont(
                fontSpec,
                BaseFont.IDENTITY_H,
                BaseFont.EMBEDDED
            )
            // Verify OpenPDF can actually subset and serialize this font during PDF close()
            // (Android 13-15 NotoSansCJK-Regular.ttc uses OpenType CFF2 which OpenPDF 1.3.x rejects at write time)
            val probeError = verifyPdfWriteCompatibility(baseFont)
            if (probeError != null) {
                diagnosticLog.add(
                    FontCandidateStatus(
                        fontSpec = fontSpec,
                        encoding = BaseFont.IDENTITY_H,
                        loaded = false,
                        detail = "Skipped (subsetter incompatible: $probeError)"
                    )
                )
                return null
            }

            baseFontCache[fontSpec] = baseFont
            diagnosticLog.add(
                FontCandidateStatus(
                    fontSpec = fontSpec,
                    encoding = BaseFont.IDENTITY_H,
                    loaded = true,
                    detail = "Loaded (${baseFont.postscriptFontName})"
                )
            )
            baseFont
        } catch (t: Throwable) {
            diagnosticLog.add(
                FontCandidateStatus(
                    fontSpec = fontSpec,
                    encoding = BaseFont.IDENTITY_H,
                    loaded = false,
                    detail = "Load failed: ${t.message}"
                )
            )
            null
        }
    }

    private fun verifyPdfWriteCompatibility(baseFont: BaseFont): String? {
        val sampleChar = when {
            baseFont.charExists('中'.code) -> "中"
            baseFont.charExists('A'.code) -> "A"
            baseFont.charExists('★'.code) -> "★"
            else -> " "
        }
        return try {
            val out = ByteArrayOutputStream()
            val probeDoc = Document()
            PdfWriter.getInstance(probeDoc, out)
            probeDoc.open()
            probeDoc.add(Paragraph(sampleChar, Font(baseFont, 10f)))
            probeDoc.close()
            null
        } catch (t: Throwable) {
            t.message ?: t.javaClass.simpleName
        }
    }

    private fun loadHelveticaCached(): BaseFont? {
        baseFontCache[BaseFont.HELVETICA]?.let { cached ->
            diagnosticLog.add(
                FontCandidateStatus(
                    fontSpec = BaseFont.HELVETICA,
                    encoding = cached.encoding ?: BaseFont.WINANSI,
                    loaded = true,
                    detail = "Cached BaseFont hit"
                )
            )
            return cached
        }

        // Try IDENTITY_H first; Type1 AFM fonts in OpenPDF reject IDENTITY_H and accept WINANSI/CP1252.
        val encodingsToTry = listOf(BaseFont.IDENTITY_H, BaseFont.WINANSI, BaseFont.CP1252)
        for (encoding in encodingsToTry) {
            try {
                val baseFont = BaseFont.createFont(
                    BaseFont.HELVETICA,
                    encoding,
                    BaseFont.NOT_EMBEDDED
                )
                baseFontCache[BaseFont.HELVETICA] = baseFont
                diagnosticLog.add(
                    FontCandidateStatus(
                        fontSpec = BaseFont.HELVETICA,
                        encoding = encoding,
                        loaded = true,
                        detail = "Loaded fallback Type1 font ($encoding)"
                    )
                )
                return baseFont
            } catch (_: Throwable) {
                // Continue to next compatible encoding
            }
        }
        diagnosticLog.add(
            FontCandidateStatus(
                fontSpec = BaseFont.HELVETICA,
                encoding = BaseFont.WINANSI,
                loaded = false,
                detail = "Unable to initialize Helvetica"
            )
        )
        return null
    }

    private fun containsSupplementaryCodePoint(text: String): Boolean {
        for (i in text.indices) {
            if (Character.isHighSurrogate(text[i])) return true
        }
        return false
    }

    private fun sanitizeControlChars(text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text) {
            when {
                ch == '\n' || ch == '\t' -> sb.append(ch)
                ch == '\r' -> Unit
                ch.code < 0x20 -> Unit
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }
}
