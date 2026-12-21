import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import App from '@/App'
import { ReplyComposer } from '@/components/conversation/Composer'
import { ConversationShareDialog } from '@/components/share/ConversationShareDialog'
import { ExpandableStoryPreview } from '@/components/share/StoryPreview'
import {
  paginateConversationText,
  splitStorySentences,
} from '@/components/share/storyImage'
import type { ConversationView, MessageView } from '@/lib/types'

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

const emptyStats = {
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
}

function message(id: string, overrides: Partial<MessageView> = {}): MessageView {
  return {
    id,
    senderType: 'ANONYMOUS',
    authorLabel: 'Anonim',
    content: `Mesaj ${id}`,
    createdAt: new Date().toISOString(),
    moderationStatus: 'APPROVED',
    flagged: false,
    moderationRevision: 1,
    ...overrides,
  }
}

function conversation(id: string, overrides: Partial<ConversationView> = {}): ConversationView {
  return {
    id,
    profile: {
      username: profile.username,
      displayName: profile.displayName,
      avatarUrl: null,
      profileUrl,
    },
    category: 'OTHER',
    categoryLabel: 'Diğer',
    status: 'PUBLISHED',
    pinned: false,
    closed: false,
    answered: false,
    createdAt: new Date().toISOString(),
    lastActivityAt: new Date().toISOString(),
    messages: [message(`${id}-m1`)],
    viewer: { role: 'OWNER', canReply: true, canEnd: true, canManage: true },
    pendingMessageCount: 0,
    senderBlocked: false,
    publicUrl: `${profileUrl}/c/${id}`,
    hiddenFromPublic: false,
    ...overrides,
  }
}

type Result = { status?: number; body: unknown } | undefined
let handler: (url: string, init?: RequestInit) => Result
let stats = emptyStats
let conversations: ConversationView[] = []
let replyStatus = 200

function jsonResponse(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: { 'content-type': 'application/json' } })
}

beforeEach(() => {
  sessionStorage.clear()
  localStorage.clear()
  document.cookie = 'XSRF-TOKEN=test-token'
  stats = { ...emptyStats }
  conversations = []
  replyStatus = 200
  handler = (url, init) => {
    if (url.startsWith('/api/config')) return { body: config }
    if (url.startsWith('/api/auth/me')) return { body: signedIn }
    if (url.startsWith('/api/auth/csrf')) return { body: { headerName: 'X-XSRF-TOKEN', token: 'test-token' } }
    if (url.startsWith('/api/owner/stats')) return { body: stats }
    if (url.startsWith('/api/owner/conversations') && !url.includes('share-preview')) {
      const status = new URL(url, 'http://localhost').searchParams.get('status')
      const items = status && status !== 'ALL' ? conversations.filter((item) => item.status === status) : conversations.filter((item) => item.status !== 'HIDDEN')
      return { body: { items, nextCursor: null, hasMore: false } }
    }
    if (/\/api\/conversations\/[^/]+\/replies$/.test(url) && init?.method === 'POST') {
      if (replyStatus !== 200) return { status: replyStatus, body: { code: 'ERROR', message: 'Yanıt gönderilemedi.' } }
      const id = url.split('/')[3]
      return { body: conversation(id, { answered: true }) }
    }
    return undefined
  }
  vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const result = handler(String(input), init)
    if (!result) return jsonResponse({ code: 'NOT_FOUND', message: 'Bulunamadı' }, 404)
    return jsonResponse(result.body, result.status ?? 200)
  }))
})

function renderApp(path: string) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } })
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

function renderComposer(id: string, onReplied = () => undefined) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(
    <QueryClientProvider client={client}>
      <ReplyComposer conversationId={id} placeholder="Yanıtını yaz..." collapsible onReplied={onReplied} />
    </QueryClientProvider>,
  )
}

