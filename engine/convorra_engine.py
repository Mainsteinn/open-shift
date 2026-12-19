"""Convorra helper engine: images, PDF and PDF -> Word.

Usage: convorra-engine <jobs.json>   run a list of jobs
       convorra-engine --serve       read one job per line from stdin

A job is {"id", "op", "input", "output", "opts"}. For every job one JSON
line is printed: {"id", "ok", "outputs"|"error"}. The app keeps a few
--serve workers alive so that nothing is started twice.
"""
import json
import os
import re
import sys

from PIL import Image, ImageOps

try:
    import pillow_heif

    pillow_heif.register_heif_opener()
except Exception:  # optional
    pass

RASTER_SAVE = {
    "png": ("PNG", {"optimize": False}),
    "jpg": ("JPEG", {"quality": 92, "subsampling": 0}),
    "jpeg": ("JPEG", {"quality": 92, "subsampling": 0}),
    "webp": ("WEBP", {"quality": 90, "method": 4}),
    "gif": ("GIF", {}),
    "bmp": ("BMP", {}),
    "tif": ("TIFF", {"compression": "tiff_lzw"}),
    "tiff": ("TIFF", {"compression": "tiff_lzw"}),
    "ico": ("ICO", {"sizes": [(16, 16), (32, 32), (48, 48), (64, 64), (128, 128), (256, 256)]}),
    "avif": ("AVIF", {"quality": 80}),
    "jp2": ("JPEG2000", {"quality_mode": "dB", "quality_layers": [38]}),
    "tga": ("TGA", {"compression": "tga_rle"}),
    "pdf": ("PDF", {"resolution": 150.0}),
}
NO_ALPHA = {"JPEG", "BMP", "PDF"}


RAW_EXT = {".dng", ".cr2", ".cr3", ".nef", ".arw", ".orf", ".rw2", ".raf", ".pef", ".srw"}


def open_image(path):
    ext = os.path.splitext(path)[1].lower()
    if ext in RAW_EXT:
        import rawpy

        with rawpy.imread(path) as raw:
            rgb = raw.postprocess(use_camera_wb=True, output_bps=8)
        return Image.fromarray(rgb)
    if ext == ".svg":
        import pymupdf

        doc = pymupdf.open(path)
        page = doc[0]
        zoom = max(1.0, 1024 / max(page.rect.width, page.rect.height, 1))
        pix = page.get_pixmap(matrix=pymupdf.Matrix(zoom, zoom), alpha=True)
        return Image.frombytes("RGBA", (pix.width, pix.height), pix.samples)
    img = Image.open(path)
    return img


def flatten(img):
    if img.mode in ("RGBA", "LA") or (img.mode == "P" and "transparency" in img.info):
        rgba = img.convert("RGBA")
        bg = Image.new("RGB", rgba.size, (255, 255, 255))
        bg.paste(rgba, mask=rgba.getchannel("A"))
        return bg
    return img.convert("RGB")


def image_to(job, target):
    fmt, params = RASTER_SAVE[target]
    params = dict(params)
    img = open_image(job["input"])
    animated = getattr(img, "n_frames", 1) > 1 and fmt in ("GIF", "WEBP")
    if animated:
        img.save(job["output"], fmt, save_all=True, **params)
        return [job["output"]]
    if getattr(img, "n_frames", 1) > 1 and fmt in ("PDF", "TIFF"):
        frames = []
        for i in range(img.n_frames):
            img.seek(i)
            frames.append(flatten(img) if fmt == "PDF" else img.copy())
        frames[0].save(job["output"], fmt, save_all=True, append_images=frames[1:], **params)
        return [job["output"]]
    img = ImageOps.exif_transpose(img)
    if fmt in NO_ALPHA:
        img = flatten(img)
    elif img.mode not in ("RGB", "RGBA", "L", "LA", "P"):
        img = img.convert("RGBA")
    if fmt == "ICO" and max(img.size) > 256:
        img.thumbnail((256, 256))
    img.save(job["output"], fmt, **params)
    return [job["output"]]


