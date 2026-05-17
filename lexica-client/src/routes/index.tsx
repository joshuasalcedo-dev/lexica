import { createFileRoute, Link } from '@tanstack/react-router'
import { useMutation, useQuery } from '@tanstack/react-query'
import { useEffect, useState } from 'react'

import { StatusBar } from '#/components/StatusBar'
import { getClient } from '#/lib/api'
import { configIsComplete, loadConfig, saveConfig } from '#/lib/config'
import { useCrawler } from '#/lib/useCrawler'
import { useDebounced } from '#/lib/useDebounced'
import { useGlobalKeystrokes } from '#/lib/useGlobalKeystrokes'
import { useTauriClipboardBridge } from '#/lib/useTauriClipboardBridge'
import { useWebSocket } from '#/lib/useWebSocket'

export const Route = createFileRoute('/')({ component: Home })

// --- types we expect back from the server ---------------------------------
// Once `pnpm gen:api` has run, these can be replaced with the generated
// `components['schemas']['TextContent']` / `TextSummary` types.

type TextSummary = {
  id: string
  hash: string
  sizeBytes: number
  createdAt: string
  source: { type: string; name?: string | null }
}

type TextContent = {
  id: string
  content: string
  sizeBytes: number
  language?: string | null
  contentType?: string | null
  programmingLanguage?: string | null
  createdAt: string
}

type Page<T> = {
  content: Array<T>
  totalElements: number
  totalPages: number
  number: number
  size: number
}

