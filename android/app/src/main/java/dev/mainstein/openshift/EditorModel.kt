package dev.mainstein.openshift

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.mainstein.openshift.convert.Converter
import dev.mainstein.openshift.convert.Mark
import dev.mainstein.openshift.convert.ObjectEdit
import dev.mainstein.openshift.convert.PdfObject
import dev.mainstein.openshift.convert.PageRenderer
import dev.mainstein.openshift.convert.PdfEdit
import dev.mainstein.openshift.convert.PdfInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** State of the PDF editor: the open file, what was written on it and the saved signatures. */
class EditorModel(private val ctx: Context) {
    var name by mutableStateOf("")
    var info by mutableStateOf<PdfInfo?>(null)
        private set
    var renderer: PageRenderer? = null
        private set
    var loading by mutableStateOf(false)
    var failure by mutableStateOf<String?>(null)
    var tool by mutableStateOf("select")
    var color by mutableIntStateOf(COLORS[1])
    var size by mutableFloatStateOf(12f)
    var selected by mutableLongStateOf(0L)
    /** Bumped after a mark changes in place, so the pages redraw. */
    var rev by mutableIntStateOf(0)
    var dirty by mutableStateOf(false)
    val marks = mutableStateListOf<Mark>()
    val values = mutableStateMapOf<String, String>()
    /** The PDF's own objects ("page:id") that are removed, or moved to a new box (images). */
    val removed = mutableStateMapOf<String, Moved>()
    /** The selected object of the PDF, as "page:id". */
    var selObj by mutableStateOf("")
    /** The object a text being written replaces, until the text is confirmed. */
    var replacing = ""
    private val undo = ArrayDeque<Triple<List<Mark>, Map<String, String>, Map<String, Moved>>>()
    var canUndo by mutableStateOf(false)
        private set
    private var seq = 0L
    private var file: File? = null

    private val sigDir = File(ctx.filesDir, "signatures").apply { mkdirs() }
    val signatures = mutableStateListOf<File>().apply { addAll(sigDir.listFiles().orEmpty().sortedBy { it.lastModified() }) }
    var signature by mutableStateOf<File?>(null)

    suspend fun open(uri: Uri, displayName: String) {
        loading = true
        failure = null
        try {
            withContext(Dispatchers.IO) {
                close()
                val dir = File(ctx.cacheDir, "edit").apply { deleteRecursively(); mkdirs() }
                val f = File(dir, "in.pdf")
                ctx.contentResolver.openInputStream(uri)?.use { i -> f.outputStream().use { i.copyTo(it) } }
                    ?: error("Cannot read the file")
                val i = PdfEdit.info(f)
                file = f
                renderer = PageRenderer(f)
                withContext(Dispatchers.Main) {
                    info = i
                    name = displayName
                    marks.clear()
                    values.clear()
                    removed.clear()
                    selObj = ""
                    i.fields.forEach { values[it.name] = it.value }
                    undo.clear()
                    canUndo = false
                    dirty = false
                    selected = 0
                }
            }
        } catch (e: Exception) {
            failure = e.message ?: e.javaClass.simpleName
            info = null
        } finally {
            loading = false
        }
    }

    fun close() {
        renderer?.close()
        renderer = null
    }

    fun snapshot() {
        undo.addLast(Triple(marks.map { it.copy() }, values.toMap(), removed.toMap()))
        if (undo.size > 100) undo.removeFirst()
        canUndo = true
        dirty = true
    }

    fun undo() {
        val (m, v, r) = undo.removeLastOrNull() ?: return
        marks.clear()
        marks.addAll(m)
        values.clear()
        values.putAll(v)
        removed.clear()
        removed.putAll(r)
        selected = 0
        selObj = ""
        canUndo = undo.isNotEmpty()
        rev++
    }

    fun nextId() = ++seq

    fun add(m: Mark) {
        snapshot()
        marks += m
        selected = m.id
    }

