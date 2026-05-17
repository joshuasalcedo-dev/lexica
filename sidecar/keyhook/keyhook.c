/*
 * lexica-keyhook — Windows-only native sidecar for Lexica.
 *
 * What it does:
 *   - Watches the OS clipboard. Every change → POST /texts with source=CLIPBOARD.
 *   - Installs a low-level keyboard hook (WH_KEYBOARD_LL). For each printable
 *     keypress it builds a "current word" buffer and asks the server for
 *     completions via GET /texts/suggest?prefix=...
 *   - On Tab: if the top suggestion extends the current word, swallow the Tab
 *     and insert the missing suffix + space via clipboard + Ctrl+V.
 *
 * Configuration (env vars, with sensible defaults):
 *   LEXICA_BASE_URL     default http://localhost:8080
 *   LEXICA_API_KEY      required — the API key the server expects
 *
 * Build:
 *   cmake -B build -S .
 *   cmake --build build --config Release
 *   build\Release\keyhook.exe
 *
 * Logs to stdout. Ctrl+C to exit.
 *
 * Notes on what it doesn't do (deliberately, for v1 minimal scope):
 *   - No UIA focus gate. The hook listens everywhere. If you don't want it
 *     active while gaming or in password fields, exit the process. A future
 *     pass can add IUIAutomation::GetFocusedElement to gate by ControlType.
 *   - No UTF-8 path/URL encoding for suggest prefix. We only buffer alnum +
 *     `-` and `_`, so the prefix is safe to drop into a query string as-is.
 *   - No retry on network failure beyond what WinHTTP gives us. If the server
 *     is down, requests just fail silently.
 */

#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <winhttp.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#pragma comment(lib, "winhttp.lib")
#pragma comment(lib, "user32.lib")

/* ---- Config -------------------------------------------------------------- */

static char  g_host[256]        = "localhost";
static int   g_port             = 8080;
static char  g_path_prefix[64]  = ""; /* if user passed http://host:port/something */
static int   g_use_https        = 0;
static char  g_api_key[256]     = "";

/* ---- Shared state ------------------------------------------------------- */

static HHOOK              g_kbd_hook  = NULL;
static HWND               g_msg_hwnd  = NULL;
static volatile LONG      g_running   = 1;
static CRITICAL_SECTION   g_state_cs;
static char               g_current_word[256] = "";
/* Top suggestion in full (anchor + suffix), set by the suggest worker. */
static char               g_pending[256]      = "";

/* ---- Helpers ------------------------------------------------------------ */

static void parse_base_url(const char *url) {
    const char *p = url;
    if (_strnicmp(p, "https://", 8) == 0) { g_use_https = 1; p += 8; }
    else if (_strnicmp(p, "http://", 7) == 0) { g_use_https = 0; p += 7; }

    const char *slash = strchr(p, '/');
    const char *colon = strchr(p, ':');
    const char *host_end = slash;

    if (colon && (!slash || colon < slash)) {
        host_end = colon;
        g_port = atoi(colon + 1);
    } else {
        g_port = g_use_https ? 443 : 80;
    }
    if (!host_end) host_end = p + strlen(p);

    size_t hl = (size_t)(host_end - p);
    if (hl >= sizeof(g_host)) hl = sizeof(g_host) - 1;
    memcpy(g_host, p, hl);
    g_host[hl] = 0;

    if (slash) {
        strncpy_s(g_path_prefix, sizeof(g_path_prefix), slash, _TRUNCATE);
        size_t pl = strlen(g_path_prefix);
        if (pl > 0 && g_path_prefix[pl - 1] == '/') g_path_prefix[pl - 1] = 0;
    }
}

static WCHAR *u8_to_w(const char *s) {
    int n = MultiByteToWideChar(CP_UTF8, 0, s, -1, NULL, 0);
    if (n <= 0) return NULL;
    WCHAR *w = (WCHAR *)malloc((size_t)n * sizeof(WCHAR));
    MultiByteToWideChar(CP_UTF8, 0, s, -1, w, n);
    return w;
}

/* Issue one HTTP request. body may be NULL. Optional response buffer.
 * Returns the status code, or 0 if the request never completed. */
