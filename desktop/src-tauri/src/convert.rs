//! Runs conversions with the bundled engines.

use crate::formats::{self, Step};
use serde::{Deserialize, Serialize};
use std::io::{BufRead, BufReader, Write};
use std::path::{Path, PathBuf};
use std::process::{Child, ChildStdin, ChildStdout, Command, Stdio};
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::{Condvar, Mutex, OnceLock};
use std::time::{SystemTime, UNIX_EPOCH};

#[cfg(windows)]
use std::os::windows::process::CommandExt;

pub static CANCEL: AtomicBool = AtomicBool::new(false);
static ENGINES: OnceLock<PathBuf> = OnceLock::new();
static SEQ: AtomicU64 = AtomicU64::new(0);

/// Where the engines live: `<resources>/engines`, or OPEN_SHIFT_ENGINES.
pub fn set_engine_dir(dir: PathBuf) {
    let dir = std::env::var_os("OPEN_SHIFT_ENGINES").map(PathBuf::from).unwrap_or(dir);
    let _ = ENGINES.set(dir);
}

fn exe(name: &str) -> String {
    format!("{name}{}", std::env::consts::EXE_SUFFIX)
}

/// Finds a bundled tool, or falls back to the PATH (handy in development).
fn tool(rel: &[&str], fallback: &str) -> PathBuf {
    if let Some(dir) = ENGINES.get() {
        let mut p = dir.clone();
        for part in rel {
            p.push(part);
        }
        if p.exists() {
            return p;
        }
    }
    PathBuf::from(fallback)
}

fn ffmpeg() -> PathBuf {
    tool(&["ffmpeg", &exe("ffmpeg")], "ffmpeg")
}
fn ffprobe() -> PathBuf {
    tool(&["ffmpeg", &exe("ffprobe")], "ffprobe")
}
fn pandoc() -> PathBuf {
    tool(&["pandoc", &exe("pandoc")], "pandoc")
}
fn soffice() -> PathBuf {
    if cfg!(windows) {
        tool(&["libreoffice", "program", "soffice.com"], "soffice")
    } else {
        tool(&["libreoffice", "program", "soffice"], "soffice")
    }
}
fn shift_engine() -> Command {
    let bundled = tool(&["shift-engine", &exe("shift-engine")], "");
    if bundled.as_os_str().is_empty() {
        // Development: run the Python source next to the repository.
        let mut c = cmd(std::env::var("OPEN_SHIFT_PYTHON").unwrap_or("python3".into()));
        c.arg("-I").arg(
            Path::new(env!("CARGO_MANIFEST_DIR")).join("../../engine/shift_engine.py"),
        );
        c
    } else {
        cmd(bundled)
    }
}

fn cmd(program: impl AsRef<std::ffi::OsStr>) -> Command {
    #[allow(unused_mut)]
    let mut c = Command::new(program);
    #[cfg(windows)]
    c.creation_flags(0x0800_0000); // CREATE_NO_WINDOW
    c
}

fn run_quiet(mut c: Command) -> Result<(), String> {
    let out = c
        .stdin(Stdio::null())
        .output()
        .map_err(|e| format!("cannot start {:?}: {e}", c.get_program()))?;
    if out.status.success() {
        Ok(())
    } else {
        let err = String::from_utf8_lossy(&out.stderr);
        let last = err.lines().rev().find(|l| !l.trim().is_empty()).unwrap_or("failed");
        Err(last.trim().to_string())
    }
}

// ---------------------------------------------------------------- helper engine

struct Worker {
    child: Child,
    stdin: ChildStdin,
    stdout: BufReader<ChildStdout>,
}

static WORKERS: Mutex<Vec<Worker>> = Mutex::new(Vec::new());

fn spawn_worker() -> Result<Worker, String> {
    let mut c = shift_engine();
    let mut child = c
        .arg("--serve")
        .stdin(Stdio::piped())
        .stdout(Stdio::piped())
        .stderr(Stdio::null())
        .spawn()
        .map_err(|e| format!("cannot start the engine: {e}"))?;
    let stdin = child.stdin.take().ok_or("engine stdin")?;
    let stdout = BufReader::new(child.stdout.take().ok_or("engine stdout")?);
    Ok(Worker { child, stdin, stdout })
}

