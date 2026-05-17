use std::{
    sync::{
        atomic::{AtomicBool, Ordering},
        Arc, Mutex,
    },
    thread,
    time::Duration,
};

use ignore::WalkBuilder;
use serde::{Deserialize, Serialize};
use tauri::{AppHandle, Emitter, Manager, State};
use tauri_plugin_clipboard_manager::ClipboardExt;

/// Emitted whenever the OS clipboard text changes.
#[derive(Clone, Serialize)]
struct ClipboardChanged {
    text: String,
}

#[derive(Clone, Serialize)]
struct CrawlProgress {
    scanned: u64,
    sent: u64,
    skipped: u64,
    errors: u64,
    current: String,
    done: bool,
}

#[derive(Deserialize)]
struct CrawlOptions {
    path: String,
    base_url: String,
    api_key: String,
    /// Per-file size cap in bytes. Defaults to 1 MiB.
    max_file_bytes: Option<u64>,
}

/// Crawl coordination. No concurrent crawls: a second start while one is in
/// flight returns an error.
struct CrawlState {
    cancel: Arc<AtomicBool>,
    running: AtomicBool,
}

impl Default for CrawlState {
    fn default() -> Self {
        Self {
            cancel: Arc::new(AtomicBool::new(false)),
            running: AtomicBool::new(false),
        }
    }
}

#[tauri::command]
fn crawl_start(
    app: AppHandle,
    state: State<'_, CrawlState>,
    options: CrawlOptions,
) -> Result<(), String> {
    if state.running.swap(true, Ordering::SeqCst) {
        return Err("a crawl is already running; cancel it first".into());
    }
    state.cancel.store(false, Ordering::SeqCst);
    let cancel_clone = state.cancel.clone();

    let max_file_bytes = options.max_file_bytes.unwrap_or(1024 * 1024);
    let base_url = options.base_url.trim_end_matches('/').to_string();
    let api_key = options.api_key;
    let path = options.path;
    let handle = app.clone();

    thread::spawn(move || {
        let client = match reqwest::blocking::Client::builder()
            .timeout(Duration::from_secs(10))
            .build()
        {
            Ok(c) => c,
            Err(e) => {
                log::error!("Failed to build HTTP client: {e}");
                let _ = handle.emit(
                    "crawl:progress",
                    CrawlProgress {
                        scanned: 0,
                        sent: 0,
                        skipped: 0,
                        errors: 1,
                        current: format!("client init failed: {e}"),
                        done: true,
                    },
                );
                if let Some(state) = handle.try_state::<CrawlState>() {
                    state.running.store(false, Ordering::SeqCst);
                }
                return;
            }
        };

        let walker = WalkBuilder::new(&path)
            .hidden(true)
            .git_ignore(true)
            .git_global(true)
            .git_exclude(true)
            .ignore(true)
            .parents(true)
            .build();

        let mut scanned: u64 = 0;
        let mut sent: u64 = 0;
        let mut skipped: u64 = 0;
        let mut errors: u64 = 0;

        for entry in walker {
            if cancel_clone.load(Ordering::Relaxed) {
                break;
            }
            let entry = match entry {
                Ok(e) => e,
                Err(_) => {
                    errors += 1;
                    continue;
                }
            };
            let p = entry.path();
            if !p.is_file() {
                continue;
            }
            scanned += 1;

            let meta = match p.metadata() {
                Ok(m) => m,
                Err(_) => {
                    errors += 1;
                    continue;
                }
            };
            if meta.len() == 0 || meta.len() > max_file_bytes {
                skipped += 1;
                continue;
            }
            let content = match std::fs::read_to_string(p) {
                Ok(s) => s,
                Err(_) => {
                    skipped += 1;
                    continue;
                }
            };
            if content.trim().is_empty() {
                skipped += 1;
                continue;
            }

            let filename = p.to_string_lossy().into_owned();
            let res = client
                .post(format!("{base_url}/texts"))
                .header("Content-Type", "text/plain; charset=utf-8")
                .header("X-API-Key", &api_key)
                .header("X-Source-Type", "FILE")
                .header("X-Source-Name", &filename)
                .body(content)
                .send();
            match res {
                Ok(r) if r.status().is_success() => sent += 1,
                Ok(r) => {
                    log::warn!("POST /texts non-2xx for {filename}: {}", r.status());
                    errors += 1;
                }
                Err(e) => {
                    log::warn!("POST /texts failed for {filename}: {e}");
                    errors += 1;
                }
            }

            if scanned % 5 == 0 {
                let _ = handle.emit(
                    "crawl:progress",
                    CrawlProgress {
                        scanned,
                        sent,
                        skipped,
                        errors,
                        current: filename.clone(),
                        done: false,
                    },
                );
            }
        }

        let _ = handle.emit(
            "crawl:progress",
            CrawlProgress {
                scanned,
                sent,
                skipped,
                errors,
                current: String::new(),
                done: true,
            },
        );
        if let Some(state) = handle.try_state::<CrawlState>() {
            state.running.store(false, Ordering::SeqCst);
        }
    });

    Ok(())
}

#[tauri::command]
fn crawl_cancel(state: State<'_, CrawlState>) {
    state.cancel.store(true, Ordering::Relaxed);
}

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    tauri::Builder::default()
        .plugin(tauri_plugin_clipboard_manager::init())
        .plugin(tauri_plugin_dialog::init())
        .manage(CrawlState::default())
        .invoke_handler(tauri::generate_handler![crawl_start, crawl_cancel])
        .setup(|app| {
            if cfg!(debug_assertions) {
                app.handle().plugin(
                    tauri_plugin_log::Builder::default()
                        .level(log::LevelFilter::Info)
                        .build(),
                )?;
            }

            // Clipboard poller — fires `clipboard:changed` when text changes.
            // The native sidecar at sidecar/keyhook does its own clipboard
            // capture; this in-process poller is here so the search/capture
            // UI shows the count and last value when running without the
            // sidecar. Both can coexist (the server dedupes by hash).
            let handle = app.handle().clone();
            thread::spawn(move || {
                let last: Mutex<Option<String>> = Mutex::new(None);
                loop {
                    thread::sleep(Duration::from_millis(800));
                    let Ok(text) = handle.clipboard().read_text() else {
                        continue;
                    };
                    let mut guard = last.lock().expect("poisoned");
                    if guard.as_deref() == Some(text.as_str()) {
                        continue;
                    }
                    *guard = Some(text.clone());
                    drop(guard);
                    if !text.trim().is_empty() {
                        let _ = handle.emit("clipboard:changed", ClipboardChanged { text });
                    }
                }
            });

            Ok(())
        })
        .run(tauri::generate_context!())
        .expect("error while running tauri application");
}
