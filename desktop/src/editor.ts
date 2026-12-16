/**
 * PDF editor: write text, highlight, draw and sign on top of a PDF, fill its form fields, and
 * remove, move or rewrite what the PDF already holds (lines of text, images, drawings).
 * Everything is kept as fractions of the visible page and written into a copy of the file on save.
 */
import { backend, type PdfObject, type PdfPage } from "./backend";
import type { Strings } from "./i18n";

type Tool = "select" | "text" | "highlight" | "ink" | "sign";
interface Mark {
  id: number;
  page: number;
  type: "text" | "highlight" | "ink" | "image";
  box: [number, number, number, number];
  color: string;
  text?: string;
  size?: number;
  bold?: boolean;
  font?: "sans" | "serif";
  points?: [number, number][];
  width?: number;
  image?: string;
}
interface Signature {
  image: string;
  ratio: number; // width / height
}

const COLORS = ["#1b1b1b", "#005fb8", "#c42b1c", "#0f7b0f", "#ffd400"];
const HIGHLIGHT = "#ffeb3b";

let t: Strings;
let doc: { path: string; name: string; pages: PdfPage[] } | null = null;
let loading = false;
let error = "";
let tool: Tool = "select";
let color = COLORS[1];
let size = 12;
let marks: Mark[] = [];
let fields = new Map<string, string | boolean>();
/** Objects of the PDF that are removed ("page:id"), with a new box when an image is moved. */
let removed: Record<string, { to?: [number, number, number, number] }> = {};
let selObj = "";
let lastDown = { t: 0, x: 0, y: 0 };
let undo: string[] = [];
let selected = 0;
let editing = 0;
let seq = 0;
let signatures: Signature[] = JSON.parse(localStorage.getItem("signatures") || "[]");
let signature: Signature | null = null;
let dirty = false;
let root: HTMLElement | null = null;
let notify: (msg: string) => void = () => {};

const esc = (s: string) =>
  s.replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]!);
const pct = (v: number) => `${(v * 100).toFixed(3)}%`;

const SVG: Record<string, string> = {
  select: `<path d="M6 3l12 9-5.5 1.2L15 19l-2.5 1.2-2.6-5.8L6 18z" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round"/>`,
  text: `<path d="M5 6V4h14v2M12 4v16M9 20h6" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round"/>`,
  highlight: `<path d="M14.5 4.5l5 5L11 18H6v-5zM4 21h16" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linejoin="round" stroke-linecap="round"/>`,
  ink: `<path d="M3 17c3-6 5-9 7-9 3 0-1 9 2 9 2 0 3-4 5-4 1.5 0 2 2 4 2" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round"/>`,
  sign: `<path d="M3 18c2-1 3-5 5-5s1 4 3 4 3-6 5-6 1 3 3 3M3 21h18" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round"/>`,
  undo: `<path d="M9 7L4 12l5 5M4 12h10a6 6 0 0 1 0 12" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" transform="translate(0 -3)"/>`,
  trash: `<path d="M5 7h14M10 7V5h4v2M7 7l1 13h8l1-13" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linejoin="round" stroke-linecap="round"/>`,
  open: `<path d="M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linejoin="round"/>`,
  plus: `<path d="M12 5v14M5 12h14" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"/>`,
};
const icon = (n: string) => `<svg viewBox="0 0 24 24" aria-hidden="true">${SVG[n]}</svg>`;

function snapshot() {
  undo.push(JSON.stringify({ marks, fields: [...fields], removed }));
  if (undo.length > 100) undo.shift();
  dirty = true;
}

function restore() {
  const s = undo.pop();
  if (!s) return;
  const v = JSON.parse(s);
  marks = v.marks;
  fields = new Map(v.fields);
  removed = v.removed || {};
  selected = editing = 0;
  selObj = "";
  renderAll();
}

export function hasDocument() {
  return doc !== null;
}

