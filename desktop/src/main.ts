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

function commonTargets(): string[] {
  const waiting = visible().filter((i) => i.status !== "done");
  if (!waiting.length) return [];
  return waiting[0].targets.filter((tg) => waiting.every((i) => i.targets.includes(tg)));
}

function visible() {
  return filter === "all" ? items : items.filter((i) => i.kind === filter);
}

function header() {
  const th = localStorage.getItem("theme") || "system";
  return `<header class="bar">
    <div class="brand">${LOGO}<span>Open Shift</span></div>
    <div class="tools">
      <span class="status"><i></i>${t.offline}</span>
      <div class="seg" role="group" aria-label="${t.language}">
        ${(["tr", "en"] as Lang[]).map((l) => `<button data-lang="${l}" class="${l === lang ? "on" : ""}">${l.toUpperCase()}</button>`).join("")}
      </div>
      <button class="icon" data-act="theme" title="${t.theme}" aria-label="${t.theme}">${th === "dark" ? ICON.moon : th === "light" ? ICON.sun : ICON.auto}</button>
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

function card(i: Item) {
  const opts = i.targets.map((tg) => `<option value="${tg}" ${tg === i.target ? "selected" : ""}>→ ${tg.toUpperCase()}</option>`).join("");
  let sub = `${size(i.size)} · `;
  if (i.status === "running") sub += i.progress > 0 ? t.pct(Math.round(i.progress * 100)) : t.running;
  else if (i.status === "done") sub += t.done;
  else if (i.status === "error") sub = `<span class="err" title="${esc(i.error || "")}">${esc(i.error || "error")}</span>`;
  else sub += t.queued;
  const locked = busy || i.status === "done";
  const actions =
    i.status === "done"
      ? `<button class="act ok" data-open="${i.id}" title="${t.open}" aria-label="${t.open}">${ICON.check}</button>
         <button class="act" data-show="${i.id}" title="${t.show}" aria-label="${t.show}">${ICON.folder}</button>`
      : `<button class="act rm" data-remove="${i.id}" title="${t.remove}" aria-label="${t.remove}" ${busy ? "disabled" : ""}>${ICON.x}</button>`;
  const pct = i.status === "done" ? 100 : i.status === "running" ? Math.max(4, Math.round(i.progress * 100)) : 0;
  return `<li class="card ${i.status}" data-id="${i.id}">
    ${fileIcon(i.kind, i.ext)}
    <div class="meta"><b title="${esc(i.path)}">${esc(i.name)}</b><small>${sub}</small></div>
    <label class="pill ${i.status === "done" ? "done" : ""}"><select data-target="${i.id}" ${locked ? "disabled" : ""} aria-label="${esc(i.name)}">${opts}</select></label>
    ${actions}
    <i class="line ${i.status === "running" && i.progress === 0 ? "indet" : ""}" style="width:${pct}%"></i>
  </li>`;
}

function ring(frac: number) {
  const c = 2 * Math.PI * 14;
  return `<svg class="ring" viewBox="0 0 36 36" aria-hidden="true"><circle cx="18" cy="18" r="14"/><circle cx="18" cy="18" r="14" class="fg" stroke-dasharray="${c.toFixed(1)}" stroke-dashoffset="${(c * (1 - frac)).toFixed(1)}" transform="rotate(-90 18 18)"/></svg>`;
}

function list() {
  const shown = visible();
  const common = commonTargets();
  const pending = shown.filter((i) => i.status !== "done");
  const current = pending.length && pending.every((i) => i.target === pending[0].target) ? pending[0].target : "";
  const waiting = items.filter((i) => i.status === "queued" || i.status === "error").length;
  const doneN = items.filter((i) => i.status === "done").length;
  const frac = items.length ? items.reduce((s, i) => s + (i.status === "done" ? 1 : i.status === "running" ? i.progress : 0), 0) / items.length : 0;
  const canMerge = items.length > 1 && items.every((i) => i.mergeable);
  const counts = new Map<string, number>();
  for (const i of items) counts.set(i.kind, (counts.get(i.kind) || 0) + 1);
  const tabs = FILTERS.filter((f) => f === "all" || counts.has(f));
  const folderName = outDir ? outDir.split(/[\\/]/).filter(Boolean).pop() : t.nextTo;
  return `<section class="strip" data-act="choose">
      <span class="strip-icon">${ICON.upload}</span>
      <span class="strip-text"><b>${t.dropMore}</b><small>${t.dropKinds}</small></span>
      <button class="ghost sm" data-act="choose" ${busy ? "disabled" : ""}>${t.choose}</button>
    </section>
    <nav class="tabs">
      ${tabs.length > 2 ? tabs.map((f) => `<button data-filter="${f}" class="${f === filter ? "on" : ""}">${t.kinds[f]}<span>${f === "all" ? items.length : counts.get(f)}</span></button>`).join("") : ""}
      <span class="grow"></span>
      <label class="all">${t.convertAll}
        <select data-act="all" ${busy || !common.length ? "disabled" : ""}>
          ${current ? "" : `<option value="">${t.mixed}</option>`}
          ${common.map((tg) => `<option value="${tg}" ${tg === current ? "selected" : ""}>${tg.toUpperCase()}</option>`).join("")}
        </select>
      </label>
      <button class="ghost sm" data-act="clear" ${busy ? "disabled" : ""}>${t.clear}</button>
    </nav>
    <ul class="grid">${shown.map(card).join("")}</ul>
    <footer class="dock">
      ${ring(frac)}
      <div class="dock-text">
        <b>${notice ? esc(notice) : t.progress(doneN, items.length)}</b>
        <small>${t.saveTo}: <button class="link" data-act="folder" title="${esc(outDir || "")}" ${busy ? "disabled" : ""}>${esc(folderName || "")}</button>${outDir ? ` · <button class="link" data-act="nofolder">${t.reset}</button>` : ""}</small>
      </div>
      <span class="grow"></span>
      ${canMerge && !busy ? `<button class="ghost" data-act="merge">${t.combine}</button>` : ""}
      ${busy
        ? `<button class="danger" data-act="cancel">${t.cancel}</button>`
        : `<button class="primary" data-act="convert" ${waiting ? "" : "disabled"}>${t.convert}${waiting ? ` · ${waiting}` : ""}</button>`}
    </footer>`;
}

function render() {
  document.documentElement.lang = lang;
  app.innerHTML = `<div class="glow a"></div><div class="glow b"></div>` + header() + (items.length ? `<main class="work">${list()}</main>` : empty()) + `<div class="dropveil"><div>${ICON.upload}<span>${t.dropHere}</span></div></div>`;
}

function updateRow(i: Item) {
  const el = app.querySelector(`li[data-id="${i.id}"]`);
  if (el) el.outerHTML = card(i);
  const dock = app.querySelector(".dock");
  if (dock) {
    const frac = items.reduce((s, x) => s + (x.status === "done" ? 1 : x.status === "running" ? x.progress : 0), 0) / items.length;
    dock.querySelector(".ring")!.outerHTML = ring(frac);
    dock.querySelector(".dock-text b")!.textContent = t.progress(items.filter((x) => x.status === "done").length, items.length);
  }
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
  if (el.dataset.filter) {
    filter = el.dataset.filter;
    return render();
  }
  if (el.dataset.remove) {
    items = items.filter((i) => i.id !== el.dataset.remove);
    if (!visible().length) filter = "all";
    return render();
  }
  if (el.dataset.open) return backend.open(items.find((i) => i.id === el.dataset.open)!.outputs[0]);
  if (el.dataset.show) return backend.reveal(items.find((i) => i.id === el.dataset.show)!.outputs[0]);
  if (act === "choose" && !busy) return addPaths(await backend.pickFiles());
  if (act === "clear") {
    items = [];
    filter = "all";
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
