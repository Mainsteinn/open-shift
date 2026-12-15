package dev.mainstein.openshift.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mainstein.openshift.AppModel
import dev.mainstein.openshift.Item
import dev.mainstein.openshift.Status
import dev.mainstein.openshift.Strings
import dev.mainstein.openshift.convert.Formats

class Actions(
    val pickFiles: () -> Unit,
    val pickFolder: () -> Unit,
    val open: (Item) -> Unit,
    val share: (Item) -> Unit,
    val openUri: (android.net.Uri) -> Unit,
)

@Composable
fun MainScreen(m: AppModel, a: Actions) {
    val p = LocalPalette.current
    Box(
        Modifier.fillMaxSize().background(p.bg).drawBehind {
            drawCircle(Brush.radialGradient(listOf(Accent.copy(alpha = p.glow), Color.Transparent), Offset(0f, 0f), size.width * 0.8f), size.width * 0.8f, Offset(0f, 0f))
            drawCircle(Brush.radialGradient(listOf(Accent2.copy(alpha = p.glow * 0.8f), Color.Transparent), Offset(size.width, size.height), size.width * 0.8f), size.width * 0.8f, Offset(size.width, size.height))
        },
    ) {
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 18.dp)) {
            Header(m)
            if (m.items.isEmpty()) Empty(a) else Work(m, a)
        }
        if (m.items.isNotEmpty()) Dock(m, a, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun Header(m: AppModel) {
    val p = LocalPalette.current
    val t = Strings.get()
    Row(Modifier.fillMaxWidth().height(60.dp), verticalAlignment = Alignment.CenterVertically) {
        Logo(30.dp, p)
        Spacer(Modifier.width(10.dp))
        Text("Open Shift", color = p.text, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.3).sp)
        Spacer(Modifier.weight(1f))
        Box(Modifier.size(7.dp).clip(CircleShape).background(Accent2))
        Spacer(Modifier.width(6.dp))
        Text(t.offline, color = p.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(10.dp))
        val label = when (m.theme) { "light" -> "☀"; "dark" -> "☾"; else -> "◐" }
        Box(
            Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, p.line, RoundedCornerShape(12.dp))
                .background(p.glass).clickable { m.cycleTheme() }.semantics { contentDescription = t.theme },
            contentAlignment = Alignment.Center,
        ) { Text(label, color = p.muted, fontSize = 16.sp) }
    }
}

@Composable
private fun Empty(a: Actions) {
    val p = LocalPalette.current
    val t = Strings.get()
    Column(
        Modifier.fillMaxSize().padding(bottom = 24.dp).navigationBarsPadding().clip(RoundedCornerShape(26.dp))
            .dashed(p.dash, 26f).background(p.glass).clickable(onClick = a.pickFiles).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.size(76.dp).clip(RoundedCornerShape(24.dp)).background(Brush.linearGradient(listOf(Color(0xFF7C6CFF), Accent2))),
            contentAlignment = Alignment.Center,
        ) { Text("↑", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold) }
        Spacer(Modifier.height(20.dp))
        Text(t.dropTitle, color = p.text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.height(6.dp))
        Text(t.dropSub, color = p.muted, fontSize = 14.sp, style = TextStyle(textAlign = androidx.compose.ui.text.style.TextAlign.Center))
        Spacer(Modifier.height(22.dp))
        PrimaryButton(t.choose, true, a.pickFiles)
        Spacer(Modifier.height(24.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("PDF ⇄ DOCX", "HEIC → JPG", "MOV → MP4").forEach { Chip(it) }
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("XLSX → PDF", "MP4 → M4A", "ZIP → 7Z").forEach { Chip(it) }
        }
    }
}

@Composable
private fun Chip(text: String) {
    val p = LocalPalette.current
    Text(
        text, color = p.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(CircleShape).background(p.card).border(1.dp, p.line, CircleShape).padding(horizontal = 11.dp, vertical = 5.dp),
    )
}

private fun Modifier.dashed(color: Color, radius: Float) = drawBehind {
    drawRoundRect(
        color, style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius * density),
    )
}