fn engine_call(job: serde_json::Value) -> Result<Vec<PathBuf>, String> {
    let pooled = WORKERS.lock().unwrap().pop();
    let mut w = match pooled {
        Some(w) => w,
        None => spawn_worker()?,
    };
    let line = job.to_string();
    let mut reply = String::new();
    let io = writeln!(w.stdin, "{line}")
        .and_then(|_| w.stdin.flush())
        .and_then(|_| w.stdout.read_line(&mut reply));
    match io {
        Ok(n) if n > 0 => {
            WORKERS.lock().unwrap().push(w);
            let v: serde_json::Value = serde_json::from_str(&reply).map_err(|e| e.to_string())?;
            if v["ok"].as_bool() == Some(true) {
                Ok(v["outputs"]
                    .as_array()
                    .map(|a| a.iter().filter_map(|x| x.as_str()).map(PathBuf::from).collect())
                    .unwrap_or_default())
            } else {
                Err(v["error"].as_str().unwrap_or("engine error").to_string())
            }
        }
        _ => {
            let _ = w.child.kill();
            Err("the engine stopped unexpectedly".into())
        }
    }
}

/// Starts one engine worker in the background so the first job is quick.
pub fn warm_up() {
    std::thread::spawn(|| {
        if let Ok(w) = spawn_worker() {
            WORKERS.lock().unwrap().push(w);
        }
    });
}

pub fn shutdown() {
    for mut w in WORKERS.lock().unwrap().drain(..) {
        let _ = w.child.kill();
    }
}

// ---------------------------------------------------------------- LibreOffice

/// LibreOffice instances need separate profiles to run side by side.
struct Slots {
    free: Mutex<Vec<usize>>,
    cv: Condvar,
}
static OFFICE: OnceLock<Slots> = OnceLock::new();

fn office_slot() -> usize {
    let s = OFFICE.get_or_init(|| Slots { free: Mutex::new(vec![0, 1]), cv: Condvar::new() });
    let mut free = s.free.lock().unwrap();
    loop {
        if let Some(i) = free.pop() {
            return i;
        }
        free = s.cv.wait(free).unwrap();
    }
}
fn office_release(i: usize) {
    let s = OFFICE.get().unwrap();
    s.free.lock().unwrap().push(i);
    s.cv.notify_one();
}

fn file_url(p: &Path) -> String {
    let s = p.to_string_lossy().replace('\\', "/");
    let s = s.replace(' ', "%20");
    if s.starts_with('/') {
        format!("file://{s}")
    } else {
        format!("file:///{s}")
    }
}

fn office_convert(input: &Path, filter: &str, ext: &str, dir: &Path) -> Result<PathBuf, String> {
    let slot = office_slot();
    let profile = data_dir().join(format!("lo-profile-{slot}"));
    let mut c = cmd(soffice());
    c.arg(format!("-env:UserInstallation={}", file_url(&profile)))
        .args(["--headless", "--norestore", "--nolockcheck", "--nodefault", "--nologo"])
        .arg("--convert-to")
        .arg(filter)
        .arg("--outdir")
        .arg(dir)
        .arg(input);
    let res = run_quiet(c);
    office_release(slot);
    let out = dir.join(format!("{}.{ext}", stem(input)));
    match res {
        Ok(()) if out.exists() => Ok(out),
        Ok(()) => Err("LibreOffice could not convert this file".into()),
        Err(e) => Err(e),
    }
}

// ---------------------------------------------------------------- FFmpeg

fn duration(input: &Path) -> Option<f64> {
    let out = cmd(ffprobe())
        .args(["-v", "error", "-show_entries", "format=duration", "-of", "csv=p=0"])
        .arg(input)
        .stdin(Stdio::null())
        .output()
        .ok()?;
    String::from_utf8_lossy(&out.stdout).trim().parse().ok()
}

