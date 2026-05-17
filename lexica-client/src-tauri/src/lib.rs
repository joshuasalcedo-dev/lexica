use std::{
    sync::{
        atomic::{AtomicBool, Ordering},
        Arc, Mutex,
    },
    thread,
    time::Duration,
};

use ignore::WalkBuilder;
use rdev::{grab, simulate, Event, EventType, Key};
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
    /// Per-file size cap in bytes. Files larger than this are skipped.
    /// Defaults to 1 MiB if omitted.
    max_file_bytes: Option<u64>,
}

/// One global cancel flag and a running flag. Crawls are not concurrent: a
/// new start while one is in flight returns an error.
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
                return;
            }
        };

        let walker = WalkBuilder::new(&path)
            .hidden(true) // skip dotfiles like .git
            .git_ignore(true) // respect .gitignore
            .git_global(true) // respect global gitignore
            .git_exclude(true) // respect .git/info/exclude
            .ignore(true) // also respect plain .ignore files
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

            // Read as UTF-8; binary / non-UTF-8 files get skipped.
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

            // Emit progress every 5 files so the UI doesn't get hammered.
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

// ---- Global keystroke listener -------------------------------------------
//
// PRIVACY: this is a system-wide keylogger. It runs only when the user
// explicitly calls `keys_listen_start`. The thread maintains an in-memory
// "current word" buffer (alphanumerics, dash, underscore). Any other key
// resets the buffer and emits a single event so the UI knows we've moved to
// a new word.
//
// On Windows `rdev::listen` installs a low-level keyboard hook via
// SetWindowsHookEx — no special permissions needed. The listener can't be
// started a second time within the same process, so we guard with an
// AtomicBool and run it once for the lifetime of the app.

#[derive(Clone, Serialize)]
struct KeystrokePrefix {
    prefix: String,
}

/// Shared between the rdev grab thread, the UIA-focus poller, and Tauri commands.
struct KeyListenerState {
    running: AtomicBool,
    enabled: AtomicBool,
    /// True when the currently focused control reports as an editable element
    /// via UI Automation. Updated by the focus poller every ~250ms.
    editor_focused: AtomicBool,
    /// The current word the user is typing (alphanumerics + `-` / `_`).
    /// Updated by the grab callback.
    word: Mutex<String>,
    /// The top suggestion to insert when the user hits Tab. Frontend sets
    /// this whenever its top suggestion changes. None means "no accept queued".
    pending: Mutex<Option<String>>,
}

impl Default for KeyListenerState {
    fn default() -> Self {
        Self {
            running: AtomicBool::new(false),
            enabled: AtomicBool::new(false),
            editor_focused: AtomicBool::new(false),
            word: Mutex::new(String::new()),
            pending: Mutex::new(None),
        }
    }
}

#[tauri::command]
fn keys_listen_start(app: AppHandle, state: State<'_, KeyListenerState>) -> Result<(), String> {
    state.enabled.store(true, Ordering::Relaxed);
    if state.running.swap(true, Ordering::Relaxed) {
        return Ok(()); // already running, just flipped enabled back on
    }

    // --- UIA focus poller --------------------------------------------------
    // Updates `editor_focused` every 250 ms. We do the (slow) UIA query off
    // the keyboard thread so the hook callback stays sub-millisecond.
    spawn_focus_poller(app.clone());

    // --- rdev grab thread --------------------------------------------------
    // grab(...) is a low-level keyboard hook. Returning None swallows the
    // key system-wide; returning Some(event) lets it through. Keep work in
    // the callback minimal — anything slow goes to a worker thread.
    let handle = app.clone();
    thread::spawn(move || {
        let app_for_cb = handle.clone();
        let result = grab(move |event: Event| -> Option<Event> {
            let Some(state) = app_for_cb.try_state::<KeyListenerState>() else {
                return Some(event);
            };
            if !state.enabled.load(Ordering::Relaxed)
                || !state.editor_focused.load(Ordering::Relaxed)
            {
                return Some(event);
            }
            handle_key(&app_for_cb, &state, event)
        });
        if let Err(e) = result {
            log::error!("rdev grab failed: {:?}", e);
        }
    });

    Ok(())
}

