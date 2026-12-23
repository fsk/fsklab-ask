import { render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { ConversationShareDialog } from '@/components/share/ConversationShareDialog'
import {
  STORY_HEIGHT,
  STORY_THEMES,
  STORY_WIDTH,
  clearStoryAvatarCache,
  paginateConversationLines,
  renderConversationStoryImages,
  renderStoryImage,
} from '@/components/share/storyImage'

const conversationId = '5c1f0b7e-1111-4222-8333-444455556666'
const profileUrl = 'https://ask.fsk.codes/furkan'
const conversationUrl = `${profileUrl}/c/${conversationId}`

const preview = {
  username: 'furkan',
  displayName: 'Furkan',
  avatarUrl: null,
  profileUrl,
  conversationUrl,
  question: 'Yazılımcı olmasaydın ne olmak isterdin?',
  answer: 'Herhalde saat ustası olurdum. 😄',
  contentVersion: 'version-1',
}

const drawnText: string[] = []
let previewResponse: { status: number; body: unknown } = { status: 200, body: preview }
let previewCalls = 0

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

beforeEach(() => {
  localStorage.clear()
  drawnText.length = 0
  previewCalls = 0
  previewResponse = { status: 200, body: preview }
  clearStoryAvatarCache()
  document.cookie = 'XSRF-TOKEN=test-token'
  HTMLCanvasElement.prototype.getContext = vi.fn(() => canvasContext()) as unknown as typeof HTMLCanvasElement.prototype.getContext
  HTMLCanvasElement.prototype.toBlob = function toBlob(callback: BlobCallback) {
    callback(new Blob(['png'], { type: 'image/png' }))
  }
  Object.defineProperty(document, 'fonts', { configurable: true, value: { load: () => Promise.resolve([]) } })
  let counter = 0
  URL.createObjectURL = vi.fn(() => `blob:story-${++counter}`)
  URL.revokeObjectURL = vi.fn()
  Object.defineProperty(navigator, 'share', { configurable: true, value: undefined })
  vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
    const url = String(input)
    if (url.startsWith(`/api/og/conversations/${conversationId}.png`)) {
      return new Response(new Uint8Array([137, 80, 78, 71]), { status: 200, headers: { 'content-type': 'image/png' } })
    }
    if (url === `/api/owner/conversations/${conversationId}/share-preview`) {
      previewCalls++
      return jsonResponse(previewResponse.body, previewResponse.status)
    }
    if (url.startsWith('/api/auth/csrf')) return jsonResponse({ token: 'test-token' })
    return jsonResponse({ code: 'NOT_FOUND', message: 'Bulunamadı' }, 404)
  }))
})

function renderDialog() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(
    <QueryClientProvider client={client}>
      <ConversationShareDialog conversationId={conversationId} open onOpenChange={() => undefined} />
    </QueryClientProvider>,
  )
}

