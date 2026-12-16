import { LANGS, initialLang, type Lang } from "./i18n";
import { backend, type FileInfo, type Update } from "./backend";
import { editorView, mountEditor, openPdf } from "./editor";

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
let filter: string = "all";

const app = document.getElementById("app")!;
const esc = (s: string) =>
  s.replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]!);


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

const LOGO = `<svg class="logo" viewBox="0 0 64 64" aria-hidden="true"><defs><linearGradient id="lg" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#7c6cff"/><stop offset="1" stop-color="#20c9a5"/></linearGradient></defs><rect class="lbg" x="1" y="1" width="62" height="62" rx="18" stroke-width="2"/><rect class="l1" x="12" y="14" width="26" height="32" rx="5"/><rect class="l2" x="19" y="18" width="26" height="32" rx="5"/><rect x="26" y="22" width="26" height="32" rx="5" fill="url(#lg)"/><path d="M32 38h14m-5-5 5 5-5 5" fill="none" stroke="#fff" stroke-width="3.5" stroke-linecap="round" stroke-linejoin="round"/></svg>`;

/** Kind colours (top, bottom of the gradient) and a small symbol drawn on the page. */
const KIND: Record<string, [string, string, string]> = {
  document: ["#4f86ff", "#2a5ad6", `<path d="M13 19h14M13 23.5h14M13 28h9" stroke="#fff" stroke-width="2" stroke-linecap="round"/>`],
  pdf: ["#ff5d62", "#d0303a", `<path d="M14 29c3-2 6-8 6-12 0-2-2-2-2 0 0 4 5 9 9 10 2 .4 2-1.5 0-1.5-4 0-10 2-13 3.5" fill="none" stroke="#fff" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"/>`],
  sheet: ["#2cbf74", "#138048", `<path d="M12 18h16v11H12zM12 22h16M12 25.5h16M18 18v11" fill="none" stroke="#fff" stroke-width="1.8" stroke-linejoin="round"/>`],
  slides: ["#ff9a4d", "#d65f12", `<rect x="12" y="18" width="16" height="10" rx="1.5" fill="none" stroke="#fff" stroke-width="1.8"/><path d="M20 28v3m-3 0h6" stroke="#fff" stroke-width="1.8" stroke-linecap="round"/>`],
  image: ["#b46bff", "#7c33d6", `<circle cx="16" cy="20" r="2" fill="#fff"/><path d="M11 30l6-6 4 4 3-3 5 5z" fill="#fff"/>`],
  video: ["#ff5a9a", "#c42a67", `<path d="M17 18.5v10l8.5-5z" fill="#fff"/>`],
  audio: ["#2fc6d9", "#0b8193", `<path d="M12 24v0M15 21v6M18 18v12M21 20v8M24 22v4M27 23v2" stroke="#fff" stroke-width="2" stroke-linecap="round"/>`],
  text: ["#8a90a6", "#545a70", `<path d="M14 18h12M20 18v12" stroke="#fff" stroke-width="2.2" stroke-linecap="round"/>`],
  archive: ["#e0a72a", "#b07a0c", `<path d="M20 15v3m0 2v3m0 2v2" stroke="#fff" stroke-width="2.4" stroke-linecap="round" stroke-dasharray="2 1"/><rect x="17" y="27" width="6" height="4" rx="1" fill="#fff"/>`],
  font: ["#6b6f86", "#3e4155", `<path d="M13 30l6-13h2l6 13M15.5 25h9" fill="none" stroke="#fff" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/>`],
  other: ["#8a90a6", "#545a70", ""],
};

