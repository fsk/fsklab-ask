import { useEffect, useRef, useState, type KeyboardEvent, type MouseEvent } from 'react'
import { ArrowLeft, Check, ChevronDown, Download, Link as LinkIcon, Loader2, Share2 } from 'lucide-react'
import { InstagramIcon, ThreadsIcon, WhatsAppIcon, XIcon } from './BrandIcons'
import { toast } from 'sonner'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { Input, Label } from '@/components/ui/form'
import { ExpandableStoryPreview } from './StoryPreview'
import { UserAvatar } from '@/components/common/Avatar'
import { ProfileShareCard } from './ProfileShareCard'
import { cn, copyText, displayHost } from '@/lib/utils'
import {
  FILE_SHARE_FAILED_MESSAGE,
  FILE_SHARE_UNSUPPORTED_MESSAGE,
  NATIVE_SHARE_TEXT,
  canShareFiles,
  shareNatively,
  storyFileName,
  supportsFileShare,
  supportsNativeShare,
  threadsShareUrl,
  whatsappShareUrl,
  xShareUrl,
} from './socialSharing'
import {
  CUSTOM_TEXT_LIMIT,
  DEFAULT_STORY_TEXT,
  STORY_PRESETS,
  STORY_TEXT_KEY,
  STORY_THEMES,
  STORY_THEME_KEY,
  isStoryTheme,
  limitStoryText,
  renderStoryImage,
  storyCanvasToBlob,
  storyTextLength,
  type StoryTheme,
} from './storyImage'

export interface SharingProfile {
  username: string
  displayName: string
  profileUrl: string
  avatarUrl: string | null
}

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

async function copyLink(profileUrl: string) {
  try {
    await copyText(profileUrl)
    toast.success('Bağlantı kopyalandı.')
    return true
  } catch {
    toast.error('Bağlantı kopyalanamadı. Bağlantıyı seçip elle kopyalayabilirsin.')
    return false
  }
}

function readStored(key: string) {
  try {
    return localStorage.getItem(key)
  } catch {
    return null
  }
}

function writeStored(key: string, value: string) {
  try {
    localStorage.setItem(key, value)
  } catch {
    // Yerel depolama kullanılamıyorsa seçim yalnızca açık sayfada kalır.
  }
}

export function CopyLinkButton({ profileUrl, variant = 'outline', className, label = 'Bağlantıyı kopyala' }: {
  profileUrl: string
  variant?: 'outline' | 'brand' | 'secondary'
  className?: string
  label?: string
}) {
  const [copied, setCopied] = useState(false)
  const [failed, setFailed] = useState(false)
  useEffect(() => {
    if (!copied) return
    const timer = window.setTimeout(() => setCopied(false), 2000)
    return () => window.clearTimeout(timer)
  }, [copied])

  return (
    <div className={cn('min-w-0', className)}>
      <Button
        type="button"
        variant={variant}
        className="w-full"
        onClick={async () => {
          const ok = await copyLink(profileUrl)
          setCopied(ok)
          setFailed(!ok)
        }}
      >
        {copied ? <Check /> : <LinkIcon />}
        {copied ? 'Kopyalandı' : label}
      </Button>
      {failed && (
        <input
          readOnly
          value={profileUrl}
          aria-label="Elle kopyalanacak profil bağlantısı"
          onFocus={(event) => event.currentTarget.select()}
          className="mt-2 w-full rounded-xl border border-border bg-background px-3 py-2 text-sm"
        />
      )}
    </div>
  )
}

