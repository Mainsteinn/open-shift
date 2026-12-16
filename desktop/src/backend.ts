import { invoke } from "@tauri-apps/api/core";
import { listen } from "@tauri-apps/api/event";
import { getCurrentWebview } from "@tauri-apps/api/webview";
import { open, save } from "@tauri-apps/plugin-dialog";
import { openPath, revealItemInDir } from "@tauri-apps/plugin-opener";
import { getVersion } from "@tauri-apps/api/app";

export interface FileInfo {
  path: string;
  name: string;
  ext: string;
  size: number;
  kind: string;
  targets: string[];
  mergeable: boolean;
}
export interface Update {
  id: string;
  status: "queued" | "running" | "done" | "error";
  progress: number;
  outputs: string[];
  error: string | null;
}
export interface PdfField {
  name: string;
  type: string;
  value: string | boolean;
  box: [number, number, number, number];
  xref: number;
  options?: string[];
}
/** Something already on a page: a line of text, an image or a vector drawing. */
export interface PdfObject {
  id: string;
  kind: "text" | "image" | "drawing";
  box: [number, number, number, number];
  bg: string;
  text?: string;
  size?: number;
  color?: string;
  bold?: boolean;
  font?: "sans" | "serif";
  baseline?: number;
}
export interface PdfPage {
  image: string;
  w: number;
  h: number;
  fields: PdfField[];
  objects: PdfObject[];
}
interface Job {
  id: string;
  input: string;
  target: string;
}

const tauri = {
  inspect: (paths: string[]) => invoke<FileInfo[]>("inspect", { paths }),
  convert: (jobs: Job[], outDir: string | null) => invoke<void>("convert", { jobs, outDir }),
  cancel: () => invoke<void>("cancel"),
  merge: (paths: string[], output: string) => invoke<string>("merge_pdf", { paths, output }),
  pickFiles: async () => {
    const r = await open({ multiple: true, directory: false });
    return r ? (Array.isArray(r) ? r : [r]) : [];
  },
  pickFolder: async () => {
    const r = await open({ directory: true });
    return typeof r === "string" ? r : null;
  },
  pickSave: (name: string) => save({ defaultPath: name, filters: [{ name: "PDF", extensions: ["pdf"] }] }),
  pickPdf: async () => {
    const r = await open({ multiple: false, directory: false, filters: [{ name: "PDF", extensions: ["pdf"] }] });
    return typeof r === "string" ? r : null;
  },
  pdfOpen: async (path: string) => JSON.parse(await invoke<string>("pdf_open", { path })) as PdfPage[],
  pdfSave: (path: string, edits: unknown, output: string) => invoke<string>("pdf_save", { path, edits, output }),
  version: () => getVersion(),
  open: (p: string) => openPath(p),
  reveal: (p: string) => revealItemInDir(p),
  onUpdate: (cb: (u: Update) => void) => listen<Update>("job", (e) => cb(e.payload)),
  onDrop: (over: (on: boolean) => void, drop: (paths: string[]) => void) =>
    getCurrentWebview().onDragDropEvent((e) => {
      const p = e.payload;
      if (p.type === "enter" || p.type === "over") over(true);
      else {
        over(false);
        if (p.type === "drop") drop(p.paths);
      }
    }),
};

