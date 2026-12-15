package dev.mainstein.openshift

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.mainstein.openshift.convert.Converter
import dev.mainstein.openshift.convert.Formats
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

enum class Status { Ready, Running, Done, Error }

class Item(val id: Long, val uri: Uri, val name: String, val size: Long) {
    val ext = name.substringAfterLast('.', "").lowercase()
    val kind = Formats.kind(ext)
    val targets = Formats.targets(ext)
    var target by mutableStateOf(targets.firstOrNull() ?: "")
    var status by mutableStateOf(Status.Ready)
    var progress by mutableFloatStateOf(0f)
    var outputs by mutableStateOf(emptyList<Uri>())
    var error by mutableStateOf<String?>(null)
}

class AppModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
    val items = mutableStateListOf<Item>()
    var filter by mutableStateOf("all")
    var busy by mutableStateOf(false)
    var notice by mutableStateOf<String?>(null)
    var outDir by mutableStateOf(prefs.getString("outDir", null)?.let(Uri::parse))
        private set
    var theme by mutableStateOf(prefs.getString("theme", "system")!!)
        private set
    private var seq = 0L
    private var running: Job? = null

    fun chooseOutDir(uri: Uri) {
        getApplication<Application>().contentResolver.takePersistableUriPermission(
            uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
        outDir = uri
        prefs.edit().putString("outDir", uri.toString()).apply()
    }

    fun cycleTheme() {
        theme = when (theme) { "system" -> "light"; "light" -> "dark"; else -> "system" }
        prefs.edit().putString("theme", theme).apply()
    }

    fun add(uris: List<Uri>): Int {
        val ctx = getApplication<Application>()
        var skipped = 0
        for (u in uris) {
            if (items.any { it.uri == u }) continue
            var name = u.lastPathSegment?.substringAfterLast('/') ?: "file"
            var size = 0L
            runCatching {
                ctx.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        c.getString(0)?.let { name = it }
                        if (!c.isNull(1)) size = c.getLong(1)
                    }
                }
            }
            val item = Item(++seq, u, name, size)
            if (item.targets.isEmpty()) { skipped++; continue }
            prefs.getString("target.${item.ext}", null)?.takeIf { it in item.targets }?.let { item.target = it }
            items += item
        }
        notice = if (skipped > 0) Strings.get().unsupported(skipped) else null
        return skipped
    }

    fun remember(item: Item, target: String) {
        item.target = target
        prefs.edit().putString("target.${item.ext}", target).apply()
    }

    fun visible() = if (filter == "all") items.toList() else items.filter { it.kind == filter }

    fun setAll(target: String) = visible().filter { it.status != Status.Done && target in it.targets }.forEach { remember(it, target) }

    fun remove(item: Item) {
        items.remove(item)
        if (visible().isEmpty()) filter = "all"
    }

    fun clear() {
        items.clear()
        filter = "all"
        notice = null
    }

    fun start() {
        val dir = outDir ?: return
        val jobs = items.filter { it.status == Status.Ready || it.status == Status.Error }
        if (jobs.isEmpty()) return
        busy = true
        notice = null
        jobs.forEach { it.status = Status.Ready; it.progress = 0f; it.error = null }
        val cpu = Semaphore((Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4))
        val media = Semaphore(1) // hardware codecs: one at a time is fastest
        val ctx = getApplication<Application>()
        running = viewModelScope.launch {
            val tasks = jobs.map { item ->
                launch {
                    val gate = if (item.kind == "video" || item.kind == "audio") media else cpu
                    gate.withPermit {
                        item.status = Status.Running
                        try {
                            item.outputs = Converter.run(ctx, item.uri, item.name, item.target, dir) { item.progress = it }
                            item.status = Status.Done
                            item.progress = 1f
                        } catch (e: CancellationException) {
                            item.status = Status.Ready
                            throw e
                        } catch (e: Throwable) {
                            item.error = e.message ?: e.javaClass.simpleName
                            item.status = Status.Error
                        }
                    }
                }
            }
            tasks.forEach { it.join() }
            busy = false
            val ok = items.count { it.status == Status.Done }
            val bad = items.count { it.status == Status.Error }
            notice = Strings.get().finished(ok, bad)
        }
    }

    fun cancel() {
        running?.cancel()
        items.filter { it.status == Status.Running }.forEach { it.status = Status.Ready; it.progress = 0f }
        busy = false
    }

    fun merge(onDone: (Uri) -> Unit) {
        val dir = outDir ?: return
        busy = true
        viewModelScope.launch {
            try {
                val uri = Converter.merge(getApplication(), items.map { it.uri to it.name }, dir)
                notice = Strings.get().merged
                onDone(uri)
            } catch (e: Throwable) {
                notice = e.message
            } finally {
                busy = false
            }
        }
    }
}
