package dev.mainstein.openshift.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mainstein.openshift.AppModel
import dev.mainstein.openshift.HistoryEntry
import dev.mainstein.openshift.Item
import dev.mainstein.openshift.Status
import dev.mainstein.openshift.Strings
import dev.mainstein.openshift.convert.Formats
import java.text.DateFormat
import java.util.Date

class Actions(
    val pickFiles: () -> Unit,
    val pickFolder: () -> Unit,
    val open: (Item) -> Unit,
    val share: (Item) -> Unit,
    val openUri: (android.net.Uri) -> Unit,
    val openEntry: (HistoryEntry) -> Unit,
    val pickPdf: () -> Unit,
    val shareEntry: (HistoryEntry) -> Unit,
    val version: String,
)

private val PAGES = listOf("convert", "edit", "pdf", "history", "settings")
internal val R4 = RoundedCornerShape(4.dp)
internal val R6 = RoundedCornerShape(6.dp)

@Composable
fun MainScreen(m: AppModel, a: Actions) {
    val p = LocalPalette.current
    BoxWithConstraints(Modifier.fillMaxSize().background(p.base)) {
        if (maxWidth >= 600.dp) {
            Row(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                SidePane(m)
                Box(
                    Modifier.weight(1f).fillMaxHeight().padding(top = 6.dp)
                        .clip(RoundedCornerShape(topStart = 8.dp)).background(p.layer)
                        .border(1.dp, p.line, RoundedCornerShape(topStart = 8.dp)),
                ) { Page(m, a) }
            }
        } else {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                Box(Modifier.weight(1f).fillMaxWidth().background(p.layer)) { Page(m, a) }
                BottomNav(m)
            }
        }
    }
}