def pdf_to_raster(job, target):
    import pymupdf

    dpi = int(job.get("opts", {}).get("dpi", 150))
    doc = pymupdf.open(job["input"])
    base, ext = os.path.splitext(job["output"])
    outputs = []
    for i, page in enumerate(doc):
        pix = page.get_pixmap(dpi=dpi, alpha=False)
        out = job["output"] if doc.page_count == 1 else f"{base}-{i + 1}{ext}"
        if target == "png":
            pix.save(out)
        else:
            img = Image.frombytes("RGB", (pix.width, pix.height), pix.samples)
            fmt, params = RASTER_SAVE[target]
            img.save(out, fmt, **params)
        outputs.append(out)
    return outputs


def pdf_to_txt(job):
    import pymupdf

    with pymupdf.open(job["input"]) as doc, open(job["output"], "w", encoding="utf-8") as f:
        for page in doc:
            f.write(page.get_text())
            f.write("\n\f")
    return [job["output"]]


def pdf_to_docx(job):
    from pdf2docx import Converter

    cv = Converter(job["input"])
    try:
        cv.convert(job["output"], multi_processing=False)
    finally:
        cv.close()
    return [job["output"]]


def merge_pdf(job):
    import pymupdf

    out = pymupdf.open()
    for path in job["inputs"]:
        ext = os.path.splitext(path)[1].lower()
        if ext == ".pdf":
            with pymupdf.open(path) as src:
                out.insert_pdf(src)
        else:
            img = flatten(ImageOps.exif_transpose(open_image(path)))
            import io

            buf = io.BytesIO()
            img.save(buf, "PDF", resolution=150.0)
            with pymupdf.open("pdf", buf.getvalue()) as src:
                out.insert_pdf(src)
    out.save(job["output"], garbage=3, deflate=True)
    return [job["output"]]


def csv_to_json(job):
    import csv

    with open(job["input"], newline="", encoding="utf-8-sig") as f:
        sample = f.read(65536)
        f.seek(0)
        try:
            dialect = csv.Sniffer().sniff(sample, delimiters=",;\t|")
        except csv.Error:
            dialect = csv.excel
        rows = list(csv.DictReader(f, dialect=dialect))
    with open(job["output"], "w", encoding="utf-8") as f:
        json.dump(rows, f, ensure_ascii=False, indent=2)
    return [job["output"]]


def json_to_csv(job):
    import csv

    with open(job["input"], encoding="utf-8-sig") as f:
        data = json.load(f)
    if isinstance(data, dict):
        # {"items": [...]} or a single record
        lists = [v for v in data.values() if isinstance(v, list)]
        data = lists[0] if len(lists) == 1 else [data]
    if not isinstance(data, list):
        data = [data]
    rows = [r if isinstance(r, dict) else {"value": r} for r in data]
    cols = []
    for r in rows:
        for k in r:
            if k not in cols:
                cols.append(k)

    def cell(v):
        return json.dumps(v, ensure_ascii=False) if isinstance(v, (dict, list)) else v

    with open(job["output"], "w", newline="", encoding="utf-8-sig") as f:
        w = csv.DictWriter(f, fieldnames=cols)
        w.writeheader()
        for r in rows:
            w.writerow({k: cell(v) for k, v in r.items()})
    return [job["output"]]


