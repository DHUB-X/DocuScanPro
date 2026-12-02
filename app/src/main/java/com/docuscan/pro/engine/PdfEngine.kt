package com.docuscan.pro.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.docuscan.pro.data.prefs.ExportQuality
import com.docuscan.pro.data.prefs.PdfPageSize
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.util.Matrix
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.min

data class PdfExportConfig(
    val pageSize: PdfPageSize = PdfPageSize.A4,
    val quality: ExportQuality = ExportQuality.HIGH,
    val watermarkText: String = "",
    val watermarkOpacity: Float = 0.22f,
    val password: String = "",
    val addPageNumbers: Boolean = false
)

object PdfEngine {

    suspend fun createPdfFromImages(
        imagePaths: List<String>,
        outputFile: File,
        config: PdfExportConfig = PdfExportConfig()
    ): File = withContext(Dispatchers.IO) {
        require(imagePaths.isNotEmpty()) { "Tidak ada halaman untuk diekspor" }
        outputFile.parentFile?.mkdirs()

        PDDocument().use { document ->
            imagePaths.forEachIndexed { index, path ->
                val rawBmp = decodeScaledBitmap(path, config.quality.maxDimension)
                    ?: return@forEachIndexed

                val pageRect = when (config.pageSize) {
                    PdfPageSize.A4 -> PDRectangle.A4
                    PdfPageSize.LETTER -> PDRectangle.LETTER
                    PdfPageSize.LEGAL -> PDRectangle.LEGAL
                    PdfPageSize.AUTO -> {
                        val scale = 595f / rawBmp.width.coerceAtLeast(1)
                        PDRectangle(595f, (rawBmp.height * scale).coerceIn(200f, 1600f))
                    }
                }

                val page = PDPage(pageRect)
                document.addPage(page)

                val pdImage = JPEGFactory.createFromImage(
                    document,
                    rawBmp,
                    config.quality.jpegQuality / 100f
                )
                rawBmp.recycle()

                val margin = if (config.pageSize == PdfPageSize.AUTO) 0f else 18f
                val availW = pageRect.width - margin * 2
                val availH = pageRect.height - margin * 2
                val scale = min(availW / pdImage.width, availH / pdImage.height)
                val drawW = pdImage.width * scale
                val drawH = pdImage.height * scale
                val x = (pageRect.width - drawW) / 2f
                val y = (pageRect.height - drawH) / 2f

                PDPageContentStream(document, page).use { cs ->
                    cs.drawImage(pdImage, x, y, drawW, drawH)

                    if (config.watermarkText.isNotBlank()) {
                        drawPdfWatermark(cs, pageRect, config.watermarkText, config.watermarkOpacity)
                    }

                    if (config.addPageNumbers) {
                        val label = "${index + 1} / ${imagePaths.size}"
                        cs.beginText()
                        cs.setFont(PDType1Font.HELVETICA, 9f)
                        cs.setNonStrokingColor(100, 100, 100)
                        cs.newLineAtOffset(pageRect.width / 2f - 14f, 10f)
                        cs.showText(label)
                        cs.endText()
                    }
                }
            }

            if (config.password.isNotBlank()) {
                val ap = AccessPermission()
                val spp = StandardProtectionPolicy(config.password, config.password, ap)
                spp.encryptionKeyLength = 128
                spp.permissions = ap
                document.protect(spp)
            }

            document.save(outputFile)
        }
        outputFile
    }

    suspend fun mergePdfs(inputFiles: List<File>, outputFile: File): File =
        withContext(Dispatchers.IO) {
            require(inputFiles.size >= 2) { "Pilih minimal 2 file PDF untuk digabungkan" }
            outputFile.parentFile?.mkdirs()
            val merger = PDFMergerUtility()
            merger.destinationFileName = outputFile.absolutePath
            inputFiles.forEach { merger.addSource(it) }
            merger.mergeDocuments(MemoryUsageSetting.setupTempFileOnly())
            outputFile
        }

    suspend fun splitPdf(
        inputFile: File,
        pageNumbers1Based: List<Int>,
        outputFile: File
    ): File = withContext(Dispatchers.IO) {
        outputFile.parentFile?.mkdirs()
        PDDocument.load(inputFile).use { source ->
            val validPages = pageNumbers1Based
                .filter { it in 1..source.numberOfPages }
                .distinct()
            require(validPages.isNotEmpty()) { "Rentang halaman tidak valid (total: ${source.numberOfPages})" }

            PDDocument().use { target ->
                validPages.forEach { pageNum ->
                    target.importPage(source.getPage(pageNum - 1))
                }
                target.save(outputFile)
            }
        }
        outputFile
    }