/** Opens a PDF in the editor. */
export async function openPdf(path: string) {
  if (dirty && !confirm(t.edDiscard)) return;
  loading = true;
  error = "";
  doc = null;
  build();
  try {
    const pages = await backend.pdfOpen(path);
    doc = { path, name: path.split(/[\\/]/).pop() || path, pages };
    marks = [];
    removed = {};
    selObj = "";
    fields = new Map();
    for (const [n, p] of pages.entries()) for (const f of p.fields) fields.set(`${n}:${f.xref}`, f.value);
    undo = [];
    dirty = false;
    selected = editing = 0;
  } catch (e) {
    error = String(e);
  }
  loading = false;
  build();
}

/** The editor's page, as HTML. Call mountEditor after it is in the document. */
export function editorView(strings: Strings) {
  t = strings;
  return `<div class="head"><h1>${t.nav.edit}</h1>${doc ? `<span class="docname" title="${esc(doc.path)}">${esc(doc.name)}</span>` : ""}
      <button class="std" data-ed="open">${icon("open")}${t.edOpen}</button>
      ${doc ? `<button class="accent" data-ed="save">${t.edSave}</button>` : ""}</div>
    <div class="ed-root"></div>`;
}

export function mountEditor(container: HTMLElement, strings: Strings, onNotice: (msg: string) => void) {
  t = strings;
  notify = onNotice;
  root = container.querySelector(".ed-root");
  container.addEventListener("click", onClick);
  container.addEventListener("input", onInput);
  container.addEventListener("change", onInput);
  container.addEventListener("pointerdown", onDown);
  container.addEventListener("pointermove", onHover);
  build();
}

function build() {
  if (!root || !root.isConnected) return;
  if (loading) {
    root.innerHTML = `<div class="empty muted">${t.edLoading}</div>`;
    return;
  }
  if (!doc) {
    root.innerHTML = `<section class="drop" data-ed="open">
      <div class="drop-icon">${icon("sign")}</div>
      <h2>${t.edEmptyTitle}</h2><p>${error ? `<span class="bad">${esc(error)}</span>` : t.edEmptySub}</p>
      <button class="accent" data-ed="open">${t.edOpen}</button></section>`;
    return;
  }
  root.innerHTML = `<div class="ed-bar"></div><div class="ed-pages">${doc.pages
    .map((p, n) => `<div class="ed-page" data-p="${n}" style="aspect-ratio:${p.w}/${p.h}">
        <img src="${p.image}" alt="${t.edPage} ${n + 1}" draggable="false"><div class="ov" data-p="${n}"></div></div>
        <div class="pno">${n + 1} / ${doc!.pages.length}</div>`)
    .join("")}</div>`;
  const pages = root.querySelector(".ed-pages") as HTMLElement;
  new ResizeObserver(() => scale()).observe(pages);
  renderAll();
}

/** Text sizes are in points; each page knows how many pixels a point takes. */
function scale() {
  if (!root || !doc) return;
  root.querySelectorAll<HTMLElement>(".ed-page").forEach((el) => {
    const p = doc!.pages[+el.dataset.p!];
    el.style.setProperty("--pt", `${el.clientWidth / p.w}px`);
  });
}

function renderAll() {
  if (!root || !doc) return;
  renderBar();
  doc.pages.forEach((_, n) => renderPage(n));
  scale();
}

function renderBar() {
  const bar = root?.querySelector(".ed-bar");
  if (!bar) return;
  const tools: Tool[] = ["select", "text", "highlight", "ink", "sign"];
  const sel = marks.find((m) => m.id === selected);
  const obj = selObj ? objectOf(selObj) : undefined;
  bar.innerHTML = `<div class="seg tools">${tools
    .map((k) => `<button data-tool="${k}" class="${tool === k ? "on" : ""}" title="${t.edTools[k]}">${icon(k)}<span>${t.edTools[k]}</span></button>`)
    .join("")}</div>
    ${tool === "highlight" ? "" : `<div class="swatches">${COLORS.map((c) => `<button data-color="${c}" class="${c === color ? "on" : ""}" style="--c:${c}" aria-label="${c}"></button>`).join("")}</div>`}
    ${tool === "text" || sel?.type === "text" ? `<label class="std sel">${t.edSize}<select data-ed="size">${[...new Set([8, 10, 12, 14, 18, 24, 32, sel?.size ?? size])].sort((a, b) => a - b).map((s) => `<option ${s === (sel?.size ?? size) ? "selected" : ""}>${s}</option>`).join("")}</select></label>` : ""}
    ${tool === "sign" ? signBar() : ""}
    <span class="grow"></span>
    ${obj?.kind === "text" ? `<button class="std" data-ed="edittext">${icon("text")}${t.edEditText}</button>` : ""}
    ${sel || obj ? `<button class="icon" data-ed="delete" title="${t.remove}" aria-label="${t.remove}">${icon("trash")}</button>` : ""}
    <button class="icon" data-ed="undo" title="${t.edUndo}" aria-label="${t.edUndo}" ${undo.length ? "" : "disabled"}>${icon("undo")}</button>
    <span class="hint muted">${t.edHints[tool]}</span>`;
}

