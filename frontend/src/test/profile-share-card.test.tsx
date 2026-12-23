import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { ProfileShareDialog } from '@/components/share/ProfileSharing'
import {
  PROFILE_CARD_THEMES,
  PROFILE_CARD_TITLES,
  PROFILE_CARD_X_TEXT,
  profileCardFileName,
  profileCardShareUrl,
  profileCardXShareUrl,
} from '@/components/share/profileCardOptions'
import { conversationCardFileName, conversationCardShareUrl, conversationCardXShareUrl } from '@/components/share/conversationCardOptions'

const profile = {
  username: 'ornek_kullanici',
  displayName: 'Örnek Kullanıcı',
  profileUrl: 'https://ask.fsk.codes/ornek_kullanici',
  avatarUrl: null as string | null,
}

const png = new Uint8Array([137, 80, 78, 71, 13, 10, 26, 10])

beforeEach(() => {
  localStorage.clear()
  URL.createObjectURL = vi.fn(() => 'blob:card')
  URL.revokeObjectURL = vi.fn()
  vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
    const url = String(input)
    if (url.startsWith('/api/og/profiles/')) {
      return new Response(png, { status: 200, headers: { 'content-type': 'image/png' } })
    }
    return new Response(JSON.stringify({}), { status: 404, headers: { 'content-type': 'application/json' } })
  }))
})

describe('Soru cevap paylaşım bağlantısı', () => {
  it('tweet metnini soru ve cevaptan ayırır', () => {
    const conversation = 'https://ask.fsk.codes/furkan/c/5c1f0b7e-1111-4222-8333-444455556666'
    const share = conversationCardShareUrl(conversation, 'aurora')
    const intent = new URL(conversationCardXShareUrl(share, true))
    expect(intent.searchParams.get('text')).toBe('Anonim bir soruyu cevapladım. 👀')
    expect(intent.searchParams.get('url')).toBe(`${conversation}?theme=aurora`)
    expect(conversationCardFileName('furkan', 'aurora')).toBe('ask-furkan-soru-cevap-aurora.png')
  })
})

describe('Profil paylaşım kartı', () => {
  it('seçilen tema ve başlıkla X bağlantısını ve indirme adını üretir', () => {
    const share = profileCardShareUrl(profile.profileUrl, 'aurora', '5')
    expect(share).toBe('https://ask.fsk.codes/ornek_kullanici?theme=aurora&title=5')
    const intent = new URL(profileCardXShareUrl(share))
    expect(intent.origin + intent.pathname).toBe('https://x.com/intent/post')
    expect(intent.searchParams.get('text')).toBe(PROFILE_CARD_X_TEXT)
    expect(intent.searchParams.get('url')).toBe(share)
    expect(profileCardXShareUrl(share).split(encodeURIComponent(share))).toHaveLength(2)
    expect(profileCardFileName(profile.username, 'midnight')).toBe('ask-ornek_kullanici-midnight.png')
  })

  it('önizlemeyi günceller, PNG indirir ve ESC ile kapanır', async () => {
    const user = userEvent.setup()
    const onOpenChange = vi.fn()
    render(<ProfileShareDialog open onOpenChange={onOpenChange} profile={profile} />)
    const dialog = await screen.findByRole('dialog', { name: 'Bağlantımı paylaş' })

    for (const theme of PROFILE_CARD_THEMES) {
      expect(within(dialog).getByRole('radio', { name: theme.label })).toBeInTheDocument()
    }
    for (const title of PROFILE_CARD_TITLES) {
      expect(within(dialog).getByRole('radio', { name: title.text })).toBeInTheDocument()
    }

    const preview = await within(dialog).findByAltText(/paylaşım kartı/)
    expect(preview).toHaveAttribute('src', 'blob:card')

    await user.click(within(dialog).getByRole('radio', { name: 'Minimal' }))
    await user.click(within(dialog).getByRole('radio', { name: 'Çekinmeden sorabilirsin.' }))
    await waitFor(() => {
      const calls = vi.mocked(fetch).mock.calls.map((call) => String(call[0]))
      expect(calls.some((url) => url.includes('theme=minimal') && url.includes('title=6'))).toBe(true)
    })

    const clicks: string[] = []
    const original = HTMLAnchorElement.prototype.click
    HTMLAnchorElement.prototype.click = function click() {
      clicks.push(this.download)
    }
    const download = within(dialog).getByRole('button', { name: 'Görseli indir' })
    await waitFor(() => expect(download).toBeEnabled())
    await user.click(download)
    HTMLAnchorElement.prototype.click = original
    expect(clicks).toContain('ask-ornek_kullanici-minimal.png')

    await user.keyboard('{Escape}')
    expect(onOpenChange).toHaveBeenCalledWith(false)
  })

  it('sistem paylaşımı iptal edilirse hata göstermez', async () => {
    const user = userEvent.setup()
    const share = vi.fn().mockRejectedValue(Object.assign(new Error('cancelled'), { name: 'AbortError' }))
    Object.defineProperty(navigator, 'share', { configurable: true, value: share })
    render(<ProfileShareDialog open onOpenChange={() => undefined} profile={profile} />)
    const dialog = await screen.findByRole('dialog', { name: 'Bağlantımı paylaş' })
    await within(dialog).findByAltText(/paylaşım kartı/)
    await user.click(within(dialog).getByRole('button', { name: 'Paylaş' }))
    await waitFor(() => expect(share).toHaveBeenCalled())
    expect(screen.queryByText(/açılamadı/)).not.toBeInTheDocument()
    expect(share.mock.calls[0][0].url).toBe('https://ask.fsk.codes/ornek_kullanici?theme=midnight&title=1')
    Object.defineProperty(navigator, 'share', { configurable: true, value: undefined })
  })
})
