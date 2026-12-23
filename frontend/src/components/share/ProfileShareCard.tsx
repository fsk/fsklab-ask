import { useEffect, useRef, useState, type KeyboardEvent, type MouseEvent } from 'react'
import { Check, Download, Link as LinkIcon, Loader2, Share2 } from 'lucide-react'
import { toast } from 'sonner'
import { Button } from '@/components/ui/button'
import { cn, copyText } from '@/lib/utils'
import { InstagramIcon, ThreadsIcon, WhatsAppIcon, XIcon } from './BrandIcons'
import {
  PROFILE_CARD_THEMES,
  PROFILE_CARD_TITLES,
  PROFILE_CARD_X_TEXT,
  profileCardFileName,
  profileCardImagePath,
  profileCardShareUrl,
  profileCardXShareUrl,
  readProfileCardPreference,
  writeProfileCardPreference,
  type ProfileCardTheme,
  type ProfileCardTitle,
} from './profileCardOptions'
import { shareNatively, supportsNativeShare, threadsShareUrl, whatsappShareUrl } from './socialSharing'
import type { SharingProfile } from './ProfileSharing'

const previewCache = new Map<string, Blob>()

function moveRadioFocus(event: KeyboardEvent<HTMLElement>) {
  const keys = ['ArrowRight', 'ArrowDown', 'ArrowLeft', 'ArrowUp', 'Home', 'End']
  if (!keys.includes(event.key)) return
  const group = event.currentTarget.closest('[role="radiogroup"]')
  if (!group) return
  const radios = [...group.querySelectorAll<HTMLButtonElement>('[role="radio"]')]
  const index = radios.indexOf(event.currentTarget as HTMLButtonElement)
  if (index < 0 || radios.length === 0) return
  event.preventDefault()
  let next = index
  if (event.key === 'ArrowRight' || event.key === 'ArrowDown') next = (index + 1) % radios.length
  if (event.key === 'ArrowLeft' || event.key === 'ArrowUp') next = (index - 1 + radios.length) % radios.length
  if (event.key === 'Home') next = 0
  if (event.key === 'End') next = radios.length - 1
  radios[next].focus()
  radios[next].click()
}

function ThemeSwatch({ theme }: { theme: ProfileCardTheme }) {
  if (theme === 'aurora') {
    return (
      <span aria-hidden className="relative block aspect-[1200/630] w-full overflow-hidden rounded-lg bg-[linear-gradient(135deg,#0b1433_0%,#24164f_50%,#3a1d68_100%)]">
        <span className="absolute -right-2 -top-3 size-10 rounded-full bg-violet-400/50 blur-md" />
        <span className="absolute bottom-1 left-1 h-2 w-8 rounded-full bg-white/80" />
        <span className="absolute right-1.5 top-2 size-5 rounded-full bg-white/25" />
      </span>
    )
  }
  if (theme === 'minimal') {
    return (
      <span aria-hidden className="relative block aspect-[1200/630] w-full overflow-hidden rounded-lg bg-[#f6f1e8]">
        <span className="absolute inset-y-0 left-0 w-1 bg-brand" />
        <span className="absolute right-0 inset-y-0 w-[32%] bg-[#efe6d8]" />
        <span className="absolute bottom-1.5 left-2 h-2 w-8 rounded-full bg-[#1e1a17]" />
        <span className="absolute right-1.5 top-2 size-4 rounded-full bg-[#1e1a17]" />
      </span>
    )
  }
  return (
    <span aria-hidden className="relative block aspect-[1200/630] w-full overflow-hidden rounded-lg bg-[#0b0b0e]">
      <span className="absolute -right-1 -top-2 size-10 rounded-full bg-violet-500/45 blur-md" />
      <span className="absolute left-2 top-2 size-2 rounded-sm bg-brand" />
      <span className="absolute bottom-1.5 left-2 h-2 w-9 rounded-full bg-white/85" />
    </span>
  )
}

