<p align="center">
  <img src="docs/logo.svg" width="72" alt="Open Shift logo">
</p>

<h1 align="center">Open Shift</h1>

<p align="center">
  A fast file converter that works completely offline, on Windows and Android.<br>
  Drop in documents, PDFs, spreadsheets, slides, images, audio or video and pick the format you need. Nothing is uploaded.
</p>

<p align="center">
  <a href="https://github.com/Mainsteinn/open-shift/releases/latest"><strong>Download for Windows</strong></a> ·
  <a href="#formats">Formats</a> ·
  <a href="#development">Development</a>
</p>

<p align="center">
  <a href="https://github.com/Mainsteinn/open-shift/actions/workflows/desktop.yml"><img alt="Windows build" src="https://github.com/Mainsteinn/open-shift/actions/workflows/desktop.yml/badge.svg"></a>
  <a href="LICENSE"><img alt="MIT license" src="https://img.shields.io/badge/license-MIT-lightgrey"></a>
  <a href="https://github.com/Mainsteinn/open-shift/releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/Mainsteinn/open-shift?color=6c5cff"></a>
  <img alt="Works offline" src="https://img.shields.io/badge/works-offline-6c5cff">
  <img alt="Languages: English, Turkish" src="https://img.shields.io/badge/languages-EN%20%C2%B7%20TR-6c5cff">
</p>

<p align="center">
  <img src="docs/screenshot.webp" width="820" alt="Open Shift converting six files at once">
</p>

## Features

| | |
|---|---|
| **Everything offline** | All engines ship inside the app. No account, no upload, no internet needed. |
| **Fast** | Several files convert in parallel; engines stay warm between jobs; changing only a video container (MKV → MP4) copies the streams instead of re-encoding. |
| **Drag and drop** | Drop files or whole folders. Each file gets its own target, or set one for all. |
| **Remembers your choices** | The last target per format (DOCX → PDF, HEIC → JPG…) is picked automatically next time. |
| **Combine into one PDF** | Merge PDFs and images into a single PDF in the order shown. |
| **Light and dark** | Follows the system theme, or pick one. English and Turkish. |

## Formats

| From | To |
|---|---|
| Word, OpenDocument, RTF, TXT | PDF, DOCX, ODT, RTF, TXT, HTML, EPUB, DOC, Markdown, PNG, JPG |
| PDF | DOCX, ODT, TXT, Markdown, PNG, JPG, WebP, TIFF |
| Excel, ODS, CSV | XLSX, PDF, ODS, CSV, HTML, XLS |
| PowerPoint, ODP, Keynote | PDF, PPTX, ODP, PPT, PNG, JPG |
| PNG, JPG, WebP, HEIC, AVIF, GIF, BMP, TIFF, ICO, SVG, PSD | PNG, JPG, WebP, GIF, BMP, TIFF, ICO, AVIF, PDF |
| MP4, MKV, MOV, AVI, WebM, WMV, FLV… | MP4, MKV, WebM, MOV, AVI, GIF, MP3, WAV, M4A, OGG, FLAC |
| MP3, WAV, FLAC, AAC, M4A, OGG, Opus, WMA, AIFF | MP3, WAV, FLAC, M4A, AAC, OGG, Opus, AIFF |
| Markdown, HTML, EPUB, reStructuredText, LaTeX, Org | PDF, DOCX, HTML, Markdown, ODT, EPUB, RST, TXT |

Multi-page PDFs and slides become one image per page.

<details>
<summary><strong>How it works</strong></summary>

The Windows app is a [Tauri](https://tauri.app) shell (Rust + a small web interface) that drives proven open-source engines bundled next to it:

| Engine | Used for |
|---|---|
| [LibreOffice](https://www.libreoffice.org) (headless) | Office documents, spreadsheets and slides |
| [pdf2docx](https://github.com/ArtifexSoftware/pdf2docx) + [PyMuPDF](https://pymupdf.readthedocs.io) | PDF → Word, PDF → images and text |
| [Pillow](https://python-pillow.org) + pillow-heif | Images, including HEIC and AVIF |
| [FFmpeg](https://ffmpeg.org) | Audio and video |
| [Pandoc](https://pandoc.org) | Markdown, HTML, EPUB and other markup |

Conversions that need two engines run as a chain (for example Markdown → DOCX → PDF). Every job writes to a private temporary folder first and is moved into place only when it succeeds, so a failed job never leaves a half-written file, and an existing file is never overwritten (`report (2).pdf`).

</details>

<details>
<summary><strong>Development</strong></summary>

<a id="development"></a>

Requirements: Node 22, Rust, Python 3.12.

```sh
cd desktop
npm install
npm run tauri dev        # uses ffmpeg, soffice and pandoc from PATH and engine/shift_engine.py
```

`npm run dev` alone opens the interface in a browser with sample files.

The Windows build (`.github/workflows/desktop.yml`) runs `scripts/fetch-engines.ps1`, which downloads FFmpeg, Pandoc and LibreOffice and packs the Python engine with PyInstaller into `engines/`. It then runs real conversions with those engines (`cargo test -- --include-ignored`) before building the installer. A push to `main` with a new version in `desktop/src-tauri/tauri.conf.json` publishes a release.

</details>

## License

The code is released under the [MIT License](LICENSE), © 2026 Mainstein. The bundled engines keep their own licenses (LibreOffice: MPL 2.0, FFmpeg build: GPL, Pandoc: GPL, PyMuPDF and pdf2docx: AGPL, Pillow: MIT-CMU).
