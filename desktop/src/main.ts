import { LANGS, initialLang, type Lang } from "./i18n";
import { backend, type FileInfo, type Update } from "./backend";

type Status = "queued" | "running" | "done" | "error";
interface Item extends FileInfo {
  id: string;
  target: string;
  status: Status;
  progress: number;
  outputs: string[];
  error?: string;
}

let lang: Lang = initialLang();
let t = LANGS[lang];
let items: Item[] = [];
let outDir: string | null = localStorage.getItem("outDir") || null;
let busy = false;
let notice = "";
let seq = 0;

const app = document.getElementById("app")!;
const esc = (s: string) =>
  s.replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]!);

const KIND_LABEL: Record<string, string> = {
  pdf: "PDF", document: "DOC", sheet: "XLS", slides: "PPT", image: "IMG", video: "VID", audio: "AUD", text: "TXT",
};

/** Remembered choice per source format, e.g. docx -> pdf. */
const prefs: Record<string, string> = JSON.parse(localStorage.getItem("targets") || "{}");

function size(n: number) {
  if (n < 1024) return `${n} B`;
  const u = ["KB", "MB", "GB"];
  let i = -1;
  do {
    n /= 1024;
    i++;
  } while (n >= 1024 && i < u.length - 1);
  return `${n.toFixed(n < 10 ? 1 : 0)} ${u[i]}`;
}

function applyTheme() {
  const th = localStorage.getItem("theme") || "system";
  const dark = th === "dark" || (th === "system" && matchMedia("(prefers-color-scheme: dark)").matches);
  document.documentElement.dataset.theme = dark ? "dark" : "light";
}
matchMedia("(prefers-color-scheme: dark)").addEventListener("change", applyTheme);
applyTheme();

const ICON = {
  logo: `<svg viewBox="0 0 32 32" aria-hidden="true"><defs><linearGradient id="lg" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#7c6cff"/><stop offset="1" stop-color="#20c9a5"/></linearGradient></defs><rect width="32" height="32" rx="9" fill="url(#lg)"/><path d="M9 12h11l-3-3M23 20H12l3 3" fill="none" stroke="#fff" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"/></svg>`,
  upload: `<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 16V4m0 0-4.5 4.5M12 4l4.5 4.5M4 15v3a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-3" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"/></svg>`,
  sun: `<svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="4" fill="none" stroke="currentColor" stroke-width="1.8"/><path d="M12 2v2m0 16v2M4.9 4.9l1.4 1.4m11.4 11.4 1.4 1.4M2 12h2m16 0h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"/></svg>`,
  moon: `<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M20 14.5A8 8 0 0 1 9.5 4a8 8 0 1 0 10.5 10.5z" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round"/></svg>`,
  x: `<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M6 6l12 12M18 6 6 18" stroke="currentColor" stroke-width="2" stroke-linecap="round"/></svg>`,
  check: `<svg viewBox="0 0 24 24" aria-hidden="true"><path d="m5 12.5 4.5 4.5L19 7.5" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round"/></svg>`,
  folder: `<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round"/></svg>`,
  arrow: `<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M5 12h14m-5-5 5 5-5 5" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>`,
};

function commonTargets(): string[] {
  const waiting = items.filter((i) => i.status !== "done");
  if (!waiting.length) return [];
  return waiting[0].targets.filter((tg) => waiting.every((i) => i.targets.includes(tg)));
}

function header() {
  const th = localStorage.getItem("theme") || "system";
  const dark = document.documentElement.dataset.theme === "dark";
  return `<header class="bar">
    <div class="brand">${ICON.logo}<span>Open Shift</span><small>${t.offline}</small></div>
    <div class="tools">
      <div class="seg" role="group" aria-label="${t.language}">
        ${(["en", "tr"] as Lang[]).map((l) => `<button data-lang="${l}" class="${l === lang ? "on" : ""}">${l.toUpperCase()}</button>`).join("")}
      </div>
      <button class="icon" data-act="theme" title="${t.theme}: ${th}">${dark ? ICON.moon : ICON.sun}</button>
    </div>
  </header>`;
}