    suspend fun encryptPdf(
        inputFile: File,
        password: String,
        outputFile: File
    ): File = withContext(Dispatchers.IO) {
        require(password.isNotBlank()) { "Password tidak boleh kosong" }
        outputFile.parentFile?.mkdirs()
        PDDocument.load(inputFile).use { doc ->
            val ap = AccessPermission()
            val spp = StandardProtectionPolicy(password, password, ap)
            spp.encryptionKeyLength = 128
            spp.permissions = ap
            doc.protect(spp)
            doc.save(outputFile)
        }
        outputFile
    }

    suspend fun unlockPdf(
        inputFile: File,
        password: String,
        outputFile: File
    ): File = withContext(Dispatchers.IO) {
        outputFile.parentFile?.mkdirs()
        PDDocument.load(inputFile, password).use { doc ->
            doc.isAllSecurityToBeRemoved = true
            doc.save(outputFile)
        }
        outputFile
    }

    suspend fun addWatermarkToPdf(
        inputFile: File,
        watermarkText: String,
        opacity: Float = 0.24f,
        outputFile: File
    ): File = withContext(Dispatchers.IO) {
        require(watermarkText.isNotBlank()) { "Teks watermark tidak boleh kosong" }
        outputFile.parentFile?.mkdirs()
        PDDocument.load(inputFile).use { doc ->
            for (i in 0 until doc.numberOfPages) {
                val page = doc.getPage(i)
                PDPageContentStream(
                    doc,
                    page,
                    PDPageContentStream.AppendMode.APPEND,
                    true,
                    true
                ).use { cs ->
                    drawPdfWatermark(cs, page.mediaBox, watermarkText, opacity)
                }
            }
            doc.save(outputFile)
        }
        outputFile
    }

    suspend fun compressPdf(
        inputFile: File,
        quality: ExportQuality,
        outputFile: File
    ): File = withContext(Dispatchers.IO) {
        outputFile.parentFile?.mkdirs()
        val bitmaps = renderPdfToBitmaps(inputFile, quality.maxDimension)
        require(bitmaps.isNotEmpty()) { "PDF kosong atau tidak dapat dibaca" }

        PDDocument().use { doc ->
            bitmaps.forEach { bmp ->
                val pageRect = PDRectangle(595f, 595f * bmp.height / bmp.width.coerceAtLeast(1))
                val page = PDPage(pageRect)
                doc.addPage(page)
                val img = JPEGFactory.createFromImage(doc, bmp, quality.jpegQuality / 100f)
                bmp.recycle()
                PDPageContentStream(doc, page).use { cs ->
                    cs.drawImage(img, 0f, 0f, pageRect.width, pageRect.height)
                }
            }
            doc.save(outputFile)
        }
        outputFile
    }

    suspend fun renderPdfToBitmaps(inputFile: File, maxDim: Int = 1800): List<Bitmap> =
        withContext(Dispatchers.IO) {
            val result = mutableListOf<Bitmap>()
            ParcelFileDescriptor.open(inputFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    for (i in 0 until renderer.pageCount) {
                        renderer.openPage(i).use { page ->
                            val scale = min(
                                maxDim.toFloat() / page.width.coerceAtLeast(1),
                                maxDim.toFloat() / page.height.coerceAtLeast(1)
                            ).coerceAtMost(3f)
                            val w = (page.width * scale).toInt().coerceAtLeast(200)
                            val h = (page.height * scale).toInt().coerceAtLeast(200)
                            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            Canvas(bmp).drawColor(Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            result.add(bmp)
                        }
                    }
                }
            }
            result
        }

    suspend fun getPdfPageCount(inputFile: File): Int = withContext(Dispatchers.IO) {
        ParcelFileDescriptor.open(inputFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { it.pageCount }
        }
    }