function fileIcon(kind: string, ext: string) {
  const [a, b, sym] = KIND[kind] || KIND.other;
  const id = `g-${kind}`;
  return `<svg class="ficon" viewBox="0 0 40 48" aria-hidden="true"><defs><linearGradient id="${id}" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="${a}"/><stop offset="1" stop-color="${b}"/></linearGradient></defs><path d="M6 1h20l13 13v27a6 6 0 0 1-6 6H6a6 6 0 0 1-6-6V7a6 6 0 0 1 6-6z" fill="url(#${id})"/><path d="M26 1v8a5 5 0 0 0 5 5h8" fill="#fff" opacity=".35"/>${sym}<text x="20" y="42" text-anchor="middle" font-size="7.5" font-weight="800" fill="#fff" font-family="Inter, Segoe UI, sans-serif" letter-spacing=".3">${esc(ext.slice(0, 4).toUpperCase())}</text></svg>`;
}

const ICON = {
  upload: `<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 16V4m0 0-4.5 4.5M12 4l4.5 4.5M4 15v3a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-3" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>`,
  sun: `<svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="4" fill="none" stroke="currentColor" stroke-width="1.8"/><path d="M12 2v2m0 16v2M4.9 4.9l1.4 1.4m11.4 11.4 1.4 1.4M2 12h2m16 0h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"/></svg>`,
  moon: `<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M20 14.5A8 8 0 0 1 9.5 4a8 8 0 1 0 10.5 10.5z" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round"/></svg>`,
  auto: `<svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="8" fill="none" stroke="currentColor" stroke-width="1.8"/><path d="M12 4a8 8 0 0 1 0 16z" fill="currentColor"/></svg>`,
  x: `<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M6 6l12 12M18 6 6 18" stroke="currentColor" stroke-width="2" stroke-linecap="round"/></svg>`,
  check: `<svg viewBox="0 0 24 24" aria-hidden="true"><path d="m5 12.5 4.5 4.5L19 7.5" fill="none" stroke="currentColor" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"/></svg>`,
  folder: `<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linejoin="round"/></svg>`,
  retry: `<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M4 12a8 8 0 1 0 2.3-5.6M4 4v4h4" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/></svg>`,
};

const FILTERS = ["all", "document", "pdf", "sheet", "slides", "image", "video", "audio", "text", "archive", "font"] as const;
const NAV_ICON: Record<string, string> = {
  convert: `<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M4 8h14m-4-4 4 4-4 4M20 16H6m4-4-4 4 4 4" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"/></svg>`,
  edit: `<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M4 20h4L19 9l-4-4L4 16zM13.5 6.5l4 4" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linejoin="round" stroke-linecap="round"/></svg>`,
  pdf: `<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M8 3h7l4 4v10a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2zM15 3v4h4M3 8v11a2 2 0 0 0 2 2h9" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linejoin="round" stroke-linecap="round"/></svg>`,
  history: `<svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="8.5" fill="none" stroke="currentColor" stroke-width="1.7"/><path d="M12 7.5V12l3 2" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"/></svg>`,
  settings: `<svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="3" fill="none" stroke="currentColor" stroke-width="1.7"/><path d="M12 2.8v2.4m0 13.6v2.4M2.8 12h2.4m13.6 0h2.4M5.5 5.5l1.7 1.7m9.6 9.6 1.7 1.7M5.5 18.5l1.7-1.7m9.6-9.6 1.7-1.7" stroke="currentColor" stroke-width="1.7" stroke-linecap="round"/></svg>`,
};
const MORE = {
  plus: `<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 5v14M5 12h14" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"/></svg>`,
  up: `<svg viewBox="0 0 24 24" aria-hidden="true"><path d="m6 14 6-6 6 6" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"/></svg>`,
  down: `<svg viewBox="0 0 24 24" aria-hidden="true"><path d="m6 10 6 6 6-6" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"/></svg>`,
};

type Page = "convert" | "edit" | "pdf" | "history" | "settings";
let page: Page = "convert";
interface MergeItem { path: string; name: string; ext: string; kind: string; size: number }
let mergeList: MergeItem[] = [];
interface HistoryEntry { name: string; from: string; to: string; kind: string; out: string; at: number }
let history: HistoryEntry[] = JSON.parse(localStorage.getItem("history") || "[]");
let version = "";
backend.version().then((v) => { version = v; if (page === "settings") render(); });