@Composable
private fun Work(m: AppModel, a: Actions) {
    val p = LocalPalette.current
    val t = Strings.get()
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).dashed(p.dash, 18f).background(p.glass)
                .clickable(enabled = !m.busy, onClick = a.pickFiles).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(Brush.linearGradient(listOf(Color(0xFF7C6CFF), Accent2))),
                contentAlignment = Alignment.Center,
            ) { Text("+", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(t.addMore, color = p.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Text(t.addKinds, color = p.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        val counts = m.items.groupingBy { it.kind }.eachCount()
        val tabs = listOf("all") + listOf("document", "pdf", "sheet", "slides", "image", "video", "audio", "text", "archive").filter { it in counts }
        Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (tabs.size > 2) items(tabs) { f ->
                    val on = f == m.filter
                    Row(
                        Modifier.clip(CircleShape).background(if (on) p.chipOnBg else Color.Transparent)
                            .border(1.dp, if (on) Color.Transparent else p.line, CircleShape)
                            .clickable { m.filter = f }.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(t.kinds[f] ?: f, color = if (on) p.chipOnFg else p.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.width(5.dp))
                        Text("${if (f == "all") m.items.size else counts[f]}", color = (if (on) p.chipOnFg else p.muted).copy(alpha = 0.7f), fontSize = 11.sp)
                    }
                }
            }
            AllMenu(m)
        }
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f),
            verticalArrangement = Arrangement.spacedBy(9.dp),
            contentPadding = PaddingValues(bottom = 120.dp),
        ) {
            items(m.visible(), key = { it.id }) { Card(it, m, a) }
        }
    }
}

@Composable
private fun AllMenu(m: AppModel) {
    val p = LocalPalette.current
    val t = Strings.get()
    val pending = m.visible().filter { it.status != Status.Done }
    val common = pending.firstOrNull()?.targets?.filter { tg -> pending.all { tg in it.targets } } ?: emptyList()
    var open by remember { mutableStateOf(false) }
    if (common.isEmpty() || m.busy) return
    Box {
        Text(
            "${t.convertAll} ▾", color = p.text, fontSize = 12.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clip(RoundedCornerShape(11.dp)).border(1.dp, p.line, RoundedCornerShape(11.dp)).background(p.card)
                .clickable { open = true }.padding(horizontal = 11.dp, vertical = 8.dp),
        )
        DropdownMenu(open, { open = false }) {
            common.forEach { tg -> DropdownMenuItem({ Text(tg.uppercase()) }, { m.setAll(tg); open = false }) }
        }
    }
}

