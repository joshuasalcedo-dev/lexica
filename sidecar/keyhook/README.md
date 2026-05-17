# lexica-keyhook

Tiny native Windows sidecar for Lexica. No Tauri, no Rust — just plain C
against Win32 + WinHTTP.

## What it does

Three modes, all backed by HTTP to the Lexica server:

1. **Clipboard listener** (default mode). Watches the clipboard; every change
   → `POST /texts` with `Source = CLIPBOARD`.
2. **Global suggest** (default mode). Installs a `WH_KEYBOARD_LL` hook. Builds
   a "current word" buffer (alphanumerics + `-` / `_`); on each keystroke,
   queries `GET /texts/suggest?prefix=...` and prints suggestions to stdout.
   On **Tab**: if the top suggestion extends the current word, swallows the
   Tab and inserts the missing suffix + space via clipboard + Ctrl+V.
3. **Folder crawl** (subcommand). `keyhook.exe crawl <path>` recursively walks
   a directory and POSTs each text file to `/texts` with `Source = FILE`.
   Ignores `.git/`, `node_modules/`, `target/`, `build/`, `dist/`, `.idea/`,
   `.vscode/`, `__pycache__`, `.venv/`, dotfiles, and files > 1 MiB.

Logs to stdout. Ctrl+C to exit.

## Build

Requires CMake and either Visual Studio (cl.exe) or MinGW.

```powershell
cd sidecar\keyhook
cmake -B build -S .
cmake --build build --config Release
```

Output: `build\Release\keyhook.exe` (MSVC) or `build\keyhook.exe` (MinGW).

## Run

```powershell
$env:LEXICA_BASE_URL = "http://localhost:8080"
$env:LEXICA_API_KEY  = "<paste from data\api-key.txt>"
.\build\Release\keyhook.exe

# Or run a one-shot folder crawl and exit:
.\build\Release\keyhook.exe crawl C:\path\to\repo
```

It'll print:

```
Lexica keyhook → http://localhost:8080 (host=localhost port=8080 https=0)
Ready. Type anywhere; press Tab to accept the top suggestion. Ctrl+C to exit.
```

Then start typing in any window with a text input. You should see lines like:

```
[suggest] world, web, work
[clipboard] sent 73 bytes, status=201
```

## Trade-offs (deliberate, for v1 minimal scope)

- **No focus gate.** The hook listens to keys everywhere. If you don't want it
  active in some app, exit the process. A later pass can add UIA
  `IUIAutomation::GetFocusedElement` + `ControlType == Edit | Document`.
- **Clipboard gets overwritten on Tab-accept.** Restoring the prior content is
  doable (read clipboard, write suggestion, paste, sleep, restore) but adds
  enough timing fiddling that it's deferred.
- **HTTP only.** Yes, the server has WebSocket endpoints for the same things
  — they're great from JS, but raw WebSocket clients in C are 10× more code
  than the HTTP path, so we use `/texts/suggest` (HTTP) and `POST /texts`
  (HTTP).
- **No retry.** If the server is down, requests fail silently.
- **No URL encoding for the suggest prefix.** We only buffer alnum + `-` and
  `_`, so it's already safe.
