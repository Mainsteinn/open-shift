package dev.mainstein.openshift.convert

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File

object Pdfs {
    /** One image per page at [dpi]; returns the files written. */
    fun toImages(input: File, target: String, outBase: File, dpi: Int = 150, progress: (Float) -> Unit): List<File> {
        val outs = mutableListOf<File>()
        ParcelFileDescriptor.open(input, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { r ->
                for (i in 0 until r.pageCount) {
                    r.openPage(i).use { p ->
                        val scale = dpi / 72f
                        var w = (p.width * scale).toInt()
                        var h = (p.height * scale).toInt()
                        // Keep a page under ~40 MP so very large pages still render.
                        val cap = Math.sqrt(40_000_000.0 / (w.toLong() * h)).coerceAtMost(1.0)
                        w = (w * cap).toInt().coerceAtLeast(1)
                        h = (h * cap).toInt().coerceAtLeast(1)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                        val out = if (r.pageCount == 1) outBase else
                            File(outBase.parentFile, "${outBase.nameWithoutExtension}-${i + 1}.${outBase.extension}")
                        Images.save(bmp, target, out)
                        bmp.recycle()
                        outs += out
                    }
                    progress((i + 1f) / r.pageCount)
                }
            }
        }
        return outs
    }

    /** Text of every page, pages separated by a form feed line. */
    fun text(input: File): List<String> = PDDocument.load(input).use { doc ->
        val strip = PDFTextStripper().apply { sortByPosition = true }
        (1..doc.numberOfPages).map { n ->
            strip.startPage = n
            strip.endPage = n
            strip.getText(doc)
        }
    }

    /** Rebuilds simple HTML from the text: blank lines split paragraphs, short lines become headings. */
    fun toHtml(input: File): String {
        val sb = StringBuilder()
        for (page in text(input)) {
            val paras = page.replace("\r", "").split(Regex("\n\\s*\n"))
            for (p in paras) {
                val t = p.trim()
                if (t.isEmpty()) continue
                val joined = t.lines().joinToString(" ") { it.trim() }.replace(Regex("(\\w)- (\\w)"), "$1$2")
                val heading = t.lines().size == 1 && t.length < 70 && !t.endsWith('.') && t.any { it.isLetter() }
                sb.append(if (heading) "<h2>${Html.esc(joined)}</h2>\n" else "<p>${Html.esc(joined)}</p>\n")
            }
            sb.append("<hr class=\"page\">\n")
        }
        return sb.toString()
    }

    fun merge(inputs: List<File>, out: File) {
        val tmp = mutableListOf<File>()
        try {
            val m = PDFMergerUtility()
            for (f in inputs) {
                if (f.extension.lowercase() == "pdf") {
                    m.addSource(f)
                } else {
                    val p = File(out.parentFile, "merge-${tmp.size}.pdf")
                    val b = Images.decode(f)
                    Images.toPdf(listOf(Images.flatten(b)), p)
                    b.recycle()
                    tmp += p
                    m.addSource(p)
                }
            }
            m.destinationFileName = out.path
            m.mergeDocuments(null)
        } finally {
            tmp.forEach { it.delete() }
        }
    }
}