fn media_args(target: &str) -> Vec<&'static str> {
    let v: &[&str] = match target {
        "mp4" | "mov" | "mkv" => &[
            "-c:v", "libx264", "-preset", "veryfast", "-crf", "23", "-pix_fmt", "yuv420p", "-c:a", "aac", "-b:a",
            "160k", "-movflags", "+faststart",
        ],
        "webm" => &[
            // Realtime VP9: about 8x faster than "good" for a modest size cost.
            "-c:v", "libvpx-vp9", "-crf", "33", "-b:v", "0", "-deadline", "realtime", "-cpu-used", "8", "-row-mt", "1",
            "-tile-columns", "2", "-c:a", "libopus", "-b:a", "128k",
        ],
        "avi" => &["-c:v", "mpeg4", "-q:v", "4", "-c:a", "libmp3lame", "-q:a", "3"],
        "gif" => &[
            "-an",
            "-vf",
            "fps=12,scale='min(720,iw)':-2:flags=lanczos,split[a][b];[a]palettegen=stats_mode=diff[p];[b][p]paletteuse=dither=bayer",
        ],
        "webp" => &[
            "-an", "-vf", "fps=12,scale='min(720,iw)':-2:flags=lanczos", "-c:v", "libwebp", "-quality", "75", "-loop",
            "0",
        ],
        "mp3" => &["-vn", "-c:a", "libmp3lame", "-q:a", "2"],
        "wma" => &["-vn", "-c:a", "wmav2", "-b:a", "192k"],
        "ac3" => &["-vn", "-c:a", "ac3", "-b:a", "384k"],
        "wav" => &["-vn", "-c:a", "pcm_s16le"],
        "aiff" => &["-vn", "-c:a", "pcm_s16be"],
        "flac" => &["-vn", "-c:a", "flac"],
        "m4a" | "aac" => &["-vn", "-c:a", "aac", "-b:a", "192k"],
        "ogg" => &["-vn", "-c:a", "libvorbis", "-q:a", "5"],
        "opus" => &["-vn", "-c:a", "libopus", "-b:a", "128k"],
        _ => &[],
    };
    v.to_vec()
}

fn ffmpeg_run(input: &Path, out: &Path, args: &[&str], total: Option<f64>, progress: &dyn Fn(f64)) -> Result<(), String> {
    let mut c = cmd(ffmpeg());
    c.args(["-hide_banner", "-nostdin", "-y", "-loglevel", "error", "-progress", "pipe:1", "-nostats", "-i"])
        .arg(input)
        .args(args)
        .arg(out)
        .stdin(Stdio::null())
        .stdout(Stdio::piped())
        .stderr(Stdio::piped());
    let mut child = c.spawn().map_err(|e| format!("cannot start FFmpeg: {e}"))?;
    let stderr = child.stderr.take();
    let err_reader = std::thread::spawn(move || {
        let mut s = String::new();
        if let Some(mut e) = stderr {
            let _ = std::io::Read::read_to_string(&mut e, &mut s);
        }
        s
    });
    if let Some(stdout) = child.stdout.take() {
        for line in BufReader::new(stdout).lines().map_while(Result::ok) {
            if CANCEL.load(Ordering::Relaxed) {
                let _ = child.kill();
                break;
            }
            if let (Some(t), Some(v)) = (total, line.strip_prefix("out_time_us=")) {
                if let Ok(us) = v.trim().parse::<f64>() {
                    progress((us / 1e6 / t).clamp(0.0, 0.99));
                }
            }
        }
    }
    let status = child.wait().map_err(|e| e.to_string())?;
    let err = err_reader.join().unwrap_or_default();
    if CANCEL.load(Ordering::Relaxed) {
        return Err("cancelled".into());
    }
    if status.success() {
        Ok(())
    } else {
        Err(err.lines().rev().find(|l| !l.trim().is_empty()).unwrap_or("FFmpeg failed").trim().to_string())
    }
}

fn media_convert(input: &Path, target: &str, dir: &Path, progress: &dyn Fn(f64)) -> Result<PathBuf, String> {
    let out = dir.join(format!("{}.{target}", stem(input)));
    let total = duration(input).filter(|d| *d > 0.0);
    let src = ext_of(input);
    // Changing only the container is instant: try a stream copy first.
    let remux = ["mp4", "mkv", "mov", "m4v"];
    if remux.contains(&src.as_str()) && remux.contains(&target) {
        if ffmpeg_run(input, &out, &["-map", "0", "-c", "copy", "-movflags", "+faststart"], total, progress).is_ok() {
            return Ok(out);
        }
        let _ = std::fs::remove_file(&out);
    }
    ffmpeg_run(input, &out, &media_args(target), total, progress)?;
    Ok(out)
}

