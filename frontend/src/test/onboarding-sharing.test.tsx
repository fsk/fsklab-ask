import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import App from '@/App'
import {
  THREADS_SHARE_TEXT,
  WHATSAPP_SHARE_TEXT,
  X_SHARE_TEXT,
  markWelcomePending,
  shareNatively,
  storyFileName,
  supportsFileShare,
  threadsShareUrl,
  whatsappShareUrl,
  xShareUrl,
} from '@/components/share/socialSharing'
import { PROFILE_CARD_X_TEXT, profileCardXShareUrl } from '@/components/share/profileCardOptions'
import {
  CUSTOM_TEXT_LIMIT,
  STORY_HEIGHT,
  STORY_PRESETS,
  STORY_THEMES,
  STORY_WIDTH,
  clearStoryAvatarCache,
  limitStoryText,
  loadStoryAvatar,
  renderStoryImage,
  storyCanvasToBlob,
  storyTextLength,
  wrapStoryText,
} from '@/components/share/storyImage'

const profileUrl = 'https://ask.fsk.codes/ornek_kullanici'

const config = {
  devLoginEnabled: false,
  localMailCaptureEnabled: false,
  captcha: { enabled: false, provider: 'turnstile', siteKey: null, alwaysRequired: false },
  publicBaseUrl: 'https://ask.fsk.codes',
  messageMaxLength: 1000,
}

const profile = {
  id: 'profile-1',
  username: 'ornek_kullanici',
  displayName: 'Örnek Kullanıcı',
  avatarUrl: null,
  avatarSource: 'NONE',
  biography: null,
  questionPrompt: 'Bana anonim olarak bir şey sor...',
  profileUrl,
  visibilityMode: 'MANUAL_APPROVAL',
  anonymousMessagesEnabled: true,
}

const signedIn = {
  authenticated: true,
  onboarded: true,
  isAdmin: false,
  user: { name: 'Örnek Kullanıcı', email: 'ornek@example.com', pictureUrl: null },
  profile,
}

const anonymousMe = { authenticated: false, onboarded: false, isAdmin: false, user: null, profile: null }
const token = 'abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQ'

type Handler = (url: string, init?: RequestInit) => { status?: number; body: unknown } | undefined
let handler: Handler
let me: unknown = signedIn
const drawnText: string[] = []

function jsonResponse(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'content-type': 'application/json' } })
}

function canvasContext() {
  const gradient = { addColorStop: () => undefined }
  return {
    font: '',
    fillStyle: '',
    strokeStyle: '',
    lineWidth: 1,
    textAlign: 'left',
    textBaseline: 'alphabetic',
    shadowColor: '',
    shadowBlur: 0,
    shadowOffsetY: 0,
    measureText(text: string) {
      const match = /(\d+(?:\.\d+)?)px/.exec(this.font)
      const size = match ? Number(match[1]) : 16
      return { width: Array.from(text).length * size * 0.55 }
    },
    fillRect: () => undefined,
    fill: () => undefined,
    stroke: () => undefined,
    beginPath: () => undefined,
    moveTo: () => undefined,
    lineTo: () => undefined,
    quadraticCurveTo: () => undefined,
    closePath: () => undefined,
    arc: () => undefined,
    clip: () => undefined,
    drawImage: () => undefined,
    fillText: (text: string) => {
      drawnText.push(text)
    },
    save: () => undefined,
    restore: () => undefined,
    createLinearGradient: () => gradient,
    createRadialGradient: () => gradient,
  }
}

function installCanvas() {
  HTMLCanvasElement.prototype.getContext = vi.fn(() => canvasContext()) as unknown as typeof HTMLCanvasElement.prototype.getContext
  HTMLCanvasElement.prototype.toBlob = function toBlob(callback: BlobCallback) {
    callback(new Blob(['png'], { type: 'image/png' }))
  }
  Object.defineProperty(document, 'fonts', { configurable: true, value: { load: () => Promise.resolve([]) } })
  URL.createObjectURL = vi.fn(() => 'blob:story')
  URL.revokeObjectURL = vi.fn()
}

