import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import App from '@/App'
import { isInAppBrowser } from '@/lib/utils'
import { FORMATS, THEMES, renderShareCards } from '@/components/share/shareCards'
import type { ConversationView } from '@/lib/types'

const config = {
  devLoginEnabled: false,
  captcha: { enabled: false, provider: 'turnstile', siteKey: null, alwaysRequired: false },
  publicBaseUrl: 'http://localhost:5174',
  messageMaxLength: 1000,
}

const anonymousMe = { authenticated: false, onboarded: false, isAdmin: false, user: null, profile: null }

const profile = {
  username: 'furkan',
  displayName: 'Furkan',
  avatarUrl: null,
  biography: 'Yazılımcı',
  questionPrompt: 'Bana anonim olarak bir şey sor...',
  publishedConversationCount: 1,
  anonymousMessagesEnabled: true,
  profileUrl: 'http://localhost:5174/furkan',
  isOwner: false,
}

const conversation: ConversationView = {
  id: '11111111-1111-1111-1111-111111111111',
  profile: { username: 'furkan', displayName: 'Furkan', avatarUrl: null, profileUrl: 'http://localhost:5174/furkan' },
  category: 'SORU',
  categoryLabel: 'Soru',
  status: 'PUBLISHED',
  pinned: false,
  closed: false,
  answered: true,
  createdAt: new Date().toISOString(),
  lastActivityAt: new Date().toISOString(),
  messages: [
    {
      id: 'm1',
      senderType: 'ANONYMOUS',
      authorLabel: 'Anonim',
      content: 'Yazılımcı olmasaydın ne olurdun?',
      createdAt: new Date().toISOString(),
      moderationStatus: 'APPROVED',
      flagged: false,
    },
    {
      id: 'm2',
      senderType: 'OWNER',
      authorLabel: 'Furkan',
      content: 'Muhtemelen pilot olurdum.',
      createdAt: new Date().toISOString(),
      moderationStatus: 'APPROVED',
      flagged: false,
    },
  ],
  viewer: { role: 'VISITOR', canReply: false, canEnd: false, canManage: false },
  pendingMessageCount: 0,
  senderBlocked: false,
  publicUrl: 'http://localhost:5174/furkan/c/11111111-1111-1111-1111-111111111111',
  hiddenFromPublic: false,
}

type Handler = (url: string, init?: RequestInit) => { status?: number; body: unknown } | undefined
let handler: Handler
const calls: { url: string; init?: RequestInit }[] = []

function jsonResponse(body: unknown, status = 200) {
  return new Response(status === 204 ? null : JSON.stringify(body), {
    status,
    headers: { 'content-type': 'application/json' },
  })
}

beforeEach(() => {
  calls.length = 0
  document.cookie = 'XSRF-TOKEN=test-token'
  handler = (url) => {
    if (url.startsWith('/api/config')) return { body: config }
    if (url.startsWith('/api/auth/me')) return { body: anonymousMe }
    if (url.startsWith('/api/auth/csrf')) return { body: { headerName: 'X-XSRF-TOKEN', token: 'test-token' } }
    if (url === '/api/anonymous/session') return { status: 204, body: null }
    return undefined
  }
  vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = String(input)
    calls.push({ url, init })
    const result = handler(url, init)
    if (!result) return jsonResponse({ code: 'NOT_FOUND', message: 'Bulunamadı' }, 404)
    return jsonResponse(result.body, result.status ?? 200)
  }))
})

function renderApp(path: string) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(
    <QueryClientProvider client={client}>
      <MemoryRouter initialEntries={[path]}>
        <Routes>
          <Route path="*" element={<App />} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>,
  )
}

describe('Açılış sayfası', () => {
  it('Türkçe ana başlığı, giriş çağrısını ve profil aramasını gösterir', async () => {
    renderApp('/')
    expect(await screen.findByRole('heading', { level: 1, name: /Sana söyleyemediklerini/ })).toBeInTheDocument()
    expect(await screen.findByRole('link', { name: /Ücretsiz profilini oluştur/ })).toHaveAttribute('href', '/giris?kayit=1')
    expect(screen.queryByText(/Google ile/)).not.toBeInTheDocument()
    expect(screen.getByLabelText('Profil ara')).toBeInTheDocument()
    expect(screen.getByText('An experiment by FSK Lab')).toBeInTheDocument()
    expect(screen.getByText(/yalnızca örnek tasarımlardır/)).toBeInTheDocument()
  })
})

