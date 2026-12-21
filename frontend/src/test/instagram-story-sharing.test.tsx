import { act, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { toast } from 'sonner'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { ConversationShareDialog } from '@/components/share/ConversationShareDialog'
import { StoryGenerator } from '@/components/share/ProfileSharing'
import {
  FILE_SHARE_FAILED_MESSAGE,
  FILE_SHARE_UNSUPPORTED_MESSAGE,
} from '@/components/share/socialSharing'
import {
  STORY_HEIGHT,
  STORY_WIDTH,
  clearStoryAvatarCache,
  renderConversationStoryImages,
  storyCanvasToBlob,
} from '@/components/share/storyImage'

const conversationId = '5c1f0b7e-1111-4222-8333-444455556666'
const profileUrl = 'https://ask.fsk.codes/furkan'
const preview = {
  username: 'furkan',
  displayName: 'Furkan',
  avatarUrl: null,
  profileUrl,
  conversationUrl: `${profileUrl}/c/${conversationId}`,
  question: 'İlk izlenimin neydi? ğüşıöç 🙂',
  answer: 'Çok samimi buldum. 😄',
  contentVersion: 'version-1',
}

let previewResponse: { status: number; body: unknown } = { status: 200, body: preview }
let previewCalls = 0
let delayPreview = false
let releasePreview: (() => void) | null = null
const drawnText: string[] = []
const downloadClicks: string[] = []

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

function enableFileShare(share: ReturnType<typeof vi.fn>, canShare = true) {
  Object.defineProperty(navigator, 'share', { configurable: true, value: share })
  Object.defineProperty(navigator, 'canShare', { configurable: true, value: vi.fn(() => canShare) })
}

beforeEach(() => {
  localStorage.clear()
  drawnText.length = 0
  downloadClicks.length = 0
  previewCalls = 0
  delayPreview = false
  releasePreview = null
  previewResponse = { status: 200, body: preview }
  clearStoryAvatarCache()
  document.cookie = 'XSRF-TOKEN=test-token'
  HTMLCanvasElement.prototype.getContext = vi.fn(() => canvasContext()) as unknown as typeof HTMLCanvasElement.prototype.getContext
  HTMLCanvasElement.prototype.toBlob = function toBlob(callback: BlobCallback) {
    callback(new Blob(['png-data'], { type: 'image/png' }))
  }
  Object.defineProperty(document, 'fonts', { configurable: true, value: { load: () => Promise.resolve([]) } })
  let counter = 0
  URL.createObjectURL = vi.fn(() => `blob:story-${++counter}`)
  URL.revokeObjectURL = vi.fn()
  HTMLAnchorElement.prototype.click = function click() {
    if (this.download) downloadClicks.push(this.download)
  }
  Object.defineProperty(navigator, 'share', { configurable: true, value: undefined })
  Object.defineProperty(navigator, 'canShare', { configurable: true, value: undefined })
  vi.spyOn(toast, 'message').mockImplementation(() => 'toast')
  vi.spyOn(toast, 'error').mockImplementation(() => 'toast')
  vi.spyOn(toast, 'success').mockImplementation(() => 'toast')
  vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
    const url = String(input)
    if (url === `/api/owner/conversations/${conversationId}/share-preview`) {
      previewCalls++
      if (delayPreview && previewCalls > 1) {
        await new Promise<void>((resolve) => {
          releasePreview = resolve
        })
      }
      return jsonResponse(previewResponse.body, previewResponse.status)
    }
    if (url.startsWith('/api/auth/csrf')) return jsonResponse({ token: 'test-token' })
    return jsonResponse({ code: 'NOT_FOUND', message: 'Bulunamadı' }, 404)
  }))
})

function renderConversation() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(
    <QueryClientProvider client={client}>
      <ConversationShareDialog conversationId={conversationId} open onOpenChange={() => undefined} />
    </QueryClientProvider>,
  )
}