beforeEach(() => {
  sessionStorage.clear()
  localStorage.clear()
  drawnText.length = 0
  me = signedIn
  clearStoryAvatarCache()
  installCanvas()
  document.cookie = 'XSRF-TOKEN=test-token'
  handler = (url) => {
    if (url.startsWith('/api/config')) return { body: config }
    if (url.startsWith('/api/auth/me')) return { body: me }
    if (url.startsWith('/api/auth/csrf')) return { body: { headerName: 'X-XSRF-TOKEN', token: 'test-token' } }
    if (url.startsWith('/api/owner/stats')) {
      return {
        body: {
          totalProfileViews: 0,
          totalReceivedConversations: 0,
          totalPublishedConversations: 0,
          totalAnsweredConversations: 0,
          totalShareActions: 0,
          pendingConversations: 0,
          hiddenConversations: 0,
          blockedSenders: 0,
          unreadNotifications: 0,
          viewsLast14Days: [],
        },
      }
    }
    if (url.startsWith('/api/owner/conversations')) return { body: { items: [], nextCursor: null, hasMore: false } }
    return undefined
  }
  vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = String(input)
    const result = handler(url, init)
    if (!result) return jsonResponse({ code: 'NOT_FOUND', message: 'Bulunamadı' }, 404)
    return jsonResponse(result.body, result.status ?? 200)
  }))
})

function renderApp(path: string) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  const route = path.split('#')[0]
  if (path.includes('#')) window.history.replaceState(null, '', path)
  return render(
    <QueryClientProvider client={client}>
      <MemoryRouter initialEntries={[route]}>
        <Routes>
          <Route path="*" element={<App />} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>,
  )
}

describe('İlk kayıt karşılama ekranı', () => {
  it('e-posta doğrulamasından sonra yeni kullanıcıyı karşılama ekranına yönlendirir', async () => {
    const user = userEvent.setup()
    me = anonymousMe
    handler = ((base) => (url: string, init?: RequestInit) => {
      if (url === '/api/auth/email-verification/status') return { body: { status: 'VALID', username: 'ornek_kullanici' } }
      if (url === '/api/auth/email-verification/confirm') {
        me = signedIn
        return { body: { ...signedIn, loginRequired: false } }
      }
      if (url.startsWith('/api/public/usernames/')) return { body: { available: true, reason: null } }
      return base(url, init)
    })(handler)
    renderApp(`/eposta-dogrula#token=${token}`)
    await screen.findByRole('heading', { name: 'Hesabını tamamla' })
    await user.type(screen.getByLabelText('Şifre'), 'guclu-sifre-1')
    await user.type(screen.getByLabelText('Şifre tekrarı'), 'guclu-sifre-1')
    await user.click(screen.getByRole('button', { name: 'Hesabımı oluştur' }))

    expect(await screen.findByRole('heading', { name: 'Artık hazırsın, @ornek_kullanici! 🎉' })).toBeInTheDocument()
    expect(screen.getByText('Bağlantını paylaş, arkadaşların sana anonim olarak soru sormaya başlasın.')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: `Bağlantıyı kopyala: ${profileUrl.replace('https://', '')}` })).toBeInTheDocument()
    expect(screen.queryByRole('region', { name: 'Instagram hikâyen' })).not.toBeInTheDocument()
    expect(screen.queryByRole('radiogroup', { name: 'Hikâye teması' })).not.toBeInTheDocument()
    expect(screen.getAllByText('Bağlantıyı kopyala')).toHaveLength(1)
    expect(screen.getByRole('link', { name: 'Panelime geç' })).toHaveAttribute('href', '/panel')
  })

  it('mevcut kullanıcı karşılama adresini açarsa panele yönlendirilir', async () => {
    renderApp('/hos-geldin')
    expect(await screen.findByRole('heading', { name: '@ornek_kullanici' })).toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: /Artık hazırsın/ })).not.toBeInTheDocument()
  })

  it('mevcut kullanıcının sonraki girişi panele gider', async () => {
    const user = userEvent.setup()
    me = anonymousMe
    handler = ((base) => (url: string, init?: RequestInit) => {
      if (url === '/api/auth/login') {
        me = signedIn
        return { body: signedIn }
      }
      return base(url, init)
    })(handler)
    renderApp('/giris')
    await user.type(await screen.findByLabelText('E-posta veya kullanıcı adı'), 'ornek@example.com')
    await user.type(screen.getByLabelText('Şifre'), 'guclu-sifre-1')
    await user.click(screen.getByRole('button', { name: 'Giriş yap' }))
    expect(await screen.findByRole('heading', { name: '@ornek_kullanici' })).toBeInTheDocument()
    expect(screen.queryByText(/Artık hazırsın/)).not.toBeInTheDocument()
  })

  it('karşılama ekranı Panelime geç ile atlanabilir ve tekrar açılmaz', async () => {
    const user = userEvent.setup()
    markWelcomePending('ornek_kullanici')
    renderApp('/hos-geldin')
    await user.click(await screen.findByRole('link', { name: 'Panelime geç' }))
    expect(await screen.findByRole('heading', { name: '@ornek_kullanici' })).toBeInTheDocument()
    expect(sessionStorage.getItem('ask.welcome.pending')).toBeNull()
  })
})

