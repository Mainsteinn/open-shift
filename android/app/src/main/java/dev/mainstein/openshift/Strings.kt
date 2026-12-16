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
    open val nav = mapOf("convert" to "Convert", "edit" to "Edit PDF", "pdf" to "PDF tools", "history" to "History", "settings" to "Settings")
    open val add = "Add files"
    open val mergeTitle = "Combine into one PDF"
    open val mergeSub = "Add PDFs and images, put them in order and save them as a single PDF."
    open val mergeEmpty = "No files yet. Add PDFs or images to combine."
    open val mergeSave = "Combine and save"
    open val up = "Move up"
    open val down = "Move down"
    open val historyEmpty = "Converted files will appear here."
    open val historyClear = "Clear history"
    open val appearance = "Appearance"
    open val themes = mapOf("system" to "Use system setting", "light" to "Light", "dark" to "Dark (true black)")
    open val output = "Save location"
    open val outputHelp = "Where converted files are saved. Existing files are never overwritten."
    open val notChosen = "Not chosen yet"
    open val change = "Change"
    open val about = "About"
    open val aboutText = "Converts on this phone. No account, no upload, no internet permission."
    open val version = "Version"
    open fun files(n: Int) = if (n == 1) "1 file" else "$n files"
    open val edOpen = "Open PDF"
    open val edSave = "Save copy"
    open val edLoading = "Opening…"
    open val edEmptyTitle = "Write on a PDF, sign it or fill in its form"
    open val edEmptySub = "Add text, highlights, drawings and your signature. The original stays as it is; a copy is saved."
    open val edTools = mapOf("select" to "Select", "text" to "Text", "highlight" to "Highlight", "ink" to "Draw", "sign" to "Sign")
    open val edHints = mapOf(
        "select" to "Tap anything, the PDF's own text and images too. Drag to move, tap again to edit text.",
        "text" to "Tap where the text should start.",
        "highlight" to "Drag over what you want to highlight.",
        "ink" to "Draw with your finger or pen.",
        "sign" to "Pick a signature, then tap where it goes.",
    )
    open val edText = "Text"
    open val edSize = "Size"
    open val edUndo = "Undo"
    open val edDelete = "Delete"
    open val edEdit = "Edit"
    open val edNewSig = "New signature"
    open val edDraw = "Draw"
    open val edType = "Type"
    open val edTypeHint = "Type your name"
    open val edUseSig = "Use signature"
    open val edSigHint = "Saved only on this phone."
    open val edSaved = "PDF saved"
    open val edSuffix = "edited"
    open val ok = "OK"
    open val bigger = "Bigger"
    open val smaller = "Smaller"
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
        override val nav = mapOf("convert" to "Dönüştür", "edit" to "PDF düzenle", "pdf" to "PDF araçları", "history" to "Geçmiş", "settings" to "Ayarlar")
        override val add = "Dosya ekle"
        override val mergeTitle = "Tek PDF'te birleştir"
        override val mergeSub = "PDF ve görselleri ekleyin, sıralayın ve tek bir PDF olarak kaydedin."
        override val mergeEmpty = "Henüz dosya yok. Birleştirmek için PDF veya görsel ekleyin."
        override val mergeSave = "Birleştir ve kaydet"
        override val up = "Yukarı taşı"
        override val down = "Aşağı taşı"
        override val historyEmpty = "Dönüştürülen dosyalar burada görünür."
        override val historyClear = "Geçmişi temizle"
        override val appearance = "Görünüm"
        override val themes = mapOf("system" to "Sistem ayarını kullan", "light" to "Açık", "dark" to "Koyu (saf siyah)")
        override val output = "Kayıt yeri"
        override val outputHelp = "Dönüştürülen dosyaların kaydedileceği yer. Var olan dosyaların üzerine asla yazılmaz."
        override val notChosen = "Henüz seçilmedi"
        override val change = "Değiştir"
        override val about = "Hakkında"
        override val aboutText = "Dosyalar bu telefonda dönüştürülür. Hesap yok, yükleme yok, internet izni yok."
        override val version = "Sürüm"
        override fun files(n: Int) = "$n dosya"
        override val edOpen = "PDF aç"
        override val edSave = "Kopyayı kaydet"
        override val edLoading = "Açılıyor…"
        override val edEmptyTitle = "PDF'e yazın, imzalayın veya formunu doldurun"
        override val edEmptySub = "Metin, vurgu, çizim ve imzanızı ekleyin. Asıl dosya değişmez, bir kopyası kaydedilir."
        override val edTools = mapOf("select" to "Seç", "text" to "Metin", "highlight" to "Vurgula", "ink" to "Çiz", "sign" to "İmza")
        override val edHints = mapOf(
            "select" to "Her şeye dokunabilirsiniz, PDF'in kendi metin ve görsellerine de. Sürükleyerek taşıyın, metni düzenlemek için tekrar dokunun.",
            "text" to "Metnin başlayacağı yere dokunun.",
            "highlight" to "Vurgulamak istediğiniz yerin üzerinden sürükleyin.",
            "ink" to "Parmağınız veya kalemle çizin.",
            "sign" to "Bir imza seçin, sonra konacağı yere dokunun.",
        )
        override val edText = "Metin"
        override val edSize = "Boyut"
        override val edUndo = "Geri al"
        override val edDelete = "Sil"
        override val edEdit = "Düzenle"
        override val edNewSig = "Yeni imza"
        override val edDraw = "Çiz"
        override val edType = "Yaz"
        override val edTypeHint = "Adınızı yazın"
        override val edUseSig = "İmzayı kullan"
        override val edSigHint = "Yalnızca bu telefonda saklanır."
        override val edSaved = "PDF kaydedildi"
        override val edSuffix = "düzenlendi"
        override val ok = "Tamam"
        override val bigger = "Büyüt"
        override val smaller = "Küçült"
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