function signBar() {
  return `<div class="sigs">${signatures
    .map((s, n) => `<button class="sig ${signature?.image === s.image ? "on" : ""}" data-sig="${n}" title="${t.edUseSig}"><img src="${s.image}" alt=""></button>`)
    .join("")}<button class="std" data-ed="newsig">${icon("plus")}${t.edNewSig}</button></div>`;
}

function renderPage(n: number) {
  const ov = root?.querySelector(`.ov[data-p="${n}"]`) as HTMLElement | null;
  if (!ov || !doc) return;
  const own = marks.filter((m) => m.page === n);
  const vec = own
    .map((m) => {
      if (m.type === "highlight") {
        const [x, y, w, h] = m.box;
        return `<rect x="${x}" y="${y}" width="${w}" height="${h}" fill="${m.color}" fill-opacity=".35" data-id="${m.id}" class="${m.id === selected ? "sel" : ""}"/>`;
      }
      if (m.type === "ink") {
        const d = m.points!.map((p, i) => `${i ? "L" : "M"}${p[0]} ${p[1]}`).join("");
        return `<path d="${d}" fill="none" stroke="${m.color}" stroke-width="${(m.width || 2) / doc!.pages[n].w}" stroke-linecap="round" stroke-linejoin="round" data-id="${m.id}" class="${m.id === selected ? "sel" : ""}"/>`;
      }
      return "";
    })
    .join("");
  const page = doc.pages[n];
  const html = own
    .map((m) => {
      const [x, y, w, h] = m.box;
      if (m.type === "image")
        return `<div class="mark img ${m.id === selected ? "sel" : ""}" data-id="${m.id}" style="left:${pct(x)};top:${pct(y)};width:${pct(w)};height:${pct(h)}"><img src="${m.image}" alt="" draggable="false">${m.id === selected ? `<i class="grip" data-grip="${m.id}"></i>` : ""}</div>`;
      if (m.type === "text") {
        const style = `left:${pct(x)};top:${pct(y)};color:${m.color};font-size:calc(var(--pt) * ${m.size});${m.bold ? "font-weight:700;" : ""}${m.font === "serif" ? "font-family:'Times New Roman',Georgia,serif;" : ""}`;
        return m.id === editing
          ? `<textarea class="mark txt editing" data-id="${m.id}" style="${style}" rows="${(m.text || "").split("\n").length}" spellcheck="false">${esc(m.text || "")}</textarea>`
          : `<div class="mark txt ${m.id === selected ? "sel" : ""}" data-id="${m.id}" style="${style}">${esc(m.text || "")}</div>`;
      }
      return "";
    })
    .join("");
  const inputs = page.fields
    .map((f) => {
      const key = `${n}:${f.xref}`;
      const v = fields.get(key);
      const [x, y, w, h] = f.box;
      const style = `left:${pct(x)};top:${pct(y)};width:${pct(w)};height:${pct(h)}`;
      if (f.type === "checkbox" || f.type === "radiobutton")
        return `<input class="fld chk" type="checkbox" data-field="${key}" style="${style}" ${v ? "checked" : ""} title="${esc(f.name)}">`;
      if (f.type === "combobox" || f.type === "listbox")
        return `<select class="fld" data-field="${key}" style="${style}" title="${esc(f.name)}"><option value=""></option>${(f.options || []).map((o) => `<option ${o === v ? "selected" : ""}>${esc(o)}</option>`).join("")}</select>`;
      if (f.type === "text") return `<input class="fld" data-field="${key}" style="${style}" value="${esc(String(v ?? ""))}" title="${esc(f.name)}">`;
      return "";
    })
    .join("");
  const box = (b: number[]) => `left:${pct(b[0])};top:${pct(b[1])};width:${pct(b[2])};height:${pct(b[3])}`;
  let objs = "";
  for (const o of page.objects || []) {
    const key = `${n}:${o.id}`;
    const r = removed[key];
    if (r) {
      // hide it in the preview with the colour around it; the saved file really drops it
      const [x, y, w, h] = o.box;
      const pad = 2 / page.w;
      objs += `<div class="cover" style="${box([x - pad, y - pad, w + 2 * pad, h + 2 * pad])};background:${o.bg}"></div>`;
    }
    if (r?.to) {
      const [ox, oy, ow, oh] = o.box;
      const pos = (a: number, s: number) => (s >= 1 ? 0 : (a / (1 - s)) * 100);
      objs += `<div class="obj moved ${key === selObj ? "sel" : ""}" data-obj="${key}" style="${box(r.to)};background-image:url(${page.image});background-size:${100 / ow}% ${100 / oh}%;background-position:${pos(ox, ow)}% ${pos(oy, oh)}%">${key === selObj ? `<i class="grip" data-ogrip="${key}"></i>` : ""}</div>`;
    } else if (!r && key === selObj) {
      objs += `<div class="obj sel" data-obj="${key}" style="${box(o.box)}">${o.kind === "image" ? `<i class="grip" data-ogrip="${key}"></i>` : ""}</div>`;
    }
  }
  ov.dataset.tool = tool;
  ov.innerHTML = `${objs}<svg viewBox="0 0 1 1" preserveAspectRatio="none">${vec}</svg>${html}${inputs}<div class="obj hov" hidden></div>`;
  const ta = ov.querySelector("textarea") as HTMLTextAreaElement | null;
  if (ta) {
    ta.focus();
    ta.setSelectionRange(ta.value.length, ta.value.length);
    ta.addEventListener("blur", () => finishText(), { once: true });
  }
}