function remember(i: Item) {
  for (const out of i.outputs) {
    history.unshift({ name: out.split(/[\\/]/).pop() || out, from: i.ext, to: i.target, kind: i.kind, out, at: Date.now() });
  }
  history = history.slice(0, 200);
  localStorage.setItem("history", JSON.stringify(history));
}

function commonTargets(): string[] {
  const waiting = visible().filter((i) => i.status !== "done");
  if (!waiting.length) return [];
  return waiting[0].targets.filter((tg) => waiting.every((i) => i.targets.includes(tg)));
}

function visible() {
  return filter === "all" ? items : items.filter((i) => i.kind === filter);
}

function nav() {
  return `<aside class="nav">
    <div class="brand">${LOGO}<span>Open Shift</span></div>
    ${(["convert", "edit", "pdf", "history", "settings"] as Page[]).map((p) =>
      `<button data-page="${p}" class="${p === page ? "on" : ""}" ${p === "settings" ? 'style="margin-top:auto"' : ""}>${NAV_ICON[p]}<span>${t.nav[p]}</span>${p === "convert" && items.length ? `<em>${items.length}</em>` : ""}</button>`).join("")}
    <div class="offline"><i></i>${t.offline}</div>
  </aside>`;
}

function row(i: Item) {
  const opts = i.targets.map((tg) => `<option value="${tg}" ${tg === i.target ? "selected" : ""}>${tg.toUpperCase()}</option>`).join("");
  const locked = busy || i.status === "done";
  const pct = i.status === "done" ? 100 : i.status === "running" ? Math.max(3, Math.round(i.progress * 100)) : 0;
  let st = t.queued;
  if (i.status === "running") st = i.progress > 0 ? t.pct(Math.round(i.progress * 100)) : t.running;
  else if (i.status === "done") st = t.done;
  else if (i.status === "error") st = `<span title="${esc(i.error || "")}">${esc(i.error || "error")}</span>`;
  const actions =
    i.status === "done"
      ? `<button class="icon" data-open="${i.id}" title="${t.open}" aria-label="${t.open}">${ICON.check}</button>
         <button class="icon" data-show="${i.id}" title="${t.show}" aria-label="${t.show}">${ICON.folder}</button>`
      : `<button class="icon" data-remove="${i.id}" title="${t.remove}" aria-label="${t.remove}" ${busy ? "disabled" : ""}>${ICON.x}</button>`;
  return `<li class="row ${i.status}" data-id="${i.id}">
    ${fileIcon(i.kind, i.ext)}
    <div class="meta"><b title="${esc(i.path)}">${esc(i.name)}</b><small>${size(i.size)}</small></div>
    <label class="select"><select data-target="${i.id}" ${locked ? "disabled" : ""} aria-label="${esc(i.name)}">${opts}</select></label>
    <div class="prog"><div class="track"><i class="${i.status === "running" && i.progress === 0 ? "indet" : ""}" style="width:${pct}%"></i></div><span class="st">${st}</span></div>
    <div class="acts">${actions}</div>
  </li>`;
}

function head(title: string, tools = "") {
  return `<div class="head"><h1>${title}</h1>${tools}</div>`;
}