describe('Daraltılabilir yanıt alanı', () => {
  it('varsayılan olarak kapalıdır, açılınca metin alanına odaklanır ve kapanınca taslağı korur', async () => {
    const user = userEvent.setup()
    renderComposer('draft-a')
    expect(screen.queryByRole('textbox', { name: 'Yanıt' })).not.toBeInTheDocument()
    const toggle = screen.getByRole('button', { name: 'Yanıtla' })
    expect(toggle).toHaveAttribute('aria-expanded', 'false')

    await user.click(toggle)
    const textarea = screen.getByRole('textbox', { name: 'Yanıt' })
    expect(textarea).toHaveFocus()
    expect(screen.getByText('0/1000')).toBeInTheDocument()

    await user.type(textarea, 'Taslak yanıt ğüşıöç 🙂')
    await user.click(screen.getByRole('button', { name: 'Kapat' }))
    expect(screen.queryByRole('textbox', { name: 'Yanıt' })).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: /Yanıtla/ })).toHaveFocus()
    expect(screen.getByText('· taslak')).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: /Yanıtla/ }))
    expect(screen.getByRole('textbox', { name: 'Yanıt' })).toHaveValue('Taslak yanıt ğüşıöç 🙂')
    expect(localStorage.length).toBe(0)
    expect(sessionStorage.length).toBe(0)
  })

  it('taslakları konuşmalara göre ayırır ve bileşen yeniden bağlanınca korur', async () => {
    const user = userEvent.setup()
    const first = renderComposer('draft-b')
    await user.click(screen.getByRole('button', { name: 'Yanıtla' }))
    await user.type(screen.getByRole('textbox', { name: 'Yanıt' }), 'Birinci konuşmanın taslağı')
    first.unmount()

    const second = renderComposer('draft-c')
    await user.click(screen.getByRole('button', { name: 'Yanıtla' }))
    expect(screen.getByRole('textbox', { name: 'Yanıt' })).toHaveValue('')
    second.unmount()

    renderComposer('draft-b')
    await user.click(screen.getByRole('button', { name: /Yanıtla/ }))
    expect(screen.getByRole('textbox', { name: 'Yanıt' })).toHaveValue('Birinci konuşmanın taslağı')
  })

  it('başarılı gönderimden sonra kapanır, başarısız gönderimde taslağı ve açık durumu korur', async () => {
    const user = userEvent.setup()
    const onReplied = vi.fn()
    renderComposer('draft-success', onReplied)
    await user.click(screen.getByRole('button', { name: 'Yanıtla' }))
    await user.type(screen.getByRole('textbox', { name: 'Yanıt' }), 'Gönderilecek yanıt')
    await user.click(within(screen.getByRole('textbox', { name: 'Yanıt' }).closest('form')!).getByRole('button', { name: 'Yanıtla' }))
    await waitFor(() => expect(onReplied).toHaveBeenCalled())
    expect(screen.queryByRole('textbox', { name: 'Yanıt' })).not.toBeInTheDocument()
    expect(screen.queryByText('· taslak')).not.toBeInTheDocument()

    replyStatus = 500
    await user.click(screen.getByRole('button', { name: 'Yanıtla' }))
    await user.type(screen.getByRole('textbox', { name: 'Yanıt' }), 'Başarısız yanıt')
    await user.click(within(screen.getByRole('textbox', { name: 'Yanıt' }).closest('form')!).getByRole('button', { name: 'Yanıtla' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Yanıt gönderilemedi.')
    expect(screen.getByRole('textbox', { name: 'Yanıt' })).toHaveValue('Başarısız yanıt')
  })

  it('Escape tuşuyla kapanır', async () => {
    const user = userEvent.setup()
    renderComposer('draft-escape')
    await user.click(screen.getByRole('button', { name: 'Yanıtla' }))
    await user.keyboard('{Escape}')
    expect(screen.queryByRole('textbox', { name: 'Yanıt' })).not.toBeInTheDocument()
  })
})

describe('Panel düzeni ve boş durumlar', () => {
  it('hiç konuşma almamış hesapta filtreleri ve yinelenen paylaşım düğmesini göstermez', async () => {
    renderApp('/panel')
    expect(await screen.findByRole('heading', { name: 'İlk sorunu bekliyorsun 👀' })).toBeInTheDocument()
    expect(screen.queryByRole('tablist', { name: 'Konuşma durumu' })).not.toBeInTheDocument()
    expect(screen.getAllByRole('button', { name: 'Bağlantımı paylaş' })).toHaveLength(1)
    const identity = screen.getByRole('heading', { level: 1, name: '@ornek_kullanici' }).parentElement!
    expect(within(identity).queryByText('Panelim')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Bildirimler' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Profil ayarları' })).toBeInTheDocument()
    expect(screen.getByRole('heading', { level: 1, name: '@ornek_kullanici' })).toBeInTheDocument()
  })

  it('konuşma varken filtreleri korur ve boş filtrelerde bağlama uygun metin gösterir', async () => {
    const user = userEvent.setup()
    stats = { ...emptyStats, totalReceivedConversations: 2 }
    conversations = [conversation('c-published')]
    renderApp('/panel')
    const tabs = await screen.findByRole('tablist', { name: 'Konuşma durumu' })
    expect(within(tabs).getAllByRole('tab')).toHaveLength(5)
    expect(await screen.findByRole('link', { name: 'Konuşmayı aç' })).toHaveAttribute('href', '/ornek_kullanici/c/c-published')
    expect(screen.queryByRole('textbox', { name: 'Yanıt' })).not.toBeInTheDocument()

    await user.click(within(tabs).getByRole('tab', { name: /^Bekleyenler/ }))
    expect(await screen.findByText('Onay bekleyen bir sorun yok.')).toBeInTheDocument()

    conversations = [conversation('c-pending', { status: 'PENDING', pendingMessageCount: 1 })]
    const expectations: [string, string][] = [
      ['Yayınlananlar', 'Henüz bir soru yayınlamadın.'],
      ['Cevaplananlar', 'Henüz bir soruyu cevaplamadın.'],
      ['Gizlenenler', 'Henüz gizlediğin bir konuşma yok.'],
    ]
    for (const [tab, text] of expectations) {
      await user.click(within(tabs).getByRole('tab', { name: new RegExp(`^${tab}`) }))
      expect(await screen.findByText(text)).toBeInTheDocument()
      expect(screen.getByRole('tablist', { name: 'Konuşma durumu' })).toBeInTheDocument()
    }

    within(tabs).getByRole('tab', { name: /^Gizlenenler/ }).focus()
    await user.keyboard('{Home}')
    expect(within(tabs).getByRole('tab', { name: 'Gelen mesajlar' })).toHaveAttribute('aria-selected', 'true')
    expect(within(tabs).getByRole('tab', { name: 'Gelen mesajlar' })).toHaveFocus()
  })

  it('konuşma ve mesaj moderasyonunu farklı etiketlerle gösterir', async () => {
    stats = { ...emptyStats, totalReceivedConversations: 1, pendingConversations: 1 }
    conversations = [conversation('c-pending', {
      status: 'PENDING',
      pendingMessageCount: 1,
      messages: [message('pending-message', { moderationStatus: 'PENDING', content: 'Onay bekleyen soru' })],
    })]
    renderApp('/panel')
    expect(await screen.findByText('Konuşma onay bekliyor')).toBeInTheDocument()
    expect(screen.getByText('Mesaj onay bekliyor')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Konuşmayı onayla' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Mesajı onayla' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Mesajı reddet' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Onayla' })).not.toBeInTheDocument()
    expect(screen.queryByText('Onay bekliyor')).not.toBeInTheDocument()
  })
})

