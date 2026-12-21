import { act, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { Toaster } from 'sonner'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { AnonymousComposer, ReplyComposer } from '@/components/conversation/Composer'
import { MessageModeration } from '@/components/conversation/OwnerActions'
import { clearIdempotencyKey, idempotencyKeyFor, initializeAnonymousSession } from '@/lib/idempotency'
import type { MessageView } from '@/lib/types'

const config = {
  devLoginEnabled: false,
  captcha: { enabled: false, provider: 'turnstile', siteKey: null, alwaysRequired: false },
  publicBaseUrl: 'http://localhost:5174',
  messageMaxLength: 1000,
}

type HandlerResult = { status?: number; body: unknown } | undefined
type Handler = (url: string, init?: RequestInit) => HandlerResult | Promise<HandlerResult>
let handler: Handler
const calls: { url: string; init?: RequestInit }[] = []

function jsonResponse(body: unknown, status = 200) {
  return new Response(status === 204 ? null : JSON.stringify(body), {
    status,
    headers: { 'content-type': 'application/json' },
  })
}

function header(init: RequestInit | undefined, name: string) {
  return (init?.headers as Record<string, string> | undefined)?.[name]
}

function posts(url: string) {
  return calls.filter((call) => call.url === url && call.init?.method === 'POST')
}

beforeEach(() => {
  calls.length = 0
  sessionStorage.clear()
  document.cookie = 'XSRF-TOKEN=test-token'
  handler = (url) => {
    if (url.startsWith('/api/config')) return { body: config }
    if (url.startsWith('/api/auth/csrf')) return { body: { headerName: 'X-XSRF-TOKEN', token: 'test-token' } }
    if (url === '/api/anonymous/session') return { status: 204, body: null }
    return undefined
  }
  vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = String(input)
    calls.push({ url, init })
    const result = await handler(url, init)
    if (!result) return jsonResponse({ code: 'NOT_FOUND', message: 'Bulunamadı' }, 404)
    return jsonResponse(result.body, result.status ?? 200)
  }))
})

const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i

function renderComposer(element: React.ReactElement) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(<QueryClientProvider client={client}>{element}</QueryClientProvider>)
}

describe('Idempotency anahtarı', () => {
  it('mantıksal gönderim için UUID üretir ve aynı içerikte anahtarı korur', () => {
    const first = idempotencyKeyFor('ask-idempotency:test', 'Merhaba')
    expect(first).toMatch(uuid)
    expect(idempotencyKeyFor('ask-idempotency:test', 'Merhaba')).toBe(first)
  })

  it('içerik değişince ve başarılı gönderimden sonra yeni anahtar üretir', () => {
    const first = idempotencyKeyFor('ask-idempotency:test', 'Merhaba')
    const changed = idempotencyKeyFor('ask-idempotency:test', 'Başka mesaj')
    expect(changed).toMatch(uuid)
    expect(changed).not.toBe(first)

    clearIdempotencyKey('ask-idempotency:test')
    expect(idempotencyKeyFor('ask-idempotency:test', 'Başka mesaj')).not.toBe(changed)
  })
})

async function submitAnonymous(user: ReturnType<typeof userEvent.setup>, content: string) {
  const input = screen.getByLabelText('Anonim mesaj')
  await user.clear(input)
  await user.type(input, content)
  await user.click(screen.getByRole('button', { name: 'Anonim gönder' }))
  await user.click(await screen.findByRole('button', { name: /Anladım, anonim gönder/ }))
}

