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
    version: async () => "1.0.0",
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