function finishText() {
  const m = marks.find((x) => x.id === editing);
  editing = 0;
  if (m && !m.text?.trim()) marks = marks.filter((x) => x !== m);
  if (m) renderPage(m.page);
  renderBar();
}

function point(e: MouseEvent, ov: HTMLElement): [number, number] {
  const r = ov.getBoundingClientRect();
  return [Math.min(1, Math.max(0, (e.clientX - r.left) / r.width)), Math.min(1, Math.max(0, (e.clientY - r.top) / r.height))];
}

function onDown(e: PointerEvent) {
  if (!doc || e.button !== 0) return;
  const target = e.target as HTMLElement;
  if (target.closest(".fld, textarea")) return;
  const ov = target.closest(".ov") as HTMLElement | null;
  if (!ov) return;
  const n = +ov.dataset.p!;
  const start = point(e, ov);
  const hit = target.closest("[data-id]") as HTMLElement | null;
  const grip = target.closest("[data-grip]") as HTMLElement | null;
  if (editing) finishText();
  // the page is redrawn on each press, so the browser's dblclick does not fire: count presses here
  const now = Date.now();
  const dbl = now - lastDown.t < 450 && Math.abs(e.clientX - lastDown.x) + Math.abs(e.clientY - lastDown.y) < 8;
  lastDown = dbl ? { t: 0, x: 0, y: 0 } : { t: now, x: e.clientX, y: e.clientY };
  if (dbl && tool === "select" && onDouble(hit, n, start, ov)) return e.preventDefault();

  if (tool === "select" && !hit) {
    const key = (target.closest("[data-obj]") as HTMLElement | null)?.dataset.obj || objectAt(n, start, ov);
    selected = 0;
    selObj = key;
    renderPage(n);
    renderBar();
    if (key) dragObject(e, ov, n, key, start, !!target.closest("[data-ogrip]"));
    return;
  }
  if (tool === "select" || (hit && tool !== "ink" && tool !== "highlight")) {
    const m = hit ? marks.find((x) => x.id === +hit.dataset.id!) : undefined;
    selected = m?.id ?? 0;
    selObj = "";
    renderPage(n);
    renderBar();
    if (!m) return;
    e.preventDefault();
    const orig = JSON.parse(JSON.stringify(m)) as Mark;
    let moved = false;
    drag(ov, (p) => {
      if (!moved) snapshot();
      moved = true;
      const dx = p[0] - start[0];
      const dy = p[1] - start[1];
      if (grip && m.type === "image") {
        const w = Math.max(0.03, orig.box[2] + dx);
        m.box = [orig.box[0], orig.box[1], w, w * (orig.box[3] / orig.box[2])];
      } else {
        m.box = [orig.box[0] + dx, orig.box[1] + dy, orig.box[2], orig.box[3]];
        if (m.points) m.points = orig.points!.map(([x, y]) => [x + dx, y + dy]);
      }
      renderPage(n);
    });
    return;
  }
  e.preventDefault();
  if (tool === "text") {
    snapshot();
    const m: Mark = { id: ++seq, page: n, type: "text", box: [start[0], start[1], 0, 0], color, size, text: "" };
    marks.push(m);
    selected = editing = m.id;
    renderPage(n);
    renderBar();
  } else if (tool === "sign") {
    if (!signature) return openSignaturePad();
    snapshot();
    const page = doc.pages[n];
    const w = 0.28;
    const h = (w * page.w) / signature.ratio / page.h;
    const m: Mark = { id: ++seq, page: n, type: "image", box: [start[0] - w / 2, start[1] - h / 2, w, h], color, image: signature.image };
    marks.push(m);
    selected = m.id;
    tool = "select";
    renderPage(n);
    renderBar();
  } else if (tool === "highlight") {
    snapshot();
    const m: Mark = { id: ++seq, page: n, type: "highlight", box: [start[0], start[1], 0, 0], color: HIGHLIGHT };
    marks.push(m);
    drag(ov, (p) => {
      m.box = [Math.min(start[0], p[0]), Math.min(start[1], p[1]), Math.abs(p[0] - start[0]), Math.abs(p[1] - start[1])];
      renderPage(n);
    }, () => {
      if (m.box[2] < 0.005 || m.box[3] < 0.003) marks = marks.filter((x) => x !== m);
      renderPage(n);
      renderBar();
    });
  } else if (tool === "ink") {
    snapshot();
    const m: Mark = { id: ++seq, page: n, type: "ink", box: [0, 0, 0, 0], color, width: 2, points: [start] };
    marks.push(m);
    drag(ov, (p) => {
      m.points!.push(p);
      renderPage(n);
    }, () => {
      if (m.points!.length < 2) marks = marks.filter((x) => x !== m);
      renderPage(n);
      renderBar();
    });
  }
}