def archive(job, target):
    """Repacks an archive (or compresses a single .gz/.xz/.bz2 file)."""
    import shutil
    import tarfile
    import tempfile
    import zipfile

    import py7zr

    src = job["input"]
    work = tempfile.mkdtemp(prefix="convorra-arc-")
    try:
        root = os.path.join(work, "x")
        os.makedirs(root)
        if zipfile.is_zipfile(src):
            with zipfile.ZipFile(src) as z:
                z.extractall(root)
        elif py7zr.is_7zfile(src):
            with py7zr.SevenZipFile(src) as z:
                z.extractall(root)
        elif tarfile.is_tarfile(src):
            with tarfile.open(src) as t:
                t.extractall(root, filter="data")
        else:
            import bz2
            import gzip
            import lzma

            opener = {".gz": gzip.open, ".xz": lzma.open, ".bz2": bz2.open}[os.path.splitext(src)[1].lower()]
            name = os.path.splitext(os.path.basename(src))[0]
            with opener(src, "rb") as fi, open(os.path.join(root, name), "wb") as fo:
                shutil.copyfileobj(fi, fo)
        out = job["output"]
        if target == "zip":
            with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED, compresslevel=6) as z:
                for d, _, files in os.walk(root):
                    for fn in files:
                        p = os.path.join(d, fn)
                        z.write(p, os.path.relpath(p, root))
        elif target == "7z":
            with py7zr.SevenZipFile(out, "w") as z:
                for name in sorted(os.listdir(root)):
                    z.writeall(os.path.join(root, name), arcname=name)
        else:
            mode = {"tgz": "w:gz", "txz": "w:xz", "tar": "w"}[target]
            with tarfile.open(out, mode) as t:
                for name in sorted(os.listdir(root)):
                    t.add(os.path.join(root, name), arcname=name)
        return [out]
    finally:
        shutil.rmtree(work, ignore_errors=True)


def font(job, target):
    from fontTools.ttLib import TTFont

    f = TTFont(job["input"])
    f.flavor = {"woff": "woff", "woff2": "woff2"}.get(target)
    if target in ("ttf", "otf"):
        # The outline type decides the real format; the name follows the target.
        f.flavor = None
    f.save(job["output"])
    return [job["output"]]


# ---- PDF editor ------------------------------------------------------------

def _b64(data, mime):
    import base64

    return f"data:{mime};base64," + base64.b64encode(data).decode()


def pdf_open(job):
    """Page images and form fields for the editor. Coordinates are fractions of the visible page."""
    import pymupdf

    width = int(job.get("opts", {}).get("width", 900))
    pages = []
    with pymupdf.open(job["input"]) as doc:
        if doc.needs_pass:
            raise ValueError("password-protected PDF")
        for page in doc:
            r = page.rect
            zoom = width / max(r.width, 1)
            pix = page.get_pixmap(matrix=pymupdf.Matrix(zoom, zoom), alpha=False)
            fields = []
            for w in page.widgets() or []:
                box = w.rect * page.rotation_matrix
                box.normalize()
                f = {
                    "name": w.field_name, "type": w.field_type_string.lower(), "value": w.field_value,
                    "box": [box.x0 / r.width, box.y0 / r.height, box.width / r.width, box.height / r.height],
                    "xref": w.xref,
                }
                if w.field_type in (pymupdf.PDF_WIDGET_TYPE_COMBOBOX, pymupdf.PDF_WIDGET_TYPE_LISTBOX):
                    f["options"] = [o if isinstance(o, str) else o[0] for o in (w.choice_values or [])]
                if w.field_type in (pymupdf.PDF_WIDGET_TYPE_CHECKBOX, pymupdf.PDF_WIDGET_TYPE_RADIOBUTTON):
                    f["on"] = w.on_state()
                    f["value"] = w.field_value not in (False, "Off", "", None)
                fields.append(f)
            objects = []
            for o in _objects(page):
                o = {k: v for k, v in o.items() if not k.startswith("_")}
                x, y, w, h = o["box"]
                # the colour around the object, to hide it in the preview once it is removed
                pts = [(x - 0.004, y - 0.004), (x + w + 0.004, y - 0.004), (x - 0.004, y + h + 0.004), (x + w + 0.004, y + h + 0.004)]
                px = [pix.pixel(min(pix.width - 1, max(0, int(a * pix.width))), min(pix.height - 1, max(0, int(b * pix.height)))) for a, b in pts]
                o["bg"] = "#%02x%02x%02x" % max(set(px), key=px.count)[:3]
                objects.append(o)
            pages.append({
                "image": _b64(pix.tobytes("jpg", jpg_quality=82), "image/jpeg"),
                "w": r.width, "h": r.height, "fields": fields, "objects": objects,
            })
    return [json.dumps(pages)]


