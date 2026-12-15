"""Open Shift helper engine: images, PDF and PDF -> Word.

Usage: shift-engine <jobs.json>   run a list of jobs
       shift-engine --serve       read one job per line from stdin

A job is {"id", "op", "input", "output", "opts"}. For every job one JSON
line is printed: {"id", "ok", "outputs"|"error"}. The app keeps a few
--serve workers alive so that nothing is started twice.
"""
import json
import os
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
    "pdf": ("PDF", {"resolution": 150.0}),
}
NO_ALPHA = {"JPEG", "BMP", "PDF"}


def open_image(path):
    ext = os.path.splitext(path)[1].lower()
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