@Composable
private fun SidePane(m: AppModel) {
    val p = LocalPalette.current
    val t = Strings.get()
    Column(Modifier.width(220.dp).fillMaxHeight().padding(horizontal = 6.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.padding(start = 10.dp, bottom = 14.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Logo(26.dp, p)
            Spacer(Modifier.width(10.dp))
            Text("Open Shift", color = p.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        }
        PAGES.forEach { pg ->
            if (pg == "settings") Spacer(Modifier.weight(1f))
            val on = m.page == pg
            Row(
                Modifier.fillMaxWidth().height(40.dp).clip(R6).background(if (on) p.navOn else Color.Transparent)
                    .clickable(role = Role.Tab) { m.page = pg; m.notice = null },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(3.dp).height(16.dp).clip(CircleShape).background(if (on) p.accent else Color.Transparent))
                Spacer(Modifier.width(10.dp))
                Glyph(pg, p.text)
                Spacer(Modifier.width(14.dp))
                Text(t.nav.getValue(pg), color = p.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
                if (pg == "convert" && m.items.isNotEmpty()) Badge(m.items.size)
                Spacer(Modifier.width(10.dp))
            }
        }
    }
}

@Composable
private fun Badge(n: Int) {
    val p = LocalPalette.current
    Text(
        "$n", color = p.onAccent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
        modifier = Modifier.clip(CircleShape).background(p.accent).widthIn(min = 20.dp).padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

@Composable
private fun BottomNav(m: AppModel) {
    val p = LocalPalette.current
    val t = Strings.get()
    Column(Modifier.fillMaxWidth().background(p.base).navigationBarsPadding()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(p.line))
        Row(Modifier.fillMaxWidth().height(64.dp)) {
            PAGES.forEach { pg ->
                val on = m.page == pg
                Column(
                    Modifier.weight(1f).fillMaxHeight().clickable(role = Role.Tab) { m.page = pg; m.notice = null },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box {
                        Glyph(pg, if (on) p.accent else p.muted, Modifier.size(22.dp))
                        if (pg == "convert" && m.items.isNotEmpty()) {
                            Box(Modifier.align(Alignment.TopEnd).padding(start = 18.dp)) { Badge(m.items.size) }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(t.nav.getValue(pg), color = if (on) p.text else p.muted, fontSize = 11.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
                    Spacer(Modifier.height(4.dp))
                    Box(Modifier.width(16.dp).height(3.dp).clip(CircleShape).background(if (on) p.accent else Color.Transparent))
                }
            }
        }
    }
}

@Composable
private fun Page(m: AppModel, a: Actions) {
    Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when (m.page) {
            "edit" -> EditPage(m, a)
            "pdf" -> PdfPage(m, a)
            "history" -> HistoryPage(m, a)
            "settings" -> SettingsPage(m, a)
            else -> ConvertPage(m, a)
        }
    }
}

@Composable
internal fun Title(text: String, actions: @Composable () -> Unit = {}) {
    val p = LocalPalette.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = p.text, fontSize = 28.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

@Composable
internal fun Std(text: String, glyph: String? = null, enabled: Boolean = true, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.height(36.dp).clip(R4).background(p.ctl).border(1.dp, p.ctlLine, R4)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val c = if (enabled) p.text else p.muted
        if (glyph != null) { Glyph(glyph, c, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)) }
        Text(text, color = c, fontSize = 14.sp, maxLines = 1)
    }
}

@Composable
internal fun AccentButton(text: String, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(
        modifier.height(40.dp).clip(R4).background(if (enabled) p.accent else p.accent.copy(alpha = 0.4f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = p.onAccent, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1) }
}

@Composable
internal fun IconBtn(glyph: String, label: String, tint: Color? = null, enabled: Boolean = true, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(
        Modifier.size(40.dp).clip(R4).clickable(enabled = enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Glyph(glyph, (tint ?: p.muted).copy(alpha = if (enabled) 1f else 0.35f), Modifier.size(18.dp)) }
}

internal fun Modifier.dashed(color: Color) = drawBehind {
    drawRoundRect(
        color, style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(8.dp.toPx()),
    )
}

@Composable
private fun ColumnScope.ConvertPage(m: AppModel, a: Actions) {
    val p = LocalPalette.current
    val t = Strings.get()
    Title(t.nav.getValue("convert"))
    if (m.items.isEmpty()) {
        Column(
            Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(8.dp)).background(p.card).dashed(p.ctlLine)
                .clickable(onClick = a.pickFiles).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(Modifier.size(60.dp).clip(RoundedCornerShape(12.dp)).background(p.accent.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
                Glyph("plus", p.accent, Modifier.size(28.dp))
            }
            Spacer(Modifier.height(16.dp))
            Text(t.dropTitle, color = p.text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(6.dp))
            Text(t.dropSub, color = p.muted, fontSize = 14.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(20.dp))
            AccentButton(t.choose, true, onClick = a.pickFiles)
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("PDF ⇄ DOCX", "HEIC → JPG", "MOV → MP4").forEach { Chip(it) } }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("XLSX → PDF", "MP4 → M4A", "ZIP → 7Z").forEach { Chip(it) } }
        }
        return
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Std(t.add, "plus", !m.busy, a.pickFiles)
        AllMenu(m)
        Std(t.clear, enabled = !m.busy) { m.clear() }
    }
    val counts = m.items.groupingBy { it.kind }.eachCount()
    val tabs = listOf("all") + listOf("document", "pdf", "sheet", "slides", "image", "video", "audio", "text", "archive").filter { it in counts }
    if (tabs.size > 2) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            items(tabs) { f ->
                val on = f == m.filter
                Column(Modifier.clip(R4).clickable(role = Role.Tab) { m.filter = f }.padding(horizontal = 10.dp, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "${t.kinds[f] ?: f} ${if (f == "all") m.items.size else counts[f]}",
                        color = if (on) p.text else p.muted, fontSize = 14.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    )
                    Spacer(Modifier.height(5.dp))
                    Box(Modifier.width(20.dp).height(3.dp).clip(CircleShape).background(if (on) p.accent else Color.Transparent))
                }
            }
        }
    }
    LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(bottom = 8.dp)) {
        items(m.visible(), key = { it.id }) { FileRow(it, m, a) }
    }
    val done = m.items.count { it.status == Status.Done }
    val waiting = m.items.count { it.status == Status.Ready || it.status == Status.Error }
    val canMerge = m.items.size > 1 && m.items.all { Formats.mergeable(it.ext) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${t.saveTo}: ", color = p.muted, fontSize = 13.sp)
            Text(
                folderName(m) ?: t.pickFolder, color = p.accent, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).clickable(enabled = !m.busy, onClick = a.pickFolder),
            )
            Text(m.notice ?: t.progress(done, m.items.size), color = p.muted, fontSize = 13.sp, maxLines = 1)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (canMerge && !m.busy) Std(t.combine) { if (m.outDir == null) a.pickFolder() else m.merge(m.items.map { it.uri to it.name }, a.openUri) }
            Spacer(Modifier.weight(1f))
            if (m.busy) Std(t.cancel) { m.cancel() }
            else AccentButton(if (waiting > 0) "${t.convert} ($waiting)" else t.convert, waiting > 0) {
                if (m.outDir == null) a.pickFolder() else m.start()
            }
        }
    }
}