    fun removeSelected() {
        if (selObj.isNotEmpty()) {
            snapshot()
            removed[selObj] = Moved(null)
            selObj = ""
            return
        }
        if (selected == 0L) return
        snapshot()
        marks.removeAll { it.id == selected }
        selected = 0
    }

    fun objectOf(key: String): PdfObject? {
        val page = key.substringBefore(':').toIntOrNull() ?: return null
        val id = key.substringAfter(':')
        return info?.objects?.firstOrNull { it.page == page && it.id == id }
    }

    /** The PDF's own object under a point: text first, then the smallest image or drawing. */
    fun objectAt(page: Int, x: Float, y: Float, tol: Float): String {
        var best = ""
        var score = Float.MAX_VALUE
        for (o in info?.objects.orEmpty()) {
            if (o.page != page) continue
            val key = "$page:${o.id}"
            val r = removed[key]
            if (r != null && r.to == null) continue
            val b = r?.to ?: floatArrayOf(o.x, o.y, o.w, o.h)
            if (x < b[0] - tol || x > b[0] + b[2] + tol || y < b[1] - tol || y > b[1] + b[3] + tol) continue
            val sc = (if (o.kind == "text") 0f else 1f) + b[2] * b[3]
            if (sc < score) { best = key; score = sc }
        }
        return best
    }

    /** A text mark that looks like the object's line, to rewrite or move it. Not added yet. */
    fun textFor(key: String): Mark? {
        val o = objectOf(key)?.takeIf { it.kind == "text" } ?: return null
        val h = info?.sizes?.getOrNull(o.page)?.second ?: return null
        val top = if (o.baseline > 0f) o.baseline - o.size * 0.95f / h else o.y
        return Mark(nextId(), o.page, "text", o.x, top, color = o.color, text = o.text, size = o.size, bold = o.bold, serif = o.serif)
    }

    /** Puts [mark] in place of the object [key]. */
    fun replace(key: String, mark: Mark) {
        snapshot()
        removed[key] = Moved(null)
        marks += mark
        selected = mark.id
        selObj = ""
    }

    fun setValue(field: String, value: String) {
        if (values[field] == value) return
        snapshot()
        values[field] = value
    }

    fun signatureBitmap(f: File): Bitmap? = BitmapFactory.decodeFile(f.path)

    fun addSignature(bmp: Bitmap) {
        val f = File(sigDir, "sig-${System.currentTimeMillis()}.png")
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        signatures += f
        while (signatures.size > 6) signatures.removeAt(0).delete()
        signature = f
    }

    fun deleteSignature(f: File) {
        signatures.remove(f)
        f.delete()
        if (signature == f) signature = null
    }

    /** Writes a copy with everything applied into the output folder. */
    suspend fun save(outDir: Uri, suffix: String): Uri = withContext(Dispatchers.IO) {
        val src = file ?: error("No PDF is open")
        val i = info ?: error("No PDF is open")
        val changed = values.filter { (k, v) -> i.fields.firstOrNull { it.name == k }?.value != v }
        val base = name.substringBeforeLast('.').ifBlank { "document" }
        val out = File(src.parentFile, "$base ($suffix).pdf")
        try {
            val edits = removed.map { (k, v) -> ObjectEdit(k.substringBefore(':').toInt(), k.substringAfter(':'), v.to) }
            PdfEdit.save(src, marks.toList(), changed, out, edits)
            val uri = Converter.save(ctx, out, outDir)
            withContext(Dispatchers.Main) { dirty = false }
            uri
        } finally {
            out.delete()
        }
    }

    /** Where a removed object went: nowhere, or a new box for a moved image. */
    class Moved(val to: FloatArray?)

    companion object {
        val COLORS = listOf(Color.rgb(27, 27, 27), Color.rgb(0, 95, 184), Color.rgb(196, 43, 28), Color.rgb(15, 123, 15), Color.rgb(255, 212, 0))
        val HIGHLIGHT = Color.rgb(255, 235, 59)
    }
}
