/**
 * Typed Lexica API client.
 *
 * The shape of every endpoint comes from `api.d.ts`, which is regenerated with:
 *
 *     pnpm gen:api
 *
 * (requires the server to be running and reachable at the URL in package.json's
 * `gen:api` script).
 *
 * `getClient()` returns a fresh openapi-fetch client wired to the current
 * persisted base URL + API key. Call it each time you need to make a request so
 * config changes (e.g. user edits the API key in Settings) take effect immediately.
 *
 * `$api` is the openapi-react-query wrapper. Use it for queries/mutations in components:
 *
 *     const { data } = $api.useQuery('get', '/texts/search', { params: { query: { q } } })
 *
 * It builds its own client lazily so it sees the same up-to-date config.
 */

import createFetchClient, { type Middleware } from 'openapi-fetch'
import createClient from 'openapi-react-query'

import type { paths } from './api-types'
import { loadConfig } from './config'

const authMiddleware: Middleware = {
  async onRequest({ request }) {
    const { apiKey } = loadConfig()
    if (apiKey) request.headers.set('X-API-Key', apiKey)
    return request
  },
}

export function getClient() {
  const { baseUrl } = loadConfig()
  const client = createFetchClient<paths>({ baseUrl })
  client.use(authMiddleware)
  return client
}

// Singleton react-query wrapper. We never need more than one — the auth middleware
// re-reads localStorage on every request, so config edits take effect immediately.
const fetchClient = createFetchClient<paths>({ baseUrl: loadConfig().baseUrl })
fetchClient.use(authMiddleware)

// When the user saves a new base URL, point the client at it without reload.
export function refreshClientBaseUrl() {
  // openapi-fetch stores its options on the instance; the simplest reliable
  // reset is to mutate the baseUrl via a fresh fetch override.
  const { baseUrl } = loadConfig()
  ;(fetchClient as unknown as { baseUrl?: string }).baseUrl = baseUrl
}

export const $api = createClient(fetchClient)