async function openConversationStory(user: ReturnType<typeof userEvent.setup>) {
  renderConversation()
  const dialog = await screen.findByRole('dialog', { name: 'Soru ve cevabı paylaş' })
  await user.click(await within(dialog).findByRole('checkbox', { name: 'Paylaşılacak soruyu ve cevabı kontrol ettim.' }))
  await user.click(within(dialog).getByRole('button', { name: 'Instagram Hikâyesi' }))
  const editor = await screen.findByRole('dialog', { name: 'Soru ve cevap hikâyesi' })
  const button = await within(editor).findByRole('button', { name: 'Instagram Hikâyemde Paylaş' })
  await waitFor(() => expect(button).toBeEnabled())
  return { editor, button }
}

function sharedFiles(share: ReturnType<typeof vi.fn>) {
  const data = share.mock.calls[0][0] as ShareData
  return data.files ?? []
}

describe('Soru ve cevap Instagram hikâyesi paylaşımı', () => {
  it('hazırlanan PNG dosyasını tıklama sırasında paylaşım menüsüne gönderir', async () => {
    const user = userEvent.setup()
    let resolveShare: () => void = () => undefined
    const share = vi.fn(() => new Promise<void>((resolve) => {
      resolveShare = resolve
    }))
    enableFileShare(share)
    const { button } = await openConversationStory(user)

    delayPreview = true
    const callsBefore = previewCalls
    await user.click(button)

    expect(share).toHaveBeenCalledTimes(1)
    const files = sharedFiles(share)
    expect(files).toHaveLength(1)
    expect(files[0]).toBeInstanceOf(File)
    expect(files[0].type).toBe('image/png')
    expect(files[0].name).toBe('ask-furkan-soru-cevap.png')
    expect(navigator.canShare).toHaveBeenCalledWith({ files })
    expect(previewCalls).toBe(callsBefore)
    expect(downloadClicks).toEqual([])
    expect(await screen.findByRole('button', { name: 'Paylaşım hazırlanıyor' })).toBeDisabled()

    await user.click(screen.getByRole('button', { name: 'Paylaşım hazırlanıyor' }))
    expect(share).toHaveBeenCalledTimes(1)

    await act(async () => {
      resolveShare()
    })
    expect(await screen.findByRole('button', { name: 'Instagram Hikâyemde Paylaş' })).toBeEnabled()
    releasePreview?.()
  })

  it('kullanıcı paylaşımı iptal ederse hata göstermez ve indirme başlatmaz', async () => {
    const user = userEvent.setup()
    const share = vi.fn().mockRejectedValue(new DOMException('Share canceled', 'AbortError'))
    enableFileShare(share)
    const { button } = await openConversationStory(user)
    await user.click(button)
    await waitFor(() => expect(screen.getByRole('button', { name: 'Instagram Hikâyemde Paylaş' })).toBeEnabled())
    expect(share).toHaveBeenCalledTimes(1)
    expect(toast.error).not.toHaveBeenCalled()
    expect(toast.message).not.toHaveBeenCalled()
    expect(downloadClicks).toEqual([])
  })

  it('dosya paylaşımı desteklenmiyorsa indirme seçeneğini bildirir ve otomatik indirmez', async () => {
    const user = userEvent.setup()
    const share = vi.fn()
    enableFileShare(share, false)
    const { editor, button } = await openConversationStory(user)
    await user.click(button)
    expect(share).not.toHaveBeenCalled()
    expect(downloadClicks).toEqual([])
    expect(toast.message).toHaveBeenCalledWith(FILE_SHARE_UNSUPPORTED_MESSAGE)
    expect(within(editor).getByRole('button', { name: 'Görseli indir' })).toBeEnabled()
  })

  it('paylaşım menüsü hata verirse kullanıcı dostu mesaj gösterir ve otomatik indirmez', async () => {
    const user = userEvent.setup()
    const share = vi.fn().mockRejectedValue(new DOMException('Permission denied', 'NotAllowedError'))
    enableFileShare(share)
    const { button } = await openConversationStory(user)
    await user.click(button)
    await waitFor(() => expect(toast.error).toHaveBeenCalledWith(FILE_SHARE_FAILED_MESSAGE))
    expect(downloadClicks).toEqual([])
  })

  it('arka planda içerik değişirse paylaşımı yeniden onaya bağlar', async () => {
    const user = userEvent.setup()
    const share = vi.fn().mockResolvedValue(undefined)
    enableFileShare(share)
    const { editor, button } = await openConversationStory(user)
    previewResponse = {
      status: 200,
      body: { ...preview, answer: 'Güncellenmiş cevap', contentVersion: 'version-2' },
    }
    await act(async () => {
      window.dispatchEvent(new Event('focus'))
    })
    expect(await within(editor).findByText('Güncellenmiş cevap')).toBeInTheDocument()
    expect(within(editor).getByRole('checkbox', { name: 'Paylaşılacak soruyu ve cevabı kontrol ettim.' })).not.toBeChecked()
    expect(button).toBeDisabled()
    expect(share).not.toHaveBeenCalled()
  })

  it('indirme seçeneği PNG dosyasını kaydeder', async () => {
    const user = userEvent.setup()
    const { editor } = await openConversationStory(user)
    await user.click(within(editor).getByRole('button', { name: 'Görseli indir' }))
    await waitFor(() => expect(downloadClicks).toEqual(['ask-furkan-soru-cevap.png']))
  })
})

