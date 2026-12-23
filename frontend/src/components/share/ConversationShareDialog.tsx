import { useEffect, useMemo, useRef, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { ArrowLeft, ChevronLeft, ChevronRight, Download, Loader2, Share2 } from 'lucide-react'
import { toast } from 'sonner'
import { api, ApiError } from '@/lib/api'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/form'
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { InstagramIcon } from './BrandIcons'
import { SocialShareActions, ThemeSelector } from './ProfileSharing'
import { ConversationShareCard } from './ConversationShareCard'
import { CONVERSATION_X_TEXT, conversationCardShareUrl, conversationCardXShareUrl } from './conversationCardOptions'
import { readProfileCardPreference, writeProfileCardPreference, type ProfileCardTheme } from './profileCardOptions'
import { ExpandableStoryPreview } from './StoryPreview'
import {
  FILE_SHARE_FAILED_MESSAGE,
  FILE_SHARE_UNSUPPORTED_MESSAGE,
  canShareFiles,
  pngFiles,
  shareNatively,
} from './socialSharing'
import {
  STORY_THEME_KEY,
  STORY_THEMES,
  isStoryTheme,
  renderConversationStoryImages,
  storyCanvasToBlob,
  type StoryTheme,
} from './storyImage'

export interface ConversationSharePreview {
  username: string
  displayName: string
  avatarUrl: string | null
  profileUrl: string
  conversationUrl: string
  question: string
  answer: string
  contentVersion: string
}

const UNAVAILABLE = 'Bu konuşma artık paylaşıma uygun değil.'

function previewPath(conversationId: string) {
  return `/api/owner/conversations/${encodeURIComponent(conversationId)}/share-preview`
}

function readTheme(): StoryTheme {
  try {
    const stored = localStorage.getItem(STORY_THEME_KEY)
    return isStoryTheme(stored) ? stored : 'MIDNIGHT'
  } catch {
    return 'MIDNIGHT'
  }
}

function conversationShareText(preview: ConversationSharePreview) {
  return `“${preview.question}”\n\n@${preview.username}: “${preview.answer}”`
}

function intentUrl(base: string, text: string, url: string) {
  return `${base}${encodeURIComponent(`${text}\n\n${url}`)}`
}

function fileName(username: string, index: number, total: number) {
  const safe = username.replace(/[^A-Za-z0-9_]/g, '') || 'profil'
  return total > 1 ? `ask-${safe}-soru-cevap-${index + 1}-${total}.png` : `ask-${safe}-soru-cevap.png`
}

function unavailableError(error: unknown) {
  return error instanceof ApiError && (error.status === 404 || error.status === 409)
}

export function ConversationShareDialog({ conversationId, open, onOpenChange }: {
  conversationId: string
  open: boolean
  onOpenChange: (open: boolean) => void
}) {
  const query = useQuery({
    queryKey: ['conversation-share-preview', conversationId],
    queryFn: () => api.get<ConversationSharePreview>(previewPath(conversationId)),
    enabled: open,
    retry: false,
    staleTime: 0,
    gcTime: 0,
    refetchOnWindowFocus: true,
  })
  const [unavailable, setUnavailable] = useState(false)
  const [changed, setChanged] = useState(false)
  const [reviewed, setReviewed] = useState(false)
  const [view, setView] = useState<'options' | 'story'>('options')
  const [theme, setTheme] = useState<StoryTheme>(readTheme)
  const [page, setPage] = useState(0)
  const [images, setImages] = useState<{ urls: string[]; blobs: Blob[]; files: File[] } | null>(null)
  const [renderError, setRenderError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [reviewOpen, setReviewOpen] = useState(true)
  const reviewInitialized = useRef(false)
  const reviewedVersion = useRef<string | null>(null)
  const sharingRef = useRef(false)
  const urlsRef = useRef<string[]>([])
  const mountedRef = useRef(true)

  const preview = query.data
  const blocked = unavailable || (query.isError && unavailableError(query.error))

  useEffect(() => {
    if (!open || !preview || reviewInitialized.current) return
    reviewInitialized.current = true
    const longContent = Array.from(preview.question).length + Array.from(preview.answer).length > 220
    setReviewOpen(!longContent)
  }, [open, preview])

  useEffect(() => {
    mountedRef.current = true
    return () => {
      mountedRef.current = false
    }
  }, [])

  useEffect(() => {
    if (!open) {
      reviewInitialized.current = false
      reviewedVersion.current = null
      setUnavailable(false)
      setChanged(false)
      setReviewed(false)
      setView('options')
      setPage(0)
    }
  }, [open])

  useEffect(() => {
    if (!preview || !reviewedVersion.current || preview.contentVersion === reviewedVersion.current) return
    reviewedVersion.current = null
    setReviewed(false)
    setChanged(true)
    toast.message('Konuşmanın içeriği değişti. Paylaşmadan önce güncel içeriği kontrol et.')
  }, [preview])

  useEffect(() => {
    if (!open || blocked) return
    const refresh = () => {
      if (document.visibilityState === 'hidden') return
      void query.refetch()
    }
    const timer = window.setInterval(refresh, 15000)
    window.addEventListener('focus', refresh)
    document.addEventListener('visibilitychange', refresh)
    return () => {
      window.clearInterval(timer)
      window.removeEventListener('focus', refresh)
      document.removeEventListener('visibilitychange', refresh)
    }
  }, [open, blocked, query.refetch])

  useEffect(() => {
    if (!open || !preview || blocked) {
      setImages(null)
      return
    }
    let cancelled = false
    setRenderError(null)
    setImages(null)
    renderConversationStoryImages({
      username: preview.username,
      displayName: preview.displayName,
      profileUrl: preview.profileUrl,
      avatarUrl: preview.avatarUrl,
      theme,
      question: preview.question,
      answer: preview.answer,
    })
      .then(async ({ canvases }) => {
        const blobs = await Promise.all(canvases.map((canvas) => storyCanvasToBlob(canvas)))
        canvases.forEach((canvas) => {
          canvas.width = 0
          canvas.height = 0
        })
        if (cancelled) return
        const urls = blobs.map((blob) => URL.createObjectURL(blob))
        urlsRef.current = urls
        const files = pngFiles(blobs, (index, total) => fileName(preview.username, index, total))
        setImages({ urls, blobs, files })
        setPage(0)
      })
      .catch(() => {
        if (!cancelled) setRenderError('Hikâye görseli oluşturulamadı. Sayfayı yenileyip tekrar deneyebilirsin.')
      })
    return () => {
      cancelled = true
      urlsRef.current.forEach((url) => URL.revokeObjectURL(url))
      urlsRef.current = []
    }
  }, [open, preview, theme, blocked])

  async function revalidate() {
    if (!preview) return false
    try {
      const latest = await api.get<ConversationSharePreview>(previewPath(conversationId))
      if (latest.contentVersion !== preview.contentVersion) {
        setReviewed(false)
        setChanged(true)
        await query.refetch()
        toast.message('Konuşmanın içeriği değişti. Paylaşmadan önce güncel içeriği kontrol et.')
        return false
      }
      setChanged(false)
      return true
    } catch (error) {
      if (unavailableError(error)) {
        setUnavailable(true)
      } else {
        toast.error('Paylaşım durumu doğrulanamadı. Bağlantını kontrol edip tekrar dene.')
      }
      return false
    }
  }

  function chooseTheme(next: StoryTheme) {
    setTheme(next)
    try {
      localStorage.setItem(STORY_THEME_KEY, next)
    } catch {
      // Tema tercihi saklanamazsa seçim bu oturumda geçerli kalır.
    }
  }

  async function openExternal(event: React.MouseEvent<HTMLAnchorElement>) {
    event.preventDefault()
    const href = event.currentTarget.href
    const target = window.open('', '_blank')
    if (target) target.opener = null
    const valid = await revalidate()
    if (!valid) {
      target?.close()
      return
    }
    if (target) {
      target.location.href = href
    } else {
      window.location.assign(href)
    }
  }

  function downloadImages() {
    if (!images || !preview) return
    images.blobs.forEach((blob, index) => {
      const url = URL.createObjectURL(blob)
      const link = document.createElement('a')
      link.href = url
      link.download = fileName(preview.username, index, images.blobs.length)
      document.body.appendChild(link)
      link.click()
      link.remove()
      window.setTimeout(() => URL.revokeObjectURL(url), 2000)
    })
    toast.success(images.blobs.length > 1 ? `${images.blobs.length} hikâye görseli indirildi.` : 'Hikâye görseli indirildi.')
  }

  async function download() {
    if (!(await revalidate())) return
    downloadImages()
  }

  function shareImages() {
    if (!images || !preview || !reviewed || blocked || changed || sharingRef.current) return
    const files = images.files
    if (!canShareFiles(files)) {
      toast.message(files.length > 1
        ? 'Bu tarayıcı görsel paylaşımını desteklemiyor. “Görselleri indir” ile PNG dosyalarını kaydedip Instagram hikâyene ekleyebilirsin.'
        : FILE_SHARE_UNSUPPORTED_MESSAGE)
      return
    }

    // navigator.share must run in the click handler. Waiting on a network request here
    // can consume the transient user activation and make the share sheet fail.
    sharingRef.current = true
    setBusy(true)
    void shareNatively({ files, title: 'ask' }).then((result) => {
      sharingRef.current = false
      if (!mountedRef.current) return
      setBusy(false)
      if (result === 'unsupported') {
        toast.message(FILE_SHARE_UNSUPPORTED_MESSAGE)
      } else if (result === 'failed') {
        toast.error(FILE_SHARE_FAILED_MESSAGE)
      }
    })
  }

  const text = useMemo(() => (preview ? conversationShareText(preview) : ''), [preview])
  const [cardTheme, setCardTheme] = useState<ProfileCardTheme>('midnight')
  useEffect(() => {
    if (!open || !preview) return
    setCardTheme(readProfileCardPreference(preview.username).theme)
  }, [open, preview?.username])
  const cardUrl = preview ? conversationCardShareUrl(preview.conversationUrl, cardTheme) : ''
  const urlBuilders = useMemo(() => ({
    x: (url: string) => conversationCardXShareUrl(url, true),
    threads: (url: string) => intentUrl('https://www.threads.net/intent/post?text=', text, url),
    whatsapp: (url: string) => intentUrl('https://wa.me/?text=', text, url),
  }), [text])

  function chooseCardTheme(next: ProfileCardTheme) {
    setCardTheme(next)
    if (!preview) return
    const stored = readProfileCardPreference(preview.username)
    writeProfileCardPreference(preview.username, next, stored.title)
  }

  const total = images?.urls.length ?? 0
  const themeLabel = STORY_THEMES.find((item) => item.value === theme)?.label

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="sm:max-w-4xl">
        <DialogHeader>
          <div className="flex items-center gap-2">
            {view === 'story' && !blocked && (
              <Button type="button" variant="ghost" size="icon" className="-ml-2 size-10" aria-label="Paylaşım seçeneklerine dön" onClick={() => setView('options')}>
                <ArrowLeft />
              </Button>
            )}
            <DialogTitle className="max-[359px]:text-xl">{view === 'story' ? 'Soru ve cevap hikâyesi' : 'Soru ve cevabı paylaş'}</DialogTitle>
          </div>
          <DialogDescription>
            {blocked
              ? UNAVAILABLE
              : 'Paylaşmadan önce soruyu ve cevabını kontrol et. Görselde yalnızca herkese açık içerik yer alır.'}
          </DialogDescription>
        </DialogHeader>

        {blocked && (
          <p role="alert" className="rounded-2xl bg-secondary px-4 py-5 text-center text-sm font-semibold">{UNAVAILABLE}</p>
        )}

        {!blocked && query.isLoading && (
          <div className="space-y-3" aria-busy="true">
            <Skeleton className="h-20" />
            <Skeleton className="h-20" />
          </div>
        )}

        {!blocked && query.isError && !unavailableError(query.error) && (
          <div className="space-y-3 text-center">
            <p role="alert" className="text-sm text-muted-foreground">Paylaşım bilgileri yüklenemedi.</p>
            <Button type="button" variant="outline" onClick={() => query.refetch()}>Tekrar dene</Button>
          </div>
        )}

        {!blocked && preview && view === 'options' && (
          <div className="min-w-0 space-y-3">
            {changed && (
              <p role="status" className="rounded-2xl bg-amber-500/10 px-4 py-3 text-sm">
                Konuşmanın içeriği değişti. Paylaşmadan önce güncel içeriği kontrol et.
              </p>
            )}
            <ConversationShareCard
              conversationId={conversationId}
              username={preview.username}
              theme={cardTheme}
              onThemeChange={chooseCardTheme}
              version={preview.contentVersion}
              disabled={!reviewed}
              beforeExport={revalidate}
            />
            <details className="group rounded-2xl bg-secondary/60 text-sm" open={reviewOpen}>
              <summary
                className="flex min-h-11 cursor-pointer list-none items-center justify-between gap-2 px-3 py-2 font-semibold [&::-webkit-details-marker]:hidden"
                onClick={(event) => {
                  event.preventDefault()
                  setReviewOpen((value) => !value)
                }}
              >
                Paylaşılacak soru ve cevap
                <ChevronRight className="size-4 shrink-0 transition-transform group-open:rotate-90" aria-hidden />
              </summary>
              <div className="space-y-2 px-3 pb-3" aria-label="Paylaşılacak içerik">
                <div className="min-w-0">
                  <p className="text-xs font-semibold text-muted-foreground">Anonim sordu</p>
                  <p className="mt-1 whitespace-pre-wrap break-words font-medium">{preview.question}</p>
                </div>
                <div className="min-w-0 border-l-2 border-brand pl-3">
                  <p className="break-all text-xs font-semibold text-muted-foreground">@{preview.username} cevapladı</p>
                  <p className="mt-1 whitespace-pre-wrap break-words">{preview.answer}</p>
                </div>
              </div>
            </details>
            <p className="text-xs text-muted-foreground">
              Paylaşılan metinlerde kişisel veya hassas bilgi bulunmadığından emin ol.
            </p>
            <label className="flex min-h-11 cursor-pointer items-start gap-3 rounded-2xl border border-border px-4 py-3 text-sm">
              <input
                type="checkbox"
                className="mt-0.5 size-5 shrink-0 accent-[var(--brand)]"
                checked={reviewed}
                onChange={(event) => {
                  setReviewed(event.target.checked)
                  reviewedVersion.current = event.target.checked ? preview.contentVersion : null
                  if (event.target.checked) setChanged(false)
                }}
              />
              <span>Paylaşılacak soruyu ve cevabı kontrol ettim.</span>
            </label>
            <SocialShareActions
              profile={{
                username: preview.username,
                displayName: preview.displayName,
                profileUrl: preview.profileUrl,
                avatarUrl: preview.avatarUrl,
              }}
              shareUrl={cardUrl}
              shareText={CONVERSATION_X_TEXT}
              urlBuilders={urlBuilders}
              disabled={!reviewed}
              onInstagram={() => setView('story')}
              onExternalShare={openExternal}
            />
            {!reviewed && (
              <p className="flex items-center justify-center gap-1.5 text-center text-xs text-muted-foreground">
                <Share2 className="size-3.5" aria-hidden /> Paylaşım seçenekleri, içeriği kontrol ettiğini onayladığında açılır.
              </p>
            )}
          </div>
        )}

        {!blocked && preview && view === 'story' && (
          <div className="conversation-share-layout grid min-w-0 gap-3 lg:grid-cols-[minmax(0,1fr)_minmax(0,300px)] lg:items-start lg:gap-6">
            <div className="conversation-share-preview order-1 flex min-w-0 flex-col items-center gap-2 lg:order-none lg:col-start-2 lg:row-start-1 lg:sticky lg:top-0">
              <ExpandableStoryPreview
                src={images?.urls[page]}
                alt={`${themeLabel} temasında soru ve cevap hikâyesi önizlemesi${total > 1 ? `, ${page + 1} / ${total}` : ''}`}
                className="conversation-story-preview"
                linkUrl={preview.profileUrl}
                linkTop={77.3}
              >
                {!images && !renderError && (
                  <div className="absolute inset-0 flex items-center justify-center" role="status">
                    <Loader2 className="size-6 animate-spin" aria-hidden />
                    <span className="sr-only">Hikâye görseli hazırlanıyor</span>
                  </div>
                )}
                {renderError && <p role="alert" className="absolute inset-0 flex items-center justify-center p-4 text-center text-sm text-destructive">{renderError}</p>}
              </ExpandableStoryPreview>
              <p className="text-xs text-muted-foreground">Büyütmek için önizlemeye dokun. Profil adresine dokununca profil sayfası açılır.</p>
              {total > 1 && (
                <div className="flex items-center gap-2">
                  <Button type="button" variant="outline" size="icon" aria-label="Önceki görsel" disabled={page === 0} onClick={() => setPage((value) => Math.max(0, value - 1))}>
                    <ChevronLeft />
                  </Button>
                  <span className="min-w-14 text-center text-sm font-semibold" aria-live="polite">{page + 1} / {total}</span>
                  <Button type="button" variant="outline" size="icon" aria-label="Sonraki görsel" disabled={page >= total - 1} onClick={() => setPage((value) => Math.min(total - 1, value + 1))}>
                    <ChevronRight />
                  </Button>
                </div>
              )}
              {total > 1 && (
                <p className="text-center text-xs text-muted-foreground">
                  Bu içerik daha rahat okunabilmesi için {total} hikâyeye ayrıldı.
                </p>
              )}
            </div>

            <div className="conversation-share-options order-2 min-w-0 space-y-3 lg:order-none lg:col-start-1 lg:row-start-1">
              {changed && (
                <p role="status" className="rounded-2xl bg-amber-500/10 px-4 py-3 text-sm">
                  Konuşmanın içeriği değişti. Paylaşmadan önce güncel içeriği kontrol et.
                </p>
              )}

              <details
                className="group rounded-2xl bg-secondary/60 text-sm"
                open={reviewOpen}
              >
                <summary
                  className="flex min-h-11 cursor-pointer list-none items-center justify-between gap-2 px-3 py-2 font-semibold [&::-webkit-details-marker]:hidden"
                  onClick={(event) => {
                    event.preventDefault()
                    setReviewOpen((value) => !value)
                  }}
                >
                  Paylaşılacak soru ve cevap
                  <ChevronRight className="size-4 shrink-0 transition-transform group-open:rotate-90" aria-hidden />
                </summary>
                <div className="space-y-2 px-3 pb-3" aria-label="Paylaşılacak içerik">
                  <div className="min-w-0">
                    <p className="text-xs font-semibold text-muted-foreground">Anonim sordu</p>
                    <p className="mt-1 whitespace-pre-wrap break-words font-medium">{preview.question}</p>
                  </div>
                  <div className="min-w-0 border-l-2 border-brand pl-3">
                    <p className="break-all text-xs font-semibold text-muted-foreground">@{preview.username} cevapladı</p>
                    <p className="mt-1 whitespace-pre-wrap break-words">{preview.answer}</p>
                  </div>
                </div>
              </details>
              <p className="text-xs text-muted-foreground">
                Paylaşılan metinlerde kişisel veya hassas bilgi bulunmadığından emin ol.
              </p>

              <ThemeSelector theme={theme} onChange={chooseTheme} />

              <label className="flex min-h-11 cursor-pointer items-start gap-3 rounded-2xl border border-border px-4 py-3 text-sm">
                <input
                  type="checkbox"
                  className="mt-0.5 size-5 shrink-0 accent-[var(--brand)]"
                  checked={reviewed}
                  onChange={(event) => {
                    setReviewed(event.target.checked)
                    reviewedVersion.current = event.target.checked ? preview.contentVersion : null
                    if (event.target.checked) setChanged(false)
                  }}
                />
                <span>Paylaşılacak soruyu ve cevabı kontrol ettim.</span>
              </label>

              <div className="grid grid-cols-2 gap-2">
                <Button type="button" variant="brand" className="col-span-2" disabled={!reviewed || !images || busy || changed} aria-busy={busy} onClick={shareImages}>
                  {busy ? <Loader2 className="animate-spin" /> : <InstagramIcon className="size-[18px]" />}
                  {busy ? 'Paylaşım hazırlanıyor' : 'Instagram Hikâyemde Paylaş'}
                </Button>
                <Button type="button" variant="outline" className="col-span-2" disabled={!reviewed || !images || busy} onClick={download}>
                  <Download /> {total > 1 ? 'Görselleri indir' : 'Görseli indir'}
                </Button>
              </div>
              {!reviewed && (
                <p className="flex items-center justify-center gap-1.5 text-center text-xs text-muted-foreground">
                  <Share2 className="size-3.5" aria-hidden /> Paylaşım seçenekleri, içeriği kontrol ettiğini onayladığında açılır.
                </p>
              )}
            </div>
          </div>
        )}
      </DialogContent>
    </Dialog>
  )
}
