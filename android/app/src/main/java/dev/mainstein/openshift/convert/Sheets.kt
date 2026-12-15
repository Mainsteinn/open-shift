package dev.mainstein.openshift.convert

import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class Sheet(val name: String, val rows: List<List<String>>)

object Sheets {
    fun read(file: File, ext: String): List<Sheet> = when (ext) {
        "xlsx" -> readXlsx(file)
        "ods" -> readOds(file)
        "csv" -> listOf(Sheet(file.nameWithoutExtension, parseCsv(file.readText().removePrefix("﻿"), sniff(file))))
        "tsv" -> listOf(Sheet(file.nameWithoutExtension, parseCsv(file.readText().removePrefix("﻿"), '\t')))
        "json" -> listOf(Sheet(file.nameWithoutExtension, readJson(file.readText())))
        else -> throw ConvertException("Unsupported table $ext")
    }

    fun write(sheets: List<Sheet>, target: String, out: File) {
        when (target) {
            "csv" -> out.writeText("﻿" + toCsv(sheets.first().rows))
            "json" -> out.writeText(toJson(sheets.first().rows))
            "html" -> out.writeText(Html.page(sheets.joinToString("\n") { s ->
                "<h2>${Html.esc(s.name)}</h2>\n<table>\n" + s.rows.joinToString("\n") { r ->
                    "<tr>" + r.joinToString("") { "<td>${Html.esc(it)}</td>" } + "</tr>"
                } + "\n</table>"
            }, sheets.first().name))
            "xlsx" -> writeXlsx(sheets, out)
            "pdf" -> writePdf(sheets, out)
            else -> throw ConvertException("Unsupported target $target")
        }
    }

    // ---------------------------------------------------------------- CSV / JSON

    private fun sniff(file: File): Char {
        val head = file.bufferedReader().use { it.readLine() } ?: return ','
        return listOf(',', ';', '\t', '|').maxBy { c -> head.count { it == c } }
    }