// ---------------------------------------------------------------- Pandoc

fn pandoc_convert(input: &Path, target: &str, dir: &Path) -> Result<PathBuf, String> {
    let out = dir.join(format!("{}.{target}", stem(input)));
    let mut c = cmd(pandoc());
    c.arg("--standalone");
    if let Some(parent) = input.parent() {
        c.arg(format!("--resource-path={}", parent.display()));
    }
    match target {
        "md" => {
            c.args(["-t", "gfm"]);
        }
        "txt" => {
            c.args(["-t", "plain"]);
        }
        "html" => {
            c.arg("--embed-resources");
        }
        _ => {}
    }
    if ext_of(input) == "txt" {
        c.args(["-f", "markdown"]);
    }
    c.arg(input).arg("-o").arg(&out);
    run_quiet(c)?;
    Ok(out)
}

// ---------------------------------------------------------------- jobs

#[derive(Deserialize)]
pub struct Job {
    pub id: String,
    pub input: String,
    pub target: String,
}

#[derive(Serialize, Clone)]
pub struct Update {
    pub id: String,
    /// queued | running | done | error
    pub status: &'static str,
    pub progress: f64,
    pub outputs: Vec<String>,
    pub error: Option<String>,
}

fn stem(p: &Path) -> String {
    let s = p.file_stem().map(|s| s.to_string_lossy().into_owned()).unwrap_or_else(|| "file".into());
    // "photos.tar.gz" -> "photos"
    match ext_of(p).as_str() {
        "gz" | "xz" | "bz2" => s.strip_suffix(".tar").map(str::to_string).unwrap_or(s),
        _ => s,
    }
}
pub fn ext_of(p: &Path) -> String {
    p.extension().map(|s| s.to_string_lossy().to_ascii_lowercase()).unwrap_or_default()
}

pub fn data_dir() -> PathBuf {
    let base = std::env::var_os("LOCALAPPDATA")
        .map(PathBuf::from)
        .or_else(|| std::env::var_os("XDG_CACHE_HOME").map(PathBuf::from))
        .unwrap_or_else(std::env::temp_dir);
    base.join("OpenShift")
}

fn work_dir() -> Result<PathBuf, String> {
    let n = SEQ.fetch_add(1, Ordering::Relaxed);
    let t = SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_millis()).unwrap_or(0);
    let d = std::env::temp_dir().join("open-shift").join(format!("{}-{t}-{n}", std::process::id()));
    std::fs::create_dir_all(&d).map_err(|e| e.to_string())?;
    Ok(d)
}

/// `name.ext`, or `name (2).ext` when that is taken.
fn free_path(dir: &Path, name: &str) -> PathBuf {
    let p = dir.join(name);
    if !p.exists() {
        return p;
    }
    let path = Path::new(name);
    let (s, e) = (stem(path), ext_of(path));
    (2..)
        .map(|i| dir.join(format!("{s} ({i}).{e}")))
        .find(|p| !p.exists())
        .unwrap()
}

fn move_file(from: &Path, to: &Path) -> Result<(), String> {
    if std::fs::rename(from, to).is_err() {
        std::fs::copy(from, to).map_err(|e| format!("cannot write {}: {e}", to.display()))?;
        let _ = std::fs::remove_file(from);
    }
    Ok(())
}

