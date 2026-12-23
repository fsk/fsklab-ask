import { useEffect, useMemo, useRef, useState } from 'react'
import { Check, Copy, Download, ExternalLink, Link as LinkIcon, Loader2, Share2 } from 'lucide-react'
import { toast } from 'sonner'
import { api } from '@/lib/api'
import type { ConversationView } from '@/lib/types'
import { cn, copyText, displayHost } from '@/lib/utils'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { isShareCancellation } from './socialSharing'
import { ConversationShareCard } from './ConversationShareCard'
import { conversationCardXShareUrl, conversationCardShareUrl } from './conversationCardOptions'
import { readProfileCardPreference, writeProfileCardPreference, type ProfileCardTheme } from './profileCardOptions'
import {
  FORMATS,
  THEMES,
  canvasToBlob,
  renderShareCards,
  type CardMessage,
  type ShareFormat,
  type ShareTheme,
  type ShareType,
} from './shareCards'

function previewLinkTop(format: ShareFormat) {
  if (format === 'INSTAGRAM_STORY' || format === 'WHATSAPP_STATUS') return 87.5
  if (format === 'X') return 90.5
  return 90.5
}

export interface ShareTarget {
  username: string
  displayName: string
  profileUrl: string
  invitationText?: string
  conversation?: ConversationView
  initialType?: ShareType
}

const TYPE_LABELS: Record<ShareType, string> = {
  PROFILE_INVITATION: 'Profil daveti',
  QUESTION: 'Anonim soru',
  QUESTION_ANSWER: 'Soru ve cevap',
  SELECTED_MESSAGES: 'Seçili mesajlar',
  CONVERSATION: 'Tüm konuşma',
}

function canShareFiles(files: File[]) {
  try {
    return typeof navigator.share === 'function' && typeof navigator.canShare === 'function' && navigator.canShare({ files })
  } catch {
    return false
  }
}