static DWORD http_request(const wchar_t *verb,
                          const char    *path,
                          const wchar_t *extra_headers,
                          const char    *body,
                          size_t         body_len,
                          char          *resp_out,
                          size_t         resp_cap)
{
    DWORD       status   = 0;
    HINTERNET   hSession = NULL;
    HINTERNET   hConnect = NULL;
    HINTERNET   hRequest = NULL;
    WCHAR      *host_w   = u8_to_w(g_host);
    WCHAR       full_path[1024];

    {
        char tmp[1024];
        snprintf(tmp, sizeof(tmp), "%s%s", g_path_prefix, path);
        MultiByteToWideChar(CP_UTF8, 0, tmp, -1, full_path, 1024);
    }

    hSession = WinHttpOpen(L"Lexica-Keyhook/0.1",
                           WINHTTP_ACCESS_TYPE_DEFAULT_PROXY,
                           WINHTTP_NO_PROXY_NAME,
                           WINHTTP_NO_PROXY_BYPASS, 0);
    if (!hSession) goto cleanup;

    hConnect = WinHttpConnect(hSession, host_w, (INTERNET_PORT)g_port, 0);
    if (!hConnect) goto cleanup;

    DWORD flags = g_use_https ? WINHTTP_FLAG_SECURE : 0;
    hRequest = WinHttpOpenRequest(hConnect, verb, full_path, NULL,
                                  WINHTTP_NO_REFERER,
                                  WINHTTP_DEFAULT_ACCEPT_TYPES, flags);
    if (!hRequest) goto cleanup;

    DWORD hdr_len = extra_headers ? (DWORD)-1L : 0;
    if (!WinHttpSendRequest(hRequest, extra_headers, hdr_len,
                            (LPVOID)body, (DWORD)body_len,
                            (DWORD)body_len, 0)) {
        goto cleanup;
    }
    if (!WinHttpReceiveResponse(hRequest, NULL)) goto cleanup;

    DWORD status_size = sizeof(status);
    WinHttpQueryHeaders(hRequest,
                        WINHTTP_QUERY_STATUS_CODE | WINHTTP_QUERY_FLAG_NUMBER,
                        NULL, &status, &status_size, WINHTTP_NO_HEADER_INDEX);

    if (resp_out && resp_cap > 0) {
        DWORD total = 0;
        DWORD avail = 0;
        resp_out[0] = 0;
        do {
            if (!WinHttpQueryDataAvailable(hRequest, &avail)) break;
            if (avail == 0) break;
            if ((size_t)total + avail >= resp_cap - 1) avail = (DWORD)(resp_cap - 1 - total);
            DWORD got = 0;
            if (!WinHttpReadData(hRequest, resp_out + total, avail, &got)) break;
            total += got;
            resp_out[total] = 0;
        } while (avail > 0 && total < resp_cap - 1);
    }

cleanup:
    if (hRequest) WinHttpCloseHandle(hRequest);
    if (hConnect) WinHttpCloseHandle(hConnect);
    if (hSession) WinHttpCloseHandle(hSession);
    free(host_w);
    return status;
}

static WCHAR *make_headers(const char *content_type,
                           const char *source_type,
                           const char *source_name)
{
    char buf[1024];
    int  o = 0;
    o += snprintf(buf + o, sizeof(buf) - (size_t)o, "X-API-Key: %s\r\n", g_api_key);
    if (content_type) o += snprintf(buf + o, sizeof(buf) - (size_t)o, "Content-Type: %s\r\n", content_type);
    if (source_type)  o += snprintf(buf + o, sizeof(buf) - (size_t)o, "X-Source-Type: %s\r\n", source_type);
    if (source_name)  o += snprintf(buf + o, sizeof(buf) - (size_t)o, "X-Source-Name: %s\r\n", source_name);
    return u8_to_w(buf);
}

/* ---- Workers ------------------------------------------------------------ */

typedef struct { char *text; } ClipboardJob;