/// Runs one job to the end. `progress` gets 0..1.
pub fn run_job(job: &Job, out_dir: Option<&Path>, progress: &dyn Fn(f64)) -> Result<Vec<String>, String> {
    let input = PathBuf::from(&job.input);
    if !input.is_file() {
        return Err("file not found".into());
    }
    let route = formats::route(&ext_of(&input), &job.target).ok_or("this conversion is not supported")?;
    let dest = match out_dir {
        Some(d) => d.to_path_buf(),
        None => input.parent().map(Path::to_path_buf).unwrap_or_else(|| ".".into()),
    };
    let work = work_dir()?;
    let res = (|| {
        let mut current = vec![input.clone()];
        let steps = route.len() as f64;
        for (i, (step, ext)) in route.iter().enumerate() {
            if CANCEL.load(Ordering::Relaxed) {
                return Err("cancelled".to_string());
            }
            let base = i as f64 / steps;
            let sub = |p: f64| progress(base + p / steps);
            let src = current[0].clone();
            // Keep the original name through every step.
            let named = work.join(format!("{}.{}", stem(&input), ext_of(&src)));
            let src = if i > 0 && src != named {
                move_file(&src, &named)?;
                named
            } else {
                src
            };
            let step_dir = work.join(format!("s{i}"));
            std::fs::create_dir_all(&step_dir).map_err(|e| e.to_string())?;
            current = match step {
                Step::Office(filter) => vec![office_convert(&src, filter, ext, &step_dir)?],
                Step::Pandoc => vec![pandoc_convert(&src, ext, &step_dir)?],
                Step::Media => vec![media_convert(&src, ext, &step_dir, &sub)?],
                Step::Engine(op) => {
                    let out = step_dir.join(format!("{}.{ext}", stem(&input)));
                    engine_call(serde_json::json!({
                        "id": job.id, "op": op,
                        "input": src, "output": out,
                    }))?
                }
            };
            sub(1.0);
        }
        let mut finals = Vec::new();
        for f in current {
            let name = f.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or_default();
            let to = free_path(&dest, &name);
            move_file(&f, &to)?;
            finals.push(to.to_string_lossy().into_owned());
        }
        Ok(finals)
    })();
    let _ = std::fs::remove_dir_all(&work);
    res
}

/// Combines PDFs and images into one PDF.
pub fn merge(inputs: &[String], output: &Path) -> Result<String, String> {
    let work = work_dir()?;
    let tmp = work.join("merged.pdf");
    let res = engine_call(serde_json::json!({
        "id": "merge", "op": "merge-pdf", "inputs": inputs, "input": inputs.first(), "output": tmp,
    }))
    .and_then(|_| {
        let dest = output.parent().map(Path::to_path_buf).unwrap_or_else(|| ".".into());
        let name = output.file_name().map(|n| n.to_string_lossy().into_owned()).unwrap_or("merged.pdf".into());
        let to = if output.exists() { output.to_path_buf() } else { free_path(&dest, &name) };
        move_file(&tmp, &to)?;
        Ok(to.to_string_lossy().into_owned())
    });
    let _ = std::fs::remove_dir_all(&work);
    res
}

/// Page images and form fields of a PDF, as JSON, for the editor.
pub fn pdf_open(input: &str) -> Result<String, String> {
    let out = engine_call(serde_json::json!({
        "id": "open", "op": "pdf-open", "input": input, "output": "", "opts": { "width": 1000 },
    }))?;
    out.first().map(|p| p.to_string_lossy().into_owned()).ok_or_else(|| "no pages".to_string())
}

/// Fonts with Turkish and other accented letters for text written onto PDFs: sans, serif and their bold faces.
fn text_fonts() -> serde_json::Map<String, serde_json::Value> {
    let dir = std::env::var("WINDIR").map(|w| PathBuf::from(w).join("Fonts")).unwrap_or_default();
    let dejavu = PathBuf::from("/usr/share/fonts/truetype/dejavu");
    let faces: [(&str, &[&str], &str); 4] = [
        ("sans", &["segoeui.ttf", "arial.ttf", "calibri.ttf"], "DejaVuSans.ttf"),
        ("sans-bold", &["segoeuib.ttf", "arialbd.ttf", "calibrib.ttf"], "DejaVuSans-Bold.ttf"),
        ("serif", &["times.ttf", "georgia.ttf", "cambria.ttc"], "DejaVuSerif.ttf"),
        ("serif-bold", &["timesbd.ttf", "georgiab.ttf", "cambriab.ttf"], "DejaVuSerif-Bold.ttf"),
    ];
    let mut out = serde_json::Map::new();
    for (key, names, fallback) in faces {
        let found = names.iter().map(|f| dir.join(f)).chain([dejavu.join(fallback)]).find(|p| p.exists());
        if let Some(p) = found {
            out.insert(key.into(), serde_json::Value::String(p.to_string_lossy().into_owned()));
        }
    }
    out
}