function convertPage() {
  if (!items.length) {
    return head(t.nav.convert) + `<section class="drop" data-act="choose">
      <div class="drop-icon">${ICON.upload}</div>
      <h2>${t.dropTitle}</h2>
      <p>${t.dropSub}</p>
      <button class="accent" data-act="choose">${t.choose}</button>
      <div class="chips">${["PDF ⇄ DOCX", "DOCX → PDF", "XLSX → PDF", "PPTX → PDF", "HEIC → JPG", "PNG → WEBP", "MOV → MP4", "MP4 → MP3", "MD → DOCX"].map((c) => `<span>${c}</span>`).join("")}</div>
    </section>`;
  }
  const shown = visible();
  const common = commonTargets();
  const pending = shown.filter((i) => i.status !== "done");
  const current = pending.length && pending.every((i) => i.target === pending[0].target) ? pending[0].target : "";
  const waiting = items.filter((i) => i.status === "queued" || i.status === "error").length;
  const doneN = items.filter((i) => i.status === "done").length;
  const counts = new Map<string, number>();
  for (const i of items) counts.set(i.kind, (counts.get(i.kind) || 0) + 1);
  const tabs = FILTERS.filter((f) => f === "all" || counts.has(f));
  const canMerge = items.length > 1 && items.every((i) => i.mergeable);
  const tools = `<button class="std" data-act="choose" ${busy ? "disabled" : ""}>${MORE.plus}${t.add}</button>
    <label class="std sel">${t.convertAll}:
      <select data-act="all" ${busy || !common.length ? "disabled" : ""}>
        ${current ? "" : `<option value="">${t.mixed}</option>`}
        ${common.map((tg) => `<option value="${tg}" ${tg === current ? "selected" : ""}>${tg.toUpperCase()}</option>`).join("")}
      </select></label>
    <button class="std" data-act="clear" ${busy ? "disabled" : ""}>${t.clear}</button>`;
  const folderName = outDir || t.nextTo;
  return head(t.nav.convert, tools) +
    (tabs.length > 2 ? `<nav class="pivot">${tabs.map((f) => `<button data-filter="${f}" class="${f === filter ? "on" : ""}">${t.kinds[f]} <span>${f === "all" ? items.length : counts.get(f)}</span></button>`).join("")}</nav>` : "") +
    `<ul class="rows">${shown.map(row).join("")}</ul>
    <footer class="foot">
      <span class="muted">${t.saveTo}:</span>
      <button class="link" data-act="folder" title="${esc(outDir || "")}" ${busy ? "disabled" : ""}>${esc(folderName)}</button>
      ${outDir ? `<button class="link sm" data-act="nofolder">${t.reset}</button>` : ""}
      <span class="grow"></span>
      <span class="summary">${notice ? esc(notice) : t.progress(doneN, items.length)}</span>
      ${canMerge && !busy ? `<button class="std" data-act="merge">${t.combine}</button>` : ""}
      ${busy
        ? `<button class="std" data-act="cancel">${t.cancel}</button>`
        : `<button class="accent" data-act="convert" ${waiting ? "" : "disabled"}>${t.convert}${waiting ? ` (${waiting})` : ""}</button>`}
    </footer>`;
}

function pdfPage() {
  const rows = mergeList.map((m, n) => `<li class="row simple">
      <span class="num">${n + 1}</span>${fileIcon(m.kind, m.ext)}
      <div class="meta"><b title="${esc(m.path)}">${esc(m.name)}</b><small>${size(m.size)}</small></div>
      <div class="acts">
        <button class="icon" data-mup="${n}" title="${t.up}" aria-label="${t.up}" ${n === 0 ? "disabled" : ""}>${MORE.up}</button>
        <button class="icon" data-mdown="${n}" title="${t.down}" aria-label="${t.down}" ${n === mergeList.length - 1 ? "disabled" : ""}>${MORE.down}</button>
        <button class="icon" data-mrm="${n}" title="${t.remove}" aria-label="${t.remove}">${ICON.x}</button>
      </div></li>`).join("");
  return head(t.nav.pdf, `<button class="std" data-act="madd">${MORE.plus}${t.add}</button>${mergeList.length ? `<button class="std" data-act="mclear">${t.clear}</button>` : ""}`) +
    `<section class="card"><h2>${t.mergeTitle}</h2><p class="muted">${t.mergeSub}</p></section>
    ${mergeList.length ? `<ul class="rows">${rows}</ul>` : `<div class="empty muted">${t.mergeEmpty}</div>`}
    <footer class="foot"><span class="summary">${notice ? esc(notice) : t.files(mergeList.length)}</span><span class="grow"></span>
      <button class="accent" data-act="msave" ${mergeList.length > 1 ? "" : "disabled"}>${t.mergeSave}</button></footer>`;
}