SERIF = re.compile(r"times|serif|roman|georgia|garamond|cambria|book|minion|palatino", re.I)


def _objects(page):
    """What is already on a page: lines of text, images and vector drawings, in a fixed order.

    Boxes are [x, y, w, h] fractions of the visible page. Keys starting with "_" are for pdf_annotate.
    """
    import pymupdf

    r = page.rect
    rot = page.rotation_matrix
    area = r.width * r.height

    def frac(rect):
        q = pymupdf.Rect(rect) * rot
        q.normalize()
        return [q.x0 / r.width, q.y0 / r.height, q.width / r.width, q.height / r.height]

    out = []
    for b in page.get_text("dict", flags=pymupdf.TEXTFLAGS_TEXT)["blocks"]:
        for line in b.get("lines", []):
            spans = [s for s in line["spans"] if s["text"].strip()]
            if not spans:
                continue
            rect = pymupdf.Rect()
            for s in spans:
                rect |= s["bbox"]
            big = max(spans, key=lambda s: s["size"])
            origin = pymupdf.Point(spans[0]["origin"]) * rot
            out.append({
                "id": f"t{len(out)}", "kind": "text", "box": frac(rect),
                "text": "".join(s["text"] for s in line["spans"]).strip(),
                "size": round(big["size"], 1), "color": "#%06x" % big["color"],
                "bold": bool(big["flags"] & 16) or "bold" in big["font"].lower(),
                "font": "serif" if SERIF.search(big["font"]) else "sans",
                "baseline": origin.y / r.height, "_rect": rect, "_dir": line["dir"],
            })
    for n, img in enumerate(page.get_image_info(xrefs=True)):
        rect = pymupdf.Rect(img["bbox"]) & r
        if rect.is_empty:
            continue
        out.append({"id": f"i{n}", "kind": "image", "box": frac(rect), "_rect": rect, "_xref": img["xref"]})
    drawings = [d for d in page.get_drawings() if d["rect"].width * d["rect"].height < 0.9 * area]
    if len(drawings) <= 600:  # beyond that it is a map or a chart: too many pieces to pick from
        for n, d in enumerate(drawings):
            rect = pymupdf.Rect(d["rect"])
            if rect.width < 1 and rect.height < 1:
                continue
            out.append({"id": f"d{n}", "kind": "drawing", "box": frac(rect), "_rect": rect})
    return out


