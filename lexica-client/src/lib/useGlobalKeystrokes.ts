import { useEffect, useState } from 'react'

/**
 * Subscribes to the Tauri-side global keystroke listener.
 *
 * PRIVACY: enabling this installs a system-wide keyboard hook (on Windows via
 * SetWindowsHookEx). Only enable when the user has explicitly opted in.
 *
 * Returns `prefix` — the word the user is currently typing in *any* app — plus
 * `enabled`, `start()`, and `stop()` to control the listener.
 */
export function useGlobalKeystrokes() {
  const isTauri =
    typeof window !== 'undefined' &&
    (typeof (window as { __TAURI__?: unknown }).__TAURI__ !== 'undefined' ||
      typeof (window as { __TAURI_INTERNALS__?: unknown }).__TAURI_INTERNALS__ !==
        'undefined')

  const [enabled, setEnabled] = useState(false)
  const [prefix, setPrefix] = useState('')

  useEffect(() => {
    if (!isTauri) return
    let unlisten: (() => void) | null = null
    let cancelled = false
    import('@tauri-apps/api/event')
      .then(({ listen }) =>
        listen<{ prefix: string }>('keystroke:prefix', (e) =>
          setPrefix(e.payload?.prefix ?? ''),
        ),
      )
      .then((u) => {
        if (cancelled) u()
        else unlisten = u
      })
      .catch((err) => console.warn('Tauri event listener unavailable:', err))
    return () => {
      cancelled = true
      unlisten?.()
    }
  }, [isTauri])

  async function start() {
    if (!isTauri) return
    const { invoke } = await import('@tauri-apps/api/core')
    await invoke('keys_listen_start')
    setEnabled(true)
  }
  async function stop() {
    if (!isTauri) return
    const { invoke } = await import('@tauri-apps/api/core')
    await invoke('keys_listen_stop')
    setEnabled(false)
    setPrefix('')
  }
  /**
   * Push the top suggestion to Rust so the next Tab press inserts it.
   * Pass null/undefined to clear (e.g. on prefix change).
   */
  async function setPendingSuggestion(suggestion: string | null | undefined) {
    if (!isTauri) return
    const { invoke } = await import('@tauri-apps/api/core')
    await invoke('keys_set_pending', { suggestion: suggestion ?? null })
  }

  return { isTauri, enabled, prefix, start, stop, setPendingSuggestion }
}