function historyPage() {
  const fmt = new Intl.DateTimeFormat(lang, { dateStyle: "medium", timeStyle: "short" });
  const rows = history.map((h, n) => `<li class="row simple">
      ${fileIcon(h.kind, h.to)}
      <div class="meta"><b title="${esc(h.out)}">${esc(h.name)}</b><small>${h.from.toUpperCase()} → ${h.to.toUpperCase()} · ${fmt.format(h.at)}</small></div>
      <div class="acts">
        <button class="icon" data-hopen="${n}" title="${t.open}" aria-label="${t.open}">${ICON.check}</button>
        <button class="icon" data-hshow="${n}" title="${t.show}" aria-label="${t.show}">${ICON.folder}</button>
      </div></li>`).join("");
  return head(t.nav.history, history.length ? `<button class="std" data-act="hclear">${t.historyClear}</button>` : "") +
    (history.length ? `<ul class="rows">${rows}</ul>` : `<div class="empty muted">${t.historyEmpty}</div>`) +
    (notice ? `<footer class="foot"><span class="summary">${esc(notice)}</span></footer>` : "");
}

function settingsPage() {
  const th = localStorage.getItem("theme") || "system";
  return head(t.nav.settings) + `<section class="card set">
      <div><h2>${t.appearance}</h2></div>
      <div class="radios">${["system", "light", "dark"].map((v) => `<label><input type="radio" name="theme" value="${v}" ${v === th ? "checked" : ""}><span>${t.themes[v]}</span></label>`).join("")}</div>
    </section>
    <section class="card set row2">
      <div><h2>${t.language}</h2></div>
      <div class="seg">${(["tr", "en"] as Lang[]).map((l) => `<button data-lang="${l}" class="${l === lang ? "on" : ""}">${l === "tr" ? "Türkçe" : "English"}</button>`).join("")}</div>
    </section>
    <section class="card set row2">
      <div><h2>${t.output}</h2><p class="muted">${t.outputHelp}</p><p class="path">${esc(outDir || t.nextTo)}</p></div>
      <div class="btns"><button class="std" data-act="folder">${t.change}</button>${outDir ? `<button class="std" data-act="nofolder">${t.reset}</button>` : ""}</div>
    </section>
    <section class="card set row2">
      <div class="about">${LOGO}<div><h2>Open Shift</h2><p class="muted">${t.aboutText}</p></div></div>
      <span class="muted">${t.version} ${esc(version)}</span>
    </section>`;
}

function render() {
  document.documentElement.lang = lang;
  const body = page === "convert" ? convertPage() : page === "edit" ? editorView(t) : page === "pdf" ? pdfPage() : page === "history" ? historyPage() : settingsPage();
  app.innerHTML = nav() + `<main class="content ${page}">${body}</main><div class="dropveil"><div>${ICON.upload}<span>${t.dropHere}</span></div></div>`;
  if (page === "edit") mountEditor(app.querySelector(".content")!, t, (msg) => showToast(msg));
}

function updateRow(i: Item) {
  if (page !== "convert") return;
  const el = app.querySelector(`li[data-id="${i.id}"]`);
  if (el) el.outerHTML = row(i);
  const s = app.querySelector(".foot .summary");
  if (s) s.textContent = t.progress(items.filter((x) => x.status === "done").length, items.length);
}

function showToast(msg: string) {
  document.querySelector(".toast")?.remove();
  const el = document.createElement("div");
  el.className = "toast";
  el.textContent = msg;
  document.body.append(el);
  setTimeout(() => el.remove(), 3500);
}