    suspend fun createCleanVectorTextPdf(
        title: String,
        rawText: String,
        outputFile: File
    ): File = withContext(Dispatchers.IO) {
        outputFile.parentFile?.mkdirs()
        val font = PDType1Font.HELVETICA
        val boldFont = PDType1Font.HELVETICA_BOLD
        val fontSize = 11f
        val lineHeight = 16f
        val margin = 52f
        val pageWidth = PDRectangle.A4.width
        val pageHeight = PDRectangle.A4.height
        val maxTextWidth = pageWidth - margin * 2

        fun sanitize(s: String): String =
            s.replace(Regex("[^\\x20-\\x7E]"), " ").replace(Regex("\\s+"), " ").trim()

        fun wrapLine(text: String): List<String> {
            val clean = sanitize(text)
            if (clean.isEmpty()) return listOf("")
            val words = clean.split(" ")
            val lines = mutableListOf<String>()
            var current = StringBuilder()
            for (word in words) {
                val candidate = if (current.isEmpty()) word else "$current $word"
                val w = font.getStringWidth(candidate) / 1000f * fontSize
                if (w > maxTextWidth && current.isNotEmpty()) {
                    lines.add(current.toString())
                    current = StringBuilder(word)
                } else {
                    current = StringBuilder(candidate)
                }
            }
            if (current.isNotEmpty()) lines.add(current.toString())
            return lines
        }

        val allLines = mutableListOf<String>()
        rawText.split("\n").forEach { rawLine ->
            if (rawLine.trim() == "--- Halaman Berikutnya ---") {
                allLines.add("")
            } else {
                allLines.addAll(wrapLine(rawLine))
            }
        }

        PDDocument().use { doc ->
            var page = PDPage(PDRectangle.A4)
            doc.addPage(page)
            var cs = PDPageContentStream(doc, page)
            var y = pageHeight - margin

            // Title
            val cleanTitle = sanitize(title).ifBlank { "Dokumen DocuScan" }
            cs.beginText()
            cs.setFont(boldFont, 15f)
            cs.setNonStrokingColor(15, 23, 42)
            cs.newLineAtOffset(margin, y)
            cs.showText(cleanTitle.take(70))
            cs.endText()
            y -= 28f

            cs.setFont(font, fontSize)
            cs.setNonStrokingColor(25, 25, 28)

            for (line in allLines) {
                if (y < margin + lineHeight) {
                    cs.close()
                    page = PDPage(PDRectangle.A4)
                    doc.addPage(page)
                    cs = PDPageContentStream(doc, page)
                    y = pageHeight - margin
                    cs.setFont(font, fontSize)
                    cs.setNonStrokingColor(25, 25, 28)
                }
                if (line.isNotEmpty()) {
                    cs.beginText()
                    cs.newLineAtOffset(margin, y)
                    cs.showText(line)
                    cs.endText()
                }
                y -= lineHeight
            }
            cs.close()
            doc.save(outputFile)
        }
        outputFile
    }

    suspend fun extractTextFromPdf(inputFile: File): String = withContext(Dispatchers.IO) {
        PDDocument.load(inputFile).use { doc ->
            PDFTextStripper().getText(doc).trim()
        }
    }

    fun parsePageRangeSpec(spec: String, maxPages: Int): List<Int> {
        val result = mutableListOf<Int>()
        spec.split(",").forEach { part ->
            val trimmed = part.trim()
            if (trimmed.contains("-")) {
                val bounds = trimmed.split("-")
                val start = bounds.getOrNull(0)?.trim()?.toIntOrNull()
                val end = bounds.getOrNull(1)?.trim()?.toIntOrNull()
                if (start != null && end != null && start <= end) {
                    for (p in start..end) {
                        if (p in 1..maxPages) result.add(p)
                    }
                }
            } else {
                val p = trimmed.toIntOrNull()
                if (p != null && p in 1..maxPages) result.add(p)
            }
        }
        return result.distinct()
    }

    private fun drawPdfWatermark(
        cs: PDPageContentStream,
        rect: PDRectangle,
        text: String,
        opacity: Float
    ) {
        val safeText = text.replace(Regex("[^\\x20-\\x7E]"), " ").trim().ifBlank { "CONFIDENTIAL" }
        cs.saveGraphicsState()
        val gs = PDExtendedGraphicsState().apply {
            nonStrokingAlphaConstant = opacity.coerceIn(0.08f, 0.7f)
        }
        cs.setGraphicsStateParameters(gs)
        cs.setNonStrokingColor(150, 40, 40)

        val fontSize = 26f
        val stepX = 240f
        val stepY = 180f
        var y = 60f
        while (y < rect.height + 100f) {
            var x = -40f
            while (x < rect.width + 100f) {
                cs.beginText()
                cs.setFont(PDType1Font.HELVETICA_BOLD, fontSize)
                cs.setTextMatrix(Matrix.getRotateInstance(Math.toRadians(35.0), x, y))
                cs.showText(safeText)
                cs.endText()
                x += stepX
            }
            y += stepY
        }
        cs.restoreGraphicsState()
    }

    private fun decodeScaledBitmap(path: String, maxDim: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, opts)
        var sample = 1
        var w = opts.outWidth
        var h = opts.outHeight
        while (w > maxDim || h > maxDim) {
            w /= 2
            h /= 2
            sample *= 2
        }
        return BitmapFactory.decodeFile(
            path,
            BitmapFactory.Options().apply {
                inSampleSize = sample.coerceAtLeast(1)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
        )
    }
}