function empty() {
  return `<section class="drop" data-act="choose">
    <div class="drop-icon">${ICON.upload}</div>
    <h1>${t.dropTitle}</h1>
    <p>${t.dropSub}</p>
    <button class="primary" data-act="choose">${t.choose}</button>
    <div class="chips">
      ${["PDF ⇄ DOCX", "DOCX → PDF", "XLSX → PDF", "PPTX → PDF", "HEIC → JPG", "PNG → WEBP", "MOV → MP4", "MP4 → MP3", "MD → DOCX"]
        .map((c) => `<span>${c}</span>`).join("")}
    </div>
  </section>`;
}

function row(i: Item) {
  const opts = i.targets.map((tg) => `<option value="${tg}" ${tg === i.target ? "selected" : ""}>${tg.toUpperCase()}</option>`).join("");
  let state = "";
  if (i.status === "running") {
    state = `<div class="prog ${i.progress > 0 ? "" : "indet"}"><i style="width:${Math.round(i.progress * 100)}%"></i></div>`;
  } else if (i.status === "done") {
    state = `<span class="ok">${ICON.check}${t.done}</span>
      <button class="link" data-open="${i.id}">${t.open}</button>
      <button class="link" data-show="${i.id}">${t.show}</button>`;
  } else if (i.status === "error") {
    state = `<span class="err" title="${esc(i.error || "")}">${esc(i.error || "error")}</span>`;
  } else {
    state = `<span class="muted">${t.queued}</span>`;
  }
  return `<li class="row ${i.status}" data-id="${i.id}">
    <span class="badge k-${i.kind}">${KIND_LABEL[i.kind] || "FILE"}</span>
    <div class="meta"><b title="${esc(i.path)}">${esc(i.name)}</b><small>${i.ext.toUpperCase()} · ${size(i.size)}</small></div>
    <div class="to">${ICON.arrow}<select data-target="${i.id}" ${busy || i.status === "done" ? "disabled" : ""}>${opts}</select></div>
    <div class="state">${state}</div>
    <button class="icon sm" data-remove="${i.id}" title="${t.remove}" ${busy ? "disabled" : ""}>${ICON.x}</button>
  </li>`;
}

function list() {
  const common = commonTargets();
  const allSame = common.length && items.filter((i) => i.status !== "done").every((i) => i.target === items.find((x) => x.status !== "done")!.target);
  const current = allSame ? items.find((x) => x.status !== "done")!.target : "";
  const waiting = items.filter((i) => i.status === "queued" || i.status === "error").length;
  const canMerge = items.length > 1 && items.every((i) => i.mergeable);
  const folderName = outDir ? outDir.split(/[\\/]/).filter(Boolean).pop() : t.nextTo;
  return `<section class="work">
    <div class="toolbar">
      <label class="all">${t.convertAll}
        <select data-act="all" ${busy || !common.length ? "disabled" : ""}>
          ${current ? "" : `<option value="">${t.mixed}</option>`}
          ${common.map((tg) => `<option value="${tg}" ${tg === current ? "selected" : ""}>${tg.toUpperCase()}</option>`).join("")}
        </select>
      </label>
      <span class="grow"></span>
      <button class="ghost" data-act="choose" ${busy ? "disabled" : ""}>${t.add}</button>
      <button class="ghost" data-act="clear" ${busy ? "disabled" : ""}>${t.clear}</button>
    </div>
    <ul class="list">${items.map(row).join("")}</ul>
    <footer class="foot">
      <div class="dest">${ICON.folder}<span>${t.saveTo}</span>
        <button class="chip" data-act="folder" title="${esc(outDir || "")}" ${busy ? "disabled" : ""}>${esc(folderName || "")}</button>
        ${outDir ? `<button class="icon sm" data-act="nofolder" title="${t.nextTo}">${ICON.x}</button>` : ""}
      </div>
      <span class="grow muted">${esc(notice) || t.files(items.length)}</span>
      ${canMerge && !busy ? `<button class="ghost" data-act="merge">${t.combine}</button>` : ""}
      ${busy
        ? `<button class="danger" data-act="cancel">${t.cancel}</button>`
        : `<button class="primary" data-act="convert" ${waiting ? "" : "disabled"}>${t.convert}${waiting ? ` (${waiting})` : ""}</button>`}
    </footer>
  </section>`;
}

function render() {
  document.documentElement.lang = lang;
  app.innerHTML = header() + (items.length ? list() : empty()) + `<div class="dropveil"><div>${ICON.upload}<span>${t.dropHere}</span></div></div>`;
}