@Composable
private fun Card(i: Item, m: AppModel, a: Actions) {
    val p = LocalPalette.current
    val t = Strings.get()
    val shape = RoundedCornerShape(16.dp)
    val progress by animateFloatAsState(if (i.status == Status.Done) 1f else if (i.status == Status.Running) i.progress.coerceAtLeast(0.04f) else 0f, label = "p")
    Box(Modifier.fillMaxWidth().clip(shape).background(p.card).border(1.dp, if (i.status == Status.Error) Danger.copy(alpha = 0.5f) else p.line, shape)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
            FileIcon(i.kind, i.ext)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(i.name, color = p.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val sub = when (i.status) {
                    Status.Running -> if (i.progress > 0f) t.pct((i.progress * 100).toInt()) else t.running
                    Status.Done -> t.done
                    Status.Error -> i.error ?: "Error"
                    Status.Ready -> t.queued
                }
                Text(
                    (if (i.size > 0 && i.status != Status.Error) size(i.size) + " · " else "") + sub,
                    color = if (i.status == Status.Error) Danger else p.muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            TargetPill(i, m)
            if (i.status == Status.Done) {
                Spacer(Modifier.width(6.dp))
                SmallButton("✓", t.open, p.okBg, p.okFg) { a.open(i) }
                Spacer(Modifier.width(4.dp))
                SmallButton("↗", t.share, Color.Transparent, p.muted) { a.share(i) }
            } else if (!m.busy) {
                Spacer(Modifier.width(4.dp))
                SmallButton("×", t.remove, Color.Transparent, p.muted) { m.remove(i) }
            }
        }
        Box(
            Modifier.align(Alignment.BottomStart).fillMaxWidth(progress).height(3.dp)
                .background(Brush.horizontalGradient(listOf(Color(0xFF7C6CFF), Accent2))),
        )
    }
}

@Composable
private fun TargetPill(i: Item, m: AppModel) {
    val p = LocalPalette.current
    var open by remember { mutableStateOf(false) }
    val done = i.status == Status.Done
    Box {
        Text(
            "→ ${i.target.uppercase()}", color = if (done) p.okFg else p.pillFg, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.clip(CircleShape).background(if (done) p.okBg else p.pill)
                .clickable(enabled = !m.busy && !done) { open = true }.padding(horizontal = 11.dp, vertical = 7.dp),
        )
        DropdownMenu(open, { open = false }) {
            i.targets.forEach { tg -> DropdownMenuItem({ Text(tg.uppercase()) }, { m.remember(i, tg); open = false }) }
        }
    }
}

@Composable
private fun SmallButton(glyph: String, label: String, bg: Color, fg: Color, onClick: () -> Unit) {
    Box(
        Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(bg).clickable(onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Text(glyph, color = fg, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
}

@Composable
private fun PrimaryButton(text: String, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier.height(46.dp).clip(RoundedCornerShape(14.dp))
            .background(Brush.linearGradient(listOf(Accent, Blue)), alpha = if (enabled) 1f else 0.45f)
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1) }
}

@Composable
private fun Dock(m: AppModel, a: Actions, modifier: Modifier) {
    val p = LocalPalette.current
    val t = Strings.get()
    val shape = RoundedCornerShape(20.dp)
    val done = m.items.count { it.status == Status.Done }
    val frac = m.items.sumOf { (if (it.status == Status.Done) 1f else if (it.status == Status.Running) it.progress else 0f).toDouble() }.toFloat() / m.items.size
    val waiting = m.items.count { it.status == Status.Ready || it.status == Status.Error }
    val canMerge = m.items.size > 1 && m.items.all { Formats.mergeable(it.ext) }
    Column(modifier.navigationBarsPadding().padding(start = 14.dp, end = 14.dp, bottom = 14.dp).widthIn(max = 640.dp)) {
        if (canMerge && !m.busy) {
            Text(
                t.combine, color = p.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.End).padding(bottom = 8.dp).clip(RoundedCornerShape(12.dp)).background(p.card)
                    .border(1.dp, p.line, RoundedCornerShape(12.dp))
                    .clickable { if (m.outDir == null) a.pickFolder() else m.merge(a.openUri) }.padding(horizontal = 14.dp, vertical = 9.dp),
            )
        }
        Row(
            Modifier.fillMaxWidth().clip(shape).background(if (p.dark) Color(0xEB0A0A0E) else Color(0xF2FFFFFF)).border(1.dp, p.line, shape)
                .padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Ring(frac, p)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(m.notice ?: t.progress(done, m.items.size), color = p.text, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val folder = m.outDir?.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/')?.ifBlank { null }
                Text(
                    "${t.saveTo}: ${folder ?: t.pickFolder}", color = p.pillFg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.clickable(enabled = !m.busy, onClick = a.pickFolder),
                )
            }
            Spacer(Modifier.width(8.dp))
            if (m.busy) {
                Box(
                    Modifier.height(46.dp).clip(RoundedCornerShape(14.dp)).background(Danger).clickable { m.cancel() }.padding(horizontal = 18.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(t.cancel, color = Color.White, fontWeight = FontWeight.Bold) }
            } else {
                PrimaryButton(if (waiting > 0) "${t.convert} · $waiting" else t.convert, waiting > 0, {
                    if (m.outDir == null) a.pickFolder() else m.start()
                })
            }
        }
    }
}

@Composable
private fun Ring(frac: Float, p: Palette) {
    val v by animateFloatAsState(frac, label = "ring")
    Canvas(Modifier.size(34.dp)) {
        val s = Stroke(4.dp.toPx(), cap = StrokeCap.Round)
        val inset = 2.dp.toPx()
        val sz = androidx.compose.ui.geometry.Size(size.width - 2 * inset, size.height - 2 * inset)
        drawArc(p.line, 0f, 360f, false, Offset(inset, inset), sz, style = Stroke(4.dp.toPx()))
        drawArc(Accent, -90f, 360f * v, false, Offset(inset, inset), sz, style = s)
    }
}

private fun size(n: Long): String {
    if (n < 1024) return "$n B"
    var v = n.toDouble()
    val u = listOf("KB", "MB", "GB")
    var i = -1
    do { v /= 1024; i++ } while (v >= 1024 && i < u.size - 1)
    return String.format(if (v < 10) "%.1f %s" else "%.0f %s", v, u[i])
}
