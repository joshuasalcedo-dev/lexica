import { useEffect, useRef, useState } from 'react'

import { loadConfig } from './config'

/**
 * Build a ws:// URL from the configured baseUrl + a path, appending the API
 * key as a query param (the only way to authenticate WS handshakes from a
 * browser, since custom headers can't be set on the WebSocket constructor).
 */
function buildWsUrl(path: string): string {
  const { baseUrl, apiKey } = loadConfig()
  const u = new URL(baseUrl)
  u.protocol = u.protocol === 'https:' ? 'wss:' : 'ws:'
  u.pathname = path
  if (apiKey) u.searchParams.set('apiKey', apiKey)
  return u.toString()
}

export type WsState = 'idle' | 'connecting' | 'open' | 'closed' | 'error'

/**
 * Maintains an auto-reconnecting WebSocket to the given path.
 *
 * - `send(text)` queues messages while the socket is still connecting.
 * - `onMessage` fires for every inbound frame; pass a stable ref (or wrap in
 *   useCallback) to avoid reconnect storms.
 * - Reconnects on close with a small backoff. Stops when the component unmounts.
 */
export function useWebSocket(
  path: string,
  onMessage?: (data: string) => void,
  options: { enabled?: boolean; extraQuery?: Record<string, string> } = {},
) {
  const { enabled = true, extraQuery } = options
  const [state, setState] = useState<WsState>('idle')
  const wsRef = useRef<WebSocket | null>(null)
  const outboxRef = useRef<Array<string>>([])
  const onMessageRef = useRef(onMessage)
  onMessageRef.current = onMessage

  useEffect(() => {
    if (!enabled) return

    let cancelled = false
    let retry = 0

    function connect() {
      if (cancelled) return
      let url = buildWsUrl(path)
      if (extraQuery) {
        const u = new URL(url)
        for (const [k, v] of Object.entries(extraQuery)) u.searchParams.set(k, v)
        url = u.toString()
      }
      setState('connecting')
      const ws = new WebSocket(url)
      wsRef.current = ws

      ws.onopen = () => {
        retry = 0
        setState('open')
        // Drain anything we queued while connecting.
        for (const msg of outboxRef.current.splice(0)) ws.send(msg)
      }
      ws.onmessage = (evt) => onMessageRef.current?.(String(evt.data))
      ws.onerror = () => setState('error')
      ws.onclose = () => {
        setState('closed')
        wsRef.current = null
        if (cancelled) return
        const backoff = Math.min(10_000, 500 * 2 ** retry++)
        setTimeout(connect, backoff)
      }
    }

    connect()

    return () => {
      cancelled = true
      wsRef.current?.close()
      wsRef.current = null
    }
    // We intentionally re-connect only when path/enabled/extraQuery change.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [path, enabled, JSON.stringify(extraQuery)])

  function send(text: string) {
    const ws = wsRef.current
    if (ws && ws.readyState === WebSocket.OPEN) ws.send(text)
    else outboxRef.current.push(text)
  }

  return { state, send }
}