describe('Soru ve cevap paylaşımı', () => {
  it('paylaşılacak içeriği gösterir ve kontrol onaylanmadan paylaşımı kapalı tutar', async () => {
    const user = userEvent.setup()
    renderDialog()
    const dialog = await screen.findByRole('dialog', { name: 'Soru ve cevabı paylaş' })
    const review = await within(dialog).findByLabelText('Paylaşılacak içerik')
    expect(within(review).getByText(preview.question)).toBeInTheDocument()
    expect(within(review).getByText(preview.answer)).toBeInTheDocument()
    expect(within(review).getByText('Anonim sordu')).toBeInTheDocument()
    expect(within(review).getByText('@furkan cevapladı')).toBeInTheDocument()

    expect(within(dialog).getByRole('button', { name: 'Instagram Hikâyesi' })).toBeDisabled()
    const x = within(dialog).getByRole('link', { name: "X'te paylaş" })
    expect(x).toHaveAttribute('aria-disabled', 'true')

    await user.click(within(dialog).getByRole('checkbox', { name: 'Paylaşılacak soruyu ve cevabı kontrol ettim.' }))
    expect(within(dialog).getByRole('button', { name: 'Instagram Hikâyesi' })).toBeEnabled()
    expect(x).not.toHaveAttribute('aria-disabled')
    const intent = new URL(x.getAttribute('href')!)
    expect(intent.searchParams.get('text')).toBe('Anonim bir soruyu cevapladım. 👀')
    expect(intent.searchParams.get('url')).toBe(`${conversationUrl}?theme=midnight`)
    expect(intent.searchParams.get('text')).not.toContain(preview.question)
    expect(intent.searchParams.get('url')).not.toContain('localhost')
    expect(await within(dialog).findByAltText(/soru ve cevap paylaşım kartı/)).toBeInTheDocument()
    expect(within(dialog).getByRole('link', { name: "Threads'te paylaş" }).getAttribute('href')).toContain('threads.net/intent/post')
    expect(within(dialog).getByRole('link', { name: "WhatsApp'ta paylaş" }).getAttribute('href')).toContain('wa.me/')
    expect(within(dialog).getByRole('button', { name: 'Görseli indir' })).toBeEnabled()
  })

  it('Instagram seçeneğinde tema seçimi sunar', async () => {
    const user = userEvent.setup()
    renderDialog()
    const dialog = await screen.findByRole('dialog', { name: 'Soru ve cevabı paylaş' })
    await user.click(await within(dialog).findByRole('checkbox'))
    await user.click(within(dialog).getByRole('button', { name: 'Instagram Hikâyesi' }))
    const editor = await screen.findByRole('dialog', { name: 'Soru ve cevap hikâyesi' })
    for (const theme of STORY_THEMES) {
      expect(within(editor).getByRole('radio', { name: theme.label })).toBeInTheDocument()
    }
    expect(within(editor).getByRole('radio', { name: 'Midnight' })).toHaveAttribute('aria-checked', 'true')
    await user.click(within(editor).getByRole('radio', { name: 'Lavender' }))
    expect(await within(editor).findByAltText(/Lavender temasında soru ve cevap hikâyesi önizlemesi/)).toBeInTheDocument()
    expect(within(editor).getByRole('button', { name: 'Instagram Hikâyemde Paylaş' })).toBeInTheDocument()
  })

  it('konuşma artık uygun değilse paylaşımı kapatır ve açıklama gösterir', async () => {
    previewResponse = { status: 409, body: { code: 'SHARE_UNAVAILABLE', message: 'Bu konuşma artık paylaşıma uygun değil.' } }
    renderDialog()
    expect(await screen.findByRole('alert')).toHaveTextContent('Bu konuşma artık paylaşıma uygun değil.')
    expect(screen.queryByRole('button', { name: 'Instagram Hikâyesi' })).not.toBeInTheDocument()
  })

  it('paylaşmadan önce görünürlüğü yeniden doğrular ve gizlenen konuşmayı açmaz', async () => {
    const user = userEvent.setup()
    const open = vi.fn(() => ({ opener: {}, close: vi.fn(), location: { href: '' } }))
    vi.stubGlobal('open', open)
    renderDialog()
    const dialog = await screen.findByRole('dialog', { name: 'Soru ve cevabı paylaş' })
    await user.click(await within(dialog).findByRole('checkbox'))
    await waitFor(() => expect(within(dialog).getByAltText(/soru ve cevap paylaşım kartı/)).toBeInTheDocument())
    const callsBefore = previewCalls
    previewResponse = { status: 409, body: { code: 'SHARE_UNAVAILABLE', message: 'Bu konuşma artık paylaşıma uygun değil.' } }
    await user.click(within(dialog).getByRole('link', { name: "X'te paylaş" }))
    expect(await within(dialog).findByRole('alert')).toHaveTextContent('Bu konuşma artık paylaşıma uygun değil.')
    expect(previewCalls).toBeGreaterThan(callsBefore)
    const popup = open.mock.results[0]?.value as { close: ReturnType<typeof vi.fn>; location: { href: string } } | undefined
    expect(popup?.location.href ?? '').toBe('')
    expect(popup?.close).toHaveBeenCalled()
  })

  it('içerik değişirse yeniden kontrol ister', async () => {
    const user = userEvent.setup()
    const popup = { opener: {}, close: vi.fn(), location: { href: '' } }
    vi.stubGlobal('open', vi.fn(() => popup))
    renderDialog()
    const dialog = await screen.findByRole('dialog', { name: 'Soru ve cevabı paylaş' })
    await user.click(await within(dialog).findByRole('checkbox'))
    previewResponse = { status: 200, body: { ...preview, answer: 'Güncellenmiş cevap', contentVersion: 'version-2' } }
    await user.click(within(dialog).getByRole('link', { name: "WhatsApp'ta paylaş" }))
    expect(await within(dialog).findByText('Konuşmanın içeriği değişti. Paylaşmadan önce güncel içeriği kontrol et.')).toBeInTheDocument()
    expect(await within(dialog).findByText('Güncellenmiş cevap')).toBeInTheDocument()
    expect(within(dialog).getByRole('checkbox')).not.toBeChecked()
    expect(popup.location.href).toBe('')
    expect(popup.close).toHaveBeenCalled()
  })
})

