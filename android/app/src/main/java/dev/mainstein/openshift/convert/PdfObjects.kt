package dev.mainstein.openshift.convert

import android.graphics.Path
import android.graphics.PointF
import com.tom_roush.pdfbox.contentstream.PDFGraphicsStreamEngine
import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSFloat
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdfparser.PDFStreamParser
import com.tom_roush.pdfbox.pdfwriter.ContentStreamWriter
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDStream
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImage
import com.tom_roush.pdfbox.util.Matrix
import com.tom_roush.pdfbox.util.Vector
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Something the PDF already holds: a line of text, an image or a vector drawing.
 * Positions are fractions of the visible page, top-left origin. [baseline] is where the text sits.
 */
class PdfObject(
    val id: String,
    val page: Int,
    val kind: String, // text, image, drawing
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
    val text: String = "",
    val size: Float = 12f,
    val color: Int = android.graphics.Color.BLACK,
    val bold: Boolean = false,
    val serif: Boolean = false,
    val baseline: Float = 0f,
) {
    fun contains(fx: Float, fy: Float, tol: Float) = fx in x - tol..x + w + tol && fy in y - tol..y + h + tol
}

/** What to do with an object on save: remove it, or (images) move it to a new visible box. */
class ObjectEdit(val page: Int, val id: String, val to: FloatArray? = null)

/**
 * Finds the objects of a page by running its content stream, noting which top-level operator drew what.
 * Removing an object rewrites only its own operators, so everything else stays exactly as it was.
 */
internal class PageScan(page: PDPage) : PDFGraphicsStreamEngine(page) {
    private class Box(var x0: Float = Float.MAX_VALUE, var y0: Float = Float.MAX_VALUE, var x1: Float = -Float.MAX_VALUE, var y1: Float = -Float.MAX_VALUE) {
        fun add(x: Float, y: Float) {
            x0 = min(x0, x); y0 = min(y0, y); x1 = max(x1, x); y1 = max(y1, y)
        }
        val empty get() = x0 > x1
    }

    class Run(val op: Int) {
        var x0 = Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y1 = -Float.MAX_VALUE
        val text = StringBuilder()
        var size = 0f
        var color = android.graphics.Color.BLACK
        var font: PDFont? = null
        var originX = 0f; var originY = 0f
        var dirX = 1f; var dirY = 0f
        var endX = 0f; var endY = 0f
    }

    /** Advance of a text-showing operator, to put an empty one in its place. */
    class Advance(val name: String, val operands: List<COSBase>, val units: Float)

    class Shape(val kind: String, val ops: IntArray, val x0: Float, val y0: Float, val x1: Float, val y1: Float, val ctm: Matrix? = null)

    val runs = mutableListOf<Run>()
    val shapes = mutableListOf<Shape>()
    val advances = HashMap<Int, Advance>()
    var operators = 0
        private set

    private var depth = 0
    private var op = -1
    private var inForm = false
    private var formBox = Box()
    private var path = Box()
    private var pathStart = -1
    private var current = PointF()
    private var run: Run? = null

    fun scan(): PageScan {
        processPage(page)
        return this
    }

    override fun processOperator(operator: Operator, operands: MutableList<COSBase>) {
        if (depth > 0) {
            depth++
            try { super.processOperator(operator, operands) } finally { depth-- }
            return
        }
        op = operators++
        val name = operator.name
        val shows = name == "Tj" || name == "TJ" || name == "'" || name == "\""
        val before = if (shows) textMatrix?.clone() else null
        if (shows) run = null
        depth = 1
        try {
            super.processOperator(operator, operands)
        } finally {
            depth = 0
        }
        if (shows) {
            val ts = graphicsState.textState
            val start = if (name == "Tj" || name == "TJ") before else textLineMatrix
            val after = textMatrix
            if (start != null && after != null) {
                val font = ts.font
                val vertical = font?.isVertical == true
                val ax = if (vertical) start.getValue(1, 0) else start.getValue(0, 0)
                val ay = if (vertical) start.getValue(1, 1) else start.getValue(0, 1)
                val dx = after.translateX - start.translateX
                val dy = after.translateY - start.translateY
                val t = (dx * ax + dy * ay) / max(ax * ax + ay * ay, 1e-9f)
                val scale = ts.fontSize * (if (vertical) 1f else ts.horizontalScaling / 100f)
                advances[op] = Advance(name, operands.toList(), if (scale != 0f) -t * 1000f / scale else 0f)
            }
        }
        if (inForm) {
            if (!formBox.empty) shapes += Shape("form", intArrayOf(op), formBox.x0, formBox.y0, formBox.x1, formBox.y1)
            inForm = false
        }
    }