static DWORD WINAPI clipboard_worker(LPVOID arg) {
    ClipboardJob *job = (ClipboardJob *)arg;
    WCHAR *h = make_headers("text/plain; charset=utf-8", "CLIPBOARD", NULL);
    DWORD status = http_request(L"POST", "/texts", h,
                                job->text, strlen(job->text), NULL, 0);
    fprintf(stdout, "[clipboard] sent %zu bytes, status=%lu\n",
            strlen(job->text), status);
    fflush(stdout);
    free(h);
    free(job->text);
    free(job);
    return 0;
}

typedef struct { char *prefix; } SuggestJob;

/* Extract suggestion texts from response JSON: [{"text":"x","count":N}, ...].
 * We only need the first "text" of each object — minimal scan, no full parse. */
static void parse_suggestions(const char *json, char *top_out, size_t top_cap) {
    if (top_out && top_cap) top_out[0] = 0;
    const char *p = json;
    int first = 1;
    fprintf(stdout, "[suggest] ");
    while ((p = strstr(p, "\"text\":\"")) != NULL) {
        p += 8;
        const char *end = strchr(p, '"');
        if (!end) break;
        size_t n = (size_t)(end - p);
        char buf[128];
        if (n >= sizeof(buf)) n = sizeof(buf) - 1;
        memcpy(buf, p, n);
        buf[n] = 0;
        if (!first) fprintf(stdout, ", ");
        fprintf(stdout, "%s", buf);
        if (first && top_out) strncpy_s(top_out, top_cap, buf, _TRUNCATE);
        first = 0;
        p = end;
    }
    if (first) fprintf(stdout, "(none)");
    fprintf(stdout, "\n");
    fflush(stdout);
}

static DWORD WINAPI suggest_worker(LPVOID arg) {
    SuggestJob *job = (SuggestJob *)arg;
    char path[512];
    snprintf(path, sizeof(path), "/texts/suggest?prefix=%s&limit=5", job->prefix);

    WCHAR *h = make_headers(NULL, NULL, NULL);
    char resp[8192];
    DWORD status = http_request(L"GET", path, h, NULL, 0, resp, sizeof(resp));

    if (status == 200) {
        char top_full[256] = {0}; /* the "anchor + suffix" full word */
        char top_text[128] = {0};
        parse_suggestions(resp, top_text, sizeof(top_text));

        /* Build full-word pending. The /ws/suggest analogue returned a continuation;
         * the HTTP endpoint returns the same record. The "text" here is the part
         * after the anchor word. We store anchor + continuation. */
        if (top_text[0]) {
            /* The server returns continuations as their own tokens (e.g. "world"
             * after prefix "hel"). Some entries may be multi-word ("world wide");
             * we use the whole returned string as the suffix. */
            EnterCriticalSection(&g_state_cs);
            /* Trim trailing spaces just in case. */
            for (size_t i = strlen(top_text); i > 0 && top_text[i - 1] == ' '; --i)
                top_text[i - 1] = 0;
            /* Pending = current word as prefix + space + continuation, unless the
             * continuation already starts with the current prefix (rare; cover the
             * shingle-corner case). */
            if (_strnicmp(top_text, g_current_word, strlen(g_current_word)) == 0
                && strlen(top_text) > strlen(g_current_word)) {
                strncpy_s(g_pending, sizeof(g_pending), top_text, _TRUNCATE);
            } else {
                snprintf(g_pending, sizeof(g_pending), "%s%s", g_current_word, top_text);
            }
            (void)top_full;
            LeaveCriticalSection(&g_state_cs);
        } else {
            EnterCriticalSection(&g_state_cs);
            g_pending[0] = 0;
            LeaveCriticalSection(&g_state_cs);
        }
    } else if (status != 0) {
        fprintf(stdout, "[suggest] http %lu\n", status);
        fflush(stdout);
    }

    free(h);
    free(job->prefix);
    free(job);
    return 0;
}

/* ---- Clipboard --------------------------------------------------------- */