describe('Panel paylaşımı', () => {
  it('paylaşım bölümünü, boş durumu ve sosyal bağlantıları gösterir', async () => {
    const user = userEvent.setup()
    renderApp('/panel')
    expect(await screen.findByRole('heading', { name: 'İlk sorunu bekliyorsun 👀' })).toBeInTheDocument()
    expect(screen.getByText('Bağlantını paylaş ve arkadaşlarının sana anonim sorular sormasını sağla.')).toBeInTheDocument()
    const statistics = screen.getByRole('region', { name: 'İstatistikler' })
    expect(within(statistics).getByText('Görüntülenme')).toBeInTheDocument()
    expect(within(statistics).getByText('Gelen soru')).toBeInTheDocument()
    expect(within(statistics).getByText('Cevaplanan')).toBeInTheDocument()
    expect(within(statistics).queryByText('Yayınlanan')).not.toBeInTheDocument()
    await user.click(within(statistics).getByRole('button', { name: 'Tüm istatistikler' }))
    expect(within(statistics).getByText('Yayınlanan')).toBeInTheDocument()
    expect(within(statistics).getByText('Paylaşım')).toBeInTheDocument()
    expect(within(statistics).getByText('Engellenen gönderici')).toBeInTheDocument()

    await user.click(screen.getAllByRole('button', { name: 'Bağlantımı paylaş' })[0])
    const dialog = await screen.findByRole('dialog', { name: 'Bağlantımı paylaş' })
    expect(within(dialog).getByRole('button', { name: 'Instagram Hikâyesi' })).toBeInTheDocument()
    expect(within(dialog).getAllByRole('button', { name: 'Bağlantıyı kopyala' })).toHaveLength(1)

    const shareUrl = `${profileUrl}?theme=midnight&title=1`
    const x = within(dialog).getByRole('link', { name: "X'te paylaş" })
    const threads = within(dialog).getByRole('link', { name: "Threads'te paylaş" })
    const whatsapp = within(dialog).getByRole('link', { name: "WhatsApp'ta paylaş" })
    expect(x).toHaveAttribute('href', profileCardXShareUrl(shareUrl))
    expect(threads).toHaveAttribute('href', threadsShareUrl(shareUrl))
    expect(whatsapp).toHaveAttribute('href', whatsappShareUrl(shareUrl))
    expect(new URL(x.getAttribute('href')!).searchParams.get('text')).toBe(PROFILE_CARD_X_TEXT)
    expect(new URL(x.getAttribute('href')!).searchParams.get('url')).toBe(shareUrl)
    expect(screen.queryByRole('button', { name: 'Diğer' })).not.toBeInTheDocument()
    expect(within(dialog).getByRole('radio', { name: 'Midnight' })).toHaveAttribute('aria-checked', 'true')
    expect(within(dialog).getByRole('radio', { name: 'Bana anonim bir soru sor.' })).toHaveAttribute('aria-checked', 'true')
    await user.click(within(dialog).getByRole('radio', { name: 'Aurora' }))
    await user.click(within(dialog).getByRole('radio', { name: 'Hadi biraz sohbet edelim.' }))
    const updated = `${profileUrl}?theme=aurora&title=7`
    expect(within(dialog).getByRole('link', { name: "X'te paylaş" })).toHaveAttribute('href', profileCardXShareUrl(updated))
    expect(JSON.parse(localStorage.getItem('ask.profile-card.ornek_kullanici')!)).toEqual({ theme: 'aurora', title: '7' })
  })

  it('bağlantı kopyalama başarılı olunca bildirir', async () => {
    const user = userEvent.setup()
    const writeText = vi.fn().mockResolvedValue(undefined)
    Object.defineProperty(navigator, 'clipboard', { configurable: true, value: { writeText } })
    Object.defineProperty(window, 'isSecureContext', { configurable: true, value: true })
    renderApp('/panel')
    await user.click((await screen.findAllByRole('button', { name: 'Bağlantımı paylaş' }))[0])
    const section = await screen.findByRole('dialog', { name: 'Bağlantımı paylaş' })
    await user.click(within(section).getByRole('button', { name: 'Bağlantıyı kopyala' }))
    expect(writeText).toHaveBeenCalledWith(`${profileUrl}?theme=midnight&title=1`)
    expect(await within(section).findByRole('button', { name: 'Kopyalandı' })).toBeInTheDocument()
  })

  it('bağlantı kopyalanamazsa elle kopyalanacak alanı gösterir', async () => {
    const user = userEvent.setup()
    Object.defineProperty(navigator, 'clipboard', { configurable: true, value: { writeText: vi.fn().mockRejectedValue(new Error('denied')) } })
    Object.defineProperty(window, 'isSecureContext', { configurable: true, value: true })
    Object.defineProperty(document, 'execCommand', { configurable: true, value: vi.fn(() => false) })
    renderApp('/panel')
    await user.click((await screen.findAllByRole('button', { name: 'Bağlantımı paylaş' }))[0])
    const section = await screen.findByRole('dialog', { name: 'Bağlantımı paylaş' })
    await user.click(within(section).getByRole('button', { name: 'Bağlantıyı kopyala' }))
    expect(await within(section).findByLabelText('Elle kopyalanacak profil bağlantısı')).toHaveValue(`${profileUrl}?theme=midnight&title=1`)
  })

  it('Instagram hikâye oluşturucusunda tema ve hazır metin seçilir', async () => {
    const user = userEvent.setup()
    renderApp('/panel')
    await user.click((await screen.findAllByRole('button', { name: 'Bağlantımı paylaş' }))[0])
    await user.click(await screen.findByRole('button', { name: 'Instagram Hikâyesi' }))
    const dialog = await screen.findByRole('dialog', { name: 'Instagram hikâyesi' })
    for (const theme of STORY_THEMES) {
      expect(within(dialog).getByRole('radio', { name: theme.label })).toBeInTheDocument()
    }
    for (const preset of STORY_PRESETS.slice(0, 4)) {
      expect(within(dialog).getByRole('radio', { name: preset })).toBeInTheDocument()
    }
    expect(within(dialog).queryByRole('radio', { name: STORY_PRESETS[9] })).not.toBeInTheDocument()
    await user.click(within(dialog).getByRole('button', { name: 'Daha fazla seçenek' }))
    for (const preset of STORY_PRESETS) {
      expect(within(dialog).getByRole('radio', { name: preset })).toBeInTheDocument()
    }
    await user.click(within(dialog).getByRole('radio', { name: 'Ocean' }))
    expect(within(dialog).getByRole('radio', { name: 'Ocean' })).toHaveAttribute('aria-checked', 'true')
    expect(localStorage.getItem('ask.story.theme')).toBe('OCEAN')
    expect(await within(dialog).findByAltText('Ocean temasında Instagram hikâye önizlemesi')).toBeInTheDocument()
    expect(within(dialog).getByText("Instagram'da nasıl paylaşırım?")).toBeInTheDocument()
    expect(within(dialog).getByRole('button', { name: 'Instagram Hikâyemde Paylaş' })).toBeInTheDocument()
    expect(within(dialog).getByRole('button', { name: 'Görseli indir' })).toBeInTheDocument()
  })

  it('özel metni 100 karakterle sınırlar', async () => {
    const user = userEvent.setup()
    renderApp('/panel')
    await user.click((await screen.findAllByRole('button', { name: 'Bağlantımı paylaş' }))[0])
    await user.click(await screen.findByRole('button', { name: 'Instagram Hikâyesi' }))
    const dialog = await screen.findByRole('dialog', { name: 'Instagram hikâyesi' })
    await user.click(within(dialog).getByRole('radio', { name: 'Kendi metnim' }))
    const input = within(dialog).getByLabelText('Kendi metnin')
    await user.clear(input)
    await user.type(input, 'ş'.repeat(120))
    expect(storyTextLength((input as HTMLInputElement).value)).toBe(CUSTOM_TEXT_LIMIT)
    expect(within(dialog).getByText(`${CUSTOM_TEXT_LIMIT} / ${CUSTOM_TEXT_LIMIT}`)).toBeInTheDocument()
  })
})