    override fun showForm(form: PDFormXObject) {
        if (depth == 1) {
            inForm = true
            formBox = Box()
        }
        super.showForm(form)
    }

    private fun mark(x: Float, y: Float) {
        if (inForm) formBox.add(x, y) else if (depth == 1) {
            if (path.empty) pathStart = op
            path.add(x, y)
        }
    }

    override fun showGlyph(trm: Matrix, font: PDFont, code: Int, displacement: Vector) {
        if (inForm) {
            val p = trm.transformPoint(0f, 0f)
            formBox.add(p.x, p.y)
            return
        }
        if (depth != 1) return
        val r = run ?: Run(op).also { run = it; runs += it }
        val adv = if (font.isVertical) 0f else displacement.x
        for ((gx, gy) in listOf(0f to -0.22f, adv to -0.22f, adv to 0.78f, 0f to 0.78f)) {
            val p = trm.transformPoint(gx, gy)
            r.x0 = min(r.x0, p.x); r.y0 = min(r.y0, p.y); r.x1 = max(r.x1, p.x); r.y1 = max(r.y1, p.y)
        }
        val o = trm.transformPoint(0f, 0f)
        val e = trm.transformPoint(adv, 0f)
        if (r.text.isEmpty()) {
            r.originX = o.x; r.originY = o.y
            r.size = hypot(trm.getValue(1, 0), trm.getValue(1, 1))
            r.font = font
            r.color = runCatching { graphicsState.nonStrokingColor.toRGB() or 0xFF000000.toInt() }.getOrDefault(android.graphics.Color.BLACK)
            val len = hypot(e.x - o.x, e.y - o.y)
            if (len > 0) { r.dirX = (e.x - o.x) / len; r.dirY = (e.y - o.y) / len }
        }
        r.endX = e.x; r.endY = e.y
        r.text.append(runCatching { font.toUnicode(code) }.getOrNull() ?: "")
    }

    override fun drawImage(pdImage: PDImage) {
        val ctm = graphicsState.currentTransformationMatrix
        val b = Box()
        for ((ux, uy) in listOf(0f to 0f, 1f to 0f, 1f to 1f, 0f to 1f)) ctm.transformPoint(ux, uy).let { b.add(it.x, it.y) }
        if (inForm) { formBox.add(b.x0, b.y0); formBox.add(b.x1, b.y1); return }
        if (depth == 1) shapes += Shape("image", intArrayOf(op), b.x0, b.y0, b.x1, b.y1, ctm.clone())
    }

    override fun appendRectangle(p0: PointF, p1: PointF, p2: PointF, p3: PointF) {
        for (p in listOf(p0, p1, p2, p3)) mark(p.x, p.y)
        current = p0
    }
    override fun clip(windingRule: Path.FillType) {}
    override fun moveTo(x: Float, y: Float) { mark(x, y); current = PointF(x, y) }
    override fun lineTo(x: Float, y: Float) { mark(x, y); current = PointF(x, y) }
    override fun curveTo(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) {
        mark(x1, y1); mark(x2, y2); mark(x3, y3); current = PointF(x3, y3)
    }
    override fun getCurrentPoint(): PointF = current
    override fun closePath() {}
    override fun endPath() { if (!inForm && depth == 1) path = Box() }
    private fun paint() {
        if (inForm || depth != 1) return
        if (!path.empty && pathStart >= 0) shapes += Shape("drawing", intArrayOf(op), path.x0, path.y0, path.x1, path.y1)
        path = Box()
    }
    override fun strokePath() = paint()
    override fun fillPath(windingRule: Path.FillType) = paint()
    override fun fillAndStrokePath(windingRule: Path.FillType) = paint()
    override fun shadingFill(shadingName: COSName) {}
}

