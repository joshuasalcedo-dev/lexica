import { useEffect, useRef, useState } from 'react'

import { useWebSocket } from './useWebSocket'

/**
 * Forwards every `clipboard:changed` event from the Tauri shell over the
 * `/ws/clipboard` WebSocket. Runs only when we detect a Tauri runtime, so this
 * file is a no-op in a plain browser dev session.
 *
 * Returns the count of items relayed in the current session — handy for a
 * status indicator like "captured N from your clipboard today".
 */
export function useTauriClipboardBridge(options: { enabled?: boolean } = {}) {
  const enabled = options.enabled ?? true
  const isTauri =
    typeof window !== 'undefined' &&
    (typeof (window as { __TAURI__?: unknown }).__TAURI__ !== 'undefined' ||
      typeof (window as { __TAURI_INTERNALS__?: unknown }).__TAURI_INTERNALS__ !==
        'undefined')

  const [count, setCount] = useState(0)
  const [lastText, setLastText] = useState<string | null>(null)
  const sendRef = useRef<((text: string) => void) | null>(null)

  const { state, send } = useWebSocket('/ws/clipboard', undefined, {
    enabled: enabled && isTauri,
  })
  sendRef.current = send

  useEffect(() => {
    if (!enabled || !isTauri) return

    let unlisten: (() => void) | null = null
    let cancelled = false

    // Dynamic import so the build doesn't fail when running outside Tauri.
    import('@tauri-apps/api/event')
      .then(({ listen }) =>
        listen<{ text: string }>('clipboard:changed', (event) => {
          const text = event.payload?.text ?? ''
          if (!text.trim()) return
          sendRef.current?.(text)
          setLastText(text)
          setCount((n) => n + 1)
        }),
      )
      .then((u) => {
        if (cancelled) u()
        else unlisten = u
      })
      .catch((err) => {
        console.warn('Tauri clipboard bridge not available:', err)
      })

    return () => {
      cancelled = true
      unlisten?.()
    }
  }, [enabled, isTauri])

  return { isTauri, wsState: state, count, lastText }
}
