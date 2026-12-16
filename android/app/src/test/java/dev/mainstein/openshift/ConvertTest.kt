package dev.mainstein.openshift

import dev.mainstein.openshift.convert.Archives
import dev.mainstein.openshift.convert.Docs
import dev.mainstein.openshift.convert.Formats
import dev.mainstein.openshift.convert.Sheet
import dev.mainstein.openshift.convert.Sheets
import dev.mainstein.openshift.convert.Subtitles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
class ConvertTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun everyListedFormatHasTargets() {
        for (e in Formats.DOC + Formats.SHEET + Formats.IMAGE + Formats.VIDEO + Formats.AUDIO + Formats.ARCHIVE + "pdf") {
            assertTrue(e, Formats.targets(e).isNotEmpty())
            assertTrue(e, e !in Formats.targets(e))
        }
    }

    @Test fun csvQuotesAndSeparators() {
        val rows = Sheets.parseCsv("a;b\n\"x;1\";\"say \"\"hi\"\"\"\n", ';')
        assertEquals(listOf(listOf("a", "b"), listOf("x;1", "say \"hi\"")), rows)
        assertEquals("a,b\r\n\"x,1\",2\r\n", Sheets.toCsv(listOf(listOf("a", "b"), listOf("x,1", "2"))))
    }

    @Test fun jsonRoundTrip() {
        val json = tmp.newFile("d.json").apply { writeText("""{"items":[{"a":1,"b":"x"},{"a":2,"c":true}]}""") }
        val sheet = Sheets.read(json, "json").first()
        assertEquals(listOf("a", "b", "c"), sheet.rows[0])
        assertEquals(listOf("2", "", "true"), sheet.rows[2])
        assertTrue(Sheets.toJson(sheet.rows).contains("true"))
    }

    @Test fun xlsxRoundTrip() {
        val out = tmp.newFile("t.xlsx")
        Sheets.writeXlsx(listOf(Sheet("Data", listOf(listOf("name", "qty"), listOf("Çay & <su>", "12"), listOf("x", "3.5")))), out)
        val back = Sheets.read(out, "xlsx").first()
        assertEquals("Data", back.name)
        assertEquals(listOf("Çay & <su>", "12"), back.rows[1])
        assertEquals("3.5", back.rows[2][1])
    }

    @Test fun docxRoundTrip() {
        val out = tmp.newFile("d.docx")
        Docs.writeDocx("<h1>Başlık</h1><p>Hello <strong>bold</strong> <em>world</em></p><ul><li>one</li></ul><table><tr><td>a</td><td>b</td></tr></table>", out)
        val html = Docs.toHtml(out, "docx")
        assertTrue(html, html.contains("Başlık"))
        assertTrue(html, html.contains("bold"))
                val md = Docs.toMarkdown(html)
        assertTrue(md, md.contains("Başlık"))
            }

    @Test fun markdownToHtml() {
        val md = tmp.newFile("n.md").apply { writeText("# Title\n\n| a | b |\n|---|---|\n| 1 | 2 |\n") }
        val html = Docs.toHtml(md, "md")
        assertTrue(html.contains("<h1>Title</h1>"))
        assertTrue(html.contains("<td>1</td>"))
    }

    @Test fun subtitles() {
        val srt = tmp.newFile("s.srt").apply { writeText("1\n00:00:01,500 --> 00:00:03,000\nMerhaba\n\n2\n00:00:04,000 --> 00:00:05,000\nDünya\n") }
        val vtt = tmp.newFile("s.vtt")
        Subtitles.convert(srt, "vtt", vtt)
        assertTrue(vtt.readText().startsWith("WEBVTT\n\n00:00:01.500 --> 00:00:03.000\nMerhaba"))
        val back = tmp.newFile("b.srt")
        Subtitles.convert(vtt, "srt", back)
        assertTrue(back.readText().contains("00:00:01,500 --> 00:00:03,000"))
    }

    @Test fun pdfEditor() {
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(androidx.test.core.app.ApplicationProvider.getApplicationContext())
        val src = tmp.newFile("form.pdf")
        com.tom_roush.pdfbox.pdmodel.PDDocument().use { doc ->
            doc.addPage(com.tom_roush.pdfbox.pdmodel.PDPage())
            doc.addPage(com.tom_roush.pdfbox.pdmodel.PDPage().apply { rotation = 90 })
            val form = com.tom_roush.pdfbox.pdmodel.interactive.form.PDAcroForm(doc)
            doc.documentCatalog.acroForm = form
            val res = com.tom_roush.pdfbox.pdmodel.PDResources()
            res.put(com.tom_roush.pdfbox.cos.COSName.getPDFName("Helv"), com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA)
            form.defaultResources = res
            form.defaultAppearance = "/Helv 0 Tf 0 g"
            val field = com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField(form)
            field.partialName = "name"
            val widget = field.widgets[0]
            widget.rectangle = com.tom_roush.pdfbox.pdmodel.common.PDRectangle(50f, 600f, 200f, 20f)
            widget.page = doc.getPage(0)
            doc.getPage(0).annotations.add(widget)
            form.fields.add(field)
            doc.save(src)
        }
        val info = dev.mainstein.openshift.convert.PdfEdit.info(src)
        assertEquals(2, info.sizes.size)
        assertEquals(792f, info.sizes[1].first, 0.5f) // rotated page is landscape on screen
        assertEquals("name", info.fields.single().name)
        val sig = android.graphics.Bitmap.createBitmap(40, 20, android.graphics.Bitmap.Config.ARGB_8888)
        val marks = listOf(
            dev.mainstein.openshift.convert.Mark(1, 0, "text", 0.1f, 0.1f, text = "Approved by Mainstein", size = 14f),
            dev.mainstein.openshift.convert.Mark(2, 0, "highlight", 0.1f, 0.2f, 0.3f, 0.05f),
            dev.mainstein.openshift.convert.Mark(3, 0, "ink", 0f, 0f, points = listOf(0.1f to 0.5f, 0.2f to 0.55f)),
            dev.mainstein.openshift.convert.Mark(4, 0, "image", 0.5f, 0.8f, 0.3f, 0.1f, image = sig),
            dev.mainstein.openshift.convert.Mark(5, 1, "text", 0.1f, 0.1f, text = "Side note", size = 12f),
        )
        val out = tmp.newFile("signed.pdf")
        dev.mainstein.openshift.convert.PdfEdit.save(src, marks, mapOf("name" to "Mainstein"), out)
        com.tom_roush.pdfbox.pdmodel.PDDocument.load(out).use { doc ->
            val text = com.tom_roush.pdfbox.text.PDFTextStripper().getText(doc)
            assertTrue(text, text.contains("Approved by Mainstein"))
            assertTrue(text, text.contains("Side note"))
            assertEquals("Mainstein", doc.documentCatalog.acroForm.getField("name").valueAsString)
        }
    }

    /** Where each letter of the page's text starts, in order. */
    private fun glyphs(doc: com.tom_roush.pdfbox.pdmodel.PDDocument): List<Pair<String, Float>> {
        val out = mutableListOf<Pair<String, Float>>()
        val stripper = object : com.tom_roush.pdfbox.text.PDFTextStripper() {
            override fun processTextPosition(text: com.tom_roush.pdfbox.text.TextPosition) {
                out += text.unicode to text.xDirAdj
            }
        }
        stripper.getText(doc)
        return out
    }

    @Test fun pdfObjects() {
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(androidx.test.core.app.ApplicationProvider.getApplicationContext())
        val src = tmp.newFile("objects.pdf")
        com.tom_roush.pdfbox.pdmodel.PDDocument().use { doc ->
            val page = com.tom_roush.pdfbox.pdmodel.PDPage()
            doc.addPage(page)
            val bmp = android.graphics.Bitmap.createBitmap(20, 20, android.graphics.Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.BLUE) }
            val img = com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory.createFromImage(doc, bmp)
            com.tom_roush.pdfbox.pdmodel.PDPageContentStream(doc, page).use { cs ->
                cs.beginText()
                cs.setFont(com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD, 14f)
                cs.newLineAtOffset(72f, 700f)
                cs.showText("Left")
                // far along the same line: its place depends on how wide "Left" was
                cs.showTextWithPositioning(arrayOf<Any>(-15000f))
                cs.showText("Right")
                cs.newLineAtOffset(0f, -30f)
                cs.setFont(com.tom_roush.pdfbox.pdmodel.font.PDType1Font.TIMES_ROMAN, 12f)
                cs.showText("Keep this line")
                cs.endText()
                cs.addRect(100f, 400f, 100f, 50f)
                cs.fill()
                cs.drawImage(img, 300f, 300f, 100f, 100f)
            }
            doc.save(src)
        }
        val info = dev.mainstein.openshift.convert.PdfEdit.info(src)
        val texts = info.objects.filter { it.kind == "text" }
        assertEquals(listOf("Left", "Right", "Keep this line"), texts.map { it.text })
        assertTrue(texts[0].bold)
        assertTrue(texts[2].serif)
        assertEquals(14f, texts[0].size, 0.1f)
        val image = info.objects.single { it.kind == "image" }
        assertEquals(300f / 612f, image.x, 0.01f)
        val drawing = info.objects.single { it.kind == "drawing" }
        assertEquals(1f - 450f / 792f, drawing.y, 0.01f)
        val before = com.tom_roush.pdfbox.pdmodel.PDDocument.load(src).use { glyphs(it) }

        val out = tmp.newFile("objects-edited.pdf")
        val edits = listOf(
            dev.mainstein.openshift.convert.ObjectEdit(0, texts[0].id),
            dev.mainstein.openshift.convert.ObjectEdit(0, drawing.id),
            dev.mainstein.openshift.convert.ObjectEdit(0, image.id, floatArrayOf(0.1f, 0.7f, image.w / 2, image.h / 2)),
        )
        dev.mainstein.openshift.convert.PdfEdit.save(src, emptyList(), emptyMap(), out, edits)
        val again = dev.mainstein.openshift.convert.PdfEdit.info(out)
        assertEquals(listOf("Right", "Keep this line"), again.objects.filter { it.kind == "text" }.map { it.text })
        assertTrue(again.objects.none { it.kind == "drawing" })
        val moved = again.objects.single { it.kind == "image" }
        assertEquals(0.1f, moved.x, 0.005f)
        assertEquals(0.7f, moved.y, 0.005f)
        assertEquals(image.w / 2, moved.w, 0.005f)
        com.tom_roush.pdfbox.pdmodel.PDDocument.load(out).use { doc ->
            val after = glyphs(doc)
            assertEquals(before.first { it.first == "R" }.second, after.first { it.first == "R" }.second, 0.5f)
            assertEquals(before.first { it.first == "K" }.second, after.first { it.first == "K" }.second, 0.5f)
            assertTrue(after.toString(), after.none { it.first == "L" })
        }
    }

    @Test fun archives() {
        val zip = tmp.newFile("a.zip")
        ZipOutputStream(zip.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("dir/hello.txt")); z.write("hi".toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("../evil.txt")); z.write("no".toByteArray()); z.closeEntry()
        }
        for (target in listOf("7z", "tgz", "tar")) {
            val out = File(tmp.root, "a.$target")
            Archives.convert(zip, target, out, tmp.newFolder())
            assertTrue(out.length() > 0)
            val again = File(tmp.root, "b-$target.zip")
            Archives.convert(out, "zip", again, tmp.newFolder())
            val names = java.util.zip.ZipFile(again).use { z -> z.entries().asSequence().map { it.name }.toList() }
            assertTrue(names.toString(), "dir/hello.txt" in names)
            assertTrue("path traversal must be dropped", names.none { it.contains("evil") })
        }
    }
}