internal object PdfObjects {
    private val SERIF = Regex("times|serif|roman|georgia|garamond|cambria|book|minion|palatino", RegexOption.IGNORE_CASE)
    private val KEEP = Any()

    /** An object with the top-level operators that draw it. */
    class Found(val obj: PdfObject, val ops: IntArray, val shape: PageScan.Shape? = null)

    /** The objects of one page, in a fixed order so that their ids are the same on every scan. */
    fun find(scan: PageScan, index: Int, toVisible: (Float, Float) -> Pair<Float, Float>): List<Found> {
        val out = mutableListOf<Found>()
        fun box(x0: Float, y0: Float, x1: Float, y1: Float): FloatArray {
            val (ax, ay) = toVisible(x0, y0)
            val (bx, by) = toVisible(x1, y1)
            return floatArrayOf(min(ax, bx), min(ay, by), abs(bx - ax), abs(by - ay))
        }
        // text: runs that follow on along the same baseline make one line
        val lines = mutableListOf<MutableList<PageScan.Run>>()
        for (r in scan.runs) {
            val p = lines.lastOrNull()?.last()
            val same = p != null && abs(r.dirX - p.dirX) < 0.01f && abs(r.dirY - p.dirY) < 0.01f &&
                // distance across the line, and the gap along it
                abs((r.originX - p.originX) * -p.dirY + (r.originY - p.originY) * p.dirX) < 0.35f * max(p.size, 1f) &&
                ((r.originX - p.endX) * p.dirX + (r.originY - p.endY) * p.dirY).let { it > -0.5f * p.size && it < 2.5f * p.size }
            if (same) lines.last() += r else lines += mutableListOf(r)
        }
        var t = 0
        for (line in lines) {
            val text = StringBuilder()
            var prev: PageScan.Run? = null
            for (r in line) {
                val p = prev
                if (p != null && (r.originX - p.endX) * p.dirX + (r.originY - p.endY) * p.dirY > 0.2f * p.size &&
                    !text.endsWith(" ") && !r.text.startsWith(" ")) text.append(' ')
                text.append(r.text)
                prev = r
            }
            val s = text.toString().trim()
            if (s.isEmpty()) continue
            val first = line.first()
            val b = box(line.minOf { it.x0 }, line.minOf { it.y0 }, line.maxOf { it.x1 }, line.maxOf { it.y1 })
            val name = first.font?.name.orEmpty()
            val d = runCatching { first.font?.fontDescriptor }.getOrNull()
            out += Found(
                PdfObject(
                    "t${t++}", index, "text", b[0], b[1], b[2], b[3], s, (first.size * 10).toInt() / 10f, first.color,
                    bold = name.contains("bold", true) || name.contains("black", true) || (d?.fontWeight ?: 0f) >= 600f || d?.isForceBold == true,
                    serif = SERIF.containsMatchIn(name),
                    baseline = toVisible(first.originX, first.originY).second,
                ),
                line.map { it.op }.toIntArray(),
            )
        }
        var i = 0
        var g = 0
        for (s in scan.shapes) {
            val b = box(s.x0, s.y0, s.x1, s.y1)
            if (s.kind == "image") {
                out += Found(PdfObject("i${i++}", index, "image", b[0], b[1], b[2], b[3]), s.ops, s)
                continue
            }
            if (b[2] * b[3] > 0.9f) continue // page backgrounds and whole-page forms
            if (b[2] < 0.002f && b[3] < 0.002f) continue // specks
            if (g >= 600) continue // a map or a chart: too many pieces to pick from
            out += Found(PdfObject("d${g++}", index, "drawing", b[0], b[1], b[2], b[3]), s.ops, s)
        }
        return out
    }