export function SocialShareActions({ profile, onInstagram, compact = false, shareUrl = profile.profileUrl, shareText = NATIVE_SHARE_TEXT, disabled = false, onExternalShare, urlBuilders, hideCopy = false }: {
  profile: SharingProfile
  onInstagram: () => void
  compact?: boolean
  shareUrl?: string
  shareText?: string
  disabled?: boolean
  onExternalShare?: (event: MouseEvent<HTMLAnchorElement>) => void
  urlBuilders?: { x: (url: string) => string; threads: (url: string) => string; whatsapp: (url: string) => string }
  hideCopy?: boolean
}) {
  const [nativeSupported] = useState(() => supportsNativeShare())
  const [sharing, setSharing] = useState(false)
  const linkClass = cn(
    'inline-flex min-h-11 min-w-0 items-center justify-center gap-1.5 whitespace-nowrap rounded-full border border-border bg-card px-2 text-[13px] font-semibold transition-colors hover:bg-secondary focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-ring sm:gap-2 sm:px-4 sm:text-sm [&_svg]:shrink-0',
    compact && 'px-2',
  )

  async function nativeShare() {
    if (sharing) return
    setSharing(true)
    const result = await shareNatively({
      title: 'ask',
      text: shareText,
      url: shareUrl,
    })
    setSharing(false)
    if (result === 'unsupported') {
      const copied = await copyLink(shareUrl)
      if (copied) toast.message('Bu tarayıcı paylaşım menüsünü desteklemiyor. Bağlantı kopyalandı.')
    } else if (result === 'failed') {
      toast.error('Paylaşım menüsü açılamadı. Bağlantıyı kopyalayarak paylaşabilirsin.')
    }
  }

  function guardLink(event: MouseEvent<HTMLAnchorElement>) {
    if (disabled) {
      event.preventDefault()
      return
    }
    onExternalShare?.(event)
  }

  return (
    <div className="grid grid-cols-2 gap-2" aria-label="Paylaşım seçenekleri">
      <button type="button" onClick={onInstagram} disabled={disabled} className={cn(linkClass, 'col-span-2 border-transparent bg-brand text-white hover:bg-brand hover:brightness-105 disabled:opacity-50')}>
        <InstagramIcon className="size-[18px] shrink-0" /> Instagram Hikâyesi
      </button>
      <a href={(urlBuilders?.x ?? xShareUrl)(shareUrl)} target="_blank" rel="noopener noreferrer" aria-label="X'te paylaş" className={cn(linkClass, disabled && 'pointer-events-none opacity-50')} aria-disabled={disabled || undefined} tabIndex={disabled ? -1 : undefined} onClick={guardLink}>
        <XIcon className="size-4 shrink-0" />
        <span className="max-[359px]:hidden">X'te paylaş</span>
        <span className="hidden max-[359px]:inline">X</span>
      </a>
      <a href={(urlBuilders?.threads ?? threadsShareUrl)(shareUrl)} target="_blank" rel="noopener noreferrer" aria-label="Threads'te paylaş" className={cn(linkClass, disabled && 'pointer-events-none opacity-50')} aria-disabled={disabled || undefined} tabIndex={disabled ? -1 : undefined} onClick={guardLink}>
        <ThreadsIcon className="size-[18px] shrink-0" />
        <span className="max-[359px]:hidden">Threads'te paylaş</span>
        <span className="hidden max-[359px]:inline">Threads</span>
      </a>
      <a href={(urlBuilders?.whatsapp ?? whatsappShareUrl)(shareUrl)} target="_blank" rel="noopener noreferrer" aria-label="WhatsApp'ta paylaş" className={cn(linkClass, !nativeSupported && 'col-span-2', disabled && 'pointer-events-none opacity-50')} aria-disabled={disabled || undefined} tabIndex={disabled ? -1 : undefined} onClick={guardLink}>
        <WhatsAppIcon className="size-[18px] shrink-0" />
        <span className="max-[359px]:hidden">WhatsApp'ta paylaş</span>
        <span className="hidden max-[359px]:inline">WhatsApp</span>
      </a>
      {nativeSupported && (
        <button type="button" onClick={nativeShare} disabled={sharing || disabled} className={linkClass}>
          {sharing ? <Loader2 className="size-4 animate-spin" /> : <Share2 className="size-4" />} Diğer
        </button>
      )}
      {!hideCopy && (
        <div className={cn('col-span-2', disabled && 'pointer-events-none opacity-50')} inert={disabled || undefined}>
          <CopyLinkButton profileUrl={shareUrl} />
        </div>
      )}
    </div>
  )
}