describe('Anonim gönderim', () => {
  it('gönderimden önce anonim oturumu başlatır ve Idempotency-Key gönderir', async () => {
    const user = userEvent.setup()
    const base = handler
    handler = (url, init) => {
      if (url === '/api/public/profiles/furkan/conversations' && init?.method === 'POST') {
        return { status: 201, body: { conversationId: 'c1', status: 'PENDING', message: 'Mesajın gönderildi.', pendingApproval: true } }
      }
      return base(url, init)
    }
    renderComposer(<AnonymousComposer username="furkan" prompt="Sor" onSubmitted={() => undefined} />)
    await submitAnonymous(user, 'İlk mesaj')

    await screen.findByRole('button', { name: 'Anonim gönder' })
    await waitFor(() => expect(posts('/api/public/profiles/furkan/conversations')).toHaveLength(1))
    const sessionIndex = calls.findIndex((call) => call.url === '/api/anonymous/session' && call.init?.method === 'POST')
    const submissionIndex = calls.findIndex((call) => call.url === '/api/public/profiles/furkan/conversations' && call.init?.method === 'POST')
    expect(sessionIndex).toBeGreaterThanOrEqual(0)
    expect(sessionIndex).toBeLessThan(submissionIndex)
    expect(header(calls[submissionIndex].init, 'Idempotency-Key')).toMatch(uuid)
    expect(header(calls[sessionIndex].init, 'X-XSRF-TOKEN')).toBe('test-token')
  })

  it('ağ hatasından sonra aynı anahtarı yeniden kullanır', async () => {
    const user = userEvent.setup()
    let attempts = 0
    const base = handler
    handler = (url, init) => {
      if (url === '/api/public/profiles/furkan/conversations' && init?.method === 'POST') {
        attempts++
        if (attempts === 1) throw new TypeError('Failed to fetch')
        return { status: 201, body: { conversationId: 'c1', status: 'PENDING', message: 'Mesajın gönderildi.', pendingApproval: true } }
      }
      return base(url, init)
    }
    renderComposer(<AnonymousComposer username="furkan" prompt="Sor" onSubmitted={() => undefined} />)
    await submitAnonymous(user, 'Tekrar denenecek')
    await screen.findByRole('alert')

    await user.click(screen.getByRole('button', { name: /Anladım, anonim gönder/ }))
    await waitFor(() => expect(posts('/api/public/profiles/furkan/conversations')).toHaveLength(2))
    const [first, second] = posts('/api/public/profiles/furkan/conversations')
    expect(header(second.init, 'Idempotency-Key')).toBe(header(first.init, 'Idempotency-Key'))
  })

  it('yeniden denenebilir sunucu hatasından sonra aynı anahtarı kullanır', async () => {
    const user = userEvent.setup()
    let attempts = 0
    const base = handler
    handler = (url, init) => {
      if (url === '/api/public/profiles/furkan/conversations' && init?.method === 'POST') {
        attempts++
        if (attempts === 1) return { status: 503, body: { code: 'UNAVAILABLE', message: 'Sunucu geçici olarak kullanılamıyor.' } }
        return { status: 201, body: { conversationId: 'c1', status: 'PENDING', message: 'Mesajın gönderildi.', pendingApproval: true } }
      }
      return base(url, init)
    }
    renderComposer(<AnonymousComposer username="furkan" prompt="Sor" onSubmitted={() => undefined} />)
    await submitAnonymous(user, 'Sunucu hatası')
    await screen.findByRole('alert')
    await user.click(screen.getByRole('button', { name: /Anladım, anonim gönder/ }))
    await waitFor(() => expect(posts('/api/public/profiles/furkan/conversations')).toHaveLength(2))
    const [first, second] = posts('/api/public/profiles/furkan/conversations')
    expect(header(second.init, 'Idempotency-Key')).toBe(header(first.init, 'Idempotency-Key'))
  })

  it('başarılı gönderimden sonraki yeni bilinçli gönderimde yeni anahtar kullanır', async () => {
    const user = userEvent.setup()
    const base = handler
    handler = (url, init) => {
      if (url === '/api/public/profiles/furkan/conversations' && init?.method === 'POST') {
        return { status: 201, body: { conversationId: 'c1', status: 'PENDING', message: 'Mesajın gönderildi.', pendingApproval: true } }
      }
      return base(url, init)
    }
    renderComposer(<AnonymousComposer username="furkan" prompt="Sor" onSubmitted={() => undefined} />)
    await submitAnonymous(user, 'Aynı metin')
    await waitFor(() => expect(posts('/api/public/profiles/furkan/conversations')).toHaveLength(1))
    await waitFor(() => expect(screen.getByLabelText('Anonim mesaj')).toHaveValue(''))

    await submitAnonymous(user, 'Aynı metin')
    await waitFor(() => expect(posts('/api/public/profiles/furkan/conversations')).toHaveLength(2))
    const [first, second] = posts('/api/public/profiles/furkan/conversations')
    expect(header(second.init, 'Idempotency-Key')).not.toBe(header(first.init, 'Idempotency-Key'))
  })

  it('istek sürerken çift tıklamada tek gönderim yapar', async () => {
    const user = userEvent.setup()
    let release: () => void = () => undefined
    const pending = new Promise<void>((resolve) => {
      release = resolve
    })
    const base = handler
    handler = async (url, init) => {
      if (url === '/api/public/profiles/furkan/conversations' && init?.method === 'POST') {
        await pending
        return { status: 201, body: { conversationId: 'c1', status: 'PENDING', message: 'Mesajın gönderildi.', pendingApproval: true } }
      }
      return base(url, init)
    }
    renderComposer(<AnonymousComposer username="furkan" prompt="Sor" onSubmitted={() => undefined} />)
    await submitAnonymous(user, 'Çift tıklama')
    const confirm = await screen.findByRole('button', { name: /Anladım, anonim gönder/ })
    await user.click(confirm)
    await user.click(confirm)
    await waitFor(() => expect(posts('/api/public/profiles/furkan/conversations')).toHaveLength(1))
    await act(async () => {
      release()
    })
    await waitFor(() => expect(posts('/api/public/profiles/furkan/conversations')).toHaveLength(1))
  })

  it('oturum başlatılamazsa mesajı göndermez', async () => {
    const user = userEvent.setup()
    const base = handler
    handler = (url, init) => {
      if (url === '/api/anonymous/session') return { status: 500, body: { code: 'ERROR', message: 'Oturum başlatılamadı.' } }
      if (url === '/api/public/profiles/furkan/conversations' && init?.method === 'POST') {
        return { status: 201, body: { conversationId: 'c1', status: 'PENDING', message: 'Mesajın gönderildi.', pendingApproval: true } }
      }
      return base(url, init)
    }
    renderComposer(<AnonymousComposer username="furkan" prompt="Sor" onSubmitted={() => undefined} />)
    await submitAnonymous(user, 'Oturumsuz')
    expect(await screen.findByRole('alert')).toHaveTextContent('Oturum başlatılamadı.')
    expect(posts('/api/public/profiles/furkan/conversations')).toHaveLength(0)
  })
})

