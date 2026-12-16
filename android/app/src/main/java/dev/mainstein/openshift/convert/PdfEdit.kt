package dev.mainstein.openshift.convert

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDCheckBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDChoice
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDRadioButton
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTerminalField
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField
import com.tom_roush.pdfbox.util.Matrix
import java.io.Closeable
import java.io.File

/** Something written onto a page. Positions are fractions of the visible page, top-left origin. */
class Mark(
    val id: Long,
    val page: Int,
    val type: String, // text, highlight, ink, image
    var x: Float,
    var y: Float,
    var w: Float = 0f,
    var h: Float = 0f,
    var color: Int = Color.BLACK,
    var text: String = "",
    var size: Float = 12f,
    var bold: Boolean = false,
    var serif: Boolean = false,
    var points: List<Pair<Float, Float>> = emptyList(),
    var width: Float = 2f,
    val image: Bitmap? = null,
) {
    fun copy() = Mark(id, page, type, x, y, w, h, color, text, size, bold, serif, points, width, image)
}

class FormField(
    val page: Int,
    val name: String,
    val type: String, // text, checkbox, choice
    val value: String,
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
    val options: List<String> = emptyList(),
)

/** Page sizes in points (as seen on screen), form fields and the objects already on the pages. */
class PdfInfo(val sizes: List<Pair<Float, Float>>, val fields: List<FormField>, val objects: List<PdfObject> = emptyList())

/** Keeps the PDF open and renders pages on demand. */
class PageRenderer(file: File) : Closeable {
    private val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = PdfRenderer(fd)
    val count get() = renderer.pageCount

    @Synchronized
    fun render(index: Int, widthPx: Int): Bitmap = renderer.openPage(index).use { p ->
        val w = widthPx.coerceIn(200, 2400)
        val h = (w.toFloat() * p.height / p.width).toInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE)
        p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        bmp
    }

    override fun close() {
        renderer.close()
        fd.close()
    }
}

object PdfEdit {
    /** Maps between the visible page (fractions, top-left origin) and PDF user space. */
    private class Frame(page: PDPage) {
        private val box = page.cropBox
        val rot = ((page.rotation % 360) + 360) % 360
        private val W = box.width
        private val H = box.height
        val visW = if (rot % 180 == 0) W else H
        val visH = if (rot % 180 == 0) H else W

        fun toPdf(fx: Float, fy: Float): Pair<Float, Float> {
            val (x, y) = when (rot) {
                90 -> fy * W to fx * H
                180 -> (1 - fx) * W to fy * H
                270 -> (1 - fy) * W to (1 - fx) * H
                else -> fx * W to (1 - fy) * H
            }
            return box.lowerLeftX + x to box.lowerLeftY + y
        }

        fun toVisible(px: Float, py: Float): Pair<Float, Float> {
            val x = (px - box.lowerLeftX) / W
            val y = (py - box.lowerLeftY) / H
            return when (rot) {
                90 -> y to x
                180 -> 1 - x to y
                270 -> 1 - y to 1 - x
                else -> x to 1 - y
            }
        }

        /** A transform whose unit square is the visible rectangle, upright on screen. */
        fun rect(fx: Float, fy: Float, fw: Float, fh: Float): Matrix {
            val (ax, ay) = toPdf(fx, fy + fh)
            val m = Matrix.getTranslateInstance(ax, ay)
            m.concatenate(Matrix.getRotateInstance(Math.toRadians(rot.toDouble()), 0f, 0f))
            m.concatenate(Matrix.getScaleInstance(fw * visW, fh * visH))
            return m
        }
    }

    fun info(file: File): PdfInfo = PDDocument.load(file).use { doc ->
        val sizes = doc.pages.map { Frame(it).let { f -> f.visW to f.visH } }
        val fields = mutableListOf<FormField>()
        doc.documentCatalog.acroForm?.fieldTree?.forEach { f ->
            if (f !is PDTerminalField) return@forEach
            val type = when (f) {
                is PDTextField -> "text"
                is PDCheckBox, is PDRadioButton -> "checkbox"
                is PDChoice -> "choice"
                else -> return@forEach
            }
            val value = when (f) {
                is PDCheckBox -> f.isChecked.toString()
                else -> f.valueAsString ?: ""
            }
            val options = (f as? PDChoice)?.optionsDisplayValues ?: emptyList()
            for (w in f.widgets) {
                val page = w.page?.let { doc.pages.indexOf(it) } ?: -1
                if (page < 0) continue
                val frame = Frame(doc.getPage(page))
                val r = w.rectangle ?: continue
                val (x0, y0) = frame.toVisible(r.lowerLeftX, r.lowerLeftY)
                val (x1, y1) = frame.toVisible(r.upperRightX, r.upperRightY)
                fields += FormField(
                    page, f.fullyQualifiedName, type, value,
                    minOf(x0, x1), minOf(y0, y1), Math.abs(x1 - x0), Math.abs(y1 - y0), options,
                )
                if (type != "checkbox") break // one box per field is enough to edit it
            }
        }
        val objects = doc.pages.flatMapIndexed { i, page ->
            val frame = Frame(page)
            // a page that cannot be read this way still opens, only without its objects
            runCatching { PdfObjects.find(PageScan(page).scan(), i, frame::toVisible).map { it.obj } }.getOrDefault(emptyList())
        }
        PdfInfo(sizes, fields, objects)
    }

