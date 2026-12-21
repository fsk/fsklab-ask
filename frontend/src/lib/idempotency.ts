import { api } from '@/lib/api'

let sessionInitialization: Promise<void> | null = null

export function initializeAnonymousSession() {
  if (!sessionInitialization) {
    sessionInitialization = api.post<void>('/api/anonymous/session').finally(() => {
      sessionInitialization = null
    })
  }
  return sessionInitialization
}

function createKey() {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID()
  }
  const bytes = new Uint8Array(16)
  crypto.getRandomValues(bytes)
  bytes[6] = (bytes[6] & 0x0f) | 0x40
  bytes[8] = (bytes[8] & 0x3f) | 0x80
  const hex = Array.from(bytes, (byte) => byte.toString(16).padStart(2, '0')).join('')
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`
}

interface StoredSubmission {
  key: string
  fingerprint: string
}

function read(storageKey: string): StoredSubmission | null {
  try {
    const raw = sessionStorage.getItem(storageKey)
    return raw ? (JSON.parse(raw) as StoredSubmission) : null
  } catch {
    return null
  }
}

export function idempotencyKeyFor(storageKey: string, fingerprint: string) {
  const stored = read(storageKey)
  const reusable = Boolean(stored && stored.fingerprint === fingerprint && stored.key)
  if (reusable && stored) {
    return stored.key
  }
  const key = createKey()
  try {
    sessionStorage.setItem(storageKey, JSON.stringify({ key, fingerprint }))
  } catch {
    // Storage can be unavailable; the in-memory caller still uses this key for the current attempt.
  }
  return key
}

export function clearIdempotencyKey(storageKey: string) {
  try {
    sessionStorage.removeItem(storageKey)
  } catch {
    // Ignore unavailable storage.
  }
}
