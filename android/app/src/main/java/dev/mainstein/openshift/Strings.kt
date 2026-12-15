package dev.mainstein.openshift

import java.util.Locale

/** Interface text in English and Turkish, picked from the phone's language. */
open class Strings {
    open val dropTitle = "Add files to convert"
    open val dropSub = "Documents, PDFs, spreadsheets, images, audio, video and archives. Everything stays on this phone."
    open val choose = "Choose files"
    open val addMore = "Add more files"
    open val addKinds = "Documents, PDFs, tables, images, audio, video"
    open val clear = "Clear"
    open val convertAll = "Convert all to"
    open val convert = "Convert"
    open val cancel = "Cancel"
    open val combine = "Combine into one PDF"
    open val queued = "Ready"
    open val running = "Converting…"
    open val done = "Done"
    open val open = "Open"
    open val share = "Share"
    open val remove = "Remove"
    open val saveTo = "Save to"
    open val pickFolder = "Choose a folder"
    open val needFolder = "Choose where converted files are saved"
    open val offline = "Offline"
    open val merged = "PDF created"
    open val theme = "Theme"
    open fun pct(n: Int) = "$n%"
    open fun progress(done: Int, total: Int) = "$done / $total done"
    open fun finished(ok: Int, bad: Int) = if (bad > 0) "$ok converted, $bad failed" else "$ok converted"
    open fun unsupported(n: Int) = "$n file(s) skipped: format not supported"
    open val kinds = mapOf(
        "all" to "All", "document" to "Documents", "pdf" to "PDF", "sheet" to "Tables", "slides" to "Slides",
        "image" to "Images", "video" to "Video", "audio" to "Audio", "text" to "Text", "archive" to "Archives",
    )

    object Tr : Strings() {
        override val dropTitle = "Dönüştürülecek dosyaları ekleyin"
        override val dropSub = "Belge, PDF, tablo, görsel, ses, video ve arşivler. Hiçbir şey bu telefondan çıkmaz."
        override val choose = "Dosya seç"
        override val addMore = "Daha fazla dosya ekle"
        override val addKinds = "Belge, PDF, tablo, görsel, ses, video"
        override val clear = "Temizle"
        override val convertAll = "Hepsini çevir"
        override val convert = "Dönüştür"
        override val cancel = "İptal"
        override val combine = "Tek PDF'te birleştir"
        override val queued = "Hazır"
        override val running = "Dönüştürülüyor…"
        override val done = "Tamam"
        override val open = "Aç"
        override val share = "Paylaş"
        override val remove = "Kaldır"
        override val saveTo = "Kayıt yeri"
        override val pickFolder = "Klasör seç"
        override val needFolder = "Dönüştürülen dosyaların kaydedileceği yeri seçin"
        override val offline = "Çevrimdışı"
        override val merged = "PDF oluşturuldu"
        override val theme = "Tema"
        override fun pct(n: Int) = "%$n"
        override fun progress(done: Int, total: Int) = "$done / $total tamamlandı"
        override fun finished(ok: Int, bad: Int) = if (bad > 0) "$ok dönüştürüldü, $bad başarısız" else "$ok dönüştürüldü"
        override fun unsupported(n: Int) = "$n dosya atlandı: biçim desteklenmiyor"
        override val kinds = mapOf(
            "all" to "Tümü", "document" to "Belgeler", "pdf" to "PDF", "sheet" to "Tablolar", "slides" to "Sunumlar",
            "image" to "Görseller", "video" to "Video", "audio" to "Ses", "text" to "Metin", "archive" to "Arşivler",
        )
    }

    companion object {
        private val en = Strings()
        fun get(): Strings = if (Locale.getDefault().language == "tr") Tr else en
    }
}