def _remove_objects(doc, page, edits):
    """Removes or moves objects that _objects found. edits: {"id", "to": [x, y, w, h] fractions (images)}"""
    import pymupdf

    objs = {o["id"]: o for o in _objects(page)}
    texts, drawings, images = [], [], []
    for e in edits:
        o = objs.get(e["id"])
        if o:
            {"text": texts, "drawing": drawings, "image": images}[o["kind"]].append((o, e))
    if texts:
        for o, _ in texts:
            q = pymupdf.Rect(o["_rect"])
            # only characters inside the line: shrink across the line so neighbours stay
            if o["_dir"][0] >= o["_dir"][1]:
                d = q.height * 0.3
                q = pymupdf.Rect(q.x0 + 0.5, q.y0 + d, q.x1 - 0.5, q.y1 - d)
            else:
                d = q.width * 0.3
                q = pymupdf.Rect(q.x0 + d, q.y0 + 0.5, q.x1 - d, q.y1 - 0.5)
            page.add_redact_annot(q, fill=False, cross_out=False)
        page.apply_redactions(images=pymupdf.PDF_REDACT_IMAGE_NONE, graphics=pymupdf.PDF_REDACT_LINE_ART_NONE,
                              text=pymupdf.PDF_REDACT_TEXT_REMOVE)
    if drawings:
        for o, _ in drawings:
            page.add_redact_annot(o["_rect"] + (-1, -1, 1, 1), fill=False, cross_out=False)
        page.apply_redactions(images=pymupdf.PDF_REDACT_IMAGE_NONE,
                              graphics=pymupdf.PDF_REDACT_LINE_ART_REMOVE_IF_COVERED, text=pymupdf.PDF_REDACT_TEXT_NONE)
    if images:
        r = page.rect
        derot = page.derotation_matrix
        uses = {}
        for p in doc:
            for i in p.get_image_info(xrefs=True):
                uses[i["xref"]] = uses.get(i["xref"], 0) + 1
        redact = False
        for o, e in images:
            xref = o["_xref"]
            if e.get("to") and xref:
                info = doc.extract_image(xref)
                pix = pymupdf.Pixmap(info["image"])
                if info.get("smask"):
                    pix = pymupdf.Pixmap(pix, pymupdf.Pixmap(doc.extract_image(info["smask"])["image"]))
                x, y, w, h = e["to"]
                to = pymupdf.Rect(pymupdf.Point(x * r.width, y * r.height) * derot,
                                  pymupdf.Point((x + w) * r.width, (y + h) * r.height) * derot)
                to.normalize()
                o["_new"] = (to, pix)
            if xref and uses.get(xref) == 1:
                page.delete_image(xref)
            else:
                page.add_redact_annot(o["_rect"], fill=False, cross_out=False)
                redact = True
        if redact:
            page.apply_redactions(images=pymupdf.PDF_REDACT_IMAGE_REMOVE,
                                  graphics=pymupdf.PDF_REDACT_LINE_ART_NONE, text=pymupdf.PDF_REDACT_TEXT_NONE)
        for o, _ in images:
            if "_new" in o:
                to, pix = o["_new"]
                page.insert_image(to, pixmap=pix, keep_proportion=False)


def _color(hexstr):
    h = hexstr.lstrip("#")
    return tuple(int(h[i:i + 2], 16) / 255 for i in (0, 2, 4))