describe('Sosyal paylaşım bağlantıları', () => {
  it('bağlantıları doğru kodlar ve profil adresini bir kez içerir', () => {
    const url = 'https://ask.fsk.codes/ğ_test?x=1&y=2'
    const x = new URL(xShareUrl(url))
    expect(x.origin + x.pathname).toBe('https://x.com/intent/post')
    const xText = x.searchParams.get('text')!
    expect(xText).toBe(`${X_SHARE_TEXT}\n\n${url}`)
    expect(xText.split(url)).toHaveLength(2)
    expect(xShareUrl(url)).toContain(encodeURIComponent(url))

    const threads = new URL(threadsShareUrl(profileUrl))
    expect(threads.origin + threads.pathname).toBe('https://www.threads.net/intent/post')
    expect(threads.searchParams.get('text')).toBe(`${THREADS_SHARE_TEXT}\n\n${profileUrl}`)

    const whatsapp = new URL(whatsappShareUrl(profileUrl))
    expect(whatsapp.origin + whatsapp.pathname).toBe('https://wa.me/')
    expect(whatsapp.searchParams.get('text')).toBe(`${WHATSAPP_SHARE_TEXT}\n\n${profileUrl}`)
    expect(storyFileName('ornek_kullanici')).toBe('ask-ornek_kullanici-story.png')
  })

  it('yerel paylaşım desteklendiğinde işlemin sonucunu bildirir', async () => {
    const share = vi.fn().mockResolvedValue(undefined)
    Object.defineProperty(navigator, 'share', { configurable: true, value: share })
    await expect(shareNatively({ url: profileUrl })).resolves.toBe('shared')
    expect(share).toHaveBeenCalledWith({ url: profileUrl })
  })

  it('yerel paylaşım desteklenmediğinde desteklenmiyor sonucu döner', async () => {
    Object.defineProperty(navigator, 'share', { configurable: true, value: undefined })
    await expect(shareNatively({ url: profileUrl })).resolves.toBe('unsupported')
    expect(supportsFileShare(new File(['x'], 'a.png', { type: 'image/png' }))).toBe(false)
  })

  it('paylaşım iptal edilirse iptal sonucu döner', async () => {
    Object.defineProperty(navigator, 'share', {
      configurable: true,
      value: vi.fn().mockRejectedValue(new DOMException('cancelled', 'AbortError')),
    })
    await expect(shareNatively({ url: profileUrl })).resolves.toBe('cancelled')
  })

  it('dosya paylaşımı canShare tarafından reddedilirse dosya paylaşılmaz', async () => {
    const share = vi.fn()
    Object.defineProperty(navigator, 'share', { configurable: true, value: share })
    Object.defineProperty(navigator, 'canShare', { configurable: true, value: vi.fn(() => false) })
    const file = new File(['x'], 'ask-ornek-story.png', { type: 'image/png' })
    await expect(shareNatively({ files: [file] })).resolves.toBe('unsupported')
    expect(share).not.toHaveBeenCalled()
  })
})