#[tauri::command]
fn keys_listen_stop(state: State<'_, KeyListenerState>) {
    state.enabled.store(false, Ordering::Relaxed);
    if let Ok(mut w) = state.word.lock() {
        w.clear();
    }
    if let Ok(mut p) = state.pending.lock() {
        *p = None;
    }
}

/// Frontend pushes the current top suggestion here whenever it changes. The
/// next Tab inserts this suffix and is swallowed by the hook.
#[tauri::command]
fn keys_set_pending(state: State<'_, KeyListenerState>, suggestion: Option<String>) {
    if let Ok(mut p) = state.pending.lock() {
        *p = suggestion.filter(|s| !s.is_empty());
    }
}

/// Per-keypress logic, factored out so the closure stays readable.
/// Returns Some(event) to let the key through, None to swallow it.
fn handle_key(
    app: &AppHandle,
    state: &State<'_, KeyListenerState>,
    event: Event,
) -> Option<Event> {
    let EventType::KeyPress(key) = event.event_type else {
        return Some(event);
    };

    // Tab acceptance — swallow only when we have a pending suggestion AND
    // the current word is a prefix of it (so we know what to type).
    if matches!(key, Key::Tab) {
        let pending = state.pending.lock().ok().and_then(|p| p.clone());
        let current = state.word.lock().ok().map(|w| w.clone()).unwrap_or_default();
        if let Some(p) = pending {
            if let Some(suffix) = compute_accept_suffix(&current, &p) {
                let app_for_worker = app.clone();
                thread::spawn(move || perform_accept(&app_for_worker, &suffix));
                if let Ok(mut w) = state.word.lock() {
                    w.clear();
                }
                if let Ok(mut pp) = state.pending.lock() {
                    *pp = None;
                }
                let _ = app.emit(
                    "keystroke:prefix",
                    KeystrokePrefix {
                        prefix: String::new(),
                    },
                );
                return None; // swallow the Tab
            }
        }
        // No suggestion to insert — pass Tab through, treat as word boundary.
        if let Ok(mut w) = state.word.lock() {
            w.clear();
        }
        let _ = app.emit(
            "keystroke:prefix",
            KeystrokePrefix {
                prefix: String::new(),
            },
        );
        return Some(event);
    }

    // Buffer accounting for the active word.
    let mut next_emit: Option<String> = None;
    if let Ok(mut buf) = state.word.lock() {
        match key {
            Key::Backspace => {
                buf.pop();
                next_emit = Some(buf.clone());
            }
            Key::Space | Key::Return | Key::Escape => {
                if !buf.is_empty() {
                    buf.clear();
                    next_emit = Some(String::new());
                }
            }
            _ => {
                if let Some(name) = event.name.as_deref() {
                    if name.is_empty() {
                        // ignore
                    } else if name.chars().all(|c| c.is_alphanumeric() || c == '-' || c == '_') {
                        buf.push_str(name);
                        next_emit = Some(buf.clone());
                    } else if !buf.is_empty() {
                        buf.clear();
                        next_emit = Some(String::new());
                    }
                }
            }
        }
    }
    if let Some(snapshot) = next_emit {
        let _ = app.emit("keystroke:prefix", KeystrokePrefix { prefix: snapshot });
    }
    Some(event)
}

/// What to type when Tab accepts a suggestion. We type just the missing
/// suffix + a trailing space. Returns None if the suggestion isn't a sane
/// extension of the current word.
fn compute_accept_suffix(current: &str, suggestion: &str) -> Option<String> {
    let curr_lower = current.to_lowercase();
    let sugg_lower = suggestion.to_lowercase();
    let suffix = if sugg_lower.starts_with(&curr_lower) {
        &suggestion[current.len()..]
    } else {
        suggestion
    };
    let mut out = String::with_capacity(suffix.len() + 1);
    out.push_str(suffix);
    out.push(' ');
    if out.trim().is_empty() {
        None
    } else {
        Some(out)
    }
}