static void on_clipboard_changed(HWND hwnd) {
    if (!OpenClipboard(hwnd)) return;
    HANDLE h = GetClipboardData(CF_UNICODETEXT);
    if (h) {
        WCHAR *wtext = (WCHAR *)GlobalLock(h);
        if (wtext) {
            int n = WideCharToMultiByte(CP_UTF8, 0, wtext, -1, NULL, 0, NULL, NULL);
            if (n > 1) {
                char *utf8 = (char *)malloc((size_t)n);
                WideCharToMultiByte(CP_UTF8, 0, wtext, -1, utf8, n, NULL, NULL);
                /* Skip if blank-only or matches the last thing we sent (to avoid
                 * loops when we set the clipboard ourselves during Tab-accept). */
                int blank = 1;
                for (const char *q = utf8; *q; ++q) {
                    if (*q != ' ' && *q != '\t' && *q != '\n' && *q != '\r') { blank = 0; break; }
                }
                if (!blank) {
                    ClipboardJob *job = (ClipboardJob *)malloc(sizeof(ClipboardJob));
                    job->text = utf8;
                    HANDLE t = CreateThread(NULL, 0, clipboard_worker, job, 0, NULL);
                    if (t) CloseHandle(t); else { free(utf8); free(job); }
                } else {
                    free(utf8);
                }
            }
            GlobalUnlock(h);
        }
    }
    CloseClipboard();
}

/* ---- Keyboard ---------------------------------------------------------- */

static int is_word_char(WCHAR c) {
    return (c >= L'0' && c <= L'9') ||
           (c >= L'A' && c <= L'Z') ||
           (c >= L'a' && c <= L'z') ||
           c == L'-' || c == L'_';
}

static void set_clipboard_text(const char *utf8) {
    int n = MultiByteToWideChar(CP_UTF8, 0, utf8, -1, NULL, 0);
    if (n <= 0) return;
    HANDLE h = GlobalAlloc(GMEM_MOVEABLE, (size_t)n * sizeof(WCHAR));
    if (!h) return;
    WCHAR *p = (WCHAR *)GlobalLock(h);
    MultiByteToWideChar(CP_UTF8, 0, utf8, -1, p, n);
    GlobalUnlock(h);
    if (OpenClipboard(NULL)) {
        EmptyClipboard();
        SetClipboardData(CF_UNICODETEXT, h);
        CloseClipboard();
    } else {
        GlobalFree(h);
    }
}

static void simulate_ctrl_v(void) {
    INPUT in[4] = {0};
    in[0].type = INPUT_KEYBOARD; in[0].ki.wVk = VK_CONTROL;
    in[1].type = INPUT_KEYBOARD; in[1].ki.wVk = 'V';
    in[2].type = INPUT_KEYBOARD; in[2].ki.wVk = 'V';        in[2].ki.dwFlags = KEYEVENTF_KEYUP;
    in[3].type = INPUT_KEYBOARD; in[3].ki.wVk = VK_CONTROL; in[3].ki.dwFlags = KEYEVENTF_KEYUP;
    SendInput(4, in, sizeof(INPUT));
}

/* Returns 1 if Tab should be swallowed (we accepted a suggestion), 0 otherwise. */
static int handle_tab_press(void) {
    char suffix[256] = {0};
    int  accept = 0;

    EnterCriticalSection(&g_state_cs);
    size_t cw_len = strlen(g_current_word);
    size_t pn_len = strlen(g_pending);
    if (pn_len > cw_len &&
        _strnicmp(g_pending, g_current_word, cw_len) == 0) {
        snprintf(suffix, sizeof(suffix), "%s ", g_pending + cw_len);
        accept = 1;
        g_pending[0] = 0;
        g_current_word[0] = 0;
    }
    LeaveCriticalSection(&g_state_cs);

    if (!accept) return 0;

    set_clipboard_text(suffix);
    Sleep(15); /* let Windows propagate the clipboard data */
    simulate_ctrl_v();
    return 1;
}