function objectOf(key: string): PdfObject | undefined {
  const [n, id] = key.split(":");
  return doc?.pages[+n]?.objects?.find((o) => o.id === id);
}

/** The PDF's own object under a point: text first, then the smallest image or drawing. */
function objectAt(n: number, p: [number, number], ov: HTMLElement): string {
  const page = doc!.pages[n];
  const tol = 4 / Math.max(ov.clientWidth, 1);
  const tolY = 4 / Math.max(ov.clientHeight, 1);
  let best = "";
  let score = Infinity;
  for (const o of page.objects || []) {
    const key = `${n}:${o.id}`;
    const r = removed[key];
    if (r && !r.to) continue;
    const [x, y, w, h] = r?.to ?? o.box;
    if (p[0] < x - tol || p[0] > x + w + tol || p[1] < y - tolY || p[1] > y + h + tolY) continue;
    const s = (o.kind === "text" ? 0 : 1) + w * h;
    if (s < score) [best, score] = [key, s];
  }
  return best;
}

/** Turns a line of the PDF into one of our text marks, so it can be rewritten or moved. */
function objectToText(key: string): Mark | undefined {
  const o = objectOf(key);
  if (!o || o.kind !== "text") return;
  const n = +key.split(":")[0];
  const page = doc!.pages[n];
  const size = o.size || 12;
  const top = o.baseline !== undefined ? o.baseline - (size * 0.95) / page.h : o.box[1];
  removed[key] = {};
  const m: Mark = { id: ++seq, page: n, type: "text", box: [o.box[0], top, 0, 0], color: o.color || "#000000", size, text: o.text || "", bold: o.bold, font: o.font };
  marks.push(m);
  selObj = "";
  selected = m.id;
  return m;
}