/// Insert `text` into whatever window has focus, by stashing it on the
/// clipboard and synthesising Ctrl+V. Trade-off documented in CHANGELOG:
/// the user's clipboard gets overwritten.
fn perform_accept(app: &AppHandle, text: &str) {
    if let Err(e) = app.clipboard().write_text(text.to_string()) {
        log::warn!("Failed to write clipboard for accept: {e}");
        return;
    }
    // Give Windows a beat to make the clipboard data available, then paste.
    thread::sleep(Duration::from_millis(15));
    let _ = simulate(&EventType::KeyPress(Key::ControlLeft));
    let _ = simulate(&EventType::KeyPress(Key::KeyV));
    let _ = simulate(&EventType::KeyRelease(Key::KeyV));
    let _ = simulate(&EventType::KeyRelease(Key::ControlLeft));
}

#[cfg(target_os = "windows")]
fn spawn_focus_poller(app: AppHandle) {
    use uiautomation::UIAutomation;
    thread::spawn(move || {
        // Construct once; UIAutomation is thread-affine but a single thread is fine here.
        let automation = match UIAutomation::new() {
            Ok(a) => a,
            Err(e) => {
                log::error!("Failed to init UIAutomation: {:?}", e);
                return;
            }
        };
        loop {
            thread::sleep(Duration::from_millis(250));
            let focused = automation
                .get_focused_element()
                .ok()
                .map(|el| is_editable_element(&el))
                .unwrap_or(false);
            if let Some(state) = app.try_state::<KeyListenerState>() {
                state.editor_focused.store(focused, Ordering::Relaxed);
                if !state.enabled.load(Ordering::Relaxed) {
                    // Toggled off — keep polling cheap and idle.
                    continue;
                }
            } else {
                return;
            }
        }
    });
}

#[cfg(target_os = "windows")]
fn is_editable_element(el: &uiautomation::UIElement) -> bool {
    // The numeric UIA control type IDs are stable across crate versions —
    // 50004 = UIA_EditControlTypeId, 50030 = UIA_DocumentControlTypeId.
    // Together they cover native text boxes, browser inputs, Electron message
    // composers, Word, VSCode, etc. We compare against the i32 directly so we
    // don't depend on the crate's exact ControlType enum location.
    const EDIT: i32 = 50004;
    const DOCUMENT: i32 = 50030;
    el.get_control_type()
        .ok()
        .map(|ct| {
            let id = ct as i32;
            id == EDIT || id == DOCUMENT
        })
        .unwrap_or(false)
}

#[cfg(not(target_os = "windows"))]
fn spawn_focus_poller(app: AppHandle) {
    // Non-Windows: leave editor_focused true so the keyboard hook still runs.
    // (Plug your platform's accessibility check in here later.)
    thread::spawn(move || {
        if let Some(state) = app.try_state::<KeyListenerState>() {
            state.editor_focused.store(true, Ordering::Relaxed);
        }
    });
}

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    tauri::Builder::default()
        .plugin(tauri_plugin_clipboard_manager::init())
        .plugin(tauri_plugin_dialog::init())
        .manage(CrawlState::default())
        .manage(KeyListenerState::default())
        .invoke_handler(tauri::generate_handler![
            crawl_start,
            crawl_cancel,
            keys_listen_start,
            keys_listen_stop,
            keys_set_pending
        ])
        .setup(|app| {
            if cfg!(debug_assertions) {
                app.handle().plugin(
                    tauri_plugin_log::Builder::default()
                        .level(log::LevelFilter::Info)
                        .build(),
                )?;
            }

            // Clipboard poller — fires `clipboard:changed` when text changes.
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