/** A drawn A4 page for the browser preview of the PDF editor. */
function samplePage(n: number): PdfPage {
  const c = document.createElement("canvas");
  c.width = 1000;
  c.height = 1414;
  const g = c.getContext("2d")!;
  g.fillStyle = "#fff";
  g.fillRect(0, 0, c.width, c.height);
  g.fillStyle = "#1b1b1b";
  g.font = "600 44px Segoe UI, sans-serif";
  g.fillText(n ? "Terms and conditions" : "Service agreement", 110, 170);
  g.fillStyle = "#8a8a8a";
  for (let i = 0; i < 22; i++) g.fillRect(110, 260 + i * 42 + (i > 6 ? 120 : 0), 780 - ((i * 53) % 240), 12);
  g.font = "28px Segoe UI, sans-serif";
  g.fillStyle = "#333";
  if (!n) {
    g.fillText("Full name", 110, 1140);
    g.fillText("City", 560, 1140);
    g.fillText("I accept the terms", 160, 1250);
  }
  const fields: PdfField[] = n ? [] : [
    { name: "name", type: "text", value: "", box: [0.11, 0.815, 0.38, 0.03], xref: 1 },
    { name: "city", type: "combobox", value: "", box: [0.56, 0.815, 0.33, 0.03], xref: 2, options: ["Ankara", "İstanbul", "İzmir"] },
    { name: "accept", type: "checkbox", value: false, box: [0.11, 0.868, 0.025, 0.018], xref: 3 },
  ];
  const objects: PdfObject[] = [
    { id: "t0", kind: "text", box: [0.11, 0.092, 0.42, 0.034], bg: "#ffffff", text: n ? "Terms and conditions" : "Service agreement", size: 26, color: "#1b1b1b", bold: true, font: "sans", baseline: 0.12 },
    ...Array.from({ length: 22 }, (_, i): PdfObject => ({
      id: `d${i}`, kind: "drawing", box: [0.11, (260 + i * 42 + (i > 6 ? 120 : 0)) / 1414, (780 - ((i * 53) % 240)) / 1000, 12 / 1414], bg: "#ffffff",
    })),
  ];
  return { image: c.toDataURL("image/jpeg", 0.85), w: 595, h: 842, fields, objects };
}

/** Browser preview without the desktop shell (used for screenshots). */
function preview(): typeof tauri {
  const sample: FileInfo[] = [
    { path: "C:/Users/me/Documents/Annual report.docx", name: "Annual report.docx", ext: "docx", size: 2_481_220, kind: "document", targets: ["pdf", "odt", "rtf", "txt", "html", "epub", "doc", "md", "png", "jpg"], mergeable: false },
    { path: "C:/Users/me/Documents/Contract.pdf", name: "Contract.pdf", ext: "pdf", size: 812_004, kind: "pdf", targets: ["docx", "odt", "txt", "md", "png", "jpg", "webp", "tiff"], mergeable: true },
    { path: "C:/Users/me/Documents/Budget 2027.xlsx", name: "Budget 2027.xlsx", ext: "xlsx", size: 145_330, kind: "sheet", targets: ["pdf", "ods", "csv", "html", "xls"], mergeable: false },
    { path: "C:/Users/me/Pictures/IMG_2041.heic", name: "IMG_2041.heic", ext: "heic", size: 3_920_118, kind: "image", targets: ["png", "jpg", "webp", "gif", "bmp", "tiff", "ico", "avif", "pdf"], mergeable: true },
    { path: "C:/Users/me/Videos/Holiday.mov", name: "Holiday.mov", ext: "mov", size: 418_221_904, kind: "video", targets: ["mp4", "mkv", "webm", "avi", "gif", "mp3", "wav", "m4a", "ogg", "flac"], mergeable: false },
    { path: "C:/Users/me/Music/Interview.wav", name: "Interview.wav", ext: "wav", size: 61_005_312, kind: "audio", targets: ["mp3", "flac", "m4a", "aac", "ogg", "opus", "aiff"], mergeable: false },
  ];
  let cb: (u: Update) => void = () => {};
  return {
    inspect: async (paths) => sample.filter((s) => paths.includes(s.path)),
    convert: async (jobs) => {
      jobs.forEach((j, n) => {
        let p = 0;
        const tick = setInterval(() => {
          p += 0.07 + n * 0.01;
          if (p >= 1) {
            clearInterval(tick);
            cb({ id: j.id, status: "done", progress: 1, outputs: [j.input], error: null });
          } else cb({ id: j.id, status: "running", progress: p, outputs: [], error: null });
        }, 120);
      });
    },
    cancel: async () => {},
    merge: async () => "",
    pickFiles: async () => sample.map((s) => s.path),
    pickFolder: async () => null,
    pickSave: async () => null,
    pickPdf: async () => "C:/Users/me/Documents/Contract.pdf",
    pdfOpen: async () => [0, 1].map((n) => samplePage(n)),
    pdfSave: async () => "",
    version: async () => "1.0.1",
    open: async () => {},
    reveal: async () => {},
    onUpdate: async (f) => {
      cb = f;
      return () => {};
    },
    onDrop: async () => () => {},
  };
}

export const backend = "__TAURI_INTERNALS__" in window ? tauri : preview();