    fun parseCsv(text: String, sep: Char): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') { cell.append('"'); i++ } else quoted = false
                } else cell.append(c)
            } else when (c) {
                '"' -> quoted = true
                sep -> { row += cell.toString(); cell.clear() }
                '\r' -> {}
                '\n' -> { row += cell.toString(); cell.clear(); rows += row; row = mutableListOf() }
                else -> cell.append(c)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) { row += cell.toString(); rows += row }
        return rows
    }

    fun toCsv(rows: List<List<String>>) = rows.joinToString("\r\n") { r ->
        r.joinToString(",") { v -> if (v.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + v.replace("\"", "\"\"") + "\"" else v }
    } + "\r\n"

    private fun readJson(text: String): List<List<String>> {
        val trimmed = text.trim().removePrefix("﻿")
        val arr: JSONArray = if (trimmed.startsWith("[")) JSONArray(trimmed) else {
            val o = JSONObject(trimmed)
            val lists = o.keys().asSequence().map { o.get(it) }.filterIsInstance<JSONArray>().toList()
            if (lists.size == 1) lists[0] else JSONArray().put(o)
        }
        val cols = linkedSetOf<String>()
        val objs = (0 until arr.length()).map { i ->
            when (val v = arr.get(i)) {
                is JSONObject -> v
                else -> JSONObject().put("value", v)
            }
        }
        objs.forEach { o -> o.keys().forEach { cols += it } }
        val header = cols.toList()
        return listOf(header) + objs.map { o ->
            header.map { k -> if (o.has(k) && !o.isNull(k)) o.get(k).toString() else "" }
        }
    }

    fun toJson(rows: List<List<String>>): String {
        if (rows.isEmpty()) return "[]\n"
        val header = rows.first().mapIndexed { i, h -> h.ifBlank { "column${i + 1}" } }
        val arr = JSONArray()
        for (r in rows.drop(1)) {
            val o = JSONObject()
            header.forEachIndexed { i, h -> o.put(h, r.getOrElse(i) { "" }) }
            arr.put(o)
        }
        return arr.toString(2) + "\n"
    }

    // ---------------------------------------------------------------- XLSX / ODS

    private fun parser(input: InputStream): XmlPullParser =
        XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }.newPullParser().apply { setInput(input, "UTF-8") }

    private fun colIndex(ref: String): Int {
        var n = 0
        for (c in ref) {
            if (!c.isLetter()) break
            n = n * 26 + (c.uppercaseChar() - 'A' + 1)
        }
        return n - 1
    }

    private fun readXlsx(file: File): List<Sheet> = ZipFile(file).use { zip ->
        val shared = mutableListOf<String>()
        zip.getEntry("xl/sharedStrings.xml")?.let { e ->
            val p = parser(zip.getInputStream(e))
            var cur: StringBuilder? = null
            var ev = p.eventType
            while (ev != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG && p.name == "si") cur = StringBuilder()
                if (ev == XmlPullParser.START_TAG && p.name == "t") cur?.append(p.nextText())
                if (ev == XmlPullParser.END_TAG && p.name == "si") { shared += cur.toString(); cur = null }
                ev = p.next()
            }
        }
        val names = mutableListOf<String>()
        zip.getEntry("xl/workbook.xml")?.let { e ->
            val p = parser(zip.getInputStream(e))
            var ev = p.eventType
            while (ev != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG && p.name == "sheet") names += p.getAttributeValue(null, "name") ?: "Sheet"
                ev = p.next()
            }
        }
        val entries = zip.entries().asSequence().map { it.name }
            .filter { it.matches(Regex("xl/worksheets/sheet\\d+\\.xml")) }
            .sortedBy { it.filter(Char::isDigit).toInt() }.toList()
        entries.mapIndexed { idx, name ->
            val p = parser(zip.getInputStream(zip.getEntry(name)))
            val rows = mutableListOf<MutableList<String>>()
            var row = mutableListOf<String>()
            var col = 0
            var type = ""
            var value = StringBuilder()
            var ev = p.eventType
            while (ev != XmlPullParser.END_DOCUMENT) {
                when (ev) {
                    XmlPullParser.START_TAG -> when (p.name) {
                        "row" -> {
                            val r = (p.getAttributeValue(null, "r")?.toIntOrNull() ?: (rows.size + 1)) - 1
                            while (rows.size < r) rows += mutableListOf<String>()
                            row = mutableListOf()
                        }
                        "c" -> {
                            col = p.getAttributeValue(null, "r")?.let(::colIndex) ?: row.size
                            type = p.getAttributeValue(null, "t") ?: ""
                            value = StringBuilder()
                        }
                        "v" -> value.append(p.nextText())
                        "t" -> value.append(p.nextText())
                    }
                    XmlPullParser.END_TAG -> when (p.name) {
                        "c" -> {
                            val v = value.toString()
                            val text = when (type) {
                                "s" -> shared.getOrElse(v.toIntOrNull() ?: -1) { "" }
                                "b" -> if (v == "1") "TRUE" else "FALSE"
                                else -> v.toDoubleOrNull()?.let { d -> if (d == Math.floor(d) && Math.abs(d) < 1e15) d.toLong().toString() else v } ?: v
                            }
                            while (row.size < col) row += ""
                            row += text
                        }
                        "row" -> rows += row
                    }
                }
                ev = p.next()
            }
            Sheet(names.getOrElse(idx) { "Sheet${idx + 1}" }, rows)
        }
    }

    private fun readOds(file: File): List<Sheet> = ZipFile(file).use { zip ->
        val p = parser(zip.getInputStream(zip.getEntry("content.xml") ?: throw ConvertException("Not an ODS file")))
        val sheets = mutableListOf<Sheet>()
        var rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        var name = ""
        var cell: StringBuilder? = null
        var repeat = 1
        var rowRepeat = 1
        val ns = "urn:oasis:names:tc:opendocument:xmlns:table:1.0"
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            when (ev) {
                XmlPullParser.START_TAG -> when (p.name) {
                    "table" -> { name = p.getAttributeValue(ns, "name") ?: "Sheet"; rows = mutableListOf() }
                    "table-row" -> { row = mutableListOf(); rowRepeat = p.getAttributeValue(ns, "number-rows-repeated")?.toIntOrNull() ?: 1 }
                    "table-cell", "covered-table-cell" -> {
                        cell = StringBuilder()
                        repeat = (p.getAttributeValue(ns, "number-columns-repeated")?.toIntOrNull() ?: 1).coerceAtMost(256)
                    }
                    "p" -> if (cell?.isNotEmpty() == true) cell.append('\n')
                }
                XmlPullParser.TEXT -> cell?.append(p.text)
                XmlPullParser.END_TAG -> when (p.name) {
                    "table-cell", "covered-table-cell" -> { repeat(repeat) { row += cell.toString() }; cell = null }
                    "table-row" -> {
                        val trimmed = row.dropLastWhile { it.isEmpty() }
                        if (trimmed.isNotEmpty()) repeat(rowRepeat.coerceAtMost(1000)) { rows += trimmed }
                        else if (rowRepeat < 1000) repeat(rowRepeat) { rows += emptyList<String>() }
                    }
                    "table" -> sheets += Sheet(name, rows.dropLastWhile { it.isEmpty() })
                }
            }
            ev = p.next()
        }
        sheets
    }

    fun writeXlsx(sheets: List<Sheet>, out: File) {
        fun x(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
            .filter { it == '\t' || it == '\n' || it >= ' ' }
        fun ref(c: Int): String { var n = c + 1; val sb = StringBuilder(); while (n > 0) { val m = (n - 1) % 26; sb.insert(0, 'A' + m); n = (n - 1) / 26 }; return sb.toString() }
        val number = Regex("-?(0|[1-9]\\d{0,14})(\\.\\d+)?")
        ZipOutputStream(FileOutputStream(out)).use { z ->
            fun put(name: String, s: String) { z.putNextEntry(ZipEntry(name)); z.write(s.toByteArray()); z.closeEntry() }
            val n = sheets.size
            put("[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""" +
                (1..n).joinToString("") { """<Override PartName="/xl/worksheets/sheet$it.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""" } + "</Types>")
            put("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
            put("xl/workbook.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets>""" +
                sheets.mapIndexed { i, s -> """<sheet name="${x(s.name.take(31).ifBlank { "Sheet${i + 1}" }.replace(Regex("[\\[\\]:*?/\\\\]"), "_"))}" sheetId="${i + 1}" r:id="rId${i + 1}"/>""" }.joinToString("") + "</sheets></workbook>")
            put("xl/_rels/workbook.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
                (1..n).joinToString("") { """<Relationship Id="rId$it" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet$it.xml"/>""" } + "</Relationships>")
            sheets.forEachIndexed { i, s ->
                z.putNextEntry(ZipEntry("xl/worksheets/sheet${i + 1}.xml"))
                val w = z.bufferedWriter()
                w.write("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""")
                s.rows.forEachIndexed { r, row ->
                    w.write("<row r=\"${r + 1}\">")
                    row.forEachIndexed { c, v ->
                        if (v.isEmpty()) return@forEachIndexed
                        val at = ref(c) + (r + 1)
                        if (number.matches(v)) w.write("<c r=\"$at\"><v>$v</v></c>")
                        else w.write("<c r=\"$at\" t=\"inlineStr\"><is><t xml:space=\"preserve\">${x(v)}</t></is></c>")
                    }
                    w.write("</row>")
                }
                w.write("</sheetData></worksheet>")
                w.flush()
                z.closeEntry()
            }
        }
    }

    /** Grid tables on A4, landscape when the table is wide. Long tables continue on new pages, header repeated. */
    fun writePdf(sheets: List<Sheet>, out: File) {
        val doc = PdfDocument()
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 8f; color = Color.rgb(27, 29, 39) }
        val bold = Paint(text).apply { isFakeBoldText = true }
        val grid = Paint().apply { color = Color.rgb(200, 204, 218); strokeWidth = 0.5f }
        val head = Paint().apply { color = Color.rgb(238, 240, 247) }
        var pageNo = 1
        try {
            for (s in sheets) {
                val cols = s.rows.maxOfOrNull { it.size } ?: 0
                if (cols == 0) continue
                val widths = FloatArray(cols) { c ->
                    (s.rows.take(200).maxOfOrNull { r -> text.measureText(r.getOrElse(c) { "" }.take(40)) } ?: 20f).coerceIn(24f, 180f) + 8f
                }
                val total = widths.sum()
                val landscape = total > 483
                val pw = if (landscape) 842 else 595
                val ph = if (landscape) 595 else 842
                val m = 36f
                val scale = ((pw - 2 * m) / total).coerceAtMost(1f)
                val rowH = 14f
                var rowIdx = 0
                while (rowIdx < s.rows.size || rowIdx == 0) {
                    val page = doc.startPage(PdfDocument.PageInfo.Builder(pw, ph, pageNo++).create())
                    val c = page.canvas
                    c.drawText(s.name, m, m - 10, bold)
                    c.save()
                    c.translate(m, m)
                    c.scale(scale, scale)
                    var y = 0f
                    val maxY = (ph - 2 * m) / scale
                    fun drawRow(r: List<String>, isHead: Boolean) {
                        var x = 0f
                        if (isHead) c.drawRect(0f, y, total, y + rowH, head)
                        for (col in 0 until cols) {
                            val v = r.getOrElse(col) { "" }.replace('\n', ' ')
                            val p = if (isHead) bold else text
                            var shown = v
                            while (shown.isNotEmpty() && p.measureText(shown) > widths[col] - 6) shown = shown.dropLast(1)
                            if (shown.length < v.length && shown.isNotEmpty()) shown = shown.dropLast(1) + "…"
                            c.drawText(shown, x + 3, y + rowH - 4, p)
                            c.drawLine(x, y, x, y + rowH, grid)
                            x += widths[col]
                        }
                        c.drawLine(total, y, total, y + rowH, grid)
                        c.drawLine(0f, y, total, y, grid)
                        c.drawLine(0f, y + rowH, total, y + rowH, grid)
                        y += rowH
                    }
                    if (rowIdx > 0) drawRow(s.rows[0], true)
                    while (rowIdx < s.rows.size && y + rowH <= maxY) {
                        drawRow(s.rows[rowIdx], rowIdx == 0)
                        rowIdx++
                    }
                    c.restore()
                    doc.finishPage(page)
                    if (s.rows.isEmpty()) break
                }
            }
            if (pageNo == 1) {
                doc.finishPage(doc.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create()))
            }
            FileOutputStream(out).use { doc.writeTo(it) }
        } finally {
            doc.close()
        }
    }
}