/// Writes the editor's text, highlights, drawings, signatures and form values into a copy of the PDF.
pub fn pdf_save(input: &str, mut opts: serde_json::Value, output: &Path) -> Result<String, String> {
    let work = work_dir()?;
    let tmp = work.join("edited.pdf");
    let fonts = text_fonts();
    if let Some(sans) = fonts.get("sans") {
        opts["font"] = sans.clone();
    }
    opts["fonts"] = serde_json::Value::Object(fonts);
    let res = engine_call(serde_json::json!({
        "id": "edit", "op": "pdf-annotate", "input": input, "output": tmp, "opts": opts,
    }))
    .and_then(|_| {
        move_file(&tmp, output)?;
        Ok(output.to_string_lossy().into_owned())
    });
    let _ = std::fs::remove_dir_all(&work);
    res
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Runs real conversions with the engines in OPEN_SHIFT_ENGINES.
    /// `cargo test -- --ignored` (CI does this after fetching the engines).
    #[test]
    #[ignore]
    fn end_to_end() {
        set_engine_dir(PathBuf::from("engines"));
        let dir = std::env::temp_dir().join("open-shift-e2e");
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        let ff = |args: &[&str]| {
            let ok = cmd(ffmpeg()).args(["-loglevel", "error", "-y"]).args(args).current_dir(&dir).status().unwrap();
            assert!(ok.success());
        };
        ff(&["-f", "lavfi", "-i", "testsrc=duration=2:size=320x240:rate=25", "-f", "lavfi", "-i", "sine=duration=2",
            "-shortest", "-c:v", "libx264", "-c:a", "aac", "clip.mov"]);
        ff(&["-f", "lavfi", "-i", "color=c=red:s=64x64", "-frames:v", "1", "red.png"]);
        std::fs::write(dir.join("note.md"), "# Title\n\nHello **world**.\n\n| a | b |\n|---|---|\n| 1 | 2 |\n").unwrap();
        std::fs::write(dir.join("table.csv"), "name,value\nalpha,1\nbeta,2\n").unwrap();
        std::fs::write(dir.join("rows.json"), r#"[{"a":1,"b":"x"},{"a":2,"c":true}]"#).unwrap();
        std::fs::write(dir.join("talk.srt"), "1\n00:00:01,000 --> 00:00:02,500\nMerhaba\n").unwrap();
        let font = Path::new("C:/Windows/Fonts/arial.ttf");
        if font.exists() {
            std::fs::copy(font, dir.join("arial.ttf")).unwrap();
        }

        let steps = [
            ("note.md", "docx"),
            ("note.docx", "pdf"),
            ("note.pdf", "docx"),
            ("note.pdf", "png"),
            ("note.docx", "md"),
            ("table.csv", "xlsx"),
            ("table.xlsx", "pdf"),
            ("table.xlsx", "json"),
            ("rows.json", "xlsx"),
            ("talk.srt", "vtt"),
            ("red.png", "webp"),
            ("red.png", "jpg"),
            ("red.png", "ico"),
            ("red.png", "pdf"),
            ("clip.mov", "mp4"),
            ("clip.mov", "mp3"),
            ("clip.mov", "gif"),
            ("clip.mov", "webm"),
            ("clip.mov", "webp"),
            ("clip.mp3", "ogg"),
            ("arial.ttf", "woff2"),
            ("note.pdf", "md"),
        ];
        let out = dir.join("out");
        std::fs::create_dir_all(&out).unwrap();
        for (input, target) in steps {
            // Chain: later inputs are earlier outputs, so read from both places.
            let src = if dir.join(input).exists() { dir.join(input) } else { out.join(input) };
            if !src.exists() {
                println!("{input}: no fixture here, skipped");
                continue;
            }
            let job = Job { id: input.into(), input: src.to_string_lossy().into(), target: target.into() };
            let t = std::time::Instant::now();
            let res = run_job(&job, Some(&out), &|_| {});
            println!("{input} -> {target}: {res:?} in {:?}", t.elapsed());
            let files = res.unwrap_or_else(|e| panic!("{input} -> {target}: {e}"));
            for f in files {
                assert!(std::fs::metadata(&f).unwrap().len() > 0, "{f} is empty");
            }
        }
        let merged = merge(
            &[out.join("note.pdf").to_string_lossy().into(), dir.join("red.png").to_string_lossy().into()],
            &out.join("merged.pdf"),
        );
        assert!(merged.is_ok(), "{merged:?}");
        // PDF editor: open, then write text, a highlight, a drawing and an image onto it.
        let note = out.join("note.pdf").to_string_lossy().into_owned();
        let pages: serde_json::Value = serde_json::from_str(&pdf_open(&note).unwrap()).unwrap();
        assert!(pages.as_array().is_some_and(|p| !p.is_empty()));
        // the note's own first line of text, to be removed
        let first = pages[0]["objects"].as_array().and_then(|o| o.iter().find(|o| o["kind"] == "text")).cloned();
        let first = first.expect("no text objects found");
        let old = first["text"].as_str().unwrap().to_string();
        let dot = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNkYAAAAAYAAjCB0C8AAAAASUVORK5CYII=";
        let edits = serde_json::json!({ "items": [
            { "page": 0, "type": "text", "box": [0.1, 0.1, 0, 0], "text": "İmza: Çağrı Şeker", "size": 14, "color": "#005fb8" },
            { "page": 0, "type": "highlight", "box": [0.1, 0.2, 0.3, 0.05], "color": "#ffeb3b" },
            { "page": 0, "type": "ink", "points": [[0.1, 0.5], [0.2, 0.55], [0.3, 0.5]], "width": 2, "color": "#c42b1c" },
            { "page": 0, "type": "image", "box": [0.5, 0.8, 0.3, 0.1], "image": dot }
        ], "objects": [{ "page": 0, "id": first["id"] }]});
        let signed = pdf_save(&note, edits, &out.join("signed.pdf"));
        assert!(signed.is_ok(), "{signed:?}");
        let text = run_job(&Job { id: "t".into(), input: signed.unwrap(), target: "txt".into() }, Some(&out), &|_| {}).unwrap();
        let text = std::fs::read_to_string(&text[0]).unwrap();
        assert!(text.contains("Çağrı Şeker"), "{text}");
        assert!(!text.contains(&old), "{old:?} is still in {text}");
        shutdown();
    }

    /// Timings on realistic inputs. `cargo test benchmark -- --ignored --nocapture`.
    /// Writes a Markdown table to GITHUB_STEP_SUMMARY when that is set.
    #[test]
    #[ignore]
    fn benchmark() {
        set_engine_dir(PathBuf::from("engines"));
        let dir = std::env::temp_dir().join("open-shift-bench");
        let _ = std::fs::remove_dir_all(&dir);
        let out = dir.join("out");
        std::fs::create_dir_all(&out).unwrap();
        let ff = |args: &[&str]| {
            let ok = cmd(ffmpeg()).args(["-loglevel", "error", "-y"]).args(args).current_dir(&dir).status().unwrap();
            assert!(ok.success());
        };
        // 60 s of 1080p30 video with sound, and 24 photos of 12 MP.
        ff(&["-f", "lavfi", "-i", "testsrc2=duration=60:size=1920x1080:rate=30", "-f", "lavfi", "-i",
            "sine=frequency=440:duration=60", "-shortest", "-c:v", "libx264", "-preset", "veryfast", "-c:a", "aac",
            "film.mov"]);
        ff(&["-f", "lavfi", "-i", "testsrc2=size=4000x3000:rate=1", "-frames:v", "24", "-q:v", "3", "photo%02d.jpg"]);
        // A 60-page report and a 20 000-row table.
        let mut md = String::new();
        for ch in 1..=30 {
            md += &format!("# Chapter {ch}\n\n");
            for p in 0..12 {
                md += &format!("Paragraph {p} of chapter {ch}. The quick brown fox jumps over the lazy dog, \
                    and every sentence here exists to fill a realistic page with ordinary prose. ").repeat(3);
                md += "\n\n";
            }
            md += "| Item | Qty | Price |\n|---|---|---|\n| Alpha | 3 | 9.50 |\n| Beta | 7 | 12.00 |\n\n";
        }
        std::fs::write(dir.join("report.md"), md).unwrap();
        let mut csv = String::from("id,name,city,amount\n");
        for i in 0..20_000 {
            csv += &format!("{i},Customer {i},City {},{}.{:02}\n", i % 81, i * 7 % 1000, i % 100);
        }
        std::fs::write(dir.join("table.csv"), csv).unwrap();

        let size = |p: &Path| {
            let b = std::fs::metadata(p).map(|m| m.len() as f64).unwrap_or(0.0);
            if b >= 1_048_576.0 { format!("{:.1} MB", b / 1_048_576.0) } else { format!("{:.0} KB", b / 1024.0) }
        };
        let mut rows: Vec<String> = Vec::new();
        let mut time = |label: &str, input: &str, target: &str| {
            let src = if dir.join(input).exists() { dir.join(input) } else { out.join(input) };
            let job = Job { id: input.into(), input: src.to_string_lossy().into(), target: target.into() };
            let t = std::time::Instant::now();
            let res = run_job(&job, Some(&out), &|_| {}).unwrap_or_else(|e| panic!("{label}: {e}"));
            let secs = t.elapsed().as_secs_f64();
            let row = format!("| {label} | {} | {} | {secs:.2} s |", size(&src), size(Path::new(&res[0])));
            println!("{row}");
            rows.push(row);
        };
        time("Markdown → DOCX (60 pages)", "report.md", "docx");
        time("DOCX → PDF (60 pages)", "report.docx", "pdf");
        time("PDF → DOCX (60 pages)", "report.pdf", "docx");
        time("PDF → PNG (60 pages, 150 dpi)", "report.pdf", "png");
        time("CSV → XLSX (20 000 rows)", "table.csv", "xlsx");
        time("XLSX → PDF (20 000 rows)", "table.xlsx", "pdf");
        time("JPG → WEBP (12 MP)", "photo01.jpg", "webp");
        time("JPG → PNG (12 MP)", "photo02.jpg", "png");
        time("MOV → MP4 (1 min 1080p, container change)", "film.mov", "mp4");
        time("MOV → MKV (1 min 1080p, container change)", "film.mov", "mkv");
        time("MOV → WEBM (1 min 1080p, re-encode VP9)", "film.mov", "webm");
        time("MOV → MP3 (1 min audio)", "film.mov", "mp3");
        time("MOV → GIF (1 min, 720p 12 fps)", "film.mov", "gif");

        // Batch: 22 photos to WebP, one by one and then in parallel as the app does.
        let photos: Vec<String> = (3..=24).map(|i| format!("photo{i:02}.jpg")).collect();
        let batch = |threads: usize, target: &'static str| {
            let queue = std::sync::Mutex::new(photos.clone());
            let t = std::time::Instant::now();
            std::thread::scope(|sc| {
                for _ in 0..threads {
                    sc.spawn(|| loop {
                        let Some(p) = queue.lock().unwrap().pop() else { break };
                        let job = Job { id: p.clone(), input: dir.join(&p).to_string_lossy().into(), target: target.into() };
                        run_job(&job, Some(&out), &|_| {}).unwrap();
                    });
                }
            });
            t.elapsed().as_secs_f64()
        };
        let cores = std::thread::available_parallelism().map(|n| n.get()).unwrap_or(4).clamp(2, 6);
        let one = batch(1, "webp");
        let many = batch(cores, "avif");
        let many_webp = batch(cores, "webp");
        rows.push(format!("| 22 photos → WEBP, one at a time | 22 files | | {one:.2} s |"));
        rows.push(format!("| 22 photos → WEBP, {cores} in parallel | 22 files | | {many_webp:.2} s ({:.1}× faster) |", one / many_webp));
        rows.push(format!("| 22 photos → AVIF, {cores} in parallel | 22 files | | {many:.2} s |"));
        for r in &rows[rows.len() - 3..] {
            println!("{r}");
        }

        if let Some(summary) = std::env::var_os("GITHUB_STEP_SUMMARY") {
            let cpu = std::env::var("PROCESSOR_IDENTIFIER").unwrap_or_default();
            let mut text = format!("### Performance\n\n{} cores {cpu}\n\n| Conversion | Input | Output | Time |\n|---|---|---|---|\n", std::thread::available_parallelism().map(|n| n.get()).unwrap_or(0));
            text += &rows.join("\n");
            text += "\n";
            let mut f = std::fs::OpenOptions::new().append(true).create(true).open(summary).unwrap();
            f.write_all(text.as_bytes()).unwrap();
        }
        shutdown();
    }

}
