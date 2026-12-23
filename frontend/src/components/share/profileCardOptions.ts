export const PROFILE_CARD_THEMES = [
  { id: 'midnight', label: 'Midnight' },
  { id: 'aurora', label: 'Aurora' },
  { id: 'minimal', label: 'Minimal' },
] as const

export type ProfileCardTheme = (typeof PROFILE_CARD_THEMES)[number]['id']

export const PROFILE_CARD_TITLES = [
  { id: '1', text: 'Bana anonim bir soru sor.' },
  { id: '2', text: 'Hakkımda neyi merak ediyorsun?' },
  { id: '3', text: 'Anonimsin. Hadi sor!' },
  { id: '4', text: 'Bana söyleyemediğin ne var?' },
  { id: '5', text: 'Bir soru hakkın olsaydı ne sorardın?' },
  { id: '6', text: 'Çekinmeden sorabilirsin.' },
  { id: '7', text: 'Hadi biraz sohbet edelim.' },
] as const

export type ProfileCardTitle = (typeof PROFILE_CARD_TITLES)[number]['id']

export const PROFILE_CARD_X_TEXT = 'Merak ettiğiniz ne varsa anonim olarak sorabilirsiniz. 👀'

export const DEFAULT_PROFILE_CARD_THEME: ProfileCardTheme = 'midnight'
export const DEFAULT_PROFILE_CARD_TITLE: ProfileCardTitle = '1'

export function isProfileCardTheme(value: string | null | undefined): value is ProfileCardTheme {
  return PROFILE_CARD_THEMES.some((theme) => theme.id === value)
}

export function isProfileCardTitle(value: string | null | undefined): value is ProfileCardTitle {
  return PROFILE_CARD_TITLES.some((title) => title.id === value)
}

export function profileCardStorageKey(username: string) {
  return `ask.profile-card.${username.toLowerCase()}`
}

export function readProfileCardPreference(username: string): { theme: ProfileCardTheme; title: ProfileCardTitle } {
  try {
    const raw = localStorage.getItem(profileCardStorageKey(username))
    if (!raw) return { theme: DEFAULT_PROFILE_CARD_THEME, title: DEFAULT_PROFILE_CARD_TITLE }
    const parsed = JSON.parse(raw) as { theme?: string; title?: string }
    return {
      theme: isProfileCardTheme(parsed.theme) ? parsed.theme : DEFAULT_PROFILE_CARD_THEME,
      title: isProfileCardTitle(parsed.title) ? parsed.title : DEFAULT_PROFILE_CARD_TITLE,
    }
  } catch {
    return { theme: DEFAULT_PROFILE_CARD_THEME, title: DEFAULT_PROFILE_CARD_TITLE }
  }
}

export function writeProfileCardPreference(username: string, theme: ProfileCardTheme, title: ProfileCardTitle) {
  try {
    localStorage.setItem(profileCardStorageKey(username), JSON.stringify({ theme, title }))
  } catch {
    // Yerel depolama kullanılamıyorsa seçim yalnızca açık sayfada kalır.
  }
}

export function profileCardShareUrl(profileUrl: string, theme: ProfileCardTheme, title: ProfileCardTitle) {
  const base = typeof window === 'undefined' ? 'https://ask.fsk.codes' : window.location.origin
  const url = new URL(profileUrl, base)
  url.search = ''
  url.hash = ''
  url.searchParams.set('theme', theme)
  url.searchParams.set('title', title)
  return url.toString()
}

export function profileCardXShareUrl(shareUrl: string) {
  return `https://x.com/intent/post?text=${encodeURIComponent(PROFILE_CARD_X_TEXT)}&url=${encodeURIComponent(shareUrl)}`
}

export function profileCardFileName(username: string, theme: ProfileCardTheme) {
  return `ask-${username}-${theme}.png`
}

export function profileCardImagePath(username: string, theme: ProfileCardTheme, title: ProfileCardTitle, avatarUrl: string | null) {
  const params = new URLSearchParams({ theme, title })
  if (avatarUrl) params.set('v', avatarUrl)
  return `/api/og/profiles/${encodeURIComponent(username)}.png?${params.toString()}`
}
