export const X_SHARE_TEXT = 'Bana anonim bir soru sor 👀\n\nBelki de bugüne kadar soramadığın bir şey vardır.'

export const THREADS_SHARE_TEXT = 'Merak ettiğin ama soramadığın bir şey var mı? 👀\n\nİsmini bilmeyeceğim, söz. 😄'

export const WHATSAPP_SHARE_TEXT = 'Bana anonim olarak soru sorabilirsin 😄'

export const NATIVE_SHARE_TEXT = 'Bana anonim olarak soru sorabilirsin 😄'

export function xShareUrl(profileUrl: string) {
  return `https://x.com/intent/post?text=${encodeURIComponent(`${X_SHARE_TEXT}\n\n${profileUrl}`)}`
}

export function threadsShareUrl(profileUrl: string) {
  return `https://www.threads.net/intent/post?text=${encodeURIComponent(`${THREADS_SHARE_TEXT}\n\n${profileUrl}`)}`
}

export function whatsappShareUrl(profileUrl: string) {
  return `https://wa.me/?text=${encodeURIComponent(`${WHATSAPP_SHARE_TEXT}\n\n${profileUrl}`)}`
}

export function scrollBehavior(): ScrollBehavior {
  return typeof window !== 'undefined' && window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ? 'auto' : 'smooth'
}

export function storyFileName(username: string) {
  const safe = username.replace(/[^A-Za-z0-9_]/g, '') || 'profil'
  return `ask-${safe}-story.png`
}

export function supportsNativeShare() {
  return typeof navigator !== 'undefined' && typeof navigator.share === 'function'
}

export function supportsFileShare(file: File) {
  try {
    return supportsNativeShare()
      && typeof navigator.canShare === 'function'
      && navigator.canShare({ files: [file] })
  } catch {
    return false
  }
}

export function isShareCancellation(error: unknown) {
  return error instanceof DOMException && error.name === 'AbortError'
}

export type NativeShareResult = 'shared' | 'cancelled' | 'unsupported' | 'failed'

export async function shareNatively(data: ShareData): Promise<NativeShareResult> {
  if (!supportsNativeShare()) return 'unsupported'
  if (data.files && data.files.length > 0) {
    try {
      if (typeof navigator.canShare !== 'function' || !navigator.canShare({ files: data.files })) {
        return 'unsupported'
      }
    } catch {
      return 'unsupported'
    }
  }
  try {
    await navigator.share(data)
    return 'shared'
  } catch (error) {
    if (isShareCancellation(error)) return 'cancelled'
    return 'failed'
  }
}

const WELCOME_SESSION_KEY = 'ask.welcome.pending'
const WELCOME_LOGIN_KEY = 'ask.welcome.after-login'

function readStorage(storage: Storage, key: string) {
  try {
    return storage.getItem(key)
  } catch {
    return null
  }
}

function writeStorage(storage: Storage, key: string, value: string | null) {
  try {
    if (value === null) storage.removeItem(key)
    else storage.setItem(key, value)
  } catch {
    // Depolama kapalıysa karşılama ekranı atlanır.
  }
}

export function markWelcomePending(username: string) {
  writeStorage(sessionStorage, WELCOME_SESSION_KEY, username.toLowerCase())
}

export function markWelcomeAfterLogin(username: string) {
  writeStorage(localStorage, WELCOME_LOGIN_KEY, username.toLowerCase())
}

export function welcomeIsPending(username: string) {
  return readStorage(sessionStorage, WELCOME_SESSION_KEY) === username.toLowerCase()
}

export function consumeWelcomeAfterLogin(username: string | undefined) {
  const pending = readStorage(localStorage, WELCOME_LOGIN_KEY)
  if (!pending) return false
  writeStorage(localStorage, WELCOME_LOGIN_KEY, null)
  return Boolean(username) && pending === username!.toLowerCase()
}

export function finishWelcome() {
  writeStorage(sessionStorage, WELCOME_SESSION_KEY, null)
  writeStorage(localStorage, WELCOME_LOGIN_KEY, null)
}