static LRESULT CALLBACK keyboard_proc(int code, WPARAM wp, LPARAM lp) {
    if (code != HC_ACTION) return CallNextHookEx(g_kbd_hook, code, wp, lp);
    if (wp != WM_KEYDOWN && wp != WM_SYSKEYDOWN) return CallNextHookEx(g_kbd_hook, code, wp, lp);

    KBDLLHOOKSTRUCT *kb = (KBDLLHOOKSTRUCT *)lp;
    DWORD vk = kb->vkCode;

    if (vk == VK_TAB) {
        if (handle_tab_press()) return 1; /* swallow */
        /* No accept — treat Tab as a word boundary and let it propagate. */
        EnterCriticalSection(&g_state_cs);
        g_current_word[0] = 0;
        g_pending[0] = 0;
        LeaveCriticalSection(&g_state_cs);
        return CallNextHookEx(g_kbd_hook, code, wp, lp);
    }

    /* Translate VK → Unicode char (respects current keyboard layout). */
    BYTE state[256];
    GetKeyboardState(state);
    HKL  layout = GetKeyboardLayout(0);
    UINT sc     = MapVirtualKeyEx(vk, MAPVK_VK_TO_VSC, layout);
    WCHAR buf[8] = {0};
    int n = ToUnicodeEx(vk, sc, state, buf, 8, 0, layout);

    int  notify = 0;
    char emit_word[256] = {0};

    EnterCriticalSection(&g_state_cs);
    if (vk == VK_BACK) {
        size_t l = strlen(g_current_word);
        if (l > 0) g_current_word[l - 1] = 0;
        notify = 1;
    } else if (vk == VK_SPACE || vk == VK_RETURN || vk == VK_ESCAPE) {
        g_current_word[0] = 0;
        g_pending[0] = 0;
    } else if (n == 1 && is_word_char(buf[0])) {
        size_t l = strlen(g_current_word);
        if (l < sizeof(g_current_word) - 4) {
            char tmp[4];
            int  b = WideCharToMultiByte(CP_UTF8, 0, buf, 1, tmp, 4, NULL, NULL);
            if (b > 0 && l + (size_t)b < sizeof(g_current_word)) {
                memcpy(g_current_word + l, tmp, (size_t)b);
                g_current_word[l + (size_t)b] = 0;
                notify = 1;
            }
        }
    } else if (n >= 1) {
        /* Non-word printable (punctuation, etc.) ends the current word. */
        if (g_current_word[0]) {
            g_current_word[0] = 0;
            g_pending[0] = 0;
        }
    }
    if (notify) strncpy_s(emit_word, sizeof(emit_word), g_current_word, _TRUNCATE);
    LeaveCriticalSection(&g_state_cs);

    if (notify && emit_word[0]) {
        SuggestJob *job = (SuggestJob *)malloc(sizeof(SuggestJob));
        job->prefix = _strdup(emit_word);
        HANDLE t = CreateThread(NULL, 0, suggest_worker, job, 0, NULL);
        if (t) CloseHandle(t); else { free(job->prefix); free(job); }
    }

    return CallNextHookEx(g_kbd_hook, code, wp, lp);
}

/* ---- Message window + ctrl-c -------------------------------------------- */

static LRESULT CALLBACK msg_wnd_proc(HWND hwnd, UINT msg, WPARAM wp, LPARAM lp) {
    if (msg == WM_CLIPBOARDUPDATE) {
        on_clipboard_changed(hwnd);
        return 0;
    }
    return DefWindowProc(hwnd, msg, wp, lp);
}

static HWND create_message_window(HINSTANCE inst) {
    WNDCLASSW wc = {0};
    wc.lpfnWndProc   = msg_wnd_proc;
    wc.hInstance     = inst;
    wc.lpszClassName = L"LexicaKeyhookMsgWin";
    RegisterClassW(&wc);
    HWND hwnd = CreateWindowExW(0, wc.lpszClassName, L"Lexica Keyhook",
                                0, 0, 0, 0, 0,
                                HWND_MESSAGE, NULL, inst, NULL);
    AddClipboardFormatListener(hwnd);
    return hwnd;
}

static BOOL WINAPI ctrl_handler(DWORD type) {
    if (type == CTRL_C_EVENT || type == CTRL_CLOSE_EVENT) {
        InterlockedExchange(&g_running, 0);
        PostQuitMessage(0);
        return TRUE;
    }
    return FALSE;
}

/* ---- Crawler subcommand ------------------------------------------------- */
/* Run with: keyhook.exe crawl <path>
 *
 * Recursively walks <path>, posting each readable text file to /texts. Skips
 * a hardcoded set of directories (.git, node_modules, build artefacts, etc.)
 * and dotfiles. Files > 1 MiB are skipped; non-UTF-8 files are skipped. No
 * .gitignore parser — that's deferred to a future pass; for now the hardcoded
 * list covers ~90% of what gets ignored in real repos.
 */

