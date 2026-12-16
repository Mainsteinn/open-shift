mod convert;
mod formats;

use serde::Serialize;
use std::collections::VecDeque;
use std::path::{Path, PathBuf};
use std::sync::atomic::Ordering;
use std::sync::{Arc, Mutex};
use tauri::{Emitter, Manager};

#[derive(Serialize)]
struct FileInfo {
    path: String,
    name: String,
    ext: String,
    size: u64,
    kind: &'static str,
    targets: Vec<&'static str>,
    mergeable: bool,
}

fn collect(path: &Path, out: &mut Vec<PathBuf>, depth: usize) {
    if path.is_dir() {
        if depth > 4 {
            return;
        }
        if let Ok(rd) = std::fs::read_dir(path) {
            let mut entries: Vec<_> = rd.filter_map(Result::ok).map(|e| e.path()).collect();
            entries.sort();
            for e in entries {
                collect(&e, out, depth + 1);
            }
        }
    } else if path.is_file() {
        out.push(path.to_path_buf());
    }
}

/// Describes files (folders are opened) and what each can become.
#[tauri::command]
fn inspect(paths: Vec<String>) -> Vec<FileInfo> {
    let mut files = Vec::new();
    for p in &paths {
        collect(Path::new(p), &mut files, 0);
    }
    files
        .into_iter()
        .filter_map(|p| {
            let ext = convert::ext_of(&p);
            let targets: Vec<_> = formats::routes(&ext).into_iter().map(|(t, _)| t).collect();
            if targets.is_empty() {
                return None;
            }
            Some(FileInfo {
                name: p.file_name()?.to_string_lossy().into_owned(),
                size: std::fs::metadata(&p).map(|m| m.len()).unwrap_or(0),
                kind: formats::kind(&ext),
                mergeable: formats::mergeable(&ext),
                path: p.to_string_lossy().into_owned(),
                ext,
                targets,
            })
        })
        .collect()
}

/// Starts the jobs and returns at once; progress arrives as "job" events.
#[tauri::command]
fn convert(app: tauri::AppHandle, jobs: Vec<convert::Job>, out_dir: Option<String>) {
    convert::CANCEL.store(false, Ordering::Relaxed);
    let parallel = std::thread::available_parallelism().map(|n| n.get()).unwrap_or(4).clamp(2, 6);
    let queue = Arc::new(Mutex::new(jobs.into_iter().collect::<VecDeque<_>>()));
    let out_dir = out_dir.filter(|d| !d.is_empty()).map(PathBuf::from);
    for _ in 0..parallel {
        let (app, queue, out_dir) = (app.clone(), queue.clone(), out_dir.clone());
        std::thread::spawn(move || loop {
            let Some(job) = queue.lock().unwrap().pop_front() else { break };
            let send = |status, progress, outputs: Vec<String>, error: Option<String>| {
                let _ = app.emit(
                    "job",
                    convert::Update { id: job.id.clone(), status, progress, outputs, error },
                );
            };
            if convert::CANCEL.load(Ordering::Relaxed) {
                send("error", 0.0, vec![], Some("cancelled".into()));
                continue;
            }
            send("running", 0.0, vec![], None);
            let last = Mutex::new(0.0f64);
            let progress = |p: f64| {
                let mut l = last.lock().unwrap();
                if p - *l >= 0.01 {
                    *l = p;
                    send("running", p, vec![], None);
                }
            };
            match convert::run_job(&job, out_dir.as_deref(), &progress) {
                Ok(outs) => send("done", 1.0, outs, None),
                Err(e) => send("error", 0.0, vec![], Some(e)),
            }
        });
    }
}

#[tauri::command]
fn cancel() {
    convert::CANCEL.store(true, Ordering::Relaxed);
}

#[tauri::command]
async fn merge_pdf(paths: Vec<String>, output: String) -> Result<String, String> {
    tauri::async_runtime::spawn_blocking(move || convert::merge(&paths, Path::new(&output)))
        .await
        .map_err(|e| e.to_string())?
}

#[tauri::command]
async fn pdf_open(path: String) -> Result<String, String> {
    tauri::async_runtime::spawn_blocking(move || convert::pdf_open(&path)).await.map_err(|e| e.to_string())?
}

#[tauri::command]
async fn pdf_save(path: String, edits: serde_json::Value, output: String) -> Result<String, String> {
    tauri::async_runtime::spawn_blocking(move || convert::pdf_save(&path, edits, Path::new(&output)))
        .await
        .map_err(|e| e.to_string())?
}

pub fn run() {
    tauri::Builder::default()
        .plugin(tauri_plugin_dialog::init())
        .plugin(tauri_plugin_opener::init())
        .setup(|app| {
            let dir = app.path().resource_dir().map(|d| d.join("engines")).unwrap_or_default();
            convert::set_engine_dir(dir);
            convert::warm_up();
            Ok(())
        })
        .invoke_handler(tauri::generate_handler![inspect, convert, cancel, merge_pdf, pdf_open, pdf_save])
        .build(tauri::generate_context!())
        .expect("failed to start")
        .run(|_, event| {
            if let tauri::RunEvent::Exit = event {
                convert::shutdown();
            }
        });
}