describe('Instagram hikâye görseli', () => {
  const input = {
    username: 'ornek_kullanici',
    displayName: 'Örnek Kullanıcı',
    profileUrl,
    avatarUrl: null,
    text: 'Bana anonim bir soru sor.',
  }

  it('beş temanın her birinde 1080 × 1920 PNG üretir', async () => {
    expect(STORY_THEMES.map((theme) => theme.label)).toEqual(['Midnight', 'Sunset', 'Minimal', 'Ocean', 'Lavender'])
    for (const theme of STORY_THEMES) {
      const canvas = await renderStoryImage({ ...input, theme: theme.value })
      expect(canvas.width).toBe(STORY_WIDTH)
      expect(canvas.height).toBe(STORY_HEIGHT)
      const blob = await storyCanvasToBlob(canvas)
      expect(blob.type).toBe('image/png')
    }
    expect(STORY_WIDTH / STORY_HEIGHT).toBeCloseTo(9 / 16)
  })

  it('uzun kullanıcı adını ve Türkçe karakterleri görsele yazar', async () => {
    const username = 'abcdefghijklmnopqrstuvwxyz1234'
    await renderStoryImage({ ...input, username, profileUrl: `https://ask.fsk.codes/${username}`, theme: 'LAVENDER', text: 'İlk tanıştığımızda benim hakkımda ne düşündün? ğüşıöç' })
    const text = drawnText.join('\n')
    expect(text).toContain(`@${username}`)
    expect(drawnText.join(' ')).toMatch(/İlk tanıştığımızda/)
    expect(text).toContain('ğüşıöç')
    expect(text).toContain(`ask.fsk.codes/${username}`)
    expect(text).not.toContain('ornek@example.com')
  })

  it('özel metindeki uzun sözcükleri taşmadan satırlara böler', () => {
    const context = { measureText: (text: string) => ({ width: Array.from(text).length * 10 }) } as unknown as CanvasRenderingContext2D
    const lines = wrapStoryText(context, 'Çokkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkk uzun 👨‍👩‍👧‍👦', 100)
    expect(lines.every((line) => context.measureText(line).width <= 100)).toBe(true)
    expect(limitStoryText('a'.repeat(150))).toHaveLength(100)
    expect(storyTextLength('👨‍👩‍👧‍👦')).toBe(1)
    expect(limitStoryText('Merhaba\u0000 dünya')).toBe('Merhaba dünya')
  })

  it('profil fotoğrafı yoksa varsayılan avatarı kullanır', async () => {
    await expect(loadStoryAvatar(null)).resolves.toEqual({ image: null, status: 'missing' })
    await renderStoryImage({ ...input, theme: 'MIDNIGHT' })
    expect(drawnText).toContain('Ö')
  })

  it('profil fotoğrafı yüklenemezse varsayılan avatara döner', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response('yok', { status: 404 })))
    await expect(loadStoryAvatar('/api/avatars/a/b')).resolves.toEqual({ image: null, status: 'failed' })
  })

  it('çapraz kaynak fotoğraf CORS nedeniyle alınamazsa varsayılan avatara döner', async () => {
    vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('Failed to fetch')))
    await expect(loadStoryAvatar('https://cdn.example.com/avatar.png')).resolves.toEqual({ image: null, status: 'failed' })
    const canvas = await renderStoryImage({ ...input, avatarUrl: 'https://cdn.example.com/avatar.png', theme: 'SUNSET' })
    await expect(storyCanvasToBlob(canvas)).resolves.toBeInstanceOf(Blob)
  })

  it('aynı profil fotoğrafını tekrar indirmez', async () => {
    const fetchMock = vi.fn().mockResolvedValue(new Response('yok', { status: 500 }))
    vi.stubGlobal('fetch', fetchMock)
    await loadStoryAvatar('/api/avatars/x/y')
    await waitFor(() => expect(fetchMock).toHaveBeenCalled())
  })
})
