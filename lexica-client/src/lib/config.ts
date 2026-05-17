/**
 * Where the running Lexica server lives and the API key to call it with.
 * Both are persisted to localStorage so the user only enters them once per device.
 */

const KEY_BASE_URL = 'lexica.baseUrl'
const KEY_API_KEY = 'lexica.apiKey'

const DEFAULT_BASE_URL = 'http://localhost:8080'

export type LexicaConfig = {
  baseUrl: string
  apiKey: string
}

export function loadConfig(): LexicaConfig {
  if (typeof window === 'undefined') {
    return { baseUrl: DEFAULT_BASE_URL, apiKey: '' }
  }
  return {
    baseUrl: localStorage.getItem(KEY_BASE_URL) || DEFAULT_BASE_URL,
    apiKey: localStorage.getItem(KEY_API_KEY) || '',
  }
}

export function saveConfig(config: LexicaConfig): void {
  if (typeof window === 'undefined') return
  localStorage.setItem(KEY_BASE_URL, config.baseUrl)
  localStorage.setItem(KEY_API_KEY, config.apiKey)
}

export function configIsComplete(config: LexicaConfig): boolean {
  return Boolean(config.baseUrl) && Boolean(config.apiKey)
}