describe('Herkese açık profil', () => {
  beforeEach(() => {
    const base = handler
    handler = (url, init) => {
      if (url === '/api/public/profiles/furkan') return { body: profile }
      if (url.startsWith('/api/public/profiles/furkan/conversations') && (!init?.method || init.method === 'GET')) {
        return { body: { items: [conversation], nextCursor: null, hasMore: false } }
      }
      if (url === '/api/public/profiles/furkan/conversations' && init?.method === 'POST') {
        return {
          status: 201,
          body: { conversationId: conversation.id, status: 'PENDING', message: 'Mesajın gönderildi. Profil sahibi onayladığında yayınlanabilir.', pendingApproval: true },
        }
      }
      if (url.startsWith('/api/public/profiles/furkan/views')) return { status: 204, body: null }
      return base(url, init)
    }
  })

  it('profil bilgilerini ve yayınlanmış konuşmaları gösterir, mesaj kategorisi sunmaz', async () => {
    renderApp('/furkan')
    expect(await screen.findByRole('heading', { level: 1, name: 'Furkan' })).toBeInTheDocument()
    expect(screen.getByText('@furkan')).toBeInTheDocument()
    expect(screen.getByText('1 yayınlanmış konuşma')).toBeInTheDocument()
    expect(screen.queryByRole('radiogroup', { name: 'Mesaj kategorisi' })).not.toBeInTheDocument()
    for (const label of ['Soru', 'İtiraf', 'İlk izlenim', 'Eleştiri', 'Üç kelime', 'Mektup', 'Şarkı önerisi', 'Diğer']) {
      expect(screen.queryByText(label)).not.toBeInTheDocument()
    }
    expect(screen.getByRole('tab', { name: 'Cevaplananlar' })).toBeInTheDocument()
    expect(await screen.findByText('Yazılımcı olmasaydın ne olurdun?')).toBeInTheDocument()
    expect(screen.getByText('Muhtemelen pilot olurdum.')).toBeInTheDocument()
  })

  it('gönderimden önce uyarı penceresini açar ve vazgeçilirse mesaj göndermez', async () => {
    const user = userEvent.setup()
    renderApp('/furkan')
    const input = await screen.findByLabelText('Anonim mesaj')
    await user.type(input, 'Merhaba Furkan')
    await user.click(screen.getByRole('button', { name: /Anonim gönder/ }))

    const dialog = await screen.findByRole('dialog')
    expect(dialog).toHaveTextContent('Göndermeden önce küçük bir not')
    expect(dialog).toHaveTextContent('Mesajın herkese açık olabilir.')
    expect(dialog).toHaveTextContent('Tarayıcı verilerini silersen')
    expect(calls.some((call) => call.init?.method === 'POST' && call.url === '/api/public/profiles/furkan/conversations')).toBe(false)

    await user.click(screen.getByRole('button', { name: 'Vazgeç' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument())
    expect(screen.getByLabelText('Anonim mesaj')).toHaveValue('Merhaba Furkan')
    expect(calls.some((call) => call.init?.method === 'POST' && call.url === '/api/public/profiles/furkan/conversations')).toBe(false)
  })

  it('uyarı penceresinde onaylanan anonim mesajı CSRF başlığıyla gönderir', async () => {
    const user = userEvent.setup()
    renderApp('/furkan')
    const input = await screen.findByLabelText('Anonim mesaj')
    await user.type(input, 'Seni takdir ediyorum')
    await user.click(screen.getByRole('button', { name: /Anonim gönder/ }))
    await user.click(await screen.findByRole('button', { name: /Anladım, anonim gönder/ }))

    expect(await screen.findByText('Mesajın gönderildi. Profil sahibi onayladığında yayınlanabilir.')).toBeInTheDocument()
    const post = calls.find((call) => call.init?.method === 'POST' && call.url === '/api/public/profiles/furkan/conversations')
    expect(post).toBeDefined()
    const body = JSON.parse(String(post!.init!.body))
    expect(body).toMatchObject({ content: 'Seni takdir ediyorum', acknowledgedPublic: true })
    expect(body).not.toHaveProperty('category')
    expect((post!.init!.headers as Record<string, string>)['X-XSRF-TOKEN']).toBe('test-token')
  })
})

describe('Konuşma detayı', () => {
  it('ziyaretçilere salt okunur konuşma gösterir ve yanıt alanı sunmaz', async () => {
    const base = handler
    handler = (url, init) => {
      if (url === `/api/public/conversations/${conversation.id}`) return { body: conversation }
      if (url === '/api/public/profiles/furkan') return { body: { ...profile, anonymousMessagesEnabled: false } }
      return base(url, init)
    }
    renderApp(`/furkan/c/${conversation.id}`)
    expect(await screen.findByText('Yazılımcı olmasaydın ne olurdun?')).toBeInTheDocument()
    expect(screen.getByText(/Bu konuşma yalnızca okunabilir/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /Yanıtla/ })).not.toBeInTheDocument()
    expect(screen.queryByLabelText('Yanıt')).not.toBeInTheDocument()
  })

  it('orijinal anonim göndericiye yanıt alanı gösterir', async () => {
    const base = handler
    handler = (url, init) => {
      if (url === `/api/public/conversations/${conversation.id}`) {
        return { body: { ...conversation, viewer: { role: 'ANONYMOUS_SENDER', canReply: true, canEnd: true, canManage: false } } }
      }
      if (url === '/api/public/profiles/furkan') return { body: profile }
      return base(url, init)
    }
    renderApp(`/furkan/c/${conversation.id}`)
    expect(await screen.findByLabelText('Yanıt')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /Anonim yanıtla/ })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /Konuşmayı sonlandır/ })).toBeInTheDocument()
  })
})