def pdf_annotate(job):
    """Writes text, highlights, ink, images (signatures) and form values into the PDF.

    opts.items: {"page", "type": text|highlight|ink|image, "box": [x, y, w, h] fractions,
                 "text", "size" (pt), "color", "points": [[x, y], ...] fractions, "width" (pt), "image" (data URI)}
    opts.fields: {"page", "xref", "value"}; opts.font: a TTF for text with any characters.
    """
    import base64

    import pymupdf

    opts = job.get("opts", {})
    font = opts.get("font")
    fonts = opts.get("fonts", {})
    doc = pymupdf.open(job["input"])
    removals = {}
    for e in opts.get("objects", []):
        removals.setdefault(int(e["page"]), []).append(e)
    for pno, edits in removals.items():
        _remove_objects(doc, doc[pno], edits)
    by_xref = {}
    for f in opts.get("fields", []):
        by_xref[(int(f["page"]), int(f["xref"]))] = f["value"]
    if by_xref:
        for pno in {p for p, _ in by_xref}:
            for w in doc[pno].widgets() or []:
                key = (pno, w.xref)
                if key not in by_xref:
                    continue
                v = by_xref[key]
                if w.field_type in (pymupdf.PDF_WIDGET_TYPE_CHECKBOX, pymupdf.PDF_WIDGET_TYPE_RADIOBUTTON):
                    w.field_value = w.on_state() if v else "Off"
                else:
                    w.field_value = str(v)
                w.update()
    for it in opts.get("items", []):
        page = doc[int(it["page"])]
        r = page.rect
        derot = page.derotation_matrix

        def pt(x, y):
            return pymupdf.Point(r.x0 + x * r.width, r.y0 + y * r.height) * derot

        def rect(box):
            x, y, w, h = box
            q = pymupdf.Rect(pt(x, y), pt(x + w, y + h))
            q.normalize()
            return q

        kind = it["type"]
        color = _color(it.get("color", "#000000"))
        if kind == "highlight":
            shape = page.new_shape()
            shape.draw_rect(rect(it["box"]))
            shape.finish(color=None, fill=color, fill_opacity=0.35)
            shape.commit()
        elif kind == "ink":
            pts = [pt(x, y) for x, y in it["points"]]
            if len(pts) > 1:
                shape = page.new_shape()
                shape.draw_polyline(pts)
                shape.finish(color=color, width=float(it.get("width", 2)), closePath=False,
                             lineCap=1, lineJoin=1)
                shape.commit()
        elif kind == "image":
            data = base64.b64decode(it["image"].split(",", 1)[1])
            page.insert_image(rect(it["box"]), stream=data, rotate=page.rotation, keep_proportion=True)
        elif kind == "text":
            x, y = it["box"][0], it["box"][1]
            size = float(it.get("size", 12))
            key = it.get("font", "sans") + ("-bold" if it.get("bold") else "")
            file = fonts.get(key) or fonts.get(it.get("font", "sans")) or font
            kw = {"fontname": "F" + key.replace("-", ""), "fontfile": file} if file and os.path.exists(file) else {"fontname": "helv"}
            lines = str(it.get("text", "")).split("\n")
            for i, line in enumerate(lines):
                # baseline of each line, measured on the visible page
                p = pt(x, y + (size * (0.95 + i * 1.25)) / r.height)
                page.insert_text(p, line, fontsize=size, color=color, rotate=page.rotation, **kw)
    if opts.get("flatten"):
        try:
            doc.bake(annots=True, widgets=True)
        except Exception:
            pass
    doc.save(job["output"], garbage=3, deflate=True)
    doc.close()
    return [job["output"]]


def run(job):
    op = job["op"]
    target = os.path.splitext(job["output"])[1].lstrip(".").lower()
    if op == "image":
        return image_to(job, target)
    if op == "pdf-raster":
        return pdf_to_raster(job, target)
    if op == "pdf-txt":
        return pdf_to_txt(job)
    if op == "pdf-docx":
        return pdf_to_docx(job)
    if op == "merge-pdf":
        return merge_pdf(job)
    if op == "csv-json":
        return csv_to_json(job)
    if op == "json-csv":
        return json_to_csv(job)
    if op == "archive":
        return archive(job, target)
    if op == "font":
        return font(job, target)
    if op == "pdf-open":
        return pdf_open(job)
    if op == "pdf-annotate":
        return pdf_annotate(job)
    raise ValueError(f"unknown op {op}")


def answer(job, proto):
    try:
        res = {"id": job.get("id"), "ok": True, "outputs": run(job)}
    except Exception as e:  # report and continue with the next job
        res = {"id": job.get("id"), "ok": False, "error": f"{type(e).__name__}: {e}"}
    proto.write(json.dumps(res) + "\n")
    proto.flush()


def main():
    if len(sys.argv) != 2:
        print(__doc__, file=sys.stderr)
        return 2
    # pdf2docx logs to stdout; keep the protocol on a clean stdout.
    proto = sys.stdout
    sys.stdout = sys.stderr
    if sys.argv[1] == "--serve":
        stdin = open(sys.stdin.fileno(), encoding="utf-8", closefd=False)
        for line in stdin:
            if line.strip():
                answer(json.loads(line), proto)
        return 0
    with open(sys.argv[1], encoding="utf-8") as f:
        for job in json.load(f):
            answer(job, proto)
    return 0


if __name__ == "__main__":
    sys.exit(main())
