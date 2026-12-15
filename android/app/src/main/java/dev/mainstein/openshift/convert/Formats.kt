package dev.mainstein.openshift.convert

/** What each input format can become on the phone, and which engine does it. */
object Formats {
    val DOC = setOf("docx", "odt", "md", "markdown", "txt", "html", "htm")
    val SHEET = setOf("xlsx", "csv", "tsv", "json", "ods")
    val SLIDES = setOf("pptx")
    val IMAGE = setOf("png", "jpg", "jpeg", "jfif", "webp", "gif", "bmp", "heic", "heif", "avif", "ico")
    val VIDEO = setOf("mp4", "mov", "mkv", "webm", "3gp", "m4v")
    val AUDIO = setOf("mp3", "m4a", "aac", "wav", "ogg", "oga", "opus", "flac", "amr")
    val SUBTITLE = setOf("srt", "vtt")
    val ARCHIVE = setOf("zip", "7z", "tar", "tgz", "gz", "txz", "xz")

    private val IMAGE_OUT = listOf("jpg", "png", "webp", "pdf", "bmp", "ico")

    fun kind(ext: String): String = when (val e = ext.lowercase()) {
        "pdf" -> "pdf"
        in SHEET -> "sheet"
        in SLIDES -> "slides"
        in DOC -> if (e == "md" || e == "markdown" || e == "html" || e == "htm") "text" else "document"
        in IMAGE -> "image"
        in VIDEO -> "video"
        in AUDIO -> "audio"
        in SUBTITLE -> "text"
        in ARCHIVE -> "archive"
        else -> "other"
    }

    private fun same(a: String, b: String): Boolean {
        fun n(x: String) = when (x) {
            "jpeg", "jfif" -> "jpg"
            "htm" -> "html"
            "markdown" -> "md"
            "oga" -> "ogg"
            "heif" -> "heic"
            else -> x
        }
        return n(a) == n(b)
    }

    fun targets(ext: String): List<String> {
        val e = ext.lowercase()
        val out = when (e) {
            "pdf" -> listOf("docx", "txt", "md", "html", "jpg", "png", "webp")
            in DOC -> listOf("pdf", "docx", "txt", "md", "html")
            in SHEET -> listOf("xlsx", "pdf", "csv", "json", "html")
            in SLIDES -> listOf("pdf", "txt")
            in IMAGE -> IMAGE_OUT
            in VIDEO -> listOf("mp4", "m4a", "wav")
            in AUDIO -> listOf("m4a", "wav")
            "srt" -> listOf("vtt")
            "vtt" -> listOf("srt")
            in ARCHIVE -> listOf("zip", "7z", "tgz", "tar")
            else -> emptyList()
        }
        return out.filterNot { same(e, it) }
    }

    fun mergeable(ext: String) = ext.lowercase().let { it == "pdf" || it in IMAGE }

    fun mime(ext: String): String = when (ext) {
        "pdf" -> "application/pdf"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "txt" -> "text/plain"
        "md" -> "text/markdown"
        "html" -> "text/html"
        "csv" -> "text/csv"
        "json" -> "application/json"
        "jpg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "bmp" -> "image/bmp"
        "ico" -> "image/x-icon"
        "mp4" -> "video/mp4"
        "m4a" -> "audio/mp4"
        "wav" -> "audio/wav"
        "vtt" -> "text/vtt"
        "srt" -> "application/x-subrip"
        "zip" -> "application/zip"
        "7z" -> "application/x-7z-compressed"
        "tgz" -> "application/gzip"
        "tar" -> "application/x-tar"
        else -> "application/octet-stream"
    }
}