    /** Rewrites the page's content stream: removed objects lose their operators, moved images get a new place. */
    fun apply(
        doc: PDDocument, index: Int, edits: List<ObjectEdit>,
        toVisible: (Float, Float) -> Pair<Float, Float>, toPdf: (Float, Float) -> Pair<Float, Float>,
    ) {
        if (edits.isEmpty()) return
        val page = doc.getPage(index)
        val scan = PageScan(page).scan()
        val byId = find(scan, index, toVisible).associateBy { it.obj.id }
        val replace = HashMap<Int, List<Any>>()
        for (e in edits) {
            val f = byId[e.id] ?: continue
            when (f.obj.kind) {
                "text" -> for (op in f.ops) {
                    // an empty show of the same width, so the text after it stays where it was
                    val a = scan.advances[op] ?: continue
                    val gap = COSArray().apply { add(COSFloat(a.units)) }
                    val tj = Operator.getOperator("TJ")
                    replace[op] = when (a.name) {
                        "'" -> listOf(Operator.getOperator("T*"), gap, tj)
                        "\"" -> listOf(a.operands[0], Operator.getOperator("Tw"), a.operands[1], Operator.getOperator("Tc"),
                            Operator.getOperator("T*"), gap, tj)
                        else -> listOf(gap, tj)
                    }
                }
                "image" -> {
                    val s = f.shape ?: continue
                    val to = e.to
                    replace[f.ops[0]] = if (to == null) emptyList() else {
                        // from the old box to the new one in user space, put before the image's own matrix
                        val (ax, ay) = toPdf(to[0], to[1])
                        val (bx, by) = toPdf(to[0] + to[2], to[1] + to[3])
                        val t = Matrix.getTranslateInstance(-s.x0, -s.y0)
                            .multiply(Matrix.getScaleInstance(abs(bx - ax) / max(s.x1 - s.x0, 1e-3f), abs(by - ay) / max(s.y1 - s.y0, 1e-3f)))
                            .multiply(Matrix.getTranslateInstance(min(ax, bx), min(ay, by)))
                        val ctm = s.ctm ?: Matrix()
                        val m = ctm.multiply(t).multiply(invert(ctm))
                        listOf<Any>(Operator.getOperator("q")) + m.toCos() + listOf<Any>(Operator.getOperator("cm"), KEEP, Operator.getOperator("Q"))
                    }
                }
                "drawing" -> replace[f.ops[0]] = if (f.shape?.kind == "form") emptyList() else listOf(Operator.getOperator("n"))
            }
        }
        if (replace.isEmpty()) return
        val parser = PDFStreamParser(page)
        val tokens = mutableListOf<Any>()
        val pending = mutableListOf<Any>()
        var n = 0
        while (true) {
            val tok = parser.parseNextToken() ?: break
            if (tok !is Operator) {
                pending.add(tok)
                continue
            }
            val r = replace[n++]
            when {
                r == null -> { tokens.addAll(pending); tokens.add(tok) }
                r.any { it === KEEP } -> for (x in r) if (x === KEEP) { tokens.addAll(pending); tokens.add(tok) } else tokens.add(x)
                else -> tokens.addAll(r)
            }
            pending.clear()
        }
        tokens.addAll(pending)
        val stream = PDStream(doc)
        stream.createOutputStream(COSName.FLATE_DECODE).use { ContentStreamWriter(it).writeTokens(tokens) }
        page.setContents(stream)
    }

    private fun Matrix.toCos(): List<COSBase> =
        listOf(getValue(0, 0), getValue(0, 1), getValue(1, 0), getValue(1, 1), getValue(2, 0), getValue(2, 1)).map { COSFloat(it) }

    private fun invert(m: Matrix): Matrix {
        val a = m.getValue(0, 0); val b = m.getValue(0, 1); val c = m.getValue(1, 0); val d = m.getValue(1, 1)
        val e = m.getValue(2, 0); val f = m.getValue(2, 1)
        val det = a * d - b * c
        if (abs(det) < 1e-12f) return Matrix()
        val ia = d / det; val ib = -b / det; val ic = -c / det; val id = a / det
        return Matrix(ia, ib, ic, id, -(e * ia + f * ic), -(e * ib + f * id))
    }
}