describe('Davet hikâyesi paylaşımı', () => {
  const profile = {
    username: 'furkan',
    displayName: 'Furkan',
    profileUrl,
    avatarUrl: null,
  }

  it('hazırlanan PNG dosyasını paylaşım menüsüne gönderir', async () => {
    const user = userEvent.setup()
    const share = vi.fn().mockResolvedValue(undefined)
    enableFileShare(share)
    render(<StoryGenerator profile={profile} />)
    const button = await screen.findByRole('button', { name: 'Instagram Hikâyemde Paylaş' })
    await waitFor(() => expect(button).toBeEnabled())
    await user.click(button)
    await waitFor(() => expect(share).toHaveBeenCalledTimes(1))
    const files = sharedFiles(share)
    expect(files).toHaveLength(1)
    expect(files[0].type).toBe('image/png')
    expect(files[0].name).toBe('ask-furkan-story.png')
    expect(downloadClicks).toEqual([])
  })

  it('iptalde ve desteklenmeyen paylaşımda indirme başlatmaz', async () => {
    const user = userEvent.setup()
    const cancelled = vi.fn().mockRejectedValue(new DOMException('Share canceled', 'AbortError'))
    enableFileShare(cancelled)
    const view = render(<StoryGenerator profile={profile} />)
    const button = await screen.findByRole('button', { name: 'Instagram Hikâyemde Paylaş' })
    await waitFor(() => expect(button).toBeEnabled())
    await user.click(button)
    await waitFor(() => expect(cancelled).toHaveBeenCalledTimes(1))
    expect(toast.error).not.toHaveBeenCalled()
    expect(downloadClicks).toEqual([])
    view.unmount()

    const share = vi.fn()
    enableFileShare(share, false)
    render(<StoryGenerator profile={profile} />)
    const unsupported = await screen.findByRole('button', { name: 'Instagram Hikâyemde Paylaş' })
    await waitFor(() => expect(unsupported).toBeEnabled())
    await user.click(unsupported)
    expect(share).not.toHaveBeenCalled()
    expect(downloadClicks).toEqual([])
    expect(toast.message).toHaveBeenCalledWith(FILE_SHARE_UNSUPPORTED_MESSAGE)
  })
})

describe('Soru ve cevap hikâye görseli', () => {
  it('1080x1920 PNG üretir, Türkçe karakterleri, emojiyi ve site adresini içerir', async () => {
    const { canvases } = await renderConversationStoryImages({
      username: preview.username,
      displayName: preview.displayName,
      profileUrl,
      avatarUrl: null,
      theme: 'MIDNIGHT',
      question: preview.question,
      answer: preview.answer,
    })
    expect(canvases).toHaveLength(1)
    expect(canvases[0].width).toBe(STORY_WIDTH)
    expect(canvases[0].height).toBe(STORY_HEIGHT)
    expect(STORY_WIDTH / STORY_HEIGHT).toBeCloseTo(9 / 16)
    const blob = await storyCanvasToBlob(canvases[0])
    expect(blob.type).toBe('image/png')
    const text = drawnText.join('\n')
    expect(text).toContain('Anonim sordu')
    expect(text).toContain('ğüşıöç')
    expect(text).toContain('🙂')
    expect(text).toContain('😄')
    expect(text).toContain('ask.fsk.codes/furkan')
    expect(text).not.toMatch(/session|ip address|anonymousSession/i)
  })
})