function Home() {
  const [config, setConfig] = useState(loadConfig)
  const ready = configIsComplete(config)

  const [rawQuery, setRawQuery] = useState('')
  const query = useDebounced(rawQuery, 200)
  const [captureText, setCaptureText] = useState('')

  const search = useQuery({
    queryKey: ['search', query],
    enabled: ready && query.trim().length > 0,
    queryFn: async () => {
      const client = getClient()
      const res = await client.GET('/texts/search' as never, {
        params: { query: { q: query, size: 20 } },
      } as never)
      if (res.error) throw new Error(JSON.stringify(res.error))
      return res.data as Page<TextContent>
    },
  })

  const capture = useMutation({
    mutationFn: async (value: string) => {
      const client = getClient()
      const res = await client.POST('/texts' as never, {
        body: value,
        // openapi-fetch isn't great with text/plain bodies without a
        // serializer; pass the raw string via parseAs + headers.
        headers: { 'Content-Type': 'text/plain', 'X-Source-Type': 'MANUAL' },
        bodySerializer: (b: unknown) => b as string,
        parseAs: 'json',
      } as never)
      if (res.error) throw new Error(JSON.stringify(res.error))
      return res.data as TextSummary
    },
    onSuccess: () => {
      setCaptureText('')
      // Bust the current search so the new entry shows up.
      search.refetch()
    },
  })

  // Clipboard bridge (active when running inside Tauri).
  const clipboard = useTauriClipboardBridge({ enabled: ready })

  // File crawler bridge.
  const crawler = useCrawler()

  // Global keystroke listener (system-wide; opt-in).
  const keys = useGlobalKeystrokes()

  // Suggestions for whichever prefix is "active" — global if enabled, else
  // the capture textarea's debounced value.
  const [globalSuggestions, setGlobalSuggestions] = useState<
    Array<{ text: string; count: number }>
  >([])

  // Live next-word suggestions while typing in the capture textarea.
  const [suggestions, setSuggestions] = useState<Array<{ text: string; count: number }>>(
    [],
  )
  const debouncedCapture = useDebounced(captureText, 180)
  const suggest = useWebSocket(
    '/ws/suggest',
    (msg) => {
      try {
        const parsed = JSON.parse(msg)
        if (Array.isArray(parsed.suggestions)) setSuggestions(parsed.suggestions)
      } catch {
        /* ignore */
      }
    },
    { enabled: ready },
  )
  useEffect(() => {
    if (!debouncedCapture.trim() || suggest.state !== 'open') {
      setSuggestions([])
      return
    }
    suggest.send(JSON.stringify({ prefix: debouncedCapture, limit: 5 }))
    // suggest.send is unstable across renders; calling the latest closure
    // each time the primitives change is correct and the omission is intentional.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [debouncedCapture, suggest.state])

  // Separate socket for global suggestions so the two streams don't collide.
  const debouncedGlobal = useDebounced(keys.prefix, 120)
  const globalSuggest = useWebSocket(
    '/ws/suggest',
    (msg) => {
      try {
        const parsed = JSON.parse(msg)
        if (Array.isArray(parsed.suggestions)) setGlobalSuggestions(parsed.suggestions)
      } catch {
        /* ignore */
      }
    },
    { enabled: ready && keys.enabled },
  )
  useEffect(() => {
    if (!keys.enabled || !debouncedGlobal.trim() || globalSuggest.state !== 'open') {
      setGlobalSuggestions([])
      return
    }
    globalSuggest.send(JSON.stringify({ prefix: debouncedGlobal, limit: 5 }))
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [debouncedGlobal, globalSuggest.state, keys.enabled])

  // Tell Rust the current top suggestion so Tab can insert it system-wide.
  const topSuggestionText = globalSuggestions[0]?.text
  useEffect(() => {
    if (!keys.enabled) return
    keys.setPendingSuggestion(topSuggestionText ? keys.prefix + topSuggestionText : null)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [topSuggestionText, keys.enabled, keys.prefix])

  if (!ready) return <SettingsScreen config={config} onSave={(c) => setConfig(c)} />

  return (
    <main className="min-h-screen bg-[var(--foam)] p-6 pb-12 text-[var(--sea-ink)]">
      <header className="mx-auto flex max-w-3xl items-center justify-between pb-6">
        <div className="flex items-center gap-4">
          <h1 className="text-3xl font-bold tracking-tight">Lexica</h1>
          <Link to="/graph" className="text-sm underline">
            Trails →
          </Link>
        </div>
        <div className="flex items-center gap-2">
          {crawler.isTauri && (
            <button
              disabled={crawler.running}
              onClick={crawler.pickAndCrawl}
              className="rounded-md border border-[var(--line)] bg-white/70 px-3 py-1.5 text-sm hover:bg-white disabled:opacity-50"
              title="Pick a folder; .gitignore is respected"
            >
              {crawler.running ? 'Crawling…' : 'Crawl folder'}
            </button>
          )}
          {crawler.isTauri && crawler.running && (
            <button
              onClick={crawler.cancel}
              className="rounded-md border border-red-200 bg-red-50 px-3 py-1.5 text-sm text-red-700 hover:bg-red-100"
            >
              Cancel
            </button>
          )}
          {keys.isTauri && (
            <label
              className="flex items-center gap-2 rounded-md border border-[var(--line)] bg-white/70 px-3 py-1.5 text-sm"
              title="System-wide key listener (Windows hook). Off by default."
            >
              <input
                type="checkbox"
                checked={keys.enabled}
                onChange={(e) => (e.target.checked ? keys.start() : keys.stop())}
              />
              Global suggest
            </label>
          )}
          <button
            className="rounded-md border border-[var(--line)] bg-white/70 px-3 py-1.5 text-sm hover:bg-white"
            onClick={() => setConfig({ ...config, apiKey: '' })}
          >
            Settings
          </button>
        </div>
      </header>

      {keys.enabled && keys.prefix && (
        <div className="mx-auto mb-4 max-w-3xl rounded-xl border border-[var(--line)] bg-white/80 p-3 text-sm shadow-sm">
          <div className="flex flex-wrap items-center gap-2">
            <span className="text-[var(--sea-ink-soft)]">Typing:</span>
            <code className="rounded bg-[var(--sand)] px-2 py-0.5 font-mono">
              {keys.prefix}
            </code>
            {globalSuggestions[0] && (
              <span className="rounded border border-[var(--line)] bg-white px-2 py-0.5 text-xs">
                <kbd className="rounded bg-[var(--sand)] px-1 font-mono">Tab</kbd>
                <span className="ml-1.5">→ {globalSuggestions[0].text}</span>
              </span>
            )}
            {globalSuggestions.slice(1).length > 0 && (
              <div className="flex flex-wrap gap-1.5">
                {globalSuggestions.slice(1).map((s) => (
                  <span
                    key={s.text}
                    className="rounded-full border border-[var(--line)] bg-white px-2 py-0.5 text-xs"
                    title={`seen ${s.count}×`}
                  >
                    {s.text}
                    <span className="ml-1 text-[var(--sea-ink-soft)]">×{s.count}</span>
                  </span>
                ))}
              </div>
            )}
          </div>
        </div>
      )}

      <section className="mx-auto max-w-3xl">
        <input
          autoFocus
          value={rawQuery}
          onChange={(e) => setRawQuery(e.target.value)}
          placeholder="Search everything you've typed, copied, or fetched…"
          className="w-full rounded-xl border border-[var(--line)] bg-white/80 px-4 py-3 text-lg shadow-sm outline-none focus:ring-2 focus:ring-[var(--lagoon)]"
        />

        {search.isFetching && rawQuery && (
          <p className="mt-3 text-sm text-[var(--sea-ink-soft)]">Searching…</p>
        )}
        {search.error && (
          <p className="mt-3 text-sm text-red-600">{String(search.error)}</p>
        )}

        <ul className="mt-4 space-y-3">
          {search.data?.content?.map((hit) => (
            <ResultCard key={hit.id} hit={hit} />
          ))}
          {!search.isFetching && query && search.data?.content?.length === 0 && (
            <li className="text-sm text-[var(--sea-ink-soft)]">No matches.</li>
          )}
        </ul>
      </section>

      <section className="mx-auto mt-12 max-w-3xl">
        <h2 className="mb-2 text-sm font-semibold uppercase tracking-wide text-[var(--sea-ink-soft)]">
          Capture
        </h2>
        <textarea
          value={captureText}
          onChange={(e) => setCaptureText(e.target.value)}
          placeholder="Paste or type anything to add it to your memory…"
          className="h-32 w-full rounded-xl border border-[var(--line)] bg-white/80 p-3 outline-none focus:ring-2 focus:ring-[var(--lagoon)]"
        />
        <div className="mt-2 flex items-center justify-between">
          <span className="text-xs text-[var(--sea-ink-soft)]">
            {captureText.length} chars · suggest: {suggest.state}
          </span>
          <button
            disabled={!captureText.trim() || capture.isPending}
            onClick={() => capture.mutate(captureText)}
            className="rounded-md bg-[var(--lagoon-deep)] px-4 py-2 text-sm font-medium text-white disabled:opacity-50"
          >
            {capture.isPending ? 'Saving…' : 'Save'}
          </button>
        </div>

        {suggestions.length > 0 && (
          <div className="mt-2 flex flex-wrap gap-1.5">
            {suggestions.map((s) => (
              <button
                key={s.text}
                onClick={() =>
                  setCaptureText((prev) =>
                    prev.endsWith(' ') ? prev + s.text + ' ' : prev + ' ' + s.text + ' ',
                  )
                }
                className="rounded-full border border-[var(--line)] bg-white/70 px-2 py-0.5 text-xs hover:bg-white"
                title={`seen ${s.count}×`}
              >
                {s.text}
                <span className="ml-1 text-[var(--sea-ink-soft)]">×{s.count}</span>
              </button>
            ))}
          </div>
        )}

        {capture.error && (
          <p className="mt-2 text-sm text-red-600">{String(capture.error)}</p>
        )}
      </section>

      <StatusBar
        clipboard={{
          isTauri: clipboard.isTauri,
          wsState: clipboard.wsState,
          count: clipboard.count,
          lastText: clipboard.lastText,
        }}
        suggest={suggest.state}
        crawl={{
          isTauri: crawler.isTauri,
          progress: crawler.progress,
          running: crawler.running,
        }}
      />
    </main>
  )
}

function ResultCard({ hit }: { hit: TextContent }) {
  return (
    <li className="rounded-xl border border-[var(--line)] bg-white/80 p-4 shadow-sm">
      <div className="mb-2 flex flex-wrap gap-2 text-xs text-[var(--sea-ink-soft)]">
        {hit.contentType && <Pill>{hit.contentType}</Pill>}
        {hit.programmingLanguage && hit.programmingLanguage !== 'NONE' && (
          <Pill>{hit.programmingLanguage}</Pill>
        )}
        {hit.language && <Pill>{hit.language}</Pill>}
        <span className="ml-auto">{new Date(hit.createdAt).toLocaleString()}</span>
      </div>
      <pre className="max-h-48 overflow-auto whitespace-pre-wrap text-sm">
        {hit.content}
      </pre>
    </li>
  )
}

function Pill({ children }: { children: React.ReactNode }) {
  return (
    <span className="rounded-full bg-[var(--sand)] px-2 py-0.5 text-[10px] font-medium uppercase tracking-wider">
      {children}
    </span>
  )
}

function SettingsScreen({
  config,
  onSave,
}: {
  config: { baseUrl: string; apiKey: string }
  onSave: (c: { baseUrl: string; apiKey: string }) => void
}) {
  const [baseUrl, setBaseUrl] = useState(config.baseUrl)
  const [apiKey, setApiKey] = useState(config.apiKey)
  const [testing, setTesting] = useState(false)
  const [testError, setTestError] = useState<string | null>(null)

  useEffect(() => setTestError(null), [baseUrl, apiKey])

  const submit = async () => {
    setTesting(true)
    setTestError(null)
    try {
      const res = await fetch(`${baseUrl.replace(/\/+$/, '')}/texts?size=1`, {
        headers: { 'X-API-Key': apiKey },
      })
      if (!res.ok) throw new Error(`${res.status} ${res.statusText}`)
      saveConfig({ baseUrl, apiKey })
      onSave({ baseUrl, apiKey })
    } catch (e) {
      setTestError(String((e as Error).message))
    } finally {
      setTesting(false)
    }
  }

  return (
    <main className="flex min-h-screen items-center justify-center bg-[var(--foam)] p-6 text-[var(--sea-ink)]">
      <form
        onSubmit={(e) => {
          e.preventDefault()
          submit()
        }}
        className="w-full max-w-md space-y-4 rounded-2xl border border-[var(--line)] bg-white/80 p-6 shadow"
      >
        <h1 className="text-2xl font-bold">Connect to Lexica</h1>
        <p className="text-sm text-[var(--sea-ink-soft)]">
          Point this client at your Lexica server and paste the API key from
          <code className="mx-1 rounded bg-[var(--sand)] px-1">data/api-key.txt</code>.
        </p>

        <label className="block text-sm">
          <span className="mb-1 block font-medium">Server URL</span>
          <input
            value={baseUrl}
            onChange={(e) => setBaseUrl(e.target.value)}
            placeholder="http://localhost:8080"
            className="w-full rounded-md border border-[var(--line)] bg-white px-3 py-2"
          />
        </label>

        <label className="block text-sm">
          <span className="mb-1 block font-medium">API key</span>
          <input
            value={apiKey}
            onChange={(e) => setApiKey(e.target.value)}
            type="password"
            placeholder="64-char hex string"
            className="w-full rounded-md border border-[var(--line)] bg-white px-3 py-2 font-mono"
          />
        </label>

        {testError && (
          <p className="rounded-md bg-red-50 px-3 py-2 text-sm text-red-700">
            {testError}
          </p>
        )}

        <button
          type="submit"
          disabled={!baseUrl || !apiKey || testing}
          className="w-full rounded-md bg-[var(--lagoon-deep)] px-4 py-2 font-medium text-white disabled:opacity-50"
        >
          {testing ? 'Testing…' : 'Connect'}
        </button>
      </form>
    </main>
  )
}