describe('Hikâye önizlemesi ve paylaşım', () => {
  it('önizlemedeki profil adresi profil sayfasını yeni sekmede açar', async () => {
    const user = userEvent.setup()
    render(
      <ExpandableStoryPreview
        src="blob:story-preview"
        alt="Midnight temasında Instagram hikâye önizlemesi"
        linkUrl="https://ask.fsk.codes/fsk"
      />,
    )
    const links = screen.getAllByRole('link', { name: 'ask.fsk.codes/fsk adresini aç' })
    expect(links.length).toBeGreaterThan(0)
    for (const link of links) {
      expect(link).toHaveAttribute('href', 'https://ask.fsk.codes/fsk')
      expect(link).toHaveAttribute('target', '_blank')
    }
    expect(screen.getByRole('link', { name: 'ask.fsk.codes/fsk' })).toHaveAttribute('href', 'https://ask.fsk.codes/fsk')

    await user.click(screen.getByRole('button', { name: /Büyütmek için aç/ }))
    const dialog = await screen.findByRole('dialog', { name: 'Büyütülmüş hikâye önizlemesi' })
    expect(within(dialog).getByRole('link', { name: 'ask.fsk.codes/fsk adresini aç' })).toHaveAttribute('href', 'https://ask.fsk.codes/fsk')
    expect(within(dialog).getByRole('link', { name: 'ask.fsk.codes/fsk' })).toHaveAttribute('href', 'https://ask.fsk.codes/fsk')
  })

  it('büyütülmüş önizlemeyi açar, Escape ile kapatır ve odağı önizlemeye döndürür', async () => {
    const user = userEvent.setup()
    render(<ExpandableStoryPreview src="blob:story-preview" alt="Midnight temasında Instagram hikâye önizlemesi" />)
    const trigger = screen.getByRole('button', { name: /Büyütmek için aç/ })
    await user.click(trigger)
    const dialog = await screen.findByRole('dialog', { name: 'Büyütülmüş hikâye önizlemesi' })
    expect(within(dialog).getByAltText('Midnight temasında Instagram hikâye önizlemesi')).toHaveAttribute('src', 'blob:story-preview')
    await user.keyboard('{Escape}')
    await waitFor(() => expect(screen.queryByRole('dialog', { name: 'Büyütülmüş hikâye önizlemesi' })).not.toBeInTheDocument())
    await waitFor(() => expect(trigger).toHaveFocus())
  })

  it('uzun içerikte içerik incelemesini açılabilir tutar, gizlilik uyarısını ve onay zorunluluğunu korur', async () => {
    const user = userEvent.setup()
    const question = 'Uzun bir soru cümlesi yazıyorum. '.repeat(8)
    const answer = 'Uzun bir cevap cümlesi yazıyorum. '.repeat(8)
    const base = handler
    handler = (url, init) => {
      if (url.endsWith('/share-preview')) {
        return {
          body: {
            username: 'ornek_kullanici',
            displayName: 'Örnek Kullanıcı',
            avatarUrl: null,
            profileUrl,
            conversationUrl: `${profileUrl}/c/long`,
            question,
            answer,
            contentVersion: 'v1',
          },
        }
      }
      return base(url, init)
    }
    HTMLCanvasElement.prototype.getContext = vi.fn(() => ({
      font: '',
      measureText: (text: string) => ({ width: Array.from(text).length * 20 }),
      fillText: () => undefined,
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
      save: () => undefined,
      restore: () => undefined,
      createLinearGradient: () => ({ addColorStop: () => undefined }),
      createRadialGradient: () => ({ addColorStop: () => undefined }),
    })) as unknown as typeof HTMLCanvasElement.prototype.getContext
    HTMLCanvasElement.prototype.toBlob = function toBlob(callback: BlobCallback) {
      callback(new Blob(['png'], { type: 'image/png' }))
    }
    Object.defineProperty(document, 'fonts', { configurable: true, value: { load: () => Promise.resolve([]) } })
    URL.createObjectURL = vi.fn(() => 'blob:conversation')
    URL.revokeObjectURL = vi.fn()

    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    render(
      <QueryClientProvider client={client}>
        <ConversationShareDialog conversationId="long" open onOpenChange={() => undefined} />
      </QueryClientProvider>,
    )
    const dialog = await screen.findByRole('dialog', { name: 'Soru ve cevabı paylaş' })
    const summary = await within(dialog).findByText('Paylaşılacak soru ve cevap')
    const details = summary.closest('details')!
    expect(details).not.toHaveAttribute('open')
    expect(within(dialog).getByText('Paylaşılan metinlerde kişisel veya hassas bilgi bulunmadığından emin ol.')).toBeInTheDocument()
    expect(within(dialog).getByRole('button', { name: 'Instagram Hikâyesi' })).toBeDisabled()

    await user.click(summary)
    expect(details).toHaveAttribute('open')
    expect(within(details).getByText(question.trim())).toBeInTheDocument()
    expect(within(details).getByText(answer.trim())).toBeInTheDocument()
    expect(within(dialog).getByRole('checkbox', { name: 'Paylaşılacak soruyu ve cevabı kontrol ettim.' })).not.toBeChecked()
  })
})

