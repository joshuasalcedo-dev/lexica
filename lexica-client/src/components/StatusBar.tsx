import type { CrawlProgress } from '#/lib/useCrawler'
import type { WsState } from '#/lib/useWebSocket'

type Props = {
  clipboard: { isTauri: boolean; wsState: WsState; count: number; lastText: string | null }
  suggest: WsState
  crawl: { isTauri: boolean; progress: CrawlProgress; running: boolean }
}

/**
 * Fixed bottom status bar — shows what every background channel is doing.
 * Goal: at a glance you can see whether the clipboard is being captured,
 * whether suggestions are wired up, and how a long-running crawl is going.
 */
export function StatusBar({ clipboard, suggest, crawl }: Props) {
  const p = crawl.progress
  return (
    <footer className="fixed inset-x-0 bottom-0 z-50 border-t border-[var(--line)] bg-white/90 px-4 py-1.5 text-xs text-[var(--sea-ink)] backdrop-blur">
      <div className="mx-auto flex max-w-6xl flex-wrap items-center gap-4">
        {clipboard.isTauri ? (
          <Channel label="Clipboard" state={clipboard.wsState}>
            <span className="font-mono">{clipboard.count}</span> captured
            {clipboard.lastText && (
              <span className="ml-2 max-w-[260px] truncate text-[var(--sea-ink-soft)]">
                ↳ {clipboard.lastText.slice(0, 60)}
              </span>
            )}
          </Channel>
        ) : (
          <Channel label="Clipboard" state="idle">
            (browser — Tauri only)
          </Channel>
        )}

        <Channel label="Suggest" state={suggest} />

        {crawl.isTauri && (
          <div className="ml-auto flex min-w-[280px] flex-1 items-center gap-2">
            <span className="font-medium">Crawl</span>
            {crawl.running ? (
              <>
                <ProgressBar percent={crawlPercent(p)} />
                <span className="whitespace-nowrap font-mono text-[var(--sea-ink-soft)]">
                  {p.sent}/{p.scanned} sent · {p.skipped} skipped · {p.errors} errors
                </span>
                {p.current && (
                  <span
                    className="max-w-[260px] truncate text-[var(--sea-ink-soft)]"
                    title={p.current}
                  >
                    {basename(p.current)}
                  </span>
                )}
              </>
            ) : p.scanned > 0 ? (
              <span className="text-[var(--sea-ink-soft)]">
                last: {p.sent}/{p.scanned} sent · {p.skipped} skipped · {p.errors} errors
              </span>
            ) : (
              <span className="text-[var(--sea-ink-soft)]">idle</span>
            )}
          </div>
        )}
      </div>
    </footer>
  )
}

function Channel({
  label,
  state,
  children,
}: {
  label: string
  state: WsState
  children?: React.ReactNode
}) {
  return (
    <div className="flex items-center gap-1.5">
      <Dot state={state} />
      <span className="font-medium">{label}</span>
      {children && <span>·</span>}
      <span className="text-[var(--sea-ink-soft)]">{children}</span>
    </div>
  )
}

function Dot({ state }: { state: WsState }) {
  const color =
    state === 'open'
      ? 'bg-emerald-500'
      : state === 'connecting'
        ? 'bg-amber-500 animate-pulse'
        : state === 'error'
          ? 'bg-red-500'
          : 'bg-gray-400'
  return <span className={`inline-block h-2 w-2 rounded-full ${color}`} />
}

function ProgressBar({ percent }: { percent: number | null }) {
  // Crawl total is unknown until we finish, so render an indeterminate stripe
  // when we don't have a meaningful percent.
  if (percent == null) {
    return (
      <span className="relative h-1.5 w-32 overflow-hidden rounded-full bg-[var(--sand)]">
        <span
          className="absolute inset-y-0 w-1/3 animate-pulse rounded-full"
          style={{ background: 'var(--lagoon-deep)' }}
        />
      </span>
    )
  }
  return (
    <span className="relative h-1.5 w-32 overflow-hidden rounded-full bg-[var(--sand)]">
      <span
        className="absolute inset-y-0 left-0 rounded-full transition-all"
        style={{ width: `${percent}%`, background: 'var(--lagoon-deep)' }}
      />
    </span>
  )
}

function crawlPercent(p: CrawlProgress): number | null {
  if (p.done) return 100
  // We don't know the total, so this is always indeterminate while running.
  return null
}

function basename(p: string): string {
  const idx = Math.max(p.lastIndexOf('/'), p.lastIndexOf('\\'))
  return idx >= 0 ? p.slice(idx + 1) : p
}