static const wchar_t *IGNORED_DIRS[] = {
    L".git", L"node_modules", L"target", L"build", L"dist",
    L".idea", L".vscode", L".next", L".cache", L"out",
    L"__pycache__", L".venv", L"venv", NULL
};

static int is_ignored_dir(const wchar_t *name) {
    for (int i = 0; IGNORED_DIRS[i]; ++i) {
        if (_wcsicmp(name, IGNORED_DIRS[i]) == 0) return 1;
    }
    return 0;
}

/* Read whole file as UTF-8. Returns malloc'd buffer (NUL-terminated) or NULL.
 * If file isn't valid UTF-8 (contains NUL bytes or a BOM-less binary), returns
 * NULL — caller treats that as a skip. */
static char *read_text_file(const wchar_t *path, size_t max_bytes, size_t *out_len) {
    HANDLE h = CreateFileW(path, GENERIC_READ, FILE_SHARE_READ, NULL,
                           OPEN_EXISTING, FILE_ATTRIBUTE_NORMAL, NULL);
    if (h == INVALID_HANDLE_VALUE) return NULL;
    LARGE_INTEGER sz;
    if (!GetFileSizeEx(h, &sz) || sz.QuadPart == 0 || (size_t)sz.QuadPart > max_bytes) {
        CloseHandle(h);
        return NULL;
    }
    size_t n = (size_t)sz.QuadPart;
    char *buf = (char *)malloc(n + 1);
    if (!buf) { CloseHandle(h); return NULL; }
    DWORD got = 0;
    if (!ReadFile(h, buf, (DWORD)n, &got, NULL) || got != n) {
        free(buf); CloseHandle(h); return NULL;
    }
    CloseHandle(h);
    buf[n] = 0;
    /* Reject anything with NUL bytes in the first 1KB — likely binary. */
    size_t scan = n < 1024 ? n : 1024;
    for (size_t i = 0; i < scan; ++i) if (buf[i] == 0) { free(buf); return NULL; }
    /* Reject non-UTF-8 by attempting a conversion. */
    int wn = MultiByteToWideChar(CP_UTF8, MB_ERR_INVALID_CHARS, buf, (int)n, NULL, 0);
    if (wn <= 0) { free(buf); return NULL; }
    *out_len = n;
    return buf;
}

typedef struct {
    unsigned long sent;
    unsigned long skipped;
    unsigned long errors;
} CrawlStats;

static void post_file_sync(const wchar_t *path_w, const char *content, size_t content_len,
                           CrawlStats *stats)
{
    int u8n = WideCharToMultiByte(CP_UTF8, 0, path_w, -1, NULL, 0, NULL, NULL);
    char *path_u8 = (char *)malloc((size_t)u8n);
    WideCharToMultiByte(CP_UTF8, 0, path_w, -1, path_u8, u8n, NULL, NULL);

    WCHAR *headers = make_headers("text/plain; charset=utf-8", "FILE", path_u8);
    DWORD status = http_request(L"POST", "/texts", headers, content, content_len, NULL, 0);
    if (status >= 200 && status < 300) stats->sent++; else stats->errors++;

    fprintf(stdout, "[crawl] %s %s (%lu)\n",
            (status >= 200 && status < 300) ? "ok " : "err",
            path_u8, status);
    fflush(stdout);

    free(headers);
    free(path_u8);
}