internal fun folderName(m: AppModel) = m.outDir?.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/')?.ifBlank { null }

@Composable
internal fun Chip(text: String) {
    val p = LocalPalette.current
    Text(text, color = p.muted, fontSize = 12.sp, modifier = Modifier.clip(CircleShape).border(1.dp, p.line, CircleShape).padding(horizontal = 10.dp, vertical = 4.dp))
}

@Composable
private fun AllMenu(m: AppModel) {
    val t = Strings.get()
    val pending = m.visible().filter { it.status != Status.Done }
    val common = pending.firstOrNull()?.targets?.filter { tg -> pending.all { tg in it.targets } } ?: emptyList()
    var open by remember { mutableStateOf(false) }
    Box {
        Std("${t.convertAll}…", "chevron", common.isNotEmpty() && !m.busy) { open = true }
        DropdownMenu(open, { open = false }) {
            common.forEach { tg -> DropdownMenuItem({ Text(tg.uppercase()) }, { m.setAll(tg); open = false }) }
        }
    }
}

@Composable
private fun RowCard(content: @Composable () -> Unit) {
    val p = LocalPalette.current
    Box(Modifier.fillMaxWidth().clip(R6).background(p.card).border(1.dp, p.line, R6)) { content() }
}

@Composable
private fun FileRow(i: Item, m: AppModel, a: Actions) {
    val p = LocalPalette.current
    val t = Strings.get()
    val progress by animateFloatAsState(if (i.status == Status.Done) 1f else if (i.status == Status.Running) i.progress.coerceAtLeast(0.03f) else 0f, label = "p")
    RowCard {
        Column(Modifier.padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FileIcon(i.kind, i.ext, Modifier.size(32.dp, 38.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(i.name, color = p.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (i.size > 0) size(i.size) else "", color = p.muted, fontSize = 12.sp)
                }
                Spacer(Modifier.width(8.dp))
                TargetBox(i, m)
                when {
                    i.status == Status.Done -> {
                        IconBtn("check", t.open, p.ok) { a.open(i) }
                        IconBtn("share", t.share) { a.share(i) }
                    }
                    else -> IconBtn("x", t.remove, enabled = !m.busy) { m.remove(i) }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).height(3.dp).clip(CircleShape).background(p.track)) {
                    Box(Modifier.fillMaxWidth(progress).height(3.dp).clip(CircleShape).background(if (i.status == Status.Done) p.ok else p.accent))
                }
                Spacer(Modifier.width(10.dp))
                val (st, c) = when (i.status) {
                    Status.Running -> (if (i.progress > 0f) t.pct((i.progress * 100).toInt()) else t.running) to p.muted
                    Status.Done -> t.done to p.ok
                    Status.Error -> (i.error ?: "Error") to p.bad
                    Status.Ready -> t.queued to p.muted
                }
                Text(st, color = c, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 180.dp))
            }
        }
    }
}