function editObjectText(key: string) {
  snapshot();
  const m = objectToText(key);
  if (!m) return;
  editing = m.id;
  renderPage(m.page);
  renderBar();
}

/** Click, double-click or drag on one of the PDF's own objects. */
function dragObject(e: PointerEvent, ov: HTMLElement, n: number, key: string, start: [number, number], grip: boolean) {
  const o = objectOf(key)!;
  if (o.kind === "drawing") return;
  e.preventDefault();
  let m: Mark | undefined;
  let orig: [number, number, number, number] | undefined;
  drag(ov, (p) => {
    const dx = p[0] - start[0];
    const dy = p[1] - start[1];
    if (!orig) {
      if (Math.abs(dx) + Math.abs(dy) < 0.004) return;
      snapshot();
      if (o.kind === "text") m = objectToText(key);
      orig = [...(m ? m.box : removed[key]?.to ?? o.box)] as [number, number, number, number];
    }
    if (m) m.box = [orig[0] + dx, orig[1] + dy, 0, 0];
    else if (grip) {
      const w = Math.max(0.02, orig[2] + dx);
      removed[key] = { to: [orig[0], orig[1], w, w * (orig[3] / orig[2])] };
    } else removed[key] = { to: [orig[0] + dx, orig[1] + dy, orig[2], orig[3]] };
    renderPage(n);
  }, () => renderBar());
}

/** Double-click: rewrite a text, ours or the PDF's own. Returns false when there is none. */
function onDouble(hit: HTMLElement | null, n: number, p: [number, number], ov: HTMLElement) {
  const m = hit ? marks.find((x) => x.id === +hit.dataset.id!) : undefined;
  if (m?.type === "text") {
    selected = editing = m.id;
    renderPage(m.page);
    renderBar();
    return true;
  }
  const key = hit ? "" : objectAt(n, p, ov);
  if (objectOf(key)?.kind !== "text") return false;
  editObjectText(key);
  return true;
}

function onHover(e: PointerEvent) {
  if (tool !== "select" || e.buttons || !doc) return;
  const ov = (e.target as HTMLElement).closest(".ov") as HTMLElement | null;
  root?.querySelectorAll<HTMLElement>(".obj.hov").forEach((h) => {
    if (h.parentElement !== ov) h.hidden = true;
  });
  if (!ov || (e.target as HTMLElement).closest("[data-id], .fld")) return;
  const n = +ov.dataset.p!;
  const key = objectAt(n, point(e, ov), ov);
  const h = ov.querySelector(".obj.hov") as HTMLElement;
  const o = key && key !== selObj && !removed[key] ? objectOf(key) : undefined;
  h.hidden = !o;
  if (o) h.style.cssText = `left:${pct(o.box[0])};top:${pct(o.box[1])};width:${pct(o.box[2])};height:${pct(o.box[3])}`;
}

function drag(ov: HTMLElement, move: (p: [number, number]) => void, end?: () => void) {
  const mv = (ev: PointerEvent) => move(point(ev, ov));
  const up = () => {
    window.removeEventListener("pointermove", mv);
    window.removeEventListener("pointerup", up);
    end?.();
  };
  window.addEventListener("pointermove", mv);
  window.addEventListener("pointerup", up);
}

function onInput(e: Event) {
  const el = e.target as HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement;
  if (el.dataset.field) {
    if (e.type === "input" && el instanceof HTMLInputElement && el.type === "checkbox") return;
    snapshot();
    fields.set(el.dataset.field, el instanceof HTMLInputElement && el.type === "checkbox" ? el.checked : el.value);
    renderBar();
  } else if (el instanceof HTMLTextAreaElement && el.dataset.id) {
    const m = marks.find((x) => x.id === +el.dataset.id!);
    if (m) {
      m.text = el.value;
      el.rows = el.value.split("\n").length;
      dirty = true;
    }
  } else if (el.dataset.ed === "size" && e.type === "change") {
    size = +el.value;
    const m = marks.find((x) => x.id === selected && x.type === "text");
    if (m) {
      snapshot();
      m.size = size;
      renderPage(m.page);
    }
  }
}