describe('Hikâye sayfalaması', () => {
  it('uzun içeriği cümle sınırlarında böler ve metni kayıpsız korur', () => {
    const sentences = Array.from({ length: 12 }, (_, index) => `Bu ${index + 1}. cümledir ve Türkçe karakterler içerir: ğüşıöç 🙂.`)
    const question = sentences.join(' ')
    const answer = 'Kısa cevap. İkinci cümle!'
    expect(splitStorySentences(question).join('')).toBe(question)

    const measure = (_section: 'question' | 'answer', text: string) => Math.max(1, Math.ceil(Array.from(text).length / 30))
    const result = paginateConversationText(question, answer, measure, 50, 420)
    expect(result.pages.length).toBeGreaterThan(1)
    expect(result.questionText.join('')).toBe(question)
    expect(result.answerText.join('')).toBe(answer)
    for (const part of result.questionText.slice(0, -1)) {
      expect(part.trim()).toMatch(/[.!?]$/)
    }
  })

  it('tek uzun sözcüğü grafem sınırlarında böler ve emojiyi parçalamaz', () => {
    const word = `${'a'.repeat(20)}👨‍👩‍👧‍👦${'ş'.repeat(400)}`
    const measure = (_section: 'question' | 'answer', text: string) => Math.max(1, Math.ceil(Array.from(text).length / 20))
    const result = paginateConversationText(word, 'Cevap', measure, 50, 300)
    expect(result.questionText.join('')).toBe(word)
    expect(result.questionText.some((part) => part.includes('👨‍👩‍👧‍👦'))).toBe(true)
    expect(result.pages.length).toBeGreaterThan(1)
  })
})
