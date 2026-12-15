//! Which formats go to which, and through which engine.

/// One conversion step. A route is one or more steps; the output of a step
/// is the input of the next one.
#[derive(Clone, Copy, Debug, PartialEq)]
pub enum Step {
    /// LibreOffice `--convert-to` with this filter string.
    Office(&'static str),
    /// Pandoc.
    Pandoc,
    /// FFmpeg.
    Media,
    /// The bundled helper engine with this operation.
    Engine(&'static str),
}

pub type Route = Vec<(Step, &'static str)>;

const WRITER: &[&str] = &["doc", "docx", "docm", "dot", "dotx", "odt", "ott", "rtf", "wps", "wpd", "txt"];
const CALC: &[&str] = &["xls", "xlsx", "xlsm", "xlsb", "ods", "ots", "csv", "tsv"];
const IMPRESS: &[&str] = &["ppt", "pptx", "pps", "ppsx", "pot", "potx", "odp", "key"];
const IMAGE: &[&str] = &[
    "png", "jpg", "jpeg", "jfif", "webp", "gif", "bmp", "tif", "tiff", "ico", "heic", "heif", "avif", "svg", "tga",
    "psd", "ppm",
];
const VIDEO: &[&str] = &[
    "mp4", "mkv", "mov", "avi", "webm", "flv", "wmv", "m4v", "mpg", "mpeg", "3gp", "ts", "mts",
];
const AUDIO: &[&str] = &[
    "mp3", "wav", "flac", "aac", "m4a", "ogg", "oga", "opus", "wma", "aiff", "aif", "amr",
];
const MARKUP: &[&str] = &["md", "markdown", "rst", "org", "tex", "epub", "ipynb", "html", "htm"];

const IMAGE_OUT: &[&str] = &["png", "jpg", "webp", "gif", "bmp", "tiff", "ico", "avif", "pdf"];
const VIDEO_OUT: &[&str] = &["mp4", "mkv", "webm", "mov", "avi", "gif", "mp3", "wav", "m4a", "ogg", "flac"];
const AUDIO_OUT: &[&str] = &["mp3", "wav", "flac", "m4a", "aac", "ogg", "opus", "aiff"];

/// Broad kind of a file, used by the interface for colour and icon.
pub fn kind(ext: &str) -> &'static str {
    let e = ext;
    if e == "pdf" {
        "pdf"
    } else if CALC.contains(&e) {
        "sheet"
    } else if IMPRESS.contains(&e) {
        "slides"
    } else if WRITER.contains(&e) {
        "document"
    } else if IMAGE.contains(&e) {
        "image"
    } else if VIDEO.contains(&e) {
        "video"
    } else if AUDIO.contains(&e) {
        "audio"
    } else if MARKUP.contains(&e) {
        "text"
    } else {
        "other"
    }
}

fn office_filter(family: &str, target: &str) -> &'static str {
    match (family, target) {
        (_, "pdf") => "pdf",
        ("writer", "docx") => "docx:MS Word 2007 XML",
        ("writer", "doc") => "doc:MS Word 97",
        ("writer", "odt") => "odt",
        ("writer", "rtf") => "rtf:Rich Text Format",
        ("writer", "txt") => "txt:Text (encoded):UTF8",
        ("writer", "html") => "html:XHTML Writer File:UTF8",
        ("writer", "epub") => "epub",
        ("calc", "xlsx") => "xlsx:Calc MS Excel 2007 XML",
        ("calc", "xls") => "xls:MS Excel 97",
        ("calc", "ods") => "ods",
        ("calc", "csv") => "csv:Text - txt - csv (StarCalc):44,34,76,1",
        ("calc", "html") => "html:HTML (StarCalc)",
        ("impress", "pptx") => "pptx:Impress MS PowerPoint 2007 XML",
        ("impress", "ppt") => "ppt:MS PowerPoint 97",
        ("impress", "odp") => "odp",
        _ => "",
    }
}

fn same(a: &str, b: &str) -> bool {
    let n = |x: &str| match x {
        "jpeg" | "jfif" => "jpg",
        "tif" => "tiff",
        "htm" => "html",
        "markdown" => "md",
        "aif" => "aiff",
        "oga" => "ogg",
        other => other,
    }
    .to_string();
    n(a) == n(b)
}

fn office(family: &str, t: &'static str) -> Route {
    vec![(Step::Office(office_filter(family, t)), t)]
}

/// All targets for an input extension, in display order, with their routes.
pub fn routes(ext: &str) -> Vec<(&'static str, Route)> {
    let e = ext.to_ascii_lowercase();
    let e = e.as_str();
    let mut out: Vec<(&'static str, Route)> = Vec::new();

    if e == "pdf" {
        out.push(("docx", vec![(Step::Engine("pdf-docx"), "docx")]));
        out.push((
            "odt",
            vec![(Step::Engine("pdf-docx"), "docx"), (Step::Office("odt"), "odt")],
        ));
        out.push(("txt", vec![(Step::Engine("pdf-txt"), "txt")]));
        out.push((
            "md",
            vec![(Step::Engine("pdf-docx"), "docx"), (Step::Pandoc, "md")],
        ));
        for t in ["png", "jpg", "webp", "tiff"] {
            out.push((t, vec![(Step::Engine("pdf-raster"), t)]));
        }
    } else if WRITER.contains(&e) {
        for t in ["pdf", "docx", "odt", "rtf", "txt", "html", "epub", "doc"] {
            if !same(e, t) {
                out.push((t, office("writer", t)));
            }
        }
        if e == "docx" || e == "odt" {
            out.push(("md", vec![(Step::Pandoc, "md")]));
        } else {
            out.push((
                "md",
                vec![(Step::Office(office_filter("writer", "docx")), "docx"), (Step::Pandoc, "md")],
            ));
        }
        for t in ["png", "jpg"] {
            out.push((t, vec![(Step::Office("pdf"), "pdf"), (Step::Engine("pdf-raster"), t)]));
        }
    } else if CALC.contains(&e) {
        for t in ["xlsx", "pdf", "ods", "csv", "html", "xls"] {
            if !same(e, t) {
                out.push((t, office("calc", t)));
            }
        }
    } else if IMPRESS.contains(&e) {
        for t in ["pdf", "pptx", "odp", "ppt"] {
            if !same(e, t) {
                out.push((t, office("impress", t)));
            }
        }
        for t in ["png", "jpg"] {
            out.push((t, vec![(Step::Office("pdf"), "pdf"), (Step::Engine("pdf-raster"), t)]));
        }
    } else if IMAGE.contains(&e) {
        for &t in IMAGE_OUT {
            if !same(e, t) {
                out.push((t, vec![(Step::Engine("image"), t)]));
            }
        }
        if e == "gif" {
            for t in ["mp4", "webm"] {
                out.push((t, vec![(Step::Media, t)]));
            }
        }
    } else if VIDEO.contains(&e) {
        for &t in VIDEO_OUT {
            if !same(e, t) {
                out.push((t, vec![(Step::Media, t)]));
            }
        }
    } else if AUDIO.contains(&e) {
        for &t in AUDIO_OUT {
            if !same(e, t) {
                out.push((t, vec![(Step::Media, t)]));
            }
        }
    } else if MARKUP.contains(&e) {
        for t in ["pdf", "docx", "html", "md", "odt", "epub", "rst", "txt"] {
            if same(e, t) {
                continue;
            }
            if t == "pdf" {
                out.push((
                    "pdf",
                    vec![(Step::Pandoc, "docx"), (Step::Office("pdf"), "pdf")],
                ));
            } else {
                out.push((t, vec![(Step::Pandoc, t)]));
            }
        }
    }
    out
}

pub fn route(ext: &str, target: &str) -> Option<Route> {
    routes(ext).into_iter().find(|(t, _)| *t == target).map(|(_, r)| r)
}

/// Inputs that can be combined into one PDF.
pub fn mergeable(ext: &str) -> bool {
    let e = ext.to_ascii_lowercase();
    e == "pdf" || (IMAGE.contains(&e.as_str()) && e != "svg")
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn common_pairs() {
        assert!(route("docx", "pdf").is_some());
        assert!(route("PDF", "docx").is_some());
        assert!(route("pptx", "png").unwrap().len() == 2);
        assert!(route("png", "png").is_none());
        assert!(route("jpeg", "jpg").is_none());
        assert!(route("mkv", "mp4").is_some());
        assert!(route("md", "pdf").is_some());
        assert!(route("xyz", "pdf").is_none());
    }

    #[test]
    fn every_office_step_has_a_filter() {
        for ext in WRITER.iter().chain(CALC).chain(IMPRESS).chain(MARKUP).chain(&["pdf"]) {
            for (t, r) in routes(ext) {
                for (s, _) in r {
                    if let Step::Office(f) = s {
                        assert!(!f.is_empty(), "{ext} -> {t}");
                    }
                }
            }
        }
    }
}
