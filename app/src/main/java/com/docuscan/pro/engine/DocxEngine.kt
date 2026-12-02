package com.docuscan.pro.engine

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Generates valid Microsoft Word (.docx / OpenXML) and plain text (.txt) files
 * directly offline without heavy third-party POI libraries.
 */
object DocxEngine {

    suspend fun exportToDocx(
        title: String,
        pagesText: List<String>,
        outputFile: File
    ): File = withContext(Dispatchers.IO) {
        outputFile.parentFile?.mkdirs()

        val bodyXml = buildString {
            append(
                """<w:p><w:pPr><w:pStyle w:val="Title"/></w:pPr>""" +
                    """<w:r><w:rPr><w:b/><w:sz w:val="32"/></w:rPr>""" +
                    """<w:t xml:space="preserve">${escapeXml(title)}</w:t></w:r></w:p>"""
            )
            pagesText.forEachIndexed { pageIdx, text ->
                if (pageIdx > 0) {
                    append("""<w:p><w:r><w:br w:type="page"/></w:r></w:p>""")
                }
                val lines = text.ifBlank { "(Tidak ada teks terdeteksi pada halaman ${pageIdx + 1})" }
                    .split("\n")
                lines.forEach { line ->
                    append(
                        """<w:p><w:r><w:rPr><w:sz w:val="22"/></w:rPr>""" +
                            """<w:t xml:space="preserve">${escapeXml(line)}</w:t></w:r></w:p>"""
                    )
                }
            }
        }

        val documentXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
  <w:body>
    $bodyXml
    <w:sectPr>
      <w:pgSz w:w="11906" w:h="16838"/>
      <w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440"/>
    </w:sectPr>
  </w:body>
</w:document>"""

        val contentTypesXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
</Types>"""

        val relsXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>"""

        ZipOutputStream(FileOutputStream(outputFile)).use { zos ->
            writeZipEntry(zos, "[Content_Types].xml", contentTypesXml)
            writeZipEntry(zos, "_rels/.rels", relsXml)
            writeZipEntry(zos, "word/document.xml", documentXml)
        }
        outputFile
    }

    suspend fun exportToTxt(
        title: String,
        pagesText: List<String>,
        outputFile: File
    ): File = withContext(Dispatchers.IO) {
        outputFile.parentFile?.mkdirs()
        val content = buildString {
            appendLine(title)
            appendLine("=".repeat(title.length.coerceAtLeast(12)))
            appendLine()
            pagesText.forEachIndexed { idx, text ->
                if (pagesText.size > 1) {
                    appendLine("--- Halaman ${idx + 1} ---")
                }
                appendLine(text)
                appendLine()
            }
        }
        outputFile.writeText(content)
        outputFile
    }

    private fun writeZipEntry(zos: ZipOutputStream, name: String, content: String) {
        zos.putNextEntry(ZipEntry(name))
        zos.write(content.toByteArray(Charsets.UTF_8))
        zos.closeEntry()
    }

    private fun escapeXml(input: String): String = input
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}
