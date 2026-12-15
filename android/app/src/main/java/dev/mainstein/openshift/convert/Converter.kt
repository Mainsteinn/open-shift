package dev.mainstein.openshift.convert

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Runs one conversion: copies the input into a private folder, converts there, then saves into the chosen folder. */
object Converter {
    suspend fun run(
        ctx: Context,
        input: Uri,
        name: String,
        target: String,
        outDir: Uri,
        progress: (Float) -> Unit,
    ): List<Uri> {
        val work = File(ctx.cacheDir, "work/${System.nanoTime()}").apply { mkdirs() }
        try {
            val ext = name.substringAfterLast('.', "").lowercase()
            val base = name.substringBeforeLast('.').removeSuffix(".tar").ifBlank { "file" }
            val src = File(work, "in.$ext")
            withContext(Dispatchers.IO) {
                ctx.contentResolver.openInputStream(input)?.use { i -> src.outputStream().use { i.copyTo(it) } }
                    ?: throw ConvertException("Cannot read the file")
            }
            val outDirLocal = File(work, "out").apply { mkdirs() }
            val out = File(outDirLocal, "$base.$target")
            val produced: List<File> = when {
                ext in Formats.VIDEO || ext in Formats.AUDIO -> {
                    Media.convert(ctx, src, target, out, progress); listOf(out)
                }
                else -> withContext(Dispatchers.Default) { convertFile(src, ext, target, out, work, progress) }
            }
            progress(0.99f)
            return withContext(Dispatchers.IO) { produced.map { save(ctx, it, outDir) } }
        } finally {
            withContext(Dispatchers.IO) { work.deleteRecursively() }
        }
    }

    fun convertFile(src: File, ext: String, target: String, out: File, work: File, progress: (Float) -> Unit): List<File> {
        when {
            ext == "pdf" && target in setOf("jpg", "png", "webp") -> return Pdfs.toImages(src, target, out, progress = progress)
            ext == "pdf" -> Docs.write(Docs.toHtml(src, "pdf"), target, out, out.nameWithoutExtension)
            ext in Formats.DOC -> Docs.write(Docs.toHtml(src, ext), target, out, out.nameWithoutExtension)
            ext in Formats.SHEET -> Sheets.write(Sheets.read(src, ext), target, out)
            ext in Formats.SLIDES -> Docs.write(Slides.toHtml(src), target, out, out.nameWithoutExtension)
            ext in Formats.IMAGE -> Images.convert(src, target, out)
            ext in Formats.SUBTITLE -> Subtitles.convert(src, target, out)
            ext in Formats.ARCHIVE -> {
                // Keep the real name so .tar.gz is told apart from a lone .gz.
                val named = File(work, "src-" + out.nameWithoutExtension + if (ext == "gz" || ext == "xz") ".tar.$ext" else ".$ext")
                src.renameTo(named)
                Archives.convert(named, target, out, work)
            }
            else -> throw ConvertException("This conversion is not supported")
        }
        return listOf(out)
    }

    /** Saves into the folder the user picked; never overwrites ("name (2).ext"). */
    fun save(ctx: Context, file: File, outDir: Uri): Uri {
        val dir = DocumentFile.fromTreeUri(ctx, outDir) ?: throw ConvertException("Output folder is not available")
        val ext = file.extension
        val stem = file.nameWithoutExtension
        var name = file.name
        var n = 2
        while (dir.findFile(name) != null) name = "$stem ($n).$ext".also { n++ }
        val doc = dir.createFile(Formats.mime(ext), name) ?: throw ConvertException("Cannot create $name")
        ctx.contentResolver.openOutputStream(doc.uri)?.use { o -> file.inputStream().use { it.copyTo(o) } }
            ?: throw ConvertException("Cannot write $name")
        return doc.uri
    }

    suspend fun merge(ctx: Context, inputs: List<Pair<Uri, String>>, outDir: Uri): Uri = withContext(Dispatchers.IO) {
        val work = File(ctx.cacheDir, "work/merge-${System.nanoTime()}").apply { mkdirs() }
        try {
            val files = inputs.mapIndexed { i, (uri, name) ->
                val f = File(work, "$i." + name.substringAfterLast('.', "pdf").lowercase())
                ctx.contentResolver.openInputStream(uri)!!.use { s -> f.outputStream().use { s.copyTo(it) } }
                f
            }
            val out = File(work, "combined.pdf")
            Pdfs.merge(files, out)
            save(ctx, out, outDir)
        } finally {
            work.deleteRecursively()
        }
    }
}