describe('Soru ve cevap hikâye görseli', () => {
  const input = {
    username: preview.username,
    displayName: preview.displayName,
    profileUrl,
    avatarUrl: null,
    question: preview.question,
    answer: preview.answer,
  }

  it('beş temada 1080 × 1920 görsel üretir ve anonim göndereni adlandırmaz', async () => {
    for (const theme of STORY_THEMES) {
      drawnText.length = 0
      const { canvases } = await renderConversationStoryImages({ ...input, theme: theme.value })
      expect(canvases).toHaveLength(1)
      expect(canvases[0].width).toBe(STORY_WIDTH)
      expect(canvases[0].height).toBe(STORY_HEIGHT)
      const text = drawnText.join('\n')
      expect(text).toContain('ask')
      expect(text).toContain('Anonim sordu')
      expect(text).toContain('@furkan cevapladı')
      expect(drawnText.join(' ')).toContain('Yazılımcı olmasaydın ne olmak isterdin?')
      expect(drawnText.join(' ')).toContain('Herhalde saat ustası olurdum. 😄')
      expect(text).toContain('@furkan')
      expect(text).toContain('ask.fsk.codes/furkan')
    }
  })

  it('uzun soru ve cevabı kırpmadan numaralı görsellere böler', async () => {
    const question = Array.from({ length: 70 }, (_, index) => `soru${index}`).join(' ') + ' ğüşıöç'
    const answer = Array.from({ length: 70 }, (_, index) => `cevap${index}`).join(' ') + ' 🙂'
    const { canvases } = await renderConversationStoryImages({
      ...input,
      username: 'abcdefghijklmnopqrstuvwxyz1234',
      question,
      answer,
      theme: 'SUNSET',
    })
    expect(canvases.length).toBeGreaterThan(1)
    const text = drawnText.join(' ')
    for (let index = 0; index < 70; index++) {
      expect(text).toContain(`soru${index}`)
      expect(text).toContain(`cevap${index}`)
    }
    expect(text).toContain('ğüşıöç')
    expect(text).toContain('🙂')
    expect(text).toContain(`1 / ${canvases.length}`)
    expect(text).toContain(`${canvases.length} / ${canvases.length}`)
    expect(text).toContain('@abcdefghijklmnopqrstuvwxyz1234')
    expect(text).not.toContain('…')
  })

  it('sayfalama bütün satırları sırasıyla korur', () => {
    const question = Array.from({ length: 30 }, (_, index) => `q${index}`)
    const answer = Array.from({ length: 30 }, (_, index) => `a${index}`)
    const pages = paginateConversationLines(question, answer, 50)
    const restoredQuestion = pages.flat().filter((section) => section.section === 'question').flatMap((section) => section.lines)
    const restoredAnswer = pages.flat().filter((section) => section.section === 'answer').flatMap((section) => section.lines)
    expect(restoredQuestion).toEqual(question)
    expect(restoredAnswer).toEqual(answer)
    expect(pages.length).toBeGreaterThan(1)
    const firstAnswer = pages.flat().find((section) => section.section === 'answer')
    expect(firstAnswer?.continued).toBe(false)
  })

  it('davet hikâyesinde tekrarlanan anonimlik kartını çizmez', async () => {
    await renderStoryImage({
      username: 'furkan',
      displayName: 'Furkan',
      profileUrl,
      avatarUrl: null,
      theme: 'MIDNIGHT',
      text: 'Bana anonim bir soru sor.',
    })
    expect(drawnText).not.toContain('Anonim')
    expect(drawnText).not.toContain('Kimliğini paylaşmadan yazabilirsin')
    expect(drawnText).toContain('ask.fsk.codes/furkan')
  })

  it('geçici önizleme adreslerini pencere kapanınca serbest bırakır', async () => {
    const view = renderDialog()
    await screen.findByAltText(/soru ve cevap paylaşım kartı/)
    view.unmount()
    expect(URL.revokeObjectURL).toHaveBeenCalled()
  })
})