@Composable
private fun TargetBox(i: Item, m: AppModel) {
    val p = LocalPalette.current
    var open by remember { mutableStateOf(false) }
    val enabled = !m.busy && i.status != Status.Done
    Box {
        Row(
            Modifier.height(32.dp).widthIn(min = 84.dp).clip(R4).background(p.ctl).border(1.dp, p.ctlLine, R4)
                .clickable(enabled = enabled) { open = true }.padding(start = 10.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(i.target.uppercase(), color = if (enabled) p.text else p.muted, fontSize = 13.sp, modifier = Modifier.weight(1f, fill = false))
            Spacer(Modifier.width(6.dp))
            Glyph("chevron", p.muted, Modifier.size(14.dp))
        }
        DropdownMenu(open, { open = false }) {
            i.targets.forEach { tg -> DropdownMenuItem({ Text(tg.uppercase()) }, { m.remember(i, tg); open = false }) }
        }
    }
}

@Composable
internal fun Card(content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().clip(R6).background(p.card).border(1.dp, p.line, R6).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
}

@Composable
internal fun ColumnScope.EmptyNote(text: String) {
    val p = LocalPalette.current
    Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(8.dp)).dashed(p.ctlLine).padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, color = p.muted, fontSize = 14.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun ColumnScope.PdfPage(m: AppModel, a: Actions) {
    val p = LocalPalette.current
    val t = Strings.get()
    Title(t.nav.getValue("pdf"))
    Card {
        Text(t.mergeTitle, color = p.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        Text(t.mergeSub, color = p.muted, fontSize = 13.sp)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Std(t.add, "plus", !m.busy, a.pickFiles)
        if (m.mergeList.isNotEmpty()) Std(t.clear, enabled = !m.busy) { m.mergeList.clear() }
    }
    if (m.mergeList.isEmpty()) EmptyNote(t.mergeEmpty)
    else LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        itemsIndexed(m.mergeList, key = { _, f -> f.uri.toString() }) { n, f ->
            RowCard {
                Row(Modifier.padding(start = 10.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${n + 1}", color = p.muted, fontSize = 12.sp, modifier = Modifier.width(18.dp), textAlign = TextAlign.End)
                    Spacer(Modifier.width(10.dp))
                    FileIcon(f.kind, f.ext, Modifier.size(32.dp, 38.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(f.name, color = p.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (f.size > 0) size(f.size) else "", color = p.muted, fontSize = 12.sp)
                    }
                    IconBtn("up", t.up, enabled = n > 0) { m.moveMerge(n, -1) }
                    IconBtn("down", t.down, enabled = n < m.mergeList.lastIndex) { m.moveMerge(n, 1) }
                    IconBtn("x", t.remove) { m.mergeList.removeAt(n) }
                }
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(m.notice ?: t.files(m.mergeList.size), color = p.muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
        AccentButton(t.mergeSave, m.mergeList.size > 1 && !m.busy) {
            if (m.outDir == null) a.pickFolder() else m.merge(m.mergeList.map { it.uri to it.name }, a.openUri)
        }
    }
}

@Composable
private fun ColumnScope.HistoryPage(m: AppModel, a: Actions) {
    val p = LocalPalette.current
    val t = Strings.get()
    Title(t.nav.getValue("history")) {
        if (m.history.isNotEmpty()) Std(t.historyClear) { m.clearHistory() }
    }
    if (m.history.isEmpty()) { EmptyNote(t.historyEmpty); return }
    val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items(m.history, key = { it.uri.toString() + it.at }) { e ->
            RowCard {
                Row(Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    FileIcon(Formats.kind(e.to), e.to, Modifier.size(32.dp, 38.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(e.name, color = p.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${e.from.uppercase()} → ${e.to.uppercase()} · ${fmt.format(Date(e.at))}", color = p.muted, fontSize = 12.sp, maxLines = 1)
                    }
                    IconBtn("check", t.open, p.ok) { a.openEntry(e) }
                    IconBtn("share", t.share) { a.shareEntry(e) }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.SettingsPage(m: AppModel, a: Actions) {
    val p = LocalPalette.current
    val t = Strings.get()
    Title(t.nav.getValue("settings"))
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Card {
            Text(t.appearance, color = p.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            listOf("system", "light", "dark").forEach { v ->
                Row(
                    Modifier.fillMaxWidth().clip(R4).clickable(role = Role.RadioButton) { m.chooseTheme(v) }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val on = m.theme == v
                    Box(
                        Modifier.size(20.dp).clip(CircleShape).background(if (on) p.accent else p.ctl).border(1.dp, if (on) p.accent else p.ctlLine, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) { if (on) Box(Modifier.size(8.dp).clip(CircleShape).background(p.onAccent)) }
                    Spacer(Modifier.width(12.dp))
                    Text(t.themes.getValue(v), color = p.text, fontSize = 14.sp)
                }
            }
        }
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(t.output, color = p.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text(t.outputHelp, color = p.muted, fontSize = 13.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(folderName(m) ?: t.notChosen, color = p.muted, fontSize = 12.sp)
                }
                Spacer(Modifier.width(12.dp))
                Std(t.change, "folder", !m.busy, a.pickFolder)
            }
        }
        Card {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Logo(40.dp, p)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("Open Shift", color = p.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text(t.aboutText, color = p.muted, fontSize = 13.sp)
                    Text("${t.version} ${a.version}", color = p.muted, fontSize = 12.sp)
                }
            }
        }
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
