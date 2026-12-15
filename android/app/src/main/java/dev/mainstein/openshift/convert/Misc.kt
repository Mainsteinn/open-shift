package dev.mainstein.openshift.convert

import org.apache.commons.compress.archivers.ArchiveEntry
import org.apache.commons.compress.archivers.ArchiveInputStream
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveInputStream
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipFile

class ConvertException(message: String) : Exception(message)

/** PowerPoint: the text of each slide, one PDF page per slide. */
object Slides {
    fun read(file: File): List<List<String>> = ZipFile(file).use { zip ->
        zip.entries().asSequence().map { it.name }
            .filter { it.matches(Regex("ppt/slides/slide\\d+\\.xml")) }
            .sortedBy { it.filter(Char::isDigit).toInt() }
            .map { name ->
                val p = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }.newPullParser()
                p.setInput(zip.getInputStream(zip.getEntry(name)), "UTF-8")
                val paras = mutableListOf<String>()
                var cur = StringBuilder()
                var ev = p.eventType
                while (ev != XmlPullParser.END_DOCUMENT) {
                    if (ev == XmlPullParser.START_TAG && p.name == "t") cur.append(p.nextText())
                    if (ev == XmlPullParser.END_TAG && p.name == "p") {
                        if (cur.isNotBlank()) paras += cur.toString()
                        cur = StringBuilder()
                    }
                    ev = p.next()
                }
                paras
            }.toList()
    }

    fun toHtml(file: File): String = read(file).mapIndexed { i, paras ->
        val title = paras.firstOrNull() ?: "Slide ${i + 1}"
        "<h2>${Html.esc(title)}</h2>\n<ul>" + paras.drop(1).joinToString("") { "<li>${Html.esc(it)}</li>" } + "</ul>\n<hr>"
    }.joinToString("\n")
}

/** SRT and WebVTT differ only in the header and the decimal mark. */
object Subtitles {
    fun convert(input: File, target: String, out: File) {
        val text = input.readText().removePrefix("﻿").replace("\r", "")
        val time = Regex("(\\d{1,2}:)?(\\d{2}):(\\d{2})[.,](\\d{3})")
        if (target == "vtt") {
            val body = text.split(Regex("\n\\s*\n")).filter { it.isNotBlank() }.joinToString("\n\n") { block ->
                block.lines().dropWhile { it.trim().all(Char::isDigit) && !it.contains("-->") }.joinToString("\n") { l ->
                    if (l.contains("-->")) l.replace(",", ".") else l
                }
            }
            out.writeText("WEBVTT\n\n$body\n")
        } else {
            var n = 0
            val body = text.removePrefix("WEBVTT").split(Regex("\n\\s*\n")).mapNotNull { block ->
                val lines = block.lines().filter { it.isNotBlank() }
                val at = lines.indexOfFirst { it.contains("-->") }
                if (at < 0) return@mapNotNull null
                val cue = lines[at].substringBefore(" line:").substringBefore(" position:").substringBefore(" align:")
                    .replace(time) { m ->
                        val h = m.groupValues[1].ifEmpty { "00:" }.padStart(3, '0')
                        "$h${m.groupValues[2]}:${m.groupValues[3]},${m.groupValues[4]}"
                    }
                n++
                "$n\n$cue\n" + lines.drop(at + 1).joinToString("\n")
            }
            out.writeText(body.joinToString("\n\n") + "\n")
        }
    }
}

/** ZIP, 7Z, TAR and TAR.GZ in any direction. */
object Archives {
    fun convert(input: File, target: String, out: File, work: File) {
        val root = File(work, "x").apply { mkdirs() }
        extract(input, root)
        pack(root, target, out)
        root.deleteRecursively()
    }

    private fun safe(root: File, name: String): File? {
        val f = File(root, name).canonicalFile
        return if (f.path.startsWith(root.canonicalPath + File.separator)) f else null
    }

    private fun drain(s: ArchiveInputStream<out ArchiveEntry>, root: File) {
        while (true) {
            val e = s.nextEntry ?: break
            val f = safe(root, e.name) ?: continue
            if (e.isDirectory) f.mkdirs() else { f.parentFile?.mkdirs(); FileOutputStream(f).use { s.copyTo(it) } }
        }
    }

    private fun extract(input: File, root: File) {
        val head = FileInputStream(input).use { s -> ByteArray(6).also { s.read(it) } }
        val name = input.name.lowercase()
        when {
            head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte() ->
                ZipArchiveInputStream(BufferedInputStream(FileInputStream(input))).use { drain(it, root) }
            head[0] == '7'.code.toByte() && head[1] == 'z'.code.toByte() ->
                SevenZFile.builder().setFile(input).get().use { z ->
                    while (true) {
                        val e = z.nextEntry ?: break
                        val f = safe(root, e.name) ?: continue
                        if (e.isDirectory) f.mkdirs() else { f.parentFile?.mkdirs(); FileOutputStream(f).use { o -> z.getInputStream(e).copyTo(o) } }
                    }
                }
            (head[0].toInt() and 0xff) == 0x1f && (head[1].toInt() and 0xff) == 0x8b -> {
                val inner = GzipCompressorInputStream(BufferedInputStream(FileInputStream(input)))
                if (name.endsWith(".tgz") || name.endsWith(".tar.gz")) TarArchiveInputStream(inner).use { drain(it, root) }
                else inner.use { s -> FileOutputStream(File(root, input.nameWithoutExtension)).use { s.copyTo(it) } }
            }
            (head[0].toInt() and 0xff) == 0xfd && head[1] == '7'.code.toByte() -> {
                val inner = XZCompressorInputStream(BufferedInputStream(FileInputStream(input)))
                if (name.endsWith(".txz") || name.endsWith(".tar.xz")) TarArchiveInputStream(inner).use { drain(it, root) }
                else inner.use { s -> FileOutputStream(File(root, input.nameWithoutExtension)).use { s.copyTo(it) } }
            }
            else -> TarArchiveInputStream(BufferedInputStream(FileInputStream(input))).use { drain(it, root) }
        }
    }

    private fun pack(root: File, target: String, out: File) {
        val files = root.walkTopDown().filter { it != root }.toList()
        fun rel(f: File) = f.relativeTo(root).path.replace(File.separatorChar, '/') + if (f.isDirectory) "/" else ""
        when (target) {
            "zip" -> ZipArchiveOutputStream(out).use { z ->
                for (f in files) {
                    z.putArchiveEntry(ZipArchiveEntry(f, rel(f)))
                    if (f.isFile) f.inputStream().use { it.copyTo(z) }
                    z.closeArchiveEntry()
                }
            }
            "7z" -> SevenZOutputFile(out).use { z ->
                for (f in files) {
                    z.putArchiveEntry(z.createArchiveEntry(f, rel(f).trimEnd('/')))
                    if (f.isFile) f.inputStream().use { s -> val buf = ByteArray(65536); while (true) { val n = s.read(buf); if (n < 0) break; z.write(buf, 0, n) } }
                    z.closeArchiveEntry()
                }
            }
            "tgz", "tar" -> {
                val base = FileOutputStream(out).buffered()
                val stream = if (target == "tgz") GzipCompressorOutputStream(base) else base
                TarArchiveOutputStream(stream).use { t ->
                    t.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
                    for (f in files) {
                        t.putArchiveEntry(TarArchiveEntry(f, rel(f)))
                        if (f.isFile) f.inputStream().use { it.copyTo(t) }
                        t.closeArchiveEntry()
                    }
                }
            }
            else -> throw ConvertException("Unsupported archive $target")
        }
    }
}
