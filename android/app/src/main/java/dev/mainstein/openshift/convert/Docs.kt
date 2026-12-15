package dev.mainstein.openshift.convert

import android.graphics.Color
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.text.Layout
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.parser.Parser
import org.commonmark.renderer.html.HtmlRenderer
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

object Html {
    fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    fun unesc(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'")
        .replace("&nbsp;", " ").replace("&amp;", "&")

    fun page(body: String, title: String) = """<!doctype html>
<html><head><meta charset="utf-8"><title>${esc(title)}</title>
<style>body{font:16px/1.6 system-ui,sans-serif;max-width:46rem;margin:2rem auto;padding:0 1rem;color:#1b1d27}
table{border-collapse:collapse}td,th{border:1px solid #ccd;padding:4px 8px}hr.page{border:0;border-top:1px dashed #ccd;margin:2rem 0}</style>
</head><body>
$body
</body></html>
"""

    /** The body of an HTML document, without scripts and styles. */
    fun body(html: String): String {
        val b = Regex("(?is)<body[^>]*>(.*)</body>").find(html)?.groupValues?.get(1) ?: html
        return b.replace(Regex("(?is)<(script|style|head)[^>]*>.*?</\\1>"), "")
    }
}

/** Text documents go through HTML: every input is read into HTML, every output is written from it. */
object Docs {
    fun toHtml(file: File, ext: String): String = when (ext) {
        "docx" -> docxToHtml(file)
        "odt" -> odtToHtml(file)
        "md", "markdown" -> {
            val ext2 = listOf(TablesExtension.create())
            val doc = Parser.builder().extensions(ext2).build().parse(file.readText())
            HtmlRenderer.builder().extensions(ext2).build().render(doc)
        }
        "html", "htm" -> Html.body(file.readText())
        "txt" -> file.readText().replace("\r", "").split(Regex("\n\\s*\n")).joinToString("\n") {
            "<p>" + Html.esc(it.trim()).replace("\n", "<br>") + "</p>"
        }
        "pdf" -> Pdfs.toHtml(file)
        else -> throw ConvertException("Unsupported document $ext")
    }

    fun write(html: String, target: String, out: File, title: String) {
        when (target) {
            "html" -> out.writeText(Html.page(html, title))
            "txt" -> out.writeText(spanned(html).toString().replace("￼", "").trim() + "\n")
            "md" -> out.writeText(toMarkdown(html))
            "docx" -> writeDocx(html, out)
            "pdf" -> writePdf(html, out)
            else -> throw ConvertException("Unsupported target $target")
        }
    }

    // ---------------------------------------------------------------- reading

    private fun parser(input: InputStream): XmlPullParser =
        XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }.newPullParser().apply {
            setInput(input, "UTF-8")
        }