describe('Anonim yanıt', () => {
  it('anonim yanıtta oturumu başlatır ve idempotency anahtarı gönderir', async () => {
    const user = userEvent.setup()
    const base = handler
    handler = (url, init) => {
      if (url === '/api/conversations/c1/replies' && init?.method === 'POST') return { body: { id: 'c1', messages: [] } }
      return base(url, init)
    }
    renderComposer(<ReplyComposer conversationId="c1" placeholder="Yanıt" anonymous onReplied={() => undefined} />)
    await user.type(screen.getByLabelText('Yanıt'), 'Anonim yanıt')
    await user.click(screen.getByRole('button', { name: 'Yanıtla' }))
    await waitFor(() => expect(posts('/api/conversations/c1/replies')).toHaveLength(1))
    const sessionIndex = calls.findIndex((call) => call.url === '/api/anonymous/session')
    const replyIndex = calls.findIndex((call) => call.url === '/api/conversations/c1/replies')
    expect(sessionIndex).toBeGreaterThanOrEqual(0)
    expect(sessionIndex).toBeLessThan(replyIndex)
    expect(header(calls[replyIndex].init, 'Idempotency-Key')).toMatch(uuid)
  })

  it('profil sahibi yanıtında idempotency anahtarı gönderir', async () => {
    const user = userEvent.setup()
    const base = handler
    handler = (url, init) => {
      if (url === '/api/conversations/c2/replies' && init?.method === 'POST') return { body: { id: 'c2', messages: [] } }
      return base(url, init)
    }
    renderComposer(<ReplyComposer conversationId="c2" placeholder="Yanıt" onReplied={() => undefined} />)
    await user.type(screen.getByLabelText('Yanıt'), 'Sahip yanıtı')
    await user.click(screen.getByRole('button', { name: 'Yanıtla' }))
    await waitFor(() => expect(posts('/api/conversations/c2/replies')).toHaveLength(1))
    expect(header(posts('/api/conversations/c2/replies')[0].init, 'Idempotency-Key')).toMatch(uuid)
  })
})