async function onClick(e: MouseEvent) {
  const el = (e.target as HTMLElement).closest("button, [data-ed]") as HTMLElement | null;
  if (!el || (el as HTMLButtonElement).disabled) return;
  const d = el.dataset;
  if (d.tool) {
    tool = d.tool as Tool;
    selected = 0;
    selObj = "";
    if (tool === "sign" && !signatures.length) openSignaturePad();
    if (tool === "sign" && !signature && signatures.length) signature = signatures[signatures.length - 1];
    return renderAll();
  }
  if (d.color) {
    color = d.color;
    const m = marks.find((x) => x.id === selected && x.type !== "highlight" && x.type !== "image");
    if (m) {
      snapshot();
      m.color = color;
      renderPage(m.page);
    }
    return renderBar();
  }
  if (d.sig) {
    signature = signatures[+d.sig];
    return renderBar();
  }
  switch (d.ed) {
    case "open": {
      const p = await backend.pickPdf();
      if (p) await openPdf(p);
      return;
    }
    case "undo":
      return restore();
    case "delete":
      return removeSelected();
    case "edittext":
      return editObjectText(selObj);
    case "newsig":
      return openSignaturePad();
    case "save":
      return save();
  }
}

function removeSelected() {
  if (selObj) {
    snapshot();
    removed[selObj] = {};
    const n = +selObj.split(":")[0];
    selObj = "";
    renderPage(n);
    return renderBar();
  }
  if (!selected) return;
  snapshot();
  const m = marks.find((x) => x.id === selected);
  marks = marks.filter((x) => x.id !== selected);
  selected = 0;
  if (m) renderPage(m.page);
  renderBar();
}

window.addEventListener("keydown", (e) => {
  if (!root?.isConnected || !doc) return;
  const typing = (e.target as HTMLElement).closest("input, textarea, select");
  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === "z" && !typing) {
    e.preventDefault();
    restore();
  } else if ((e.key === "Delete" || e.key === "Backspace") && !typing && (selected || selObj)) {
    e.preventDefault();
    removeSelected();
  } else if (e.key === "Escape" && editing) {
    (document.activeElement as HTMLElement)?.blur();
  }
});

async function save() {
  if (!doc) return;
  if (editing) finishText();
  const base = doc.name.replace(/\.pdf$/i, "");
  const out = await backend.pickSave(`${base} (${t.edSuffix}).pdf`);
  if (!out) return;
  const changed = [...fields].filter(([k, v]) => {
    const [n, xref] = k.split(":").map(Number);
    return doc!.pages[n].fields.find((f) => f.xref === xref)?.value !== v;
  });
  const edits = {
    items: marks.map(({ page, type, box, color, text, size, bold, font, points, width, image }) => ({ page, type, box, color, text, size, bold, font, points, width, image })),
    objects: Object.entries(removed).map(([k, v]) => ({ page: +k.split(":")[0], id: k.split(":")[1], to: v.to })),
    fields: changed.map(([k, value]) => {
      const [page, xref] = k.split(":").map(Number);
      return { page, xref, value };
    }),
  };
  try {
    const path = await backend.pdfSave(doc.path, edits, out);
    dirty = false;
    notify(t.edSaved);
    if (path) backend.reveal(path);
  } catch (err) {
    notify(String(err));
  }
}

/* ---- signature pad ---------------------------------------------------- */

