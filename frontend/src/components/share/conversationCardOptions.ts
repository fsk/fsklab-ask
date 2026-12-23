import { isProfileCardTheme, type ProfileCardTheme } from './profileCardOptions'

export const CONVERSATION_X_TEXT = 'Anonim bir soruyu cevapladım. 👀'
export const CONVERSATION_UNANSWERED_X_TEXT = 'Anonim bir soru aldım. 👀'

export function conversationCardTheme(value: string | null | undefined): ProfileCardTheme {
  return isProfileCardTheme(value) ? value : 'midnight'
}

export function conversationCardShareUrl(conversationUrl: string, theme: ProfileCardTheme) {
  const base = typeof window === 'undefined' ? 'https://ask.fsk.codes' : window.location.origin
  const url = new URL(conversationUrl, base)
  url.search = ''
  url.hash = ''
  url.searchParams.set('theme', theme)
  return url.toString()
}

export function conversationCardXShareUrl(shareUrl: string, answered: boolean) {
  const text = answered ? CONVERSATION_X_TEXT : CONVERSATION_UNANSWERED_X_TEXT
  return `https://x.com/intent/post?text=${encodeURIComponent(text)}&url=${encodeURIComponent(shareUrl)}`
}

export function conversationCardFileName(username: string, theme: ProfileCardTheme) {
  const safe = username.replace(/[^A-Za-z0-9_]/g, '') || 'profil'
  return `ask-${safe}-soru-cevap-${theme}.png`
}

export function conversationCardImagePath(conversationId: string, theme: ProfileCardTheme, version?: string | null) {
  const params = new URLSearchParams({ theme })
  if (version) params.set('v', version)
  return `/api/og/conversations/${encodeURIComponent(conversationId)}.png?${params.toString()}`
}

export function supportsImageCopy() {
  return typeof navigator !== 'undefined'
    && typeof navigator.clipboard?.write === 'function'
    && typeof ClipboardItem !== 'undefined'
}