    private fun font(doc: PDDocument, bold: Boolean, serif: Boolean): PDFont {
        val candidates = when {
            serif && bold -> listOf("NotoSerif-Bold.ttf", "DroidSerif-Bold.ttf")
            serif -> listOf("NotoSerif-Regular.ttf", "DroidSerif-Regular.ttf")
            bold -> listOf("Roboto-Bold.ttf", "NotoSans-Bold.ttf", "DroidSans-Bold.ttf")
            else -> emptyList()
        } + listOf("Roboto-Regular.ttf", "NotoSans-Regular.ttf", "DroidSans.ttf", "NotoSerif-Regular.ttf")
        for (name in candidates) {
            val f = File("/system/fonts", name)
            if (!f.exists()) continue
            try {
                return PDType0Font.load(doc, f)
            } catch (_: Exception) {
            }
        }
        return when {
            serif -> if (bold) PDType1Font.TIMES_BOLD else PDType1Font.TIMES_ROMAN
            else -> if (bold) PDType1Font.HELVETICA_BOLD else PDType1Font.HELVETICA
        }
    }

    /** Writes the marks and form values into [out]; the input stays as it is. */
    fun save(input: File, marks: List<Mark>, values: Map<String, String>, out: File, objects: List<ObjectEdit> = emptyList()) {
        PDDocument.load(input).use { doc ->
            for ((index, list) in objects.groupBy { it.page }) {
                val frame = Frame(doc.getPage(index))
                PdfObjects.apply(doc, index, list, frame::toVisible, frame::toPdf)
            }
            val form = doc.documentCatalog.acroForm
            if (form != null && values.isNotEmpty()) {
                for ((name, v) in values) {
                    val f = form.getField(name) ?: continue
                    try {
                        when (f) {
                            is PDCheckBox -> if (v == "true") f.check() else f.unCheck()
                            is PDRadioButton -> if (v == "true") f.onValues.firstOrNull()?.let { f.value = it }
                            else -> f.setValue(v)
                        }
                    } catch (_: Exception) {
                        form.needAppearances = true
                        runCatching { f.setValue(v) }
                    }
                }
            }
            val fonts = HashMap<Pair<Boolean, Boolean>, PDFont>()
            for ((index, list) in marks.groupBy { it.page }) {
                val page = doc.getPage(index)
                val frame = Frame(page)
                PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                    for (m in list) draw(doc, cs, frame, m) { fonts.getOrPut(m.bold to m.serif) { font(doc, m.bold, m.serif) } }
                }
            }
            doc.save(out)
        }
    }

    private fun rgb(c: Int) = floatArrayOf(Color.red(c) / 255f, Color.green(c) / 255f, Color.blue(c) / 255f)

    private fun draw(doc: PDDocument, cs: PDPageContentStream, frame: Frame, m: Mark, font: () -> PDFont) {
        val (r, g, b) = rgb(m.color).let { Triple(it[0], it[1], it[2]) }
        when (m.type) {
            "highlight" -> {
                cs.saveGraphicsState()
                cs.setGraphicsStateParameters(PDExtendedGraphicsState().apply { nonStrokingAlphaConstant = 0.35f })
                cs.setNonStrokingColor(r, g, b)
                cs.transform(frame.rect(m.x, m.y, m.w, m.h))
                cs.addRect(0f, 0f, 1f, 1f)
                cs.fill()
                cs.restoreGraphicsState()
            }
            "ink" -> if (m.points.size > 1) {
                cs.saveGraphicsState()
                cs.setStrokingColor(r, g, b)
                cs.setLineWidth(m.width)
                cs.setLineCapStyle(1)
                cs.setLineJoinStyle(1)
                m.points.forEachIndexed { i, (fx, fy) ->
                    val (px, py) = frame.toPdf(fx, fy)
                    if (i == 0) cs.moveTo(px, py) else cs.lineTo(px, py)
                }
                cs.stroke()
                cs.restoreGraphicsState()
            }
            "image" -> m.image?.let { bmp ->
                val img = LosslessFactory.createFromImage(doc, bmp)
                cs.drawImage(img, frame.rect(m.x, m.y, m.w, m.h))
            }
            "text" -> {
                val f = font()
                m.text.split('\n').forEachIndexed { i, line ->
                    if (line.isEmpty()) return@forEachIndexed
                    val baseline = m.y + m.size * (0.95f + i * 1.25f) / frame.visH
                    val (ax, ay) = frame.toPdf(m.x, baseline)
                    val tm = Matrix.getTranslateInstance(ax, ay)
                    tm.concatenate(Matrix.getRotateInstance(Math.toRadians(frame.rot.toDouble()), 0f, 0f))
                    cs.beginText()
                    cs.setFont(f, m.size)
                    cs.setNonStrokingColor(r, g, b)
                    cs.setTextMatrix(tm)
                    cs.showText(if (f is PDType0Font) line else line.filter { it.code < 256 })
                    cs.endText()
                }
            }
        }
    }
}