function openSignaturePad() {
  const dlg = document.createElement("dialog");
  dlg.className = "sigpad";
  dlg.innerHTML = `<h2>${t.edNewSig}</h2>
    <div class="seg"><button data-mode="draw" class="on">${t.edDraw}</button><button data-mode="type">${t.edType}</button></div>
    <canvas width="560" height="200"></canvas>
    <input class="typed" placeholder="${t.edTypeHint}" hidden>
    <div class="sigrow"><span class="muted">${t.edSigHint}</span><span class="grow"></span>
      <button class="std" data-x="clear">${t.clear}</button><button class="std" data-x="cancel">${t.cancel}</button>
      <button class="accent" data-x="ok">${t.edUseSig}</button></div>`;
  document.body.append(dlg);
  const cv = dlg.querySelector("canvas")!;
  const g = cv.getContext("2d")!;
  const typed = dlg.querySelector(".typed") as HTMLInputElement;
  let mode = "draw";
  let drawn = false;
  const clear = () => {
    g.clearRect(0, 0, cv.width, cv.height);
    drawn = false;
  };
  const drawTyped = () => {
    clear();
    if (!typed.value.trim()) return;
    g.fillStyle = "#1b1b1b";
    let fs = 96;
    do {
      g.font = `${fs}px "Segoe Script", "Brush Script MT", "Lucida Handwriting", cursive`;
      fs -= 4;
    } while (g.measureText(typed.value).width > cv.width - 30 && fs > 20);
    g.textBaseline = "middle";
    g.fillText(typed.value, 15, cv.height / 2);
    drawn = true;
  };
  cv.addEventListener("pointerdown", (e) => {
    if (mode !== "draw") return;
    const r = cv.getBoundingClientRect();
    const at = (ev: PointerEvent) => [((ev.clientX - r.left) * cv.width) / r.width, ((ev.clientY - r.top) * cv.height) / r.height];
    let [px, py] = at(e);
    g.strokeStyle = "#1b1b1b";
    g.lineWidth = 3;
    g.lineCap = g.lineJoin = "round";
    const mv = (ev: PointerEvent) => {
      const [x, y] = at(ev);
      g.beginPath();
      g.moveTo(px, py);
      g.lineTo(x, y);
      g.stroke();
      [px, py] = [x, y];
      drawn = true;
    };
    const up = () => {
      cv.removeEventListener("pointermove", mv);
      window.removeEventListener("pointerup", up);
    };
    cv.addEventListener("pointermove", mv);
    window.addEventListener("pointerup", up);
  });
  typed.addEventListener("input", drawTyped);
  dlg.addEventListener("click", (e) => {
    const b = (e.target as HTMLElement).closest("button") as HTMLButtonElement | null;
    if (!b) return;
    if (b.dataset.mode) {
      mode = b.dataset.mode;
      dlg.querySelectorAll("[data-mode]").forEach((x) => x.classList.toggle("on", x === b));
      typed.hidden = mode !== "type";
      if (mode === "type") {
        typed.focus();
        drawTyped();
      } else clear();
    } else if (b.dataset.x === "clear") {
      clear();
      typed.value = "";
    } else if (b.dataset.x === "cancel") dlg.close();
    else if (b.dataset.x === "ok") {
      if (!drawn) return;
      const s = trim(cv);
      if (s) {
        signatures.push(s);
        signatures = signatures.slice(-6);
        localStorage.setItem("signatures", JSON.stringify(signatures));
        signature = s;
        tool = "sign";
      }
      dlg.close();
      renderAll();
    }
  });
  dlg.addEventListener("close", () => dlg.remove());
  dlg.showModal();
}

/** Crops the signature to its ink and returns it as a transparent PNG. */
function trim(cv: HTMLCanvasElement): Signature | null {
  const g = cv.getContext("2d")!;
  const { data, width, height } = g.getImageData(0, 0, cv.width, cv.height);
  let x0 = width, y0 = height, x1 = -1, y1 = -1;
  for (let y = 0; y < height; y++)
    for (let x = 0; x < width; x++)
      if (data[(y * width + x) * 4 + 3] > 8) {
        if (x < x0) x0 = x;
        if (x > x1) x1 = x;
        if (y < y0) y0 = y;
        if (y > y1) y1 = y;
      }
  if (x1 < 0) return null;
  const pad = 6;
  x0 = Math.max(0, x0 - pad);
  y0 = Math.max(0, y0 - pad);
  x1 = Math.min(width - 1, x1 + pad);
  y1 = Math.min(height - 1, y1 + pad);
  const out = document.createElement("canvas");
  out.width = x1 - x0 + 1;
  out.height = y1 - y0 + 1;
  out.getContext("2d")!.drawImage(cv, x0, y0, out.width, out.height, 0, 0, out.width, out.height);
  return { image: out.toDataURL("image/png"), ratio: out.width / out.height };
}