export function ShareDialog({
  open,
  onOpenChange,
  target,
}: {
  open: boolean
  onOpenChange: (open: boolean) => void
  target: ShareTarget
}) {
  const conversation = target.conversation
  const approved = useMemo(
    () => (conversation?.messages ?? []).filter((message) => message.moderationStatus === 'APPROVED'),
    [conversation],
  )
  const availableTypes: ShareType[] = conversation
    ? [
        'QUESTION',
        ...(approved.some((m) => m.senderType === 'OWNER') ? (['QUESTION_ANSWER'] as ShareType[]) : []),
        ...(approved.length > 1 ? (['SELECTED_MESSAGES'] as ShareType[]) : []),
        'CONVERSATION',
      ]
    : ['PROFILE_INVITATION']

  const [type, setType] = useState<ShareType>(target.initialType ?? availableTypes[0])
  const [format, setFormat] = useState<ShareFormat>('INSTAGRAM_STORY')
  const [theme, setTheme] = useState<ShareTheme>('MINIMAL_LIGHT')
  const [selected, setSelected] = useState<Set<string>>(() => new Set(approved.map((m) => m.id)))
  const [previews, setPreviews] = useState<string[]>([])
  const [blobs, setBlobs] = useState<Blob[]>([])
  const [rendering, setRendering] = useState(false)
  const [active, setActive] = useState(0)
  const [sharing, setSharing] = useState(false)
  const sharingRef = useRef(false)

  useEffect(() => {
    if (open) {
      setType(target.initialType && availableTypes.includes(target.initialType) ? target.initialType : availableTypes[0])
      setSelected(new Set(approved.map((m) => m.id)))
      setActive(0)
      setLegacyFormats(false)
      setCardTheme(readProfileCardPreference(target.username).theme)
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [open, conversation?.id])

  const messages: CardMessage[] = useMemo(() => {
    const toCard = (message: (typeof approved)[number]): CardMessage => ({
      id: message.id,
      author: message.authorLabel,
      text: message.content,
      owner: message.senderType === 'OWNER',
    })
    if (!conversation) return []
    const firstQuestion = approved.find((m) => m.senderType === 'ANONYMOUS')
    const firstAnswer = approved.find((m) => m.senderType === 'OWNER')
    switch (type) {
      case 'QUESTION':
        return firstQuestion ? [toCard(firstQuestion)] : []
      case 'QUESTION_ANSWER':
        return [firstQuestion, firstAnswer].filter(Boolean).map((m) => toCard(m!))
      case 'SELECTED_MESSAGES':
        return approved.filter((m) => selected.has(m.id)).map(toCard)
      case 'CONVERSATION':
        return approved.map(toCard)
      default:
        return []
    }
  }, [approved, conversation, selected, type])

  useEffect(() => {
    if (!open) return
    let cancelled = false
    const urls: string[] = []
    setRendering(true)
    renderShareCards({
      username: target.username,
      displayName: target.displayName,
      profileUrl: target.profileUrl,
      type,
      invitationText: target.invitationText,
      messages,
      format,
      theme,
    })
      .then(async (canvases) => {
        const generated = await Promise.all(canvases.map(canvasToBlob))
        if (cancelled) return
        generated.forEach((blob) => urls.push(URL.createObjectURL(blob)))
        setBlobs(generated)
        setPreviews(urls)
        setActive(0)
      })
      .catch(() => {
        if (!cancelled) toast.error('Paylaşım görseli oluşturulamadı.')
      })
      .finally(() => {
        if (!cancelled) setRendering(false)
      })
    return () => {
      cancelled = true
      urls.forEach((url) => URL.revokeObjectURL(url))
    }
  }, [open, type, format, theme, messages, target.username, target.displayName, target.profileUrl, target.invitationText])

  const publishedConversationShare = Boolean(conversation)
    && type !== 'PROFILE_INVITATION'
    && conversation?.status === 'PUBLISHED'
  const publicUrl = publishedConversationShare && conversation
    ? conversation.publicUrl
    : target.profileUrl

  const conversationShare = Boolean(conversation) && type !== 'PROFILE_INVITATION'
  const [cardTheme, setCardTheme] = useState<ProfileCardTheme>(() => readProfileCardPreference(target.username).theme)
  const [legacyFormats, setLegacyFormats] = useState(false)
  const conversationCard = publishedConversationShare && !legacyFormats
  const cardUrl = publishedConversationShare ? conversationCardShareUrl(publicUrl, cardTheme) : publicUrl
  const shareText = conversationShare
    ? `${target.displayName} profilindeki anonim konuşmaya göz at: ${publicUrl}`
    : `${target.displayName} profiline anonim mesaj gönder: ${target.profileUrl}`
  const sharedConversationId = publishedConversationShare && conversation ? conversation.id : null

  function record(channel: string) {
    api
      .post('/api/analytics/shares', {
        username: target.username,
        conversationId: sharedConversationId,
        shareType: type,
        format,
        theme,
        channel,
      })
      .catch(() => undefined)
  }

  function fileName(index: number) {
    const suffix = blobs.length > 1 ? `-${index + 1}` : ''
    return `ask-${target.username}-${type.toLowerCase().replace(/_/g, '-')}${suffix}.png`
  }

  function download(index?: number) {
    const indexes = index === undefined ? blobs.map((_, i) => i) : [index]
    indexes.forEach((i) => {
      const url = URL.createObjectURL(blobs[i])
      const link = document.createElement('a')
      link.href = url
      link.download = fileName(i)
      document.body.appendChild(link)
      link.click()
      link.remove()
      setTimeout(() => URL.revokeObjectURL(url), 2000)
    })
    record('DOWNLOAD')
    toast.success(indexes.length > 1 ? `${indexes.length} görsel indirildi.` : 'Görsel indirildi.')
  }

  function shareFiles() {
    if (sharingRef.current || blobs.length === 0) return
    const files = blobs.map((blob, index) => new File([blob], fileName(index), { type: 'image/png' }))
    if (!canShareFiles(files)) {
      toast.message(blobs.length > 1
        ? 'Bu tarayıcı görsel paylaşımını desteklemiyor. “PNG indir” ile görselleri kaydedip uygulamada paylaşabilirsin.'
        : 'Bu tarayıcı görsel paylaşımını desteklemiyor. “PNG indir” ile görseli kaydedip uygulamada paylaşabilirsin.')
      return
    }
    sharingRef.current = true
    setSharing(true)
    void navigator.share({ files, title: 'ask', text: shareText })
      .then(() => {
        record('WEB_SHARE')
      })
      .catch((error: unknown) => {
        if (isShareCancellation(error)) return
        toast.error('Paylaşım tamamlanamadı. “PNG indir” ile görseli kaydedip uygulamada paylaşabilirsin.')
      })
      .finally(() => {
        sharingRef.current = false
        setSharing(false)
      })
  }

  async function copy(value: string, channel: string, success: string) {
    try {
      await copyText(value)
      record(channel)
      toast.success(success)
    } catch {
      toast.error('Kopyalanamadı. Metni elle seçip kopyalayabilirsin.')
    }
  }

  const formatInfo = FORMATS.find((item) => item.value === format)!
  const instagramLike = format === 'INSTAGRAM_STORY' || format === 'INSTAGRAM_POST' || format === 'THREADS' || format === 'WHATSAPP_STATUS'
  const noSelectedMessages = type === 'SELECTED_MESSAGES' && messages.length === 0
  const shareDisabled = rendering || blobs.length === 0 || noSelectedMessages
  const downloadDisabled = rendering || blobs.length === 0
  const shareTextWithoutUrl = shareText.replace(publicUrl, '').trim()
  const xShareUrl = publishedConversationShare
    ? conversationCardXShareUrl(cardUrl, Boolean(conversation?.answered))
    : `https://twitter.com/intent/tweet?text=${encodeURIComponent(shareTextWithoutUrl)}&url=${encodeURIComponent(publicUrl)}`

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="sm:max-w-3xl">
        <DialogHeader>
          <DialogTitle>Paylaş</DialogTitle>
          <DialogDescription>
            Paylaşım kartını oluştur, indir veya desteklenen uygulamalarda paylaş.
          </DialogDescription>
        </DialogHeader>

        {conversationCard && conversation && (
          <div className="min-w-0 space-y-3">
            <ConversationShareCard
              conversationId={conversation.id}
              username={target.username}
              theme={cardTheme}
              onThemeChange={(next: ProfileCardTheme) => {
                setCardTheme(next)
                writeProfileCardPreference(target.username, next, readProfileCardPreference(target.username).title)
              }}
            />
            <div className="grid grid-cols-2 gap-2">
              <Button variant="brand" className="col-span-2" asChild onClick={() => record('X_INTENT')}>
                <a href={xShareUrl} target="_blank" rel="noopener noreferrer" aria-label="X'te paylaş">
                  <span className="font-bold" aria-hidden>𝕏</span> X'te paylaş
                </a>
              </Button>
              <Button variant="outline" onClick={() => copy(cardUrl, 'COPY_LINK', 'Bağlantı kopyalandı.')}>
                <LinkIcon /> Bağlantıyı kopyala
              </Button>
              <Button variant="outline" onClick={() => setLegacyFormats(true)}>
                Diğer paylaşım biçimleri
              </Button>
            </div>
          </div>
        )}

        {!conversationCard && availableTypes.length > 1 && (
          <div className="scrollbar-none -mx-1 flex gap-2 overflow-x-auto px-1" role="radiogroup" aria-label="Paylaşım içeriği">
            {availableTypes.map((item) => (
              <button
                key={item}
                type="button"
                role="radio"
                aria-checked={type === item}
                onClick={() => setType(item)}
                className={cn(
                  'shrink-0 rounded-full border px-4 py-2 text-sm font-semibold transition-colors',
                  type === item ? 'border-primary bg-primary text-primary-foreground' : 'border-border bg-card hover:bg-secondary',
                )}
              >
                {TYPE_LABELS[item]}
              </button>
            ))}
          </div>
        )}

        {!conversationCard && type === 'SELECTED_MESSAGES' && (
          <fieldset className="max-h-48 space-y-1.5 overflow-y-auto rounded-2xl border border-border p-3">
            <legend className="px-1 text-sm font-semibold">Paylaşılacak mesajlar</legend>
            {approved.map((message) => (
              <label key={message.id} className="flex cursor-pointer items-start gap-3 rounded-xl p-2 hover:bg-secondary">
                <input
                  type="checkbox"
                  className="mt-1 size-4 accent-[var(--brand)]"
                  checked={selected.has(message.id)}
                  onChange={(event) => {
                    setSelected((previous) => {
                      const next = new Set(previous)
                      if (event.target.checked) next.add(message.id)
                      else next.delete(message.id)
                      return next
                    })
                  }}
                />
                <span className="min-w-0 text-sm">
                  <span className="font-semibold">{message.authorLabel}: </span>
                  <span className="line-clamp-2">{message.content}</span>
                </span>
              </label>
            ))}
          </fieldset>
        )}

        {!conversationCard && (
        <>
        {legacyFormats && publishedConversationShare && (
          <Button variant="ghost" className="w-fit" onClick={() => setLegacyFormats(false)}>Paylaşım kartına dön</Button>
        )}
        <div className="grid gap-5 md:grid-cols-[minmax(0,1fr)_minmax(0,1.1fr)]">
          <div className="space-y-4">
            <div>
              <p className="mb-2 text-sm font-semibold">Biçim</p>
              <div className="grid grid-cols-2 gap-2" role="radiogroup" aria-label="Biçim">
                {FORMATS.map((item) => (
                  <button
                    key={item.value}
                    type="button"
                    role="radio"
                    aria-checked={format === item.value}
                    onClick={() => setFormat(item.value)}
                    className={cn(
                      'rounded-2xl border px-3 py-2.5 text-left transition-colors',
                      format === item.value ? 'border-brand bg-accent' : 'border-border bg-card hover:bg-secondary',
                      item.value === 'X' && 'col-span-2',
                    )}
                  >
                    <span className="block text-sm font-semibold">{item.label}</span>
                    <span className="block text-xs text-muted-foreground">{item.hint}</span>
                  </button>
                ))}
              </div>
            </div>
            <div>
              <p className="mb-2 text-sm font-semibold">Tema</p>
              <div className="flex flex-wrap gap-2" role="radiogroup" aria-label="Tema">
                {THEMES.map((item) => (
                  <button
                    key={item.value}
                    type="button"
                    role="radio"
                    aria-checked={theme === item.value}
                    onClick={() => setTheme(item.value)}
                    className={cn(
                      'inline-flex items-center gap-2 rounded-full border px-3 py-2 text-xs font-semibold transition-colors',
                      theme === item.value ? 'border-foreground' : 'border-border hover:bg-secondary',
                    )}
                  >
                    <span className="size-4 rounded-full border border-black/10" style={{ background: item.swatch }} aria-hidden />
                    {item.label}
                    {theme === item.value && <Check className="size-3.5" />}
                  </button>
                ))}
              </div>
            </div>
          </div>

          <div className="flex flex-col items-center gap-3">
            <div
              className="relative flex w-full items-center justify-center overflow-hidden rounded-3xl border border-border bg-secondary/60 p-3"
              style={{ minHeight: 260 }}
            >
              {rendering && (
                <div className="absolute inset-0 z-10 flex items-center justify-center bg-background/40">
                  <Loader2 className="size-6 animate-spin" aria-label="Görsel hazırlanıyor" />
                </div>
              )}
              {previews[active] ? (
                <div className="relative w-fit max-w-full">
                  <img
                    src={previews[active]}
                    alt={`Paylaşım kartı önizlemesi, ${formatInfo.label}, ${active + 1}. kart`}
                    className="max-h-[52dvh] w-auto max-w-full rounded-2xl shadow-lg"
                    style={{ aspectRatio: `${formatInfo.width} / ${formatInfo.height}` }}
                  />
                  <a
                    href={target.profileUrl}
                    target="_blank"
                    rel="noopener noreferrer"
                    aria-label={`${displayHost(target.profileUrl)} adresini aç`}
                    title={target.profileUrl}
                    className="absolute left-[4%] z-10 h-[5%] w-[55%] rounded-lg focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring"
                    style={{ top: `${previewLinkTop(format)}%` }}
                  >
                    <span className="sr-only">{displayHost(target.profileUrl)}</span>
                  </a>
                </div>
              ) : (
                <p className="text-sm text-muted-foreground">Önizleme hazırlanıyor…</p>
              )}
            </div>
            {previews[active] && (
              <a
                href={target.profileUrl}
                target="_blank"
                rel="noopener noreferrer"
                className="inline-flex min-h-9 max-w-full items-center gap-1.5 break-all text-center text-sm font-semibold text-brand underline-offset-4 hover:underline"
              >
                <ExternalLink className="size-3.5 shrink-0" aria-hidden />
                {displayHost(target.profileUrl)}
              </a>
            )}
            {previews.length > 1 && (
              <div className="flex items-center gap-2" aria-label="Kartlar">
                <Button variant="outline" size="sm" disabled={active === 0} onClick={() => setActive((value) => value - 1)}>Önceki</Button>
                <span className="text-sm text-muted-foreground">{active + 1} / {previews.length}</span>
                <Button variant="outline" size="sm" disabled={active === previews.length - 1} onClick={() => setActive((value) => value + 1)}>Sonraki</Button>
              </div>
            )}
            {previews.length > 1 && (
              <p className="text-center text-xs text-muted-foreground">
                Konuşma uzun olduğu için {previews.length} karta bölündü.
              </p>
            )}
          </div>
        </div>

        <div className="grid grid-cols-2 gap-2 sm:grid-cols-3">
          <Button variant="brand" onClick={shareFiles} disabled={shareDisabled || sharing} aria-busy={sharing}>
            {sharing ? <Loader2 className="animate-spin" /> : <Share2 />} {sharing ? 'Paylaşım hazırlanıyor' : 'Paylaş'}
          </Button>
          <Button variant="outline" onClick={() => download()} disabled={downloadDisabled}>
            <Download /> PNG indir
          </Button>
          <Button variant="outline" onClick={() => copy(cardUrl, 'COPY_LINK', 'Bağlantı kopyalandı.')}>
            <LinkIcon /> Bağlantıyı kopyala
          </Button>
          <Button variant="outline" onClick={() => copy(shareText, 'COPY_TEXT', 'Paylaşım metni kopyalandı.')}>
            <Copy /> Metni kopyala
          </Button>
          <Button variant="outline" asChild onClick={() => record('X_INTENT')}>
            <a
              href={xShareUrl}
              target="_blank"
              rel="noopener noreferrer"
            >
              <span className="font-bold" aria-hidden>𝕏</span> X'te paylaş
            </a>
          </Button>
        </div>

        {instagramLike && (
          <div className="rounded-2xl bg-secondary/70 p-4 text-sm leading-relaxed text-muted-foreground">
            {format === 'THREADS' ? (
              <p><strong className="text-foreground">Threads:</strong> PNG dosyasını indir, Threads uygulamasında yeni gönderi oluşturup görseli ekle. Bağlantıyı açıklamaya yapıştırabilirsin: {displayHost(publicUrl)}</p>
            ) : format === 'WHATSAPP_STATUS' ? (
              <p><strong className="text-foreground">WhatsApp Durum:</strong> Görseli indir ve WhatsApp'ta durum olarak paylaş. Destekleyen cihazlarda “Paylaş” düğmesi görseli doğrudan WhatsApp'a gönderebilir.</p>
            ) : (
              <p><strong className="text-foreground">Instagram:</strong> Desteklenen cihazlarda “Paylaş” düğmesi görseli işletim sisteminin paylaşım menüsüne gönderir. Menüde Instagram’ı seçip görseli {format === 'INSTAGRAM_STORY' ? 'hikâyene' : 'gönderine'} ekleyebilirsin. Paylaşım menüsü açılmazsa “PNG indir” ile dosyayı kaydet. Profil bağlantısını hikâyene bağlantı çıkartması olarak ekleyebilirsin.</p>
            )}
          </div>
        )}
        </>
        )}
      </DialogContent>
    </Dialog>
  )
}
