package com.docuscan.pro.engine

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Generates valid Microsoft Excel (.xlsx / OpenXML) spreadsheets offline from OCR text/tables.
 * Splits rows by newlines and detects columns via tabs, pipes, semicolons, or multi-spaces.
 */
object XlsxEngine {

    suspend fun exportTextToXlsx(
        sheetName: String,
        rawText: String,
        outputFile: File
    ): File = withContext(Dispatchers.IO) {
        outputFile.parentFile?.mkdirs()

        val safeSheetName = sheetName
            .replace(Regex("[\\\\/*?:\\[\\]]"), " ")
            .trim()
            .take(31)
            .ifBlank { "DocuScan" }

        val rows = rawText
            .split("\n")
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "--- Halaman Berikutnya ---" }
            .map { line ->
                when {
                    line.contains("\t") -> line.split("\t")
                    line.contains("|") -> line.split("|")
                    line.contains(";") -> line.split(";")
                    else -> line.split(Regex("\\s{2,}"))
                }.map { it.trim() }.filter { it.isNotEmpty() }
            }

        val sheetRowsXml = buildString {
            rows.forEachIndexed { rowIdx, cols ->
                val rowNum = rowIdx + 1
                append("""<row r="$rowNum">""")
                cols.forEachIndexed { colIdx, cellValue ->
                    val cellRef = "${columnIndexToLetters(colIdx)}$rowNum"
                    val numeric = cellValue.replace(",", "").toDoubleOrNull()
                    if (numeric != null && !cellValue.startsWith("0") && cellValue.length <= 15) {
                        append("""<c r="$cellRef"><v>$numeric</v></c>""")
                    } else {
                        append(
                            """<c r="$cellRef" t="inlineStr"><is><t xml:space="preserve">${escapeXml(cellValue)}</t></is></c>"""
                        )
                    }
                }
                append("</row>")
            }
        }

        val contentTypesXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
</Types>"""

        val rootRelsXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""

        val workbookXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
          xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets>
    <sheet name="${escapeXml(safeSheetName)}" sheetId="1" r:id="rId1"/>
  </sheets>
</workbook>"""

        val workbookRelsXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
</Relationships>"""

        val worksheetXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <sheetData>$sheetRowsXml</sheetData>
</worksheet>"""

        ZipOutputStream(FileOutputStream(outputFile)).use { zos ->
            writeZipEntry(zos, "[Content_Types].xml", contentTypesXml)
            writeZipEntry(zos, "_rels/.rels", rootRelsXml)
            writeZipEntry(zos, "xl/workbook.xml", workbookXml)
            writeZipEntry(zos, "xl/_rels/workbook.xml.rels", workbookRelsXml)
            writeZipEntry(zos, "xl/worksheets/sheet1.xml", worksheetXml)
        }
        outputFile
    }

    private fun columnIndexToLetters(index: Int): String {
        var n = index
        val sb = StringBuilder()
        while (n >= 0) {
            sb.append(('A' + (n % 26)))
            n = (n / 26) - 1
        }
        return sb.reverse().toString()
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