describe('Anonim gelen kutusu', () => {
  it('tarayıcı verileri silindiğinde erişimin kaybolabileceğini açıklar', async () => {
    const base = handler
    handler = (url, init) => {
      if (url.startsWith('/api/anonymous/conversations')) return { body: { items: [], nextCursor: null, hasMore: false } }
      return base(url, init)
    }
    renderApp('/gelen-kutum')
    expect(await screen.findByText(/Tarayıcı verilerini temizlersen/)).toBeInTheDocument()
    expect(await screen.findByText('Henüz anonim konuşman yok.')).toBeInTheDocument()
  })
})

describe('Paylaşım', () => {
  it('istenen tüm biçimleri ve beş temayı destekler', () => {
    expect(FORMATS.map((format) => [format.value, format.width, format.height])).toEqual([
      ['INSTAGRAM_STORY', 1080, 1920],
      ['INSTAGRAM_POST', 1080, 1350],
      ['THREADS', 1080, 1350],
      ['X', 1600, 900],
      ['WHATSAPP_STATUS', 1080, 1920],
    ])
    expect(THEMES).toHaveLength(5)
  })

  it('uzun konuşmaları birden fazla karta böler', async () => {
    const context = {
      font: '',
      measureText: (text: string) => ({ width: text.length * 20 }),
      fillRect: () => undefined,
      fill: () => undefined,
      stroke: () => undefined,
      beginPath: () => undefined,
      moveTo: () => undefined,
      lineTo: () => undefined,
      quadraticCurveTo: () => undefined,
      closePath: () => undefined,
      fillText: () => undefined,
      save: () => undefined,
      restore: () => undefined,
      strokeRect: () => undefined,
      createLinearGradient: () => ({ addColorStop: () => undefined }),
      createRadialGradient: () => ({ addColorStop: () => undefined }),
      fillStyle: '',
      strokeStyle: '',
      lineWidth: 1,
      textAlign: 'left',
      textBaseline: 'alphabetic',
    }
    const original = HTMLCanvasElement.prototype.getContext
    HTMLCanvasElement.prototype.getContext = vi.fn(() => context) as unknown as typeof original
    Object.defineProperty(document, 'fonts', { configurable: true, value: { load: () => Promise.resolve([]) } })
    try {
      const longText = 'Çok uzun bir Türkçe mesaj: şğüçıİ '.repeat(40)
      const cards = await renderShareCards({
        username: 'furkan',
        displayName: 'Furkan',
        profileUrl: 'https://ask.fsk.codes/furkan',
        type: 'CONVERSATION',
        messages: Array.from({ length: 8 }, (_, index) => ({
          id: String(index),
          author: index % 2 ? 'Furkan' : 'Anonim',
          owner: index % 2 === 1,
          text: longText,
        })),
        format: 'INSTAGRAM_POST',
        theme: 'NEWSPAPER',
      })
      expect(cards.length).toBeGreaterThan(1)
      expect(cards[0].width).toBe(1080)
      expect(cards[0].height).toBe(1350)
    } finally {
      HTMLCanvasElement.prototype.getContext = original
    }
  })
})

describe('Uygulama içi tarayıcı', () => {
  it('Instagram, Threads ve X tarayıcılarını algılar', () => {
    expect(isInAppBrowser('Mozilla/5.0 (iPhone) Instagram 300.0')).toBe(true)
    expect(isInAppBrowser('Mozilla/5.0 Barcelona 300.0')).toBe(true)
    expect(isInAppBrowser('Mozilla/5.0 Twitter for iPhone')).toBe(true)
    expect(isInAppBrowser('Mozilla/5.0 (Macintosh) Safari/605.1.15')).toBe(false)
  })
})