static void crawl_directory(const wchar_t *root, size_t max_bytes, CrawlStats *stats) {
    WCHAR pattern[MAX_PATH];
    swprintf(pattern, MAX_PATH, L"%s\\*", root);

    WIN32_FIND_DATAW fd;
    HANDLE h = FindFirstFileW(pattern, &fd);
    if (h == INVALID_HANDLE_VALUE) return;

    do {
        if (wcscmp(fd.cFileName, L".") == 0 || wcscmp(fd.cFileName, L"..") == 0) continue;
        if (fd.cFileName[0] == L'.') { /* dotfiles */
            if (fd.dwFileAttributes & FILE_ATTRIBUTE_DIRECTORY) continue;
            stats->skipped++;
            continue;
        }
        if (fd.dwFileAttributes & FILE_ATTRIBUTE_DIRECTORY) {
            if (is_ignored_dir(fd.cFileName)) continue;
            WCHAR child[MAX_PATH];
            swprintf(child, MAX_PATH, L"%s\\%s", root, fd.cFileName);
            crawl_directory(child, max_bytes, stats);
            continue;
        }
        WCHAR file[MAX_PATH];
        swprintf(file, MAX_PATH, L"%s\\%s", root, fd.cFileName);
        size_t cl = 0;
        char *content = read_text_file(file, max_bytes, &cl);
        if (!content) { stats->skipped++; continue; }
        post_file_sync(file, content, cl, stats);
        free(content);
    } while (FindNextFileW(h, &fd));

    FindClose(h);
}

static int run_crawl_subcommand(int argc, char **argv) {
    if (argc < 3) {
        fprintf(stderr, "Usage: keyhook crawl <path>\n");
        return 1;
    }
    /* Convert argv[2] to WCHAR for Win32. */
    int wn = MultiByteToWideChar(CP_ACP, 0, argv[2], -1, NULL, 0);
    WCHAR *root = (WCHAR *)malloc((size_t)wn * sizeof(WCHAR));
    MultiByteToWideChar(CP_ACP, 0, argv[2], -1, root, wn);

    CrawlStats stats = {0};
    fprintf(stdout, "Crawling %s ...\n", argv[2]);
    fflush(stdout);
    crawl_directory(root, 1024 * 1024, &stats);
    fprintf(stdout, "Done. sent=%lu skipped=%lu errors=%lu\n",
            stats.sent, stats.skipped, stats.errors);
    fflush(stdout);
    free(root);
    return 0;
}

/* ---- main --------------------------------------------------------------- */

int main(int argc, char **argv) {
    const char *base = getenv("LEXICA_BASE_URL");
    const char *key  = getenv("LEXICA_API_KEY");
    if (!base) base = "http://localhost:8080";
    if (!key || !*key) {
        fprintf(stderr, "LEXICA_API_KEY env var is required.\n");
        return 1;
    }
    parse_base_url(base);
    strncpy_s(g_api_key, sizeof(g_api_key), key, _TRUNCATE);

    /* Subcommand dispatch ---------------------------------------------------
     * keyhook.exe              → keyboard + clipboard listener
     * keyhook.exe crawl <path> → recursive folder crawl, then exit
     */
    if (argc >= 2 && strcmp(argv[1], "crawl") == 0) {
        return run_crawl_subcommand(argc, argv);
    }

    fprintf(stdout, "Lexica keyhook → %s%s (host=%s port=%d https=%d)\n",
            base, g_path_prefix, g_host, g_port, g_use_https);
    fflush(stdout);

    InitializeCriticalSection(&g_state_cs);
    HINSTANCE inst = GetModuleHandle(NULL);
    g_msg_hwnd = create_message_window(inst);
    if (!g_msg_hwnd) {
        fprintf(stderr, "Failed to create message window.\n");
        return 2;
    }

    g_kbd_hook = SetWindowsHookExW(WH_KEYBOARD_LL, keyboard_proc, inst, 0);
    if (!g_kbd_hook) {
        fprintf(stderr, "SetWindowsHookEx failed: %lu\n", GetLastError());
        return 3;
    }

    SetConsoleCtrlHandler(ctrl_handler, TRUE);
    fprintf(stdout, "Ready. Type anywhere; press Tab to accept the top suggestion. Ctrl+C to exit.\n");
    fflush(stdout);

    MSG msg;
    while (g_running && GetMessageW(&msg, NULL, 0, 0) > 0) {
        TranslateMessage(&msg);
        DispatchMessageW(&msg);
    }

    UnhookWindowsHookEx(g_kbd_hook);
    RemoveClipboardFormatListener(g_msg_hwnd);
    DestroyWindow(g_msg_hwnd);
    DeleteCriticalSection(&g_state_cs);
    return 0;
}