export function ProfileLinkCard({ profile }: { profile: SharingProfile }) {
  return (
    <div className="flex min-w-0 items-center gap-3 rounded-2xl bg-secondary/70 p-3">
      <UserAvatar src={profile.avatarUrl} name={profile.displayName || profile.username} />
      <div className="min-w-0 flex-1">
        <p className="break-all text-sm font-semibold">@{profile.username}</p>
        <p className="select-all break-all text-sm text-muted-foreground">{displayHost(profile.profileUrl)}</p>
      </div>
    </div>
  )
}

function initialTheme(): StoryTheme {
  const stored = readStored(STORY_THEME_KEY)
  return isStoryTheme(stored) ? stored : 'MIDNIGHT'
}

function initialText() {
  const stored = readStored(STORY_TEXT_KEY)
  return stored ? limitStoryText(stored) : DEFAULT_STORY_TEXT
}

const POPULAR_PRESET_COUNT = 4

export function ThemeSelector({ theme, onChange }: { theme: StoryTheme; onChange: (theme: StoryTheme) => void }) {
  const groupRef = useRef<HTMLDivElement>(null)

  useEffect(() => {
    const selected = groupRef.current?.querySelector<HTMLElement>('[aria-checked="true"]')
    if (!selected || !groupRef.current) return
    const container = groupRef.current
    const left = selected.offsetLeft - (container.clientWidth - selected.offsetWidth) / 2
    container.scrollLeft = Math.max(0, left)
  }, [theme])

  return (
    <fieldset className="min-w-0">
      <legend className="mb-2 text-sm font-semibold">Tema</legend>
      <div
        ref={groupRef}
        className="horizontal-scroll scrollbar-none -mx-1 flex snap-x gap-2 overflow-x-auto px-1 py-1"
        role="radiogroup"
        aria-label="Hikâye teması"
      >
        {STORY_THEMES.map((item) => {
          const selected = theme === item.value
          return (
            <button
              key={item.value}
              type="button"
              role="radio"
              aria-checked={selected}
              tabIndex={selected ? 0 : -1}
              onKeyDown={moveRadioFocus}
              onClick={() => onChange(item.value)}
              className={cn(
                'flex w-[68px] shrink-0 snap-start flex-col items-center gap-1 rounded-2xl p-1 text-xs font-semibold transition-colors',
                selected ? 'bg-secondary ring-2 ring-brand' : 'hover:bg-secondary/60',
              )}
            >
              <span
                aria-hidden
                className="flex aspect-[9/16] w-9 items-center justify-center rounded-lg border border-black/10 text-[10px] font-bold"
                style={{ background: item.preview, color: item.previewText }}
              >
                Aa
              </span>
              <span className="whitespace-nowrap">{item.label}</span>
            </button>
          )
        })}
      </div>
    </fieldset>
  )
}