describe('Hesap girişi', () => {
  it('Google girişi yerine e-posta ve şifre formunu gösterir ve kayıt isteğini gönderir', async () => {
    const user = userEvent.setup()
    handler = (url) => {
      if (url.startsWith('/api/config')) return { body: config }
      if (url.startsWith('/api/auth/me')) return { body: anonymousMe }
      if (url.startsWith('/api/auth/csrf')) return { body: { headerName: 'X-XSRF-TOKEN', token: 'test-token' } }
      if (url.startsWith('/api/auth/register')) return { status: 201, body: { verificationRequired: true, email: 'deniz@example.com', message: 'E-posta adresine bir doğrulama bağlantısı gönderdik.' } }
      if (url.startsWith('/api/public/usernames/')) return { body: { available: true, reason: null } }
      return undefined
    }
    renderApp('/giris?kayit=1')

    expect(await screen.findByRole('heading', { name: "ask'e hoş geldin" })).toBeInTheDocument()
    expect(screen.queryByText(/Google/)).not.toBeInTheDocument()
    expect(screen.queryByLabelText('Şifre')).not.toBeInTheDocument()
    expect(screen.queryByLabelText('Şifre tekrarı')).not.toBeInTheDocument()
    await user.type(screen.getByLabelText('Kullanıcı adı'), 'd')
    await user.type(screen.getByLabelText('E-posta'), 'deniz@example.com')
    await user.click(screen.getByRole('button', { name: 'Devam et' }))

    await waitFor(() => {
      const call = calls.find((item) => item.url === '/api/auth/register')
      expect(call).toBeDefined()
      expect(JSON.parse(String(call?.init?.body))).toEqual({ email: 'deniz@example.com', username: 'd' })
    })
    expect(await screen.findByRole('heading', { name: 'E-postanı kontrol et' })).toBeInTheDocument()
    expect(screen.getByText('E-posta adresine bir doğrulama bağlantısı gönderdik. Hesabını oluşturmak için gelen kutunu kontrol et.')).toBeInTheDocument()
  })

  it('giriş formunda kullanıcı adıyla giriş isteği gönderir', async () => {
    const user = userEvent.setup()
    const bodies: unknown[] = []
    handler = (url, init) => {
      if (url.startsWith('/api/config')) return { body: config }
      if (url.startsWith('/api/auth/me')) return { body: anonymousMe }
      if (url.startsWith('/api/auth/csrf')) return { body: { headerName: 'X-XSRF-TOKEN', token: 'test-token' } }
      if (url.startsWith('/api/auth/login')) {
        bodies.push(JSON.parse(String(init?.body)))
        return { status: 401, body: { code: 'UNAUTHORIZED', message: 'E-posta, kullanıcı adı veya şifre hatalı.', fields: {} } }
      }
      return undefined
    }
    renderApp('/giris')
    const identifier = await screen.findByLabelText('E-posta veya kullanıcı adı')
    expect(identifier).toHaveAttribute('type', 'text')
    expect(identifier).toHaveAttribute('autocomplete', 'username')
    await user.type(identifier, 'furkan')
    await user.type(screen.getByLabelText('Şifre'), 'dogru-sifre-1')
    expect((identifier as HTMLInputElement).checkValidity()).toBe(true)
    await user.click(screen.getByRole('button', { name: 'Giriş yap' }))
    await waitFor(() => expect(bodies).toEqual([{ email: 'furkan', password: 'dogru-sifre-1' }]))
    expect(await screen.findByRole('alert')).toHaveTextContent('E-posta, kullanıcı adı veya şifre hatalı.')

    await user.click(screen.getByRole('tab', { name: 'Kayıt ol' }))
    expect(screen.getByLabelText('E-posta')).toHaveAttribute('type', 'email')
  })

  it('giriş formunda hatalı bilgileri bildirir', async () => {
    const user = userEvent.setup()
    handler = (url) => {
      if (url.startsWith('/api/config')) return { body: config }
      if (url.startsWith('/api/auth/me')) return { body: anonymousMe }
      if (url.startsWith('/api/auth/csrf')) return { body: { headerName: 'X-XSRF-TOKEN', token: 'test-token' } }
      if (url.startsWith('/api/auth/login')) return { status: 401, body: { code: 'UNAUTHORIZED', message: 'E-posta veya şifre hatalı.', fields: {} } }
      return undefined
    }
    renderApp('/giris')
    await user.type(await screen.findByLabelText('E-posta veya kullanıcı adı'), 'deniz@example.com')
    await user.type(screen.getByLabelText('Şifre'), 'yanlis')
    await user.click(screen.getByRole('button', { name: 'Giriş yap' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('E-posta veya şifre hatalı.')
  })
})

describe('Korumalı sayfalar', () => {
  it('giriş yapmamış kullanıcıyı panelden giriş sayfasına yönlendirir', async () => {
    renderApp('/panel')
    await waitFor(() => expect(screen.getByRole('heading', { name: "ask'e hoş geldin" })).toBeInTheDocument())
  })
})
