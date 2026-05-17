import { useEffect, useState } from 'react'

import { loadConfig } from './config'

export type CrawlProgress = {
  scanned: number
  sent: number
  skipped: number
  errors: number
  current: string
  done: boolean
}

const EMPTY: CrawlProgress = {
  scanned: 0,
  sent: 0,
  skipped: 0,
  errors: 0,
  current: '',
  done: true,
}

/**
 * Drives the Tauri-side file crawler. Returns:
 *   - `progress`: latest CrawlProgress emitted by Rust
 *   - `running`: convenience boolean
 *   - `pickAndCrawl()`: opens a folder picker, starts the crawl
 *   - `cancel()`: tells the Rust thread to stop after the current file
 *   - `isTauri`: false in plain-browser dev (everything else is a no-op)
 */
export function useCrawler() {
  const isTauri =
    typeof window !== 'undefined' &&
    (typeof (window as { __TAURI__?: unknown }).__TAURI__ !== 'undefined' ||
      typeof (window as { __TAURI_INTERNALS__?: unknown }).__TAURI_INTERNALS__ !==
        'undefined')

  const [progress, setProgress] = useState<CrawlProgress>(EMPTY)
  const running = !progress.done

  useEffect(() => {
    if (!isTauri) return
    let unlisten: (() => void) | null = null
    let cancelled = false
    import('@tauri-apps/api/event')
      .then(({ listen }) =>
        listen<CrawlProgress>('crawl:progress', (e) => setProgress(e.payload)),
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

  async function pickAndCrawl() {
    if (!isTauri) return
    const { open } = await import('@tauri-apps/plugin-dialog')
    const picked = await open({ directory: true, multiple: false })
    if (!picked || typeof picked !== 'string') return
    const { invoke } = await import('@tauri-apps/api/core')
    const { baseUrl, apiKey } = loadConfig()
    setProgress({ ...EMPTY, done: false, current: picked })
    await invoke('crawl_start', {
      options: { path: picked, baseUrl: baseUrl, apiKey: apiKey },
    })
  }

  async function cancel() {
    if (!isTauri) return
    const { invoke } = await import('@tauri-apps/api/core')
    await invoke('crawl_cancel')
  }

  return { isTauri, progress, running, pickAndCrawl, cancel }
}