    private fun docxToHtml(file: File): String = ZipFile(file).use { zip ->
        val entry = zip.getEntry("word/document.xml") ?: throw ConvertException("Not a Word document")
        val p = parser(zip.getInputStream(entry))
        val sb = StringBuilder()
        var para = StringBuilder()
        var tag = "p"
        var bold = false
        var italic = false
        var under = false
        var inList = false
        var cellDepth = 0
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            val n = p.name
            when (ev) {
                XmlPullParser.START_TAG -> when (n) {
                    "p" -> { para = StringBuilder(); tag = "p" }
                    "pStyle" -> {
                        val v = p.getAttributeValue(p.getNamespace("w"), "val") ?: ""
                        val m = Regex("(?i)heading\\s?(\\d)|^title$").find(v)
                        if (m != null) tag = "h" + (m.groupValues[1].ifEmpty { "1" }).coerceAtMost("6")
                        if (v.contains("List", true)) tag = "li"
                    }
                    "numPr" -> tag = "li"
                    "r" -> { bold = false; italic = false; under = false }
                    "b" -> bold = p.getAttributeValue(p.getNamespace("w"), "val").let { it == null || it == "1" || it == "true" }
                    "i" -> italic = p.getAttributeValue(p.getNamespace("w"), "val").let { it == null || it == "1" || it == "true" }
                    "u" -> under = p.getAttributeValue(p.getNamespace("w"), "val") != "none"
                    "t" -> {
                        var t = Html.esc(p.nextText())
                        if (under) t = "<u>$t</u>"
                        if (italic) t = "<em>$t</em>"
                        if (bold) t = "<strong>$t</strong>"
                        para.append(t)
                    }
                    "tab" -> para.append("&emsp;")
                    "br" -> para.append("<br>")
                    "tbl" -> { closeList(sb, inList); inList = false; sb.append("<table>\n") }
                    "tr" -> sb.append("<tr>")
                    "tc" -> { sb.append("<td>"); cellDepth++ }
                }
                XmlPullParser.END_TAG -> when (n) {
                    "p" -> {
                        val text = para.toString()
                        if (cellDepth > 0) {
                            sb.append(text).append(" ")
                        } else if (tag == "li") {
                            if (!inList) sb.append("<ul>\n")
                            inList = true
                            sb.append("<li>").append(text).append("</li>\n")
                        } else {
                            closeList(sb, inList); inList = false
                            if (text.isNotBlank() || tag == "p") sb.append("<$tag>").append(text).append("</$tag>\n")
                        }
                    }
                    "tc" -> { sb.append("</td>"); cellDepth-- }
                    "tr" -> sb.append("</tr>\n")
                    "tbl" -> sb.append("</table>\n")
                }
            }
            ev = p.next()
        }
        closeList(sb, inList)
        sb.toString()
    }

    private fun closeList(sb: StringBuilder, open: Boolean) {
        if (open) sb.append("</ul>\n")
    }

    private fun odtToHtml(file: File): String = ZipFile(file).use { zip ->
        val p = parser(zip.getInputStream(zip.getEntry("content.xml") ?: throw ConvertException("Not an ODT file")))
        val sb = StringBuilder()
        val stack = ArrayDeque<String>()
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            when (ev) {
                XmlPullParser.START_TAG -> {
                    val html = when (p.name) {
                        "h" -> "h" + (p.getAttributeValue(p.getNamespace("text"), "outline-level") ?: "1").take(1)
                        "p" -> if (stack.contains("td") || stack.contains("li")) "" else "p"
                        "list" -> "ul"
                        "list-item" -> "li"
                        "table" -> "table"
                        "table-row" -> "tr"
                        "table-cell" -> "td"
                        "line-break" -> { sb.append("<br>"); "" }
                        "tab" -> { sb.append("&emsp;"); "" }
                        "s" -> { sb.append(" "); "" }
                        else -> ""
                    }
                    if (html.isNotEmpty()) sb.append("<$html>")
                    stack.addLast(html)
                }
                XmlPullParser.TEXT -> if (stack.isNotEmpty()) sb.append(Html.esc(p.text))
                XmlPullParser.END_TAG -> {
                    val html = stack.removeLastOrNull() ?: ""
                    if (html.isNotEmpty()) sb.append("</$html>").append(if (html in setOf("p", "li", "tr", "ul", "table") || html.startsWith("h")) "\n" else "")
                    else if (p.name == "p") sb.append(" ")
                }
            }
            ev = p.next()
        }
        sb.toString()
    }

    // ---------------------------------------------------------------- writing

    fun spanned(html: String): Spanned {
        // Android's HTML reader skips tables: lay rows out as lines and cells as tabs.
        val flat = html.replace(Regex("(?i)</t[dh]>"), "\t").replace(Regex("(?i)</tr>"), "<br>")
            .replace(Regex("(?i)<hr[^>]*>"), "<br>")
        @Suppress("DEPRECATION")
        return if (Build.VERSION.SDK_INT >= 24) android.text.Html.fromHtml(flat, android.text.Html.FROM_HTML_MODE_COMPACT)
        else android.text.Html.fromHtml(flat)
    }

    /** A4 pages with 56 pt margins. */
    fun writePdf(html: String, out: File) {
        val pageW = 595
        val pageH = 842
        val margin = 56
        val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply { textSize = 11f; color = Color.rgb(27, 29, 39) }
        val text = spanned(html)
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, pageW - 2 * margin)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(2f, 1.1f).setIncludePad(false).build()
        val doc = PdfDocument()
        try {
            val usable = pageH - 2 * margin
            var top = 0
            var n = 1
            while (top < layout.height || n == 1) {
                // Break between lines, never through one.
                var line = layout.getLineForVertical(top + usable)
                var bottom = layout.getLineTop(line)
                if (layout.getLineBottom(line) <= top + usable) bottom = layout.getLineBottom(line)
                if (bottom <= top) bottom = top + usable
                val page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, n).create())
                val c = page.canvas
                c.save()
                c.translate(margin.toFloat(), (margin - top).toFloat())
                c.clipRect(0, top, pageW - 2 * margin, bottom)
                layout.draw(c)
                c.restore()
                doc.finishPage(page)
                top = bottom
                n++
                if (layout.height == 0) break
            }
            FileOutputStream(out).use { doc.writeTo(it) }
        } finally {
            doc.close()
        }
    }

    private val TOKEN = Regex("<(/?)([a-zA-Z0-9]+)[^>]*>|([^<]+)")

    fun toMarkdown(html: String): String {
        val sb = StringBuilder()
        var row = mutableListOf<String>()
        var cell = StringBuilder()
        var inCell = false
        var rows = 0
        for (m in TOKEN.findAll(html)) {
            val (close, tag0, text) = m.destructured
            val tag = tag0.lowercase()
            if (text.isNotEmpty()) {
                val t = Html.unesc(text).replace(Regex("\\s+"), " ")
                if (inCell) cell.append(t) else sb.append(t)
                continue
            }
            val target = if (inCell) cell else sb
            when {
                tag.matches(Regex("h[1-6]")) && close.isEmpty() -> sb.append("\n\n" + "#".repeat(tag[1].digitToInt()) + " ")
                tag in setOf("p", "div", "ul", "ol") && close.isEmpty() -> sb.append("\n\n")
                tag == "li" && close.isEmpty() -> sb.append("\n- ")
                tag == "br" -> target.append("  \n")
                tag in setOf("strong", "b") -> target.append("**")
                tag in setOf("em", "i") -> target.append("*")
                tag == "code" -> target.append("`")
                tag == "tr" && close.isEmpty() -> row = mutableListOf()
                tag in setOf("td", "th") && close.isEmpty() -> { inCell = true; cell = StringBuilder() }
                tag in setOf("td", "th") -> { inCell = false; row += cell.toString().trim().replace("|", "\\|") }
                tag == "tr" -> {
                    if (rows == 0) sb.append("\n\n")
                    sb.append("| ").append(row.joinToString(" | ")).append(" |\n")
                    if (rows == 0) sb.append("|").append(row.joinToString("|") { "---" }).append("|\n")
                    rows++
                }
                tag == "table" && close.isNotEmpty() -> rows = 0
                tag == "hr" -> sb.append("\n\n---\n\n")
            }
        }
        return sb.toString().replace(Regex("[ \t]+\n"), "\n").replace(Regex("\n{3,}"), "\n\n").trim() + "\n"
    }

    /** A small but valid DOCX: headings, paragraphs, bold/italic/underline, bullets and tables. */
    fun writeDocx(html: String, out: File) {
        val body = StringBuilder()
        var runs = StringBuilder()
        var style = ""
        var b = 0
        var i = 0
        var u = 0
        var table: StringBuilder? = null
        var cellRuns = StringBuilder()
        fun x(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        fun flush() {
            if (runs.isBlank() && style.isEmpty()) return
            val pPr = if (style.isNotEmpty()) "<w:pPr><w:pStyle w:val=\"$style\"/></w:pPr>" else ""
            body.append("<w:p>$pPr$runs</w:p>")
            runs = StringBuilder()
            style = ""
        }
        for (m in TOKEN.findAll(html)) {
            val (close, tag0, text) = m.destructured
            val tag = tag0.lowercase()
            if (text.isNotEmpty()) {
                val t = Html.unesc(text).replace(Regex("\\s+"), " ")
                if (t.isBlank() && runs.isEmpty()) continue
                val rPr = buildString {
                    if (b > 0) append("<w:b/>")
                    if (i > 0) append("<w:i/>")
                    if (u > 0) append("<w:u w:val=\"single\"/>")
                }.let { if (it.isEmpty()) "" else "<w:rPr>$it</w:rPr>" }
                val run = "<w:r>$rPr<w:t xml:space=\"preserve\">${x(t)}</w:t></w:r>"
                if (table != null) cellRuns.append(run) else runs.append(run)
                continue
            }
            val open = close.isEmpty()
            when (tag) {
                "h1", "h2", "h3", "h4", "h5", "h6" -> if (open) { flush(); style = "Heading${tag[1]}" } else flush()
                "p", "div" -> flush()
                "li" -> if (open) { flush(); style = "ListBullet" } else flush()
                "br" -> (if (table != null) cellRuns else runs).append("<w:r><w:br/></w:r>")
                "strong", "b" -> b += if (open) 1 else -1
                "em", "i" -> i += if (open) 1 else -1
                "u" -> u += if (open) 1 else -1
                "table" -> if (open) {
                    flush()
                    table = StringBuilder("<w:tbl><w:tblPr><w:tblStyle w:val=\"TableGrid\"/><w:tblW w:w=\"0\" w:type=\"auto\"/></w:tblPr>")
                } else {
                    body.append(table).append("</w:tbl><w:p/>")
                    table = null
                }
                "tr" -> table?.append(if (open) "<w:tr>" else "</w:tr>")
                "td", "th" -> if (open) cellRuns = StringBuilder() else
                    table?.append("<w:tc><w:p>$cellRuns</w:p></w:tc>")
                "hr" -> { flush(); body.append("<w:p><w:r><w:br w:type=\"page\"/></w:r></w:p>") }
            }
        }
        flush()
        val doc = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>$body<w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1134" w:right="1134" w:bottom="1134" w:left="1134" w:header="0" w:footer="0" w:gutter="0"/></w:sectPr></w:body></w:document>"""
        val headings = (1..6).joinToString("") { n ->
            val sz = listOf(40, 32, 28, 26, 24, 22)[n - 1]
            """<w:style w:type="paragraph" w:styleId="Heading$n"><w:name w:val="heading $n"/><w:basedOn w:val="Normal"/><w:next w:val="Normal"/><w:pPr><w:keepNext/><w:spacing w:before="240" w:after="80"/><w:outlineLvl w:val="${n - 1}"/></w:pPr><w:rPr><w:b/><w:sz w:val="$sz"/></w:rPr></w:style>"""
        }
        val styles = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:docDefaults><w:rPrDefault><w:rPr><w:rFonts w:ascii="Calibri" w:hAnsi="Calibri" w:cs="Calibri"/><w:sz w:val="22"/></w:rPr></w:rPrDefault><w:pPrDefault><w:pPr><w:spacing w:after="120" w:line="276" w:lineRule="auto"/></w:pPr></w:pPrDefault></w:docDefaults><w:style w:type="paragraph" w:default="1" w:styleId="Normal"><w:name w:val="Normal"/></w:style>$headings<w:style w:type="paragraph" w:styleId="ListBullet"><w:name w:val="List Bullet"/><w:basedOn w:val="Normal"/><w:pPr><w:ind w:left="360" w:hanging="360"/></w:pPr></w:style><w:style w:type="table" w:styleId="TableGrid"><w:name w:val="Table Grid"/><w:tblPr><w:tblBorders><w:top w:val="single" w:sz="4" w:color="BBBBCC"/><w:left w:val="single" w:sz="4" w:color="BBBBCC"/><w:bottom w:val="single" w:sz="4" w:color="BBBBCC"/><w:right w:val="single" w:sz="4" w:color="BBBBCC"/><w:insideH w:val="single" w:sz="4" w:color="BBBBCC"/><w:insideV w:val="single" w:sz="4" w:color="BBBBCC"/></w:tblBorders></w:tblPr></w:style></w:styles>"""
        // Bullets as a visible character keep the file small and readable everywhere.
        val docXml = doc.replace("<w:pStyle w:val=\"ListBullet\"/></w:pPr>", "<w:pStyle w:val=\"ListBullet\"/></w:pPr><w:r><w:t xml:space=\"preserve\">•\t</w:t></w:r>")
        ZipOutputStream(FileOutputStream(out)).use { z ->
            fun put(name: String, s: String) { z.putNextEntry(ZipEntry(name)); z.write(s.toByteArray()); z.closeEntry() }
            put("[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/><Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/></Types>""")
            put("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>""")
            put("word/_rels/document.xml.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>""")
            put("word/document.xml", docXml)
            put("word/styles.xml", styles)
        }
    }
}