function updateRow(i: Item) {
  const el = app.querySelector(`li[data-id="${i.id}"]`);
  if (el) el.outerHTML = row(i);
}

async function addPaths(paths: string[]) {
  if (!paths.length) return;
  const infos = await backend.inspect(paths);
  const known = new Set(items.map((i) => i.path));
  let added = 0;
  for (const f of infos) {
    if (known.has(f.path)) continue;
    const pref = prefs[f.ext];
    items.push({ ...f, id: String(++seq), target: pref && f.targets.includes(pref) ? pref : f.targets[0], status: "queued", progress: 0, outputs: [] });
    added++;
  }
  const skipped = paths.length - infos.length;
  notice = skipped > 0 && added < paths.length ? t.unsupported(skipped) : "";
  render();
}

async function start() {
  const jobs = items.filter((i) => i.status === "queued" || i.status === "error");
  if (!jobs.length) return;
  busy = true;
  notice = "";
  for (const j of jobs) Object.assign(j, { status: "queued", progress: 0, error: undefined });
  render();
  await backend.convert(jobs.map((j) => ({ id: j.id, input: j.path, target: j.target })), outDir);
}

function onUpdate(u: Update) {
  const i = items.find((x) => x.id === u.id);
  if (!i) return;
  Object.assign(i, { status: u.status, progress: u.progress, outputs: u.outputs, error: u.error ?? undefined });
  if (busy && !items.some((x) => x.status === "running" || (x.status === "queued"))) {
    busy = false;
    const ok = items.filter((x) => x.status === "done").length;
    const bad = items.filter((x) => x.status === "error").length;
    notice = t.finished(ok, bad);
    render();
  } else updateRow(i);
}

app.addEventListener("click", async (e) => {
  const el = (e.target as HTMLElement).closest("button, [data-act]") as HTMLElement | null;
  if (!el || (el as HTMLButtonElement).disabled) return;
  const act = el.dataset.act;
  if (el.dataset.lang) {
    lang = el.dataset.lang as Lang;
    t = LANGS[lang];
    localStorage.setItem("lang", lang);
    return render();
  }
  if (el.dataset.remove) {
    items = items.filter((i) => i.id !== el.dataset.remove);
    return render();
  }
  if (el.dataset.open) return backend.open(items.find((i) => i.id === el.dataset.open)!.outputs[0]);
  if (el.dataset.show) return backend.reveal(items.find((i) => i.id === el.dataset.show)!.outputs[0]);
  if (act === "choose" && !busy) return addPaths(await backend.pickFiles());
  if (act === "clear") {
    items = [];
    notice = "";
    return render();
  }
  if (act === "theme") {
    const order = ["system", "light", "dark"];
    const cur = localStorage.getItem("theme") || "system";
    localStorage.setItem("theme", order[(order.indexOf(cur) + 1) % 3]);
    applyTheme();
    return render();
  }
  if (act === "folder") {
    const d = await backend.pickFolder();
    if (d) {
      outDir = d;
      localStorage.setItem("outDir", d);
      render();
    }
    return;
  }
  if (act === "nofolder") {
    outDir = null;
    localStorage.removeItem("outDir");
    return render();
  }
  if (act === "convert") return start();
  if (act === "cancel") return backend.cancel();
  if (act === "merge") {
    const out = await backend.pickSave("combined.pdf");
    if (!out) return;
    try {
      const path = await backend.merge(items.map((i) => i.path), out);
      notice = t.merged;
      render();
      backend.reveal(path);
    } catch (err) {
      notice = String(err);
      render();
    }
  }
});

app.addEventListener("change", (e) => {
  const el = e.target as HTMLSelectElement;
  if (el.dataset.target) {
    const i = items.find((x) => x.id === el.dataset.target)!;
    i.target = el.value;
    prefs[i.ext] = el.value;
    localStorage.setItem("targets", JSON.stringify(prefs));
    render();
  } else if (el.dataset.act === "all" && el.value) {
    for (const i of items) if (i.status !== "done" && i.targets.includes(el.value)) {
      i.target = el.value;
      prefs[i.ext] = el.value;
    }
    localStorage.setItem("targets", JSON.stringify(prefs));
    render();
  }
});

backend.onUpdate(onUpdate);
backend.onDrop(
  (over) => document.body.classList.toggle("dragging", over),
  (paths) => {
    if (!busy) addPaths(paths);
  },
);
render();