export function StoryGenerator({ profile, beforeExport }: { profile: SharingProfile; beforeExport?: () => Promise<boolean> }) {
  const [theme, setTheme] = useState<StoryTheme>(initialTheme)
  const [text, setText] = useState(initialText)
  const [customMode, setCustomMode] = useState(() => !STORY_PRESETS.includes(initialText()))
  const [showAllPresets, setShowAllPresets] = useState(() => {
    const initial = initialText()
    return STORY_PRESETS.includes(initial) && STORY_PRESETS.indexOf(initial) >= POPULAR_PRESET_COUNT
  })
  const [preview, setPreview] = useState<string | null>(null)
  const [blob, setBlob] = useState<Blob | null>(null)
  const [rendering, setRendering] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [fileShare, setFileShare] = useState(false)
  const [file, setFile] = useState<File | null>(null)
  const [debouncedText, setDebouncedText] = useState(text)
  const renderId = useRef(0)
  const sharingRef = useRef(false)
  const mountedRef = useRef(true)

  useEffect(() => {
    mountedRef.current = true
    return () => {
      mountedRef.current = false
    }
  }, [])

  useEffect(() => {
    const timer = window.setTimeout(() => setDebouncedText(text), 250)
    return () => window.clearTimeout(timer)
  }, [text])

  useEffect(() => {
    const id = ++renderId.current
    let url: string | null = null
    let disposed = false
    setRendering(true)
    setError(null)
    setFile(null)
    renderStoryImage({
      username: profile.username,
      displayName: profile.displayName,
      profileUrl: profile.profileUrl,
      avatarUrl: profile.avatarUrl,
      theme,
      text: debouncedText,
    })
      .then(async (canvas) => {
        const generated = await storyCanvasToBlob(canvas)
        canvas.width = 0
        canvas.height = 0
        if (disposed || id !== renderId.current) return
        url = URL.createObjectURL(generated)
        setBlob(generated)
        setPreview(url)
        const prepared = new File([generated], storyFileName(profile.username), { type: 'image/png' })
        setFile(prepared)
        setFileShare(supportsFileShare(prepared))
      })
      .catch(() => {
        if (!disposed && id === renderId.current) setError('Hikâye görseli oluşturulamadı. Sayfayı yenileyip tekrar deneyebilirsin.')
      })
      .finally(() => {
        if (!disposed && id === renderId.current) setRendering(false)
      })
    return () => {
      disposed = true
      if (url) URL.revokeObjectURL(url)
    }
  }, [theme, debouncedText, profile.username, profile.displayName, profile.profileUrl, profile.avatarUrl])

  function chooseTheme(next: StoryTheme) {
    setTheme(next)
    writeStored(STORY_THEME_KEY, next)
  }

  function chooseText(next: string) {
    const limited = limitStoryText(next)
    setText(limited)
    writeStored(STORY_TEXT_KEY, limited)
  }

  async function download() {
    if (!blob) return
    if (beforeExport && !(await beforeExport())) return
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = storyFileName(profile.username)
    document.body.appendChild(link)
    link.click()
    link.remove()
    window.setTimeout(() => URL.revokeObjectURL(url), 2000)
    toast.success('Hikâye görseli indirildi.')
  }

  function shareStory() {
    if (!blob || !file || rendering || sharingRef.current) return
    if (!canShareFiles([file])) {
      toast.message(FILE_SHARE_UNSUPPORTED_MESSAGE)
      return
    }
    sharingRef.current = true
    setBusy(true)
    void shareNatively({ files: [file], title: 'ask' }).then((result) => {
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

  const count = storyTextLength(text)
  const disabled = rendering || !blob || Boolean(error)
  const visiblePresets = showAllPresets ? STORY_PRESETS : STORY_PRESETS.slice(0, POPULAR_PRESET_COUNT)

  return (
    <div className="story-editor-layout grid min-w-0 gap-3 lg:grid-cols-[minmax(0,1fr)_minmax(0,300px)] lg:grid-rows-[auto_auto_1fr] lg:gap-6">
      <div className="story-editor-preview order-1 flex min-w-0 flex-col items-center lg:order-none lg:col-start-2 lg:row-span-3 lg:row-start-1 lg:sticky lg:top-0 lg:self-start">
        <ExpandableStoryPreview
          src={preview}
          alt={`${STORY_THEMES.find((item) => item.value === theme)?.label} temasında Instagram hikâye önizlemesi`}
          linkUrl={profile.profileUrl}
          linkTop={76.3}
        >
          {rendering && (
            <div className="absolute inset-0 flex items-center justify-center bg-background/35" role="status">
              <Loader2 className="size-6 animate-spin" aria-hidden />
              <span className="sr-only">Hikâye görseli hazırlanıyor</span>
            </div>
          )}
          {error && !rendering && (
            <p role="alert" className="absolute inset-0 flex items-center justify-center p-6 text-center text-sm text-destructive">{error}</p>
          )}
        </ExpandableStoryPreview>
        <p className="mt-1.5 text-xs text-muted-foreground">
          1080 × 1920 · PNG · Büyütmek için önizlemeye dokun. Profil adresine dokununca profil sayfası açılır.
        </p>
      </div>

      <div className="story-editor-options order-2 min-w-0 space-y-3 lg:order-none lg:col-start-1 lg:row-start-1">
        <ThemeSelector theme={theme} onChange={chooseTheme} />

        <fieldset className="min-w-0">
          <legend className="mb-2 text-sm font-semibold">Hikâye metni</legend>
          <div className="horizontal-scroll scrollbar-none -mx-1 flex snap-x gap-2 overflow-x-auto px-1 py-1 sm:flex-wrap sm:overflow-visible" role="radiogroup" aria-label="Hazır metinler">
            <button
              type="button"
              role="radio"
              aria-checked={customMode}
              tabIndex={customMode ? 0 : -1}
              onKeyDown={moveRadioFocus}
              onClick={() => setCustomMode(true)}
              className={cn(
                'min-h-10 shrink-0 snap-start whitespace-nowrap rounded-full border px-3 py-1.5 text-sm transition-colors',
                customMode ? 'border-primary bg-primary text-primary-foreground' : 'border-border bg-card hover:bg-secondary',
              )}
            >
              Kendi metnim
            </button>
            {visiblePresets.map((preset) => (
              <button
                key={preset}
                type="button"
                role="radio"
                aria-checked={!customMode && text === preset}
                tabIndex={!customMode && text === preset ? 0 : -1}
                onKeyDown={moveRadioFocus}
                onClick={() => {
                  setCustomMode(false)
                  chooseText(preset)
                }}
                className={cn(
                  'min-h-10 shrink-0 snap-start whitespace-nowrap rounded-full border px-3 py-1.5 text-left text-sm transition-colors',
                  !customMode && text === preset ? 'border-primary bg-primary text-primary-foreground' : 'border-border bg-card hover:bg-secondary',
                )}
              >
                {preset}
              </button>
            ))}
            {!showAllPresets && (
              <button
                type="button"
                onClick={() => setShowAllPresets(true)}
                className="inline-flex min-h-10 shrink-0 items-center gap-1 whitespace-nowrap rounded-full px-3 py-1.5 text-sm font-semibold text-brand hover:bg-secondary"
              >
                Daha fazla seçenek <ChevronDown className="size-4" aria-hidden />
              </button>
            )}
          </div>
          {customMode && (
            <div className="mt-3 space-y-1.5">
              <Label htmlFor="story-custom-text">Kendi metnin</Label>
              <Input
                id="story-custom-text"
                value={text}
                onChange={(event) => chooseText(event.target.value)}
                aria-describedby="story-custom-count"
                autoComplete="off"
              />
              <p id="story-custom-count" className="text-right text-xs text-muted-foreground" aria-live="polite">
                {count} / {CUSTOM_TEXT_LIMIT}
              </p>
            </div>
          )}
        </fieldset>

        <details className="group rounded-2xl bg-secondary/70 px-4 py-3 text-sm leading-relaxed">
          <summary className="flex min-h-6 cursor-pointer list-none items-center justify-between gap-2 font-semibold [&::-webkit-details-marker]:hidden">
            Instagram'da nasıl paylaşırım?
            <ChevronDown className="size-4 transition-transform group-open:rotate-180" aria-hidden />
          </summary>
          <ol className="mt-2 list-decimal space-y-0.5 pl-5 text-muted-foreground">
            <li>“Instagram Hikâyemde Paylaş” düğmesine dokun.</li>
            <li>Açılan paylaşım menüsünde Instagram’ı seç ve görseli hikâyene ekle.</li>
            <li>Paylaşım menüsü açılmazsa “Görseli indir” ile PNG dosyasını kaydedip Instagram hikâyene ekle.</li>
            <li>Bağlantı çıkartmasına profil linkini yapıştır.</li>
          </ol>
        </details>
      </div>

      <div className="story-actions sticky bottom-[calc(-1*max(1.25rem,env(safe-area-inset-bottom)))] z-10 order-3 -mx-5 min-w-0 space-y-2 border-t border-border/70 bg-popover px-5 pb-[max(0.75rem,env(safe-area-inset-bottom))] pt-3 sm:static sm:mx-0 sm:border-0 sm:bg-transparent sm:p-0 lg:order-none lg:col-start-1 lg:row-start-2 lg:self-start">
        <div className="grid grid-cols-2 gap-2 sm:grid-cols-3">
          <Button type="button" variant="brand" className="col-span-2 px-2 sm:col-span-1" onClick={shareStory} disabled={disabled || busy || !file} aria-busy={busy}>
            {busy ? <Loader2 className="animate-spin" /> : <InstagramIcon className="size-[18px]" />}
            {busy ? 'Paylaşım hazırlanıyor' : 'Instagram Hikâyemde Paylaş'}
          </Button>
          <Button type="button" variant="outline" onClick={download} disabled={disabled || busy}>
            <Download /> Görseli indir
          </Button>
          <CopyLinkButton profileUrl={profile.profileUrl} />
        </div>
        {!fileShare && blob && (
          <p className="text-center text-xs text-muted-foreground">
            Görsel paylaşımı desteklenmiyor. “Görseli indir” ile PNG dosyasını kaydedebilirsin.
          </p>
        )}
      </div>
    </div>
  )
}

export function StoryDialog({ open, onOpenChange, profile }: {
  open: boolean
  onOpenChange: (open: boolean) => void
  profile: SharingProfile
}) {
  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="sm:max-w-4xl">
        <DialogHeader>
          <DialogTitle>Instagram hikâyesi</DialogTitle>
          <DialogDescription>Önizleme, indireceğin görselle aynıdır.</DialogDescription>
        </DialogHeader>
        {open && <StoryGenerator profile={profile} />}
      </DialogContent>
    </Dialog>
  )
}

/** Profil paylaşımı: mobilde alttan açılan panel, masaüstünde iletişim kutusu. Instagram seçilince aynı pencere hikâye düzenleyicisine geçer. */
export function ProfileShareDialog({ open, onOpenChange, profile, initialView = 'options', onMoreFormats }: {
  open: boolean
  onOpenChange: (open: boolean) => void
  profile: SharingProfile
  initialView?: 'options' | 'story'
  onMoreFormats?: () => void
}) {
  const [view, setView] = useState<'options' | 'story'>(initialView)

  useEffect(() => {
    if (open) setView(initialView)
  }, [open, initialView])

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className={view === 'story' ? 'sm:max-w-4xl' : 'sm:max-w-xl'}>
        <DialogHeader>
          <div className="flex items-center gap-2">
            {view === 'story' && initialView === 'options' && (
              <Button type="button" variant="ghost" size="icon" className="-ml-2 size-10" aria-label="Paylaşım seçeneklerine dön" onClick={() => setView('options')}>
                <ArrowLeft />
              </Button>
            )}
            <DialogTitle>{view === 'story' ? 'Instagram hikâyesi' : 'Bağlantımı paylaş'}</DialogTitle>
          </div>
          <DialogDescription>
            {view === 'story'
              ? 'Önizleme, indireceğin görselle aynıdır.'
              : 'Bağlantını paylaş, arkadaşların sana anonim olarak soru sorsun.'}
          </DialogDescription>
        </DialogHeader>
        {open && view === 'options' && (
          <ProfileShareCard profile={profile} onInstagram={() => setView('story')} onMoreFormats={onMoreFormats} />
        )}
        {open && view === 'story' && <StoryGenerator profile={profile} />}
      </DialogContent>
    </Dialog>
  )
}

export function ProfileSharePanel({ profile, title = 'Bağlantını paylaş', description }: {
  profile: SharingProfile
  title?: string
  description?: string
}) {
  const [storyOpen, setStoryOpen] = useState(false)
  return (
    <section className="min-w-0 space-y-4 rounded-3xl border border-border bg-card p-4 sm:p-6" aria-labelledby="profile-share-title">
      <div>
        <h2 id="profile-share-title" className="font-serif text-2xl font-bold">{title}</h2>
        {description && <p className="mt-1 text-sm text-muted-foreground">{description}</p>}
      </div>
      <ProfileLinkCard profile={profile} />
      <SocialShareActions profile={profile} onInstagram={() => setStoryOpen(true)} />
      <StoryDialog open={storyOpen} onOpenChange={setStoryOpen} profile={profile} />
    </section>
  )
}
