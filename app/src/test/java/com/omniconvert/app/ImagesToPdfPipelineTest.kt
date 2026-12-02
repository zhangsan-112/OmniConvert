package com.omniconvert.app

import com.lowagie.text.pdf.PdfReader
import com.omniconvert.app.domain.model.DocumentPageSpec
import com.omniconvert.app.domain.model.ImageScaleMode
import com.omniconvert.app.domain.pipeline.ImagesToPdfPipeline
import org.junit.Assert.assertEquals
import org.junit.Test
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

class ImagesToPdfPipelineTest {

    private fun samplePng(width: Int, height: Int, color: Color): ByteArray {
        val img = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.color = color
        g.fillRect(0, 0, width, height)
        g.dispose()
        return ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()
    }

    @Test
    fun `converts multiple images into aligned multi-page A4 PDF`() {
        val img1 = samplePng(1600, 900, Color(40, 85, 184))
        val img2 = samplePng(800, 1400, Color(13, 107, 104))

        val out = ByteArrayOutputStream()
        val pipeline = ImagesToPdfPipeline()
        val report = pipeline.convert(
            imageStreams = listOf(
                "image/png" to ByteArrayInputStream(img1),
                "image/png" to ByteArrayInputStream(img2)
            ),
            pdfOutputStream = out,
            options = ImagesToPdfPipeline.Options(
                pageSpec = DocumentPageSpec.A4,
                scaleMode = ImageScaleMode.FIT_MARGIN
            )
        )

        assertEquals(2, report.pageCount)

        val reader = PdfReader(out.toByteArray())
        assertEquals(2, reader.numberOfPages)
        assertEquals(DocumentPageSpec.A4_WIDTH_PT, reader.getPageSize(1).width, 1f)
        assertEquals(DocumentPageSpec.A4_HEIGHT_PT, reader.getPageSize(2).height, 1f)
        reader.close()
    }
}