async function addPaths(paths: string[]) {
  if (!paths.length) return;
  if (page === "edit") {
    const pdf = paths.find((p) => p.toLowerCase().endsWith(".pdf"));
    if (pdf) await openPdf(pdf);
    return;
  }
  const infos = await backend.inspect(paths);
  if (page === "pdf") {
    const known = new Set(mergeList.map((m) => m.path));
    for (const f of infos) if (f.mergeable && !known.has(f.path)) mergeList.push(f);
    notice = "";
    return render();
  }
  page = "convert";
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
  const was = i.status;
  Object.assign(i, { status: u.status, progress: u.progress, outputs: u.outputs, error: u.error ?? undefined });
  if (u.status === "done" && was !== "done") remember(i);
  if (busy && !items.some((x) => x.status === "running" || x.status === "queued")) {
    busy = false;
    const ok = items.filter((x) => x.status === "done").length;
    const bad = items.filter((x) => x.status === "error").length;
    notice = t.finished(ok, bad);
    render();
  } else updateRow(i);
}

async function safely(f: () => Promise<unknown>) {
  try {
    await f();
  } catch {
    notice = t.missing;
    render();
  }
}

async function mergeTo(paths: string[]) {
  const out = await backend.pickSave("combined.pdf");
  if (!out) return;
  try {
    const path = await backend.merge(paths, out);
    notice = t.merged;
    render();
    backend.reveal(path);
  } catch (err) {
    notice = String(err);
    render();
  }
}

function move(n: number, by: number) {
  const [m] = mergeList.splice(n, 1);
  mergeList.splice(n + by, 0, m);
  render();
}

app.addEventListener("click", async (e) => {
  const el = (e.target as HTMLElement).closest("button, [data-act]") as HTMLElement | null;
  if (!el || (el as HTMLButtonElement).disabled) return;
  const act = el.dataset.act;
  const d = el.dataset;
  if (d.page) {
    page = d.page as Page;
    notice = "";
    return render();
  }
  if (d.lang) {
    lang = d.lang as Lang;
    t = LANGS[lang];
    localStorage.setItem("lang", lang);
    return render();
  }
  if (d.filter) {
    filter = d.filter;
    return render();
  }
  if (d.remove) {
    items = items.filter((i) => i.id !== d.remove);
    if (!visible().length) filter = "all";
    return render();
  }
  if (d.open) return safely(() => backend.open(items.find((i) => i.id === d.open)!.outputs[0]));
  if (d.show) return safely(() => backend.reveal(items.find((i) => i.id === d.show)!.outputs[0]));
  if (d.hopen) return safely(() => backend.open(history[+d.hopen!].out));
  if (d.hshow) return safely(() => backend.reveal(history[+d.hshow!].out));
  if (d.mup) return move(+d.mup, -1);
  if (d.mdown) return move(+d.mdown, 1);
  if (d.mrm) {
    mergeList.splice(+d.mrm, 1);
    return render();
  }
  if ((act === "choose" || act === "madd") && !busy) return addPaths(await backend.pickFiles());
  if (act === "clear") {
    items = [];
    filter = "all";
    notice = "";
    return render();
  }
  if (act === "mclear") {
    mergeList = [];
    return render();
  }
  if (act === "hclear") {
    history = [];
    localStorage.removeItem("history");
    return render();
  }
  if (act === "folder") {
    const dir = await backend.pickFolder();
    if (dir) {
      outDir = dir;
      localStorage.setItem("outDir", dir);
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
  if (act === "merge") return mergeTo(items.map((i) => i.path));
  if (act === "msave") return mergeTo(mergeList.map((m) => m.path));
});

app.addEventListener("change", (e) => {
  const el = e.target as HTMLInputElement | HTMLSelectElement;
  if (el.name === "theme") {
    localStorage.setItem("theme", el.value);
    applyTheme();
    return;
  }
  if (el.dataset.target) {
    const i = items.find((x) => x.id === el.dataset.target)!;
    i.target = el.value;
    prefs[i.ext] = el.value;
    localStorage.setItem("targets", JSON.stringify(prefs));
    render();
  } else if (el.dataset.act === "all" && el.value) {
    for (const i of visible()) if (i.status !== "done" && i.targets.includes(el.value)) {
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
