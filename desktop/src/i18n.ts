const en = {
  dropTitle: "Drop files or folders here",
  dropSub: "Documents, PDFs, spreadsheets, slides, images, audio and video. Everything stays on this computer.",
  choose: "Choose files",
  add: "Add files",
  clear: "Clear",
  convertAll: "Convert all to",
  mixed: "Choose…",
  saveTo: "Save to",
  nextTo: "Same folder",
  pickFolder: "Choose folder…",
  convert: "Convert",
  cancel: "Cancel",
  combine: "Combine into one PDF",
  queued: "Ready",
  running: "Converting…",
  done: "Done",
  open: "Open",
  show: "Show in folder",
  remove: "Remove",
  files: (n: number) => (n === 1 ? "1 file" : `${n} files`),
  finished: (ok: number, bad: number) => (bad ? `${ok} converted, ${bad} failed` : `${ok} converted`),
  unsupported: (n: number) => `${n} file(s) skipped: format not supported`,
  merged: "PDF created",
  theme: "Theme",
  language: "Language",
  dropHere: "Drop to add",
  offline: "Works offline",
  dropMore: "Drop more files or folders",
  dropKinds: "Documents, PDFs, spreadsheets, slides, images, audio, video, archives and fonts",
  progress: (done: number, total: number) => `${done} / ${total} done`,
  reset: "reset",
  pct: (n: number) => `${n}%`,
  kinds: {
    all: "All", document: "Documents", pdf: "PDF", sheet: "Spreadsheets", slides: "Slides",
    image: "Images", video: "Video", audio: "Audio", text: "Text", archive: "Archives", font: "Fonts",
  } as Record<string, string>,
};
export type Strings = typeof en;

const tr: Strings = {
  dropTitle: "Dosya veya klasörleri buraya bırakın",
  dropSub: "Belgeler, PDF, tablolar, sunumlar, görseller, ses ve video. Hiçbir şey bu bilgisayardan çıkmaz.",
  choose: "Dosya seç",
  add: "Dosya ekle",
  clear: "Temizle",
  convertAll: "Hepsini çevir",
  mixed: "Seçin…",
  saveTo: "Kayıt yeri",
  nextTo: "Aynı klasör",
  pickFolder: "Klasör seç…",
  convert: "Dönüştür",
  cancel: "İptal",
  combine: "Tek PDF'te birleştir",
  queued: "Hazır",
  running: "Dönüştürülüyor…",
  done: "Tamam",
  open: "Aç",
  show: "Klasörde göster",
  remove: "Kaldır",
  files: (n: number) => `${n} dosya`,
  finished: (ok: number, bad: number) => (bad ? `${ok} dönüştürüldü, ${bad} başarısız` : `${ok} dönüştürüldü`),
  unsupported: (n: number) => `${n} dosya atlandı: biçim desteklenmiyor`,
  merged: "PDF oluşturuldu",
  theme: "Tema",
  language: "Dil",
  dropHere: "Eklemek için bırakın",
  offline: "Çevrimdışı çalışır",
  dropMore: "Daha fazla dosya veya klasör bırakın",
  dropKinds: "Belge, PDF, tablo, sunum, görsel, ses, video, arşiv ve yazı tipi",
  progress: (done: number, total: number) => `${done} / ${total} tamamlandı`,
  reset: "sıfırla",
  pct: (n: number) => `%${n}`,
  kinds: {
    all: "Tümü", document: "Belgeler", pdf: "PDF", sheet: "Tablolar", slides: "Sunumlar",
    image: "Görseller", video: "Video", audio: "Ses", text: "Metin", archive: "Arşivler", font: "Yazı tipleri",
  },
};

export const LANGS = { en, tr } as const;
export type Lang = keyof typeof LANGS;

export function initialLang(): Lang {
  const saved = localStorage.getItem("lang");
  if (saved === "en" || saved === "tr") return saved;
  return navigator.language.toLowerCase().startsWith("tr") ? "tr" : "en";
}