export function ProfileShareCard({ profile, onInstagram, onMoreFormats }: {
  profile: SharingProfile
  onInstagram: () => void
  onMoreFormats?: () => void
}) {
  const initial = useRef(readProfileCardPreference(profile.username))
  const [theme, setTheme] = useState<ProfileCardTheme>(initial.current.theme)
  const [title, setTitle] = useState<ProfileCardTitle>(initial.current.title)
  const [preview, setPreview] = useState<string | null>(null)
  const [blob, setBlob] = useState<Blob | null>(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const [copied, setCopied] = useState(false)
  const [copyFailed, setCopyFailed] = useState(false)
  const [busy, setBusy] = useState<'download' | 'share' | null>(null)
  const [attempt, setAttempt] = useState(0)
  const [nativeSupported] = useState(() => supportsNativeShare())
  const actionRef = useRef(false)
  const shareUrl = profileCardShareUrl(profile.profileUrl, theme, title)
  const imagePath = profileCardImagePath(profile.username, theme, title, profile.avatarUrl)
  const selectedTitle = PROFILE_CARD_TITLES.find((item) => item.id === title) ?? PROFILE_CARD_TITLES[0]

  useEffect(() => {
    let disposed = false
    let objectUrl: string | null = null
    setLoading(true)
    setError(null)
    const load = async () => {
      try {
        let next = previewCache.get(imagePath)
        if (!next) {
          const response = await fetch(imagePath, { credentials: 'same-origin', headers: { Accept: 'image/png' } })
          const type = response.headers.get('content-type') ?? ''
          if (!response.ok || !type.startsWith('image/png')) {
            throw new Error('preview')
          }
          next = await response.blob()
        if (previewCache.size >= 12) {
          previewCache.clear()
        }
          previewCache.set(imagePath, next)
        }
        if (disposed) return
        objectUrl = URL.createObjectURL(next)
        setBlob(next)
        setPreview(objectUrl)
      } catch {
        if (!disposed) setError('Paylaşım kartı oluşturulamadı. Tekrar deneyebilirsin.')
      } finally {
        if (!disposed) setLoading(false)
      }
    }
    void load()
    return () => {
      disposed = true
      if (objectUrl) URL.revokeObjectURL(objectUrl)
    }
  }, [imagePath, attempt])

  useEffect(() => {
    if (!copied) return
    const timer = window.setTimeout(() => setCopied(false), 2000)
    return () => window.clearTimeout(timer)
  }, [copied])

  function choose(nextTheme: ProfileCardTheme, nextTitle: ProfileCardTitle) {
    setTheme(nextTheme)
    setTitle(nextTitle)
    writeProfileCardPreference(profile.username, nextTheme, nextTitle)
  }

  function guardExternal(event: MouseEvent<HTMLAnchorElement>) {
    if (actionRef.current) {
      event.preventDefault()
      return
    }
    actionRef.current = true
    window.setTimeout(() => {
      actionRef.current = false
    }, 800)
  }

  async function copy() {
    if (actionRef.current) return
    actionRef.current = true
    try {
      await copyText(shareUrl)
      setCopied(true)
      setCopyFailed(false)
      toast.success('Bağlantı kopyalandı.')
    } catch {
      setCopyFailed(true)
      toast.error('Bağlantı kopyalanamadı. Bağlantıyı seçip elle kopyalayabilirsin.')
    } finally {
      actionRef.current = false
    }
  }

  function download() {
    if (!blob || actionRef.current || loading) return
    actionRef.current = true
    setBusy('download')
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = profileCardFileName(profile.username, theme)
    document.body.appendChild(link)
    link.click()
    link.remove()
    window.setTimeout(() => {
      URL.revokeObjectURL(url)
      actionRef.current = false
      setBusy(null)
    }, 600)
    toast.success('Görsel indirildi.')
  }

  async function systemShare() {
    if (actionRef.current) return
    actionRef.current = true
    setBusy('share')
    const file = blob ? new File([blob], profileCardFileName(profile.username, theme), { type: 'image/png' }) : null
    let files: File[] | undefined
    try {
      if (file && typeof navigator.canShare === 'function' && navigator.canShare({ files: [file] })) {
        files = [file]
      }
    } catch {
      files = undefined
    }
    const result = await shareNatively({
      title: 'ask',
      text: PROFILE_CARD_X_TEXT,
      url: shareUrl,
      ...(files ? { files } : {}),
    })
    actionRef.current = false
    setBusy(null)
    if (result === 'unsupported') {
      await copy()
    } else if (result === 'failed') {
      toast.error('Paylaşım menüsü açılamadı. Bağlantıyı kopyalayarak paylaşabilirsin.')
    }
  }

  const linkClass = 'inline-flex min-h-11 min-w-0 items-center justify-center gap-2 whitespace-nowrap rounded-full border border-border bg-card px-3 text-sm font-semibold transition-colors hover:bg-secondary focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring'

  return (
    <div className="min-w-0 space-y-4">
      <div className="relative aspect-[1200/630] w-full overflow-hidden rounded-2xl bg-secondary">
        {preview && (
          <img
            src={preview}
            alt={`@${profile.username} için ${selectedTitle.text} paylaşım kartı`}
            className={cn('size-full object-cover transition-opacity', loading && 'opacity-60')}
            width={1200}
            height={630}
          />
        )}
        {loading && (
          <div className="absolute inset-0 flex items-center justify-center bg-background/40" role="status">
            <span className="inline-flex items-center gap-2 rounded-full bg-card/90 px-3 py-2 text-sm font-semibold shadow-sm">
              <Loader2 className="size-4 animate-spin" aria-hidden />
              Kart hazırlanıyor
            </span>
          </div>
        )}
        {error && !loading && (
          <div className="absolute inset-0 flex flex-col items-center justify-center gap-3 p-4 text-center" role="alert">
            <p className="text-sm text-muted-foreground">{error}</p>
            <Button type="button" variant="outline" size="sm" onClick={() => setAttempt((value) => value + 1)}>Tekrar dene</Button>
          </div>
        )}
      </div>

      <fieldset className="min-w-0">
        <legend className="mb-2 text-sm font-semibold">Tema</legend>
        <div className="grid grid-cols-3 gap-2" role="radiogroup" aria-label="Kart teması">
          {PROFILE_CARD_THEMES.map((item) => {
            const selected = theme === item.id
            return (
              <button
                key={item.id}
                type="button"
                role="radio"
                aria-checked={selected}
                tabIndex={selected ? 0 : -1}
                onKeyDown={moveRadioFocus}
                onClick={() => choose(item.id, title)}
                className={cn(
                  'min-w-0 rounded-2xl p-1.5 text-xs font-semibold transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring',
                  selected ? 'bg-secondary ring-2 ring-brand' : 'hover:bg-secondary/60',
                )}
              >
                <ThemeSwatch theme={item.id} />
                <span className="mt-1.5 flex items-center justify-center gap-1">
                  {selected && <Check className="size-3.5 text-brand" aria-hidden />}
                  {item.label}
                </span>
              </button>
            )
          })}
        </div>
      </fieldset>

      <fieldset className="min-w-0">
        <legend className="mb-2 text-sm font-semibold">Başlık</legend>
        <div className="flex flex-wrap gap-2" role="radiogroup" aria-label="Kart başlığı">
          {PROFILE_CARD_TITLES.map((item) => {
            const selected = title === item.id
            return (
              <button
                key={item.id}
                type="button"
                role="radio"
                aria-checked={selected}
                tabIndex={selected ? 0 : -1}
                onKeyDown={moveRadioFocus}
                onClick={() => choose(theme, item.id)}
                className={cn(
                  'min-h-10 max-w-full rounded-full border px-3 py-1.5 text-left text-sm transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring',
                  selected ? 'border-primary bg-primary text-primary-foreground' : 'border-border bg-card hover:bg-secondary',
                )}
              >
                {item.text}
              </button>
            )
          })}
        </div>
      </fieldset>

      <div className="grid grid-cols-2 gap-2">
        <a
          href={profileCardXShareUrl(shareUrl)}
          target="_blank"
          rel="noopener noreferrer"
          aria-label="X'te paylaş"
          onClick={guardExternal}
          className={cn(linkClass, 'col-span-2 border-transparent bg-foreground text-background hover:bg-foreground/90')}
        >
          <XIcon className="size-4 shrink-0" />
          X'te paylaş
        </a>
        <Button type="button" variant="outline" onClick={download} disabled={!blob || loading || busy !== null} aria-busy={busy === 'download'}>
          {busy === 'download' ? <Loader2 className="animate-spin" /> : <Download />}
          Görseli indir
        </Button>
        <Button type="button" variant="outline" onClick={() => void copy()} disabled={busy !== null}>
          {copied ? <Check /> : <LinkIcon />}
          {copied ? 'Kopyalandı' : 'Bağlantıyı kopyala'}
        </Button>
        {nativeSupported && (
          <Button type="button" variant="outline" className="col-span-2" onClick={() => void systemShare()} disabled={busy !== null}>
            {busy === 'share' ? <Loader2 className="animate-spin" /> : <Share2 />}
            Paylaş
          </Button>
        )}
        <button type="button" onClick={onInstagram} className={cn(linkClass, 'col-span-2')}>
          <InstagramIcon className="size-[18px] shrink-0" /> Instagram Hikâyesi
        </button>
        <a href={threadsShareUrl(shareUrl)} target="_blank" rel="noopener noreferrer" aria-label="Threads'te paylaş" className={linkClass} onClick={guardExternal}>
          <ThreadsIcon className="size-[18px] shrink-0" /> Threads'te paylaş
        </a>
        <a href={whatsappShareUrl(shareUrl)} target="_blank" rel="noopener noreferrer" aria-label="WhatsApp'ta paylaş" className={linkClass} onClick={guardExternal}>
          <WhatsAppIcon className="size-[18px] shrink-0" /> WhatsApp'ta paylaş
        </a>
        {onMoreFormats && (
          <button type="button" onClick={onMoreFormats} className={cn(linkClass, 'col-span-2')}>
            Diğer paylaşım biçimleri
          </button>
        )}
      </div>
      {copyFailed && (
        <input
          readOnly
          value={shareUrl}
          aria-label="Elle kopyalanacak profil bağlantısı"
          onFocus={(event) => event.currentTarget.select()}
          className="w-full rounded-xl border border-border bg-background px-3 py-2 text-sm"
        />
      )}
    </div>
  )
}
