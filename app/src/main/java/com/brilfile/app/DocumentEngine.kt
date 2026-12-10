package com.brilfile.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.text.PDFTextStripper
import org.apache.poi.xslf.usermodel.XMLSlideShow
import org.apache.poi.xslf.usermodel.XSLFTextShape
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.apache.poi.xwpf.usermodel.XWPFDocument
import org.apache.poi.xwpf.usermodel.XWPFParagraph
import org.apache.poi.xwpf.usermodel.XWPFTable
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

object DocumentEngine {

    fun init(context: Context) {
        PDFBoxResourceLoader.init(context.applicationContext)
    }

    fun copyUriToTempFile(context: Context, uri: Uri, fileName: String): File {
        val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val tempFile = File(context.cacheDir, "input_$safeName")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(tempFile).use { output ->
                input.copyTo(output)
            }
        } ?: throw IllegalStateException("File tidak dapat diakses oleh sistem")
        return tempFile
    }

    fun getPdfPageCount(pdfFile: File): Int {
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        return try {
            pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            renderer.pageCount
        } finally {
            renderer?.close()
            pfd?.close()
        }
    }

    fun renderPdfPage(pdfFile: File, pageIndex: Int): Bitmap? {
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        return try {
            pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            if (pageIndex < 0 || pageIndex >= renderer.pageCount) return null

            val page = renderer.openPage(pageIndex)
            val scale = minOf(2.0f, 1440f / page.width.coerceAtLeast(1))
            val width = (page.width * scale).toInt().coerceAtLeast(1)
            val height = (page.height * scale).toInt().coerceAtLeast(1)

            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            page.close()
            bitmap
        } finally {
            renderer?.close()
            pfd?.close()
        }
    }

    fun renderOfficeToHtml(file: File): String {
        val ext = file.extension.lowercase()
        val css = """
            <style>
                body { font-family: sans-serif; padding: 14px; color: #1E293B; line-height: 1.5; background: #FFFFFF; word-wrap: break-word; }
                table { border-collapse: collapse; width: 100%; margin: 12px 0; font-size: 13px; }
                th, td { border: 1px solid #CBD5E1; padding: 6px 8px; text-align: left; }
                th { background-color: #F1F5F9; font-weight: bold; }
                .slide-card { border: 1px solid #CBD5E1; border-radius: 8px; padding: 14px; margin-bottom: 14px; background: #F8FAFC; }
                .slide-header { font-size: 12px; font-weight: bold; color: #2563EB; margin-bottom: 6px; }
                .sheet-title { background: #2563EB; color: #FFF; padding: 6px 10px; border-radius: 4px; margin-top: 14px; font-weight: bold; }
            </style>
        """.trimIndent()

        val bodyHtml = StringBuilder()
        file.inputStream().use { inputStream ->
            when (ext) {
                "docx" -> {
                    val doc = XWPFDocument(inputStream)
                    try {
                        for (element in doc.bodyElements) {
                            when (element) {
                                is XWPFParagraph -> {
                                    val text = escapeHtml(element.text)
                                    if (text.isNotBlank()) {
                                        val isBold = element.runs.any { it.isBold }
                                        if (isBold) bodyHtml.append("<p><strong>$text</strong></p>")
                                        else bodyHtml.append("<p>$text</p>")
                                    }
                                }
                                is XWPFTable -> {
                                    bodyHtml.append("<table>")
                                    element.rows.forEachIndexed { rIdx, row ->
                                        bodyHtml.append("<tr>")
                                        val tag = if (rIdx == 0) "th" else "td"
                                        row.tableCells.forEach { cell ->
                                            bodyHtml.append("<$tag>${escapeHtml(cell.text)}</$tag>")
                                        }
                                        bodyHtml.append("</tr>")
                                    }
                                    bodyHtml.append("</table>")
                                }
                            }
                        }
                    } finally {
                        doc.close()
                    }
                }
                "pptx" -> {
                    val ppt = XMLSlideShow(inputStream)
                    try {
                        ppt.slides.forEachIndexed { idx, slide ->
                            bodyHtml.append("<div class='slide-card'><div class='slide-header'>Slide ${idx + 1}</div>")
                            slide.shapes.filterIsInstance<XSLFTextShape>().forEach { shape ->
                                val text = escapeHtml(shape.text).replace("\n", "<br/>")
                                if (text.isNotBlank()) bodyHtml.append("<p>$text</p>")
                            }
                            bodyHtml.append("</div>")
                        }
                    } finally {
                        ppt.close()
                    }
                }
                "xlsx" -> {
                    val wb = XSSFWorkbook(inputStream)
                    try {
                        for (i in 0 until wb.numberOfSheets) {
                            val sheet = wb.getSheetAt(i)
                            bodyHtml.append("<div class='sheet-title'>Sheet: ${escapeHtml(sheet.sheetName)}</div><table>")
                            var rowCount = 0
                            for (row in sheet) {
                                if (rowCount++ > 500) {
                                    bodyHtml.append("<tr><td colspan='10'><em>... (menampilkan 500 baris pertama agar ringan) ...</em></td></tr>")
                                    break
                                }
                                bodyHtml.append("<tr>")
                                val tag = if (rowCount == 1) "th" else "td"
                                for (cell in row) {
                                    bodyHtml.append("<$tag>${escapeHtml(cell.toString())}</$tag>")
                                }
                                bodyHtml.append("</tr>")
                            }
                            bodyHtml.append("</table>")
                        }
                    } finally {
                        wb.close()
                    }
                }
                else -> {
                    val raw = escapeHtml(inputStream.bufferedReader().readText()).replace("\n", "<br/>")
                    bodyHtml.append("<p>$raw</p>")
                }
            }
        }
        return "<html><head><meta name='viewport' content='width=device-width, initial-scale=1.0'/>$css</head><body>$bodyHtml</body></html>"
    }

    private fun escapeHtml(text: String): String {
        return text.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
    }

    fun extractTextFromFile(file: File): String {
        val ext = file.extension.lowercase()
        return when (ext) {
            "pdf" -> {
                val doc = PDDocument.load(file, MemoryUsageSetting.setupTempFileOnly())
                try {
                    PDFTextStripper().getText(doc)
                } finally {
                    doc.close()
                }
            }
            "docx" -> {
                file.inputStream().use { stream ->
                    val doc = XWPFDocument(stream)
                    try {
                        doc.paragraphs.joinToString("\n\n") { it.text }
                    } finally {
                        doc.close()
                    }
                }
            }
            "pptx" -> {
                file.inputStream().use { stream ->
                    val ppt = XMLSlideShow(stream)
                    try {
                        val sb = StringBuilder()
                        ppt.slides.forEachIndexed { idx, slide ->
                            sb.append("--- Slide ${idx + 1} ---\n")
                            slide.shapes.filterIsInstance<XSLFTextShape>().forEach { shape ->
                                sb.append(shape.text).append("\n")
                            }
                            sb.append("\n")
                        }
                        sb.toString()
                    } finally {
                        ppt.close()
                    }
                }
            }
            "xlsx" -> {
                file.inputStream().use { stream ->
                    val wb = XSSFWorkbook(stream)
                    try {
                        val sb = StringBuilder()
                        for (i in 0 until wb.numberOfSheets) {
                            val sheet = wb.getSheetAt(i)
                            sb.append("=== Sheet: ${sheet.sheetName} ===\n")
                            for (row in sheet) {
                                sb.append(row.joinToString(" | ") { it.toString() }).append("\n")
                            }
                            sb.append("\n")
                        }
                        sb.toString()
                    } finally {
                        wb.close()
                    }
                }
            }
            else -> file.readText()
        }
    }

    fun convertTextToPdf(text: String, outputFile: File): File {
        val document = PDDocument()
        try {
            val content = text.ifBlank { "(Dokumen kosong)" }
            val lines = content.split("\n")
            val chunks = lines.chunked(42)

            for (pageLines in chunks) {
                val page = PDPage(PDRectangle.A4)
                document.addPage(page)
                val contentStream = PDPageContentStream(document, page)
                contentStream.beginText()
                contentStream.setFont(PDType1Font.HELVETICA, 11f)
                contentStream.setLeading(15f)
                contentStream.newLineAtOffset(50f, 780f)

                for (line in pageLines) {
                    val safeLine = line.replace(Regex("[^\\x20-\\x7E]"), " ")
                    val wrapped = if (safeLine.isEmpty()) listOf("") else safeLine.chunked(85)
                    for (sub in wrapped) {
                        contentStream.showText(sub)
                        contentStream.newLine()
                    }
                }
                contentStream.endText()
                contentStream.close()
            }
            document.save(outputFile)
        } finally {
            document.close()
        }
        return outputFile
    }

    fun convertTextToDocx(text: String, outputFile: File): File {
        val doc = XWPFDocument()
        try {
            for (line in text.split("\n")) {
                val p = doc.createParagraph()
                val run = p.createRun()
                run.setText(line)
                run.fontSize = 11
                run.fontFamily = "Calibri"
            }
            FileOutputStream(outputFile).use { doc.write(it) }
        } finally {
            doc.close()
        }
        return outputFile
    }

    fun mergePdfs(context: Context, pdfUris: List<Uri>, outputFile: File): File {
        val merger = PDFMergerUtility()
        merger.destinationFileName = outputFile.absolutePath
        val tempFiles = mutableListOf<File>()
        try {
            pdfUris.forEachIndexed { index, uri ->
                val tmp = copyUriToTempFile(context, uri, "merge_$index.pdf")
                tempFiles.add(tmp)
                merger.addSource(tmp)
            }
            merger.mergeDocuments(MemoryUsageSetting.setupTempFileOnly())
        } finally {
            tempFiles.forEach { it.delete() }
        }
        return outputFile
    }

    fun compressPdf(sourceFile: File, outputFile: File, jpegQuality: Int = 55): File {
        val pfd = ParcelFileDescriptor.open(sourceFile, ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = PdfRenderer(pfd)
        val newPdf = PdfDocument()

        try {
            for (i in 0 until renderer.pageCount) {
                val page = renderer.openPage(i)
                val scale = minOf(1.2f, 1080f / page.width.coerceAtLeast(1))
                val width = (page.width * scale).toInt().coerceAtLeast(1)
                val height = (page.height * scale).toInt().coerceAtLeast(1)

                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                page.close()

                val jpegStream = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality, jpegStream)
                bitmap.recycle()

                val compressedBytes = jpegStream.toByteArray()
                val compressedBmp = BitmapFactory.decodeByteArray(compressedBytes, 0, compressedBytes.size)

                val pageInfo = PdfDocument.PageInfo.Builder(width, height, i + 1).create()
                val newPage = newPdf.startPage(pageInfo)
                newPage.canvas.drawBitmap(compressedBmp, 0f, 0f, null)
                newPdf.finishPage(newPage)
                compressedBmp.recycle()
            }
            FileOutputStream(outputFile).use { newPdf.writeTo(it) }
        } finally {
            newPdf.close()
            renderer.close()
            pfd.close()
        }
        return outputFile
    }
}
