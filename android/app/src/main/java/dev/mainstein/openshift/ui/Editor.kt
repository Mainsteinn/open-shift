package dev.mainstein.openshift.ui

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import dev.mainstein.openshift.AppModel
import dev.mainstein.openshift.EditorModel
import dev.mainstein.openshift.Strings
import dev.mainstein.openshift.convert.Mark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private fun Int.c() = Color(this)

@Composable
internal fun ColumnScope.EditPage(m: AppModel, a: Actions) {
    val p = LocalPalette.current
    val t = Strings.get()
    val e = m.editor
    var textFor by remember { mutableStateOf<Mark?>(null) }
    var pad by remember { mutableStateOf(false) }
    Title(t.nav.getValue("edit")) {
        if (e.info != null) {
            Std(t.edOpen, "folder", !m.busy, a.pickPdf)
        }
    }
    val info = e.info
    if (info == null) {
        Column(
            Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(8.dp)).background(p.card).dashed(p.ctlLine)
                .clickable(onClick = a.pickPdf).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(Modifier.size(60.dp).clip(RoundedCornerShape(12.dp)).background(p.accent.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                Glyph("sign", p.accent, Modifier.size(28.dp))
            }
            Spacer(Modifier.height(16.dp))
            Text(if (e.loading) t.edLoading else t.edEmptyTitle, color = p.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Text(e.failure ?: t.edEmptySub, color = if (e.failure != null) p.bad else p.muted, fontSize = 14.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(20.dp))
            AccentButton(t.edOpen, !e.loading, onClick = a.pickPdf)
        }
        return
    }
    val editObject: (String) -> Unit = { key -> e.textFor(key)?.let { e.replacing = key; textFor = it } }
    Toolbar(e, onNewSig = { pad = true }, onEditText = { textFor = it }, onEditObject = { editObject(it) })
    Text(t.edHints[e.tool] ?: "", color = p.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    val renderer = e.renderer
    BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).clip(R6).background(p.base).border(1.dp, p.line, R6)) {
        val widthPx = with(LocalDensity.current) { (maxWidth - 16.dp).roundToPx() }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(info.sizes.indices.toList()) { n ->
                PageView(e, n, info.sizes[n], widthPx, renderer, onText = { textFor = it }, onEditObject = { editObject(it) }, onNeedSignature = { pad = true })
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(m.notice ?: e.name, color = p.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        AccentButton(t.edSave, !m.busy) { if (m.outDir == null) a.pickFolder() else m.saveEdited(a.openUri) }
    }
    textFor?.let { mark ->
        TextDialog(mark, onDone = { text ->
            val existing = e.marks.firstOrNull { it.id == mark.id }
            if (existing != null) {
                if (text.isBlank()) { e.selected = mark.id; e.removeSelected() }
                else if (text != existing.text) { e.snapshot(); existing.text = text; e.rev++ }
            } else if (e.replacing.isNotEmpty()) {
                // rewriting a line of the PDF: only when the text really changed
                if (text != e.objectOf(e.replacing)?.text) { mark.text = text; e.replace(e.replacing, mark) }
                if (text.isBlank()) e.marks.removeAll { it.id == mark.id }
            } else if (text.isNotBlank()) {
                mark.text = text
                e.add(mark)
            }
            e.replacing = ""
            textFor = null
        }, onCancel = { e.replacing = ""; textFor = null })
    }
    if (pad) SignaturePad(onDone = { bmp ->
        if (bmp != null) { e.addSignature(bmp); e.tool = "sign" }
        pad = false
    })
}

@Composable
private fun Toolbar(e: EditorModel, onNewSig: () -> Unit, onEditText: (Mark) -> Unit, onEditObject: (String) -> Unit) {
    val p = LocalPalette.current
    val t = Strings.get()
    val sel = e.marks.firstOrNull { it.id == e.selected }
    val obj = e.objectOf(e.selObj)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.clip(R4).border(1.dp, p.ctlLine, R4)) {
            listOf("select", "text", "highlight", "ink", "sign").forEach { k ->
                val on = e.tool == k
                Row(
                    Modifier.height(36.dp).background(if (on) p.accent else p.ctl)
                        .clickable(role = Role.Tab) {
                            e.tool = k
                            e.selected = 0
                            e.selObj = ""
                            if (k == "sign") {
                                if (e.signatures.isEmpty()) onNewSig() else if (e.signature == null) e.signature = e.signatures.last()
                            }
                        }.padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Glyph(k, if (on) p.onAccent else p.text, Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(t.edTools.getValue(k), color = if (on) p.onAccent else p.text, fontSize = 13.sp)
                }
            }
        }
        if (e.tool != "highlight") {
            EditorModel.COLORS.forEach { c ->
                val on = c == e.color
                Box(
                    Modifier.size(28.dp).clip(CircleShape).border(2.dp, if (on) p.accent else Color.Transparent, CircleShape)
                        .clickable {
                            e.color = c
                            sel?.takeIf { it.type == "text" || it.type == "ink" }?.let { e.snapshot(); it.color = c; e.rev++ }
                        },
                    contentAlignment = Alignment.Center,
                ) { Box(Modifier.size(20.dp).clip(CircleShape).background(c.c()).border(1.dp, p.ctlLine, CircleShape)) }
            }
        }
        if (e.tool == "sign") {
            e.signatures.forEach { f ->
                val bmp = remember(f) { e.signatureBitmap(f) }
                if (bmp != null) Box(
                    Modifier.height(36.dp).clip(R4).background(Color.White)
                        .border(2.dp, if (e.signature == f) p.accent else p.ctlLine, R4)
                        .clickable { e.signature = f }.padding(horizontal = 6.dp, vertical = 4.dp),
                ) { Image(bmp.asImageBitmap(), null, Modifier.height(28.dp).aspectRatio(bmp.width.toFloat() / bmp.height)) }
            }
            Std(t.edNewSig, "plus", onClick = onNewSig)
        }
        if (sel?.type == "text") Std(t.edEdit) { onEditText(sel) }
        if (sel?.type == "text" || sel?.type == "image") {
            IconBtn("down", t.smaller) { e.snapshot(); resize(sel, 0.85f); e.rev++ }
            IconBtn("up", t.bigger) { e.snapshot(); resize(sel, 1.18f); e.rev++ }
        }
        if (obj?.kind == "text") Std(t.edEdit) { onEditObject(e.selObj) }
        if (sel != null || obj != null) IconBtn("trash", t.edDelete) { e.removeSelected() }
        IconBtn("undo", t.edUndo, enabled = e.canUndo) { e.undo() }
    }
}

private fun resize(m: Mark, k: Float) {
    if (m.type == "text") m.size = (m.size * k).coerceIn(6f, 72f)
    else {
        val ratio = m.h / m.w
        m.w = (m.w * k).coerceIn(0.04f, 1f)
        m.h = m.w * ratio
    }
}

/** Rough box of a text mark, for tapping and dragging. */
private fun textBox(m: Mark, page: Pair<Float, Float>): FloatArray {
    val lines = m.text.split('\n')
    val w = (lines.maxOf { it.length } * m.size * 0.55f) / page.first
    val h = (lines.size * m.size * 1.25f) / page.second
    return floatArrayOf(m.x, m.y, w, h)
}

private fun hit(e: EditorModel, n: Int, x: Float, y: Float, size: Pair<Float, Float>): Mark? = e.marks.lastOrNull { m ->
    if (m.page != n) return@lastOrNull false
    val pad = 0.015f
    when (m.type) {
        "ink" -> m.points.any { (px, py) -> abs(px - x) < pad * 2 && abs(py - y) < pad * 2 }
        "text" -> textBox(m, size).let { b -> x in b[0] - pad..b[0] + b[2] + pad && y in b[1] - pad..b[1] + b[3] + pad }
        else -> x in m.x - pad..m.x + m.w + pad && y in m.y - pad..m.y + m.h + pad
    }
}

@Composable
private fun PageView(
    e: EditorModel,
    n: Int,
    size: Pair<Float, Float>,
    widthPx: Int,
    renderer: dev.mainstein.openshift.convert.PageRenderer?,
    onText: (Mark) -> Unit,
    onEditObject: (String) -> Unit,
    onNeedSignature: () -> Unit,
) {
    val p = LocalPalette.current
    val image by produceState<Bitmap?>(null, renderer, n, widthPx) {
        value = renderer?.let { r -> withContext(Dispatchers.IO) { runCatching { r.render(n, widthPx) }.getOrNull() } }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(size.first / size.second).background(Color.White)) {
        val wDp = maxWidth
        val hDp = maxHeight
        val density = LocalDensity.current
        val ptPx = with(density) { wDp.toPx() } / size.first
        image?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
        val marks = e.marks.filter { it.page == n }
        Canvas(
            Modifier.fillMaxSize().pointerInput(e.tool, n, e.signature) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val w = this.size.width.toFloat()
                    val h = this.size.height.toFloat()
                    fun frac(o: Offset) = (o.x / w).coerceIn(0f, 1f) to (o.y / h).coerceIn(0f, 1f)
                    val (sx, sy) = frac(down.position)
                    val tool = e.tool
                    val target = hit(e, n, sx, sy, size)
                    val objKey = if (tool == "select" && target == null) e.objectAt(n, sx, sy, 6f / w) else ""
                    if (objKey.isNotEmpty()) {
                        val obj = e.objectOf(objKey)!!
                        val again = e.selObj == objKey
                        e.selected = 0
                        e.selObj = objKey
                        var mark: Mark? = null
                        var orig: FloatArray? = null
                        while (true) {
                            val ev = awaitPointerEvent()
                            val c = ev.changes.firstOrNull() ?: break
                            if (!c.pressed) break
                            val (x, y) = frac(c.position)
                            val dx = x - sx
                            val dy = y - sy
                            if (orig == null) {
                                if (obj.kind == "drawing" || abs(dx) + abs(dy) < 0.01f) continue
                                if (obj.kind == "text") mark = e.textFor(objKey)?.also { e.replace(objKey, it) } else e.snapshot()
                                orig = mark?.let { floatArrayOf(it.x, it.y, 0f, 0f) } ?: e.removed[objKey]?.to ?: floatArrayOf(obj.x, obj.y, obj.w, obj.h)
                            }
                            c.consume()
                            val o = orig!!
                            mark?.let { it.x = o[0] + dx; it.y = o[1] + dy } ?: run {
                                e.removed[objKey] = EditorModel.Moved(floatArrayOf(o[0] + dx, o[1] + dy, o[2], o[3]))
                            }
                            e.rev++
                        }
                        if (orig == null && again && obj.kind == "text") onEditObject(objKey)
                        return@awaitEachGesture
                    }
                    e.selObj = ""
                    val drags = tool == "ink" || tool == "highlight" || (target != null && (tool == "select" || target.id == e.selected))
                    if (!drags) {
                        if (waitForUpOrCancellation() == null) return@awaitEachGesture
                        when {
                            target != null -> {
                                if (target.type == "text" && e.selected == target.id) onText(target)
                                e.selected = target.id
                            }
                            tool == "text" -> onText(Mark(e.nextId(), n, "text", sx, sy, color = e.color, size = e.size))
                            tool == "sign" -> {
                                val f = e.signature
                                val bmp = f?.let { e.signatureBitmap(it) }
                                if (bmp == null) onNeedSignature() else {
                                    val mw = 0.3f
                                    val mh = mw * size.first / (bmp.width.toFloat() / bmp.height) / size.second
                                    e.add(Mark(e.nextId(), n, "image", sx - mw / 2, sy - mh / 2, mw, mh, image = bmp))
                                    e.tool = "select"
                                }
                            }
                            else -> e.selected = 0
                        }
                        return@awaitEachGesture
                    }
                    down.consume()
                    e.snapshot()
                    val mark = when (tool) {
                        "ink" -> Mark(e.nextId(), n, "ink", 0f, 0f, color = e.color, points = listOf(sx to sy)).also { e.marks += it }
                        "highlight" -> Mark(e.nextId(), n, "highlight", sx, sy, color = EditorModel.HIGHLIGHT).also { e.marks += it }
                        else -> target!!.also { e.selected = it.id }
                    }
                    val orig = mark.copy()
                    while (true) {
                        val ev = awaitPointerEvent()
                        val c = ev.changes.firstOrNull() ?: break
                        if (!c.pressed) break
                        c.consume()
                        val (x, y) = frac(c.position)
                        when (tool) {
                            "ink" -> mark.points = mark.points + (x to y)
                            "highlight" -> { mark.x = min(sx, x); mark.y = min(sy, y); mark.w = abs(x - sx); mark.h = abs(y - sy) }
                            else -> {
                                val dx = x - sx
                                val dy = y - sy
                                mark.x = orig.x + dx
                                mark.y = orig.y + dy
                                if (mark.type == "ink") mark.points = orig.points.map { (px, py) -> px + dx to py + dy }
                            }
                        }
                        e.rev++
                    }
                    if ((tool == "ink" && mark.points.size < 2) || (tool == "highlight" && (mark.w < 0.005f || mark.h < 0.003f))) {
                        e.marks.remove(mark)
                        e.undo()
                    }
                    e.rev++
                }
            },
        ) {
            if (e.rev < 0) return@Canvas
            val W = this.size.width
            val H = this.size.height
            // the PDF's own objects: removed ones hidden with the colour around them, moved images redrawn
            for (o in e.info?.objects.orEmpty()) {
                if (o.page != n) continue
                val key = "$n:${o.id}"
                val r = e.removed[key]
                if (r != null) {
                    val pad = 2f * ptPx
                    drawRect(background(image, o).c(), Offset(o.x * W - pad, o.y * H - pad), Size(o.w * W + 2 * pad, o.h * H + 2 * pad))
                }
                val to = r?.to
                val bmp = image
                if (to != null && bmp != null) {
                    val src = android.graphics.Rect((o.x * bmp.width).toInt(), (o.y * bmp.height).toInt(), ((o.x + o.w) * bmp.width).toInt(), ((o.y + o.h) * bmp.height).toInt())
                    drawContext.canvas.nativeCanvas.drawBitmap(bmp, src, android.graphics.RectF(to[0] * W, to[1] * H, (to[0] + to[2]) * W, (to[1] + to[3]) * H), Paint(Paint.FILTER_BITMAP_FLAG))
                }
                if (key == e.selObj && (r == null || to != null)) {
                    val b = to ?: floatArrayOf(o.x, o.y, o.w, o.h)
                    drawRect(p.accent.copy(alpha = 0.08f), Offset(b[0] * W - 3, b[1] * H - 3), Size(b[2] * W + 6, b[3] * H + 6))
                    drawRect(p.accent, Offset(b[0] * W - 3, b[1] * H - 3), Size(b[2] * W + 6, b[3] * H + 6), style = Stroke(1.5f.dp.toPx()))
                }
            }
            for (m in marks) {
                when (m.type) {
                    "highlight" -> drawRect(m.color.c().copy(alpha = 0.35f), Offset(m.x * W, m.y * H), Size(m.w * W, m.h * H))
                    "ink" -> if (m.points.size > 1) {
                        val path = Path().apply {
                            m.points.forEachIndexed { i, (x, y) -> if (i == 0) moveTo(x * W, y * H) else lineTo(x * W, y * H) }
                        }
                        drawPath(path, m.color.c(), style = Stroke(m.width * ptPx, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                    "image" -> m.image?.let { bmp ->
                        drawIntoCanvasCompat(bmp, m.x * W, m.y * H, m.w * W, m.h * H)
                    }
                    "text" -> {
                        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = m.color
                            textSize = m.size * ptPx
                            typeface = Typeface.create(if (m.serif) Typeface.SERIF else Typeface.SANS_SERIF, if (m.bold) Typeface.BOLD else Typeface.NORMAL)
                        }
                        m.text.split('\n').forEachIndexed { i, line ->
                            drawContext.canvas.nativeCanvas.drawText(line, m.x * W, m.y * H + m.size * ptPx * (0.95f + i * 1.25f), paint)
                        }
                    }
                }
                if (m.id == e.selected) {
                    val b = when (m.type) {
                        "text" -> textBox(m, size)
                        "ink" -> floatArrayOf(
                            m.points.minOf { it.first }, m.points.minOf { it.second },
                            m.points.maxOf { it.first } - m.points.minOf { it.first }, m.points.maxOf { it.second } - m.points.minOf { it.second },
                        )
                        else -> floatArrayOf(m.x, m.y, m.w, m.h)
                    }
                    drawRect(p.accent, Offset(b[0] * W - 4, b[1] * H - 4), Size(b[2] * W + 8, b[3] * H + 8), style = Stroke(1.5f.dp.toPx()))
                }
            }
        }
        e.info?.fields?.filter { it.page == n }?.forEach { f ->
            key(f.name, f.x, f.y) { FieldView(e, f, wDp, hDp, ptPx) }
        }
    }
}

/** The colour just outside an object's corners on the rendered page. */
private fun background(bmp: Bitmap?, o: dev.mainstein.openshift.convert.PdfObject): Int {
    if (bmp == null) return android.graphics.Color.WHITE
    val px = listOf(o.x - 0.004f to o.y - 0.004f, o.x + o.w + 0.004f to o.y - 0.004f, o.x - 0.004f to o.y + o.h + 0.004f, o.x + o.w + 0.004f to o.y + o.h + 0.004f)
        .map { (x, y) -> bmp.getPixel((x * bmp.width).toInt().coerceIn(0, bmp.width - 1), (y * bmp.height).toInt().coerceIn(0, bmp.height - 1)) }
    return px.groupingBy { it }.eachCount().maxBy { it.value }.key
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawIntoCanvasCompat(bmp: Bitmap, x: Float, y: Float, w: Float, h: Float) {
    drawContext.canvas.nativeCanvas.drawBitmap(bmp, null, android.graphics.RectF(x, y, x + w, y + h), Paint(Paint.FILTER_BITMAP_FLAG))
}

@Composable
private fun FieldView(e: EditorModel, f: dev.mainstein.openshift.convert.FormField, w: Dp, h: Dp, ptPx: Float) {
    val mod = Modifier.offset(w * f.x, h * f.y).size(w * f.w, h * f.h)
    val value = e.values[f.name] ?: f.value
    val blue = Color(0xFF005FB8)
    val box = mod.border(1.dp, blue.copy(alpha = 0.6f)).background(blue.copy(alpha = 0.07f))
    val fontSize = with(LocalDensity.current) { (min(10f * ptPx, (h * f.h).toPx() * 0.7f)).toSp() }
    when (f.type) {
        "checkbox" -> Box(
            box.clickable { e.setValue(f.name, (value != "true").toString()) },
            contentAlignment = Alignment.Center,
        ) { if (value == "true") Glyph("check", blue, Modifier.fillMaxSize().padding(1.dp)) }
        "choice" -> {
            var open by remember { mutableStateOf(false) }
            Box(box.clickable { open = true }.padding(horizontal = 3.dp), contentAlignment = Alignment.CenterStart) {
                Text(value, color = Color(0xFF1B1B1B), fontSize = fontSize, maxLines = 1)
                DropdownMenu(open, { open = false }) {
                    f.options.forEach { o -> DropdownMenuItem({ Text(o) }, { e.setValue(f.name, o); open = false }) }
                }
            }
        }
        else -> {
            var text by remember(value) { mutableStateOf(value) }
            BasicTextField(
                text, { text = it; e.setValue(f.name, it) },
                box.padding(horizontal = 3.dp),
                singleLine = true,
                textStyle = TextStyle(color = Color(0xFF1B1B1B), fontSize = fontSize),
            )
        }
    }
}

@Composable
private fun TextDialog(mark: Mark, onDone: (String) -> Unit, onCancel: () -> Unit) {
    val t = Strings.get()
    var text by remember { mutableStateOf(mark.text) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(t.edText) },
        text = { OutlinedTextField(text, { text = it }, minLines = 2, modifier = Modifier.fillMaxWidth()) },
        confirmButton = { TextButton({ onDone(text) }) { Text(t.ok) } },
        dismissButton = { TextButton(onCancel) { Text(t.cancel) } },
    )
}

/** Draw or type a signature; returns it cropped to the ink, on a transparent background. */
@Composable
private fun SignaturePad(onDone: (Bitmap?) -> Unit) {
    val p = LocalPalette.current
    val t = Strings.get()
    var mode by remember { mutableStateOf("draw") }
    var typed by remember { mutableStateOf("") }
    val strokes = remember { mutableStateListOf<List<Offset>>() }
    var current by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var padSize by remember { mutableStateOf(Size(1f, 1f)) }
    val cursive = remember { Typeface.create("cursive", Typeface.NORMAL) }
    Dialog(onDismissRequest = { onDone(null) }) {
        Column(Modifier.clip(RoundedCornerShape(8.dp)).background(p.layer).border(1.dp, p.line, RoundedCornerShape(8.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(t.edNewSig, color = p.text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Row(Modifier.clip(R4).border(1.dp, p.ctlLine, R4)) {
                listOf("draw" to t.edDraw, "type" to t.edType).forEach { (k, label) ->
                    Text(
                        label, color = if (mode == k) p.onAccent else p.text, fontSize = 14.sp,
                        modifier = Modifier.background(if (mode == k) p.accent else p.ctl).clickable { mode = k }.padding(horizontal = 16.dp, vertical = 7.dp),
                    )
                }
            }
            Canvas(
                Modifier.fillMaxWidth().aspectRatio(2.8f).clip(R6).background(Color.White).border(1.dp, p.ctlLine, R6)
                    .pointerInput(mode) {
                        if (mode != "draw") return@pointerInput
                        awaitEachGesture {
                            val d = awaitFirstDown()
                            d.consume()
                            current = listOf(d.position)
                            while (true) {
                                val c = awaitPointerEvent().changes.firstOrNull() ?: break
                                if (!c.pressed) break
                                c.consume()
                                current = current + c.position
                            }
                            if (current.size > 1) strokes += current
                            current = emptyList()
                        }
                    },
            ) {
                padSize = size
                if (mode == "draw") {
                    (strokes + listOf(current)).filter { it.size > 1 }.forEach { s ->
                        val path = Path().apply { s.forEachIndexed { i, o -> if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) } }
                        drawPath(path, Color(0xFF1B1B1B), style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                } else if (typed.isNotBlank()) {
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(27, 27, 27); typeface = cursive; textSize = size.height * 0.5f }
                    while (paint.measureText(typed) > size.width * 0.92f && paint.textSize > 12f) paint.textSize *= 0.92f
                    drawContext.canvas.nativeCanvas.drawText(typed, size.width * 0.04f, size.height * 0.62f, paint)
                }
            }
            if (mode == "type") OutlinedTextField(typed, { typed = it }, singleLine = true, placeholder = { Text(t.edTypeHint) }, modifier = Modifier.fillMaxWidth())
            Text(t.edSigHint, color = p.muted, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Std(t.clear) { strokes.clear(); typed = "" }
                Spacer(Modifier.weight(1f))
                Std(t.cancel) { onDone(null) }
                AccentButton(t.edUseSig, strokes.isNotEmpty() || (mode == "type" && typed.isNotBlank())) {
                    onDone(renderSignature(mode, strokes, typed, padSize, cursive))
                }
            }
        }
    }
}

private fun renderSignature(mode: String, strokes: List<List<Offset>>, typed: String, size: Size, face: Typeface): Bitmap? {
    val w = size.width.toInt().coerceAtLeast(10)
    val h = size.height.toInt().coerceAtLeast(10)
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    val ink = android.graphics.Color.rgb(27, 27, 27)
    if (mode == "draw") {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink; style = Paint.Style.STROKE; strokeWidth = h / 40f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        for (s in strokes) {
            val path = android.graphics.Path()
            s.forEachIndexed { i, o -> if (i == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y) }
            c.drawPath(path, paint)
        }
    } else {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; typeface = face; textSize = h * 0.5f }
        while (paint.measureText(typed) > w * 0.92f && paint.textSize > 12f) paint.textSize *= 0.92f
        c.drawText(typed, w * 0.04f, h * 0.62f, paint)
    }
    // crop to the ink
    var x0 = w; var y0 = h; var x1 = -1; var y1 = -1
    val px = IntArray(w * h)
    bmp.getPixels(px, 0, w, 0, 0, w, h)
    for (y in 0 until h) for (x in 0 until w) if ((px[y * w + x] ushr 24) > 8) {
        x0 = min(x0, x); x1 = max(x1, x); y0 = min(y0, y); y1 = max(y1, y)
    }
    if (x1 < 0) return null
    val pad = 6
    x0 = max(0, x0 - pad); y0 = max(0, y0 - pad); x1 = min(w - 1, x1 + pad); y1 = min(h - 1, y1 + pad)
    return Bitmap.createBitmap(bmp, x0, y0, x1 - x0 + 1, y1 - y0 + 1)
}