describe('Anonim oturum başlatma', () => {
  it('eşzamanlı başlatma isteklerini tek isteğe indirir', async () => {
    await Promise.all([initializeAnonymousSession(), initializeAnonymousSession(), initializeAnonymousSession()])
    expect(posts('/api/anonymous/session')).toHaveLength(1)
  })
})

const pendingMessage: MessageView = {
  id: 'm-pending',
  senderType: 'ANONYMOUS',
  authorLabel: 'Anonim',
  content: 'Bekleyen mesaj',
  createdAt: new Date().toISOString(),
  moderationStatus: 'PENDING',
  flagged: false,
  moderationRevision: 3,
}

function renderModeration(message: MessageView) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } })
  const invalidate = vi.spyOn(client, 'invalidateQueries')
  render(
    <QueryClientProvider client={client}>
      <MessageModeration message={message} />
      <Toaster />
    </QueryClientProvider>,
  )
  return invalidate
}

describe('Moderasyon revizyonu', () => {
  it('onay ve ret isteklerinde görüntülenen revizyonu gönderir', async () => {
    const user = userEvent.setup()
    const base = handler
    handler = (url, init) => {
      if (url.startsWith('/api/owner/messages/') && init?.method === 'POST') return { body: { id: 'c1', messages: [] } }
      return base(url, init)
    }
    renderModeration(pendingMessage)
    await user.click(screen.getByRole('button', { name: 'Mesajı onayla' }))
    await waitFor(() => expect(posts('/api/owner/messages/m-pending/approve')).toHaveLength(1))
    expect(JSON.parse(String(posts('/api/owner/messages/m-pending/approve')[0].init?.body))).toEqual({ expectedModerationRevision: 3 })

    await user.click(screen.getByRole('button', { name: 'Mesajı reddet' }))
    await waitFor(() => expect(posts('/api/owner/messages/m-pending/reject')).toHaveLength(1))
    expect(JSON.parse(String(posts('/api/owner/messages/m-pending/reject')[0].init?.body))).toEqual({ expectedModerationRevision: 3 })
  })

  it('reddedilmiş mesajın yeniden onayında güncel revizyonu gönderir', async () => {
    const user = userEvent.setup()
    const base = handler
    handler = (url, init) => {
      if (url.startsWith('/api/owner/messages/') && init?.method === 'POST') return { body: { id: 'c1', messages: [] } }
      return base(url, init)
    }
    renderModeration({ ...pendingMessage, moderationStatus: 'REJECTED', moderationRevision: 4 })
    await user.click(screen.getByRole('button', { name: 'Yine de onayla' }))
    await waitFor(() => expect(posts('/api/owner/messages/m-pending/approve')).toHaveLength(1))
    expect(JSON.parse(String(posts('/api/owner/messages/m-pending/approve')[0].init?.body))).toEqual({ expectedModerationRevision: 4 })
  })

  it('HTTP 409 çakışmasında Türkçe bildirim gösterir ve konuşma sorgularını yeniler', async () => {
    const user = userEvent.setup()
    const base = handler
    handler = (url, init) => {
      if (url.startsWith('/api/owner/messages/') && init?.method === 'POST') {
        return {
          status: 409,
          body: { code: 'MODERATION_STATE_CHANGED', message: 'Bu mesajın moderasyon durumu değişti.', fields: {} },
        }
      }
      return base(url, init)
    }
    const invalidate = renderModeration(pendingMessage)
    await user.click(screen.getByRole('button', { name: 'Mesajı reddet' }))

    expect(await screen.findByText('Bu mesajın moderasyon durumu değişti. Mesaj güncel durumuyla yeniden yüklendi.')).toBeInTheDocument()
    await waitFor(() => {
      const keys = invalidate.mock.calls.map((call) => JSON.stringify((call[0] as { queryKey?: unknown })?.queryKey))
      expect(keys).toContain(JSON.stringify(['conversation']))
      expect(keys).toContain(JSON.stringify(['owner-conversations']))
    })
  })
})
