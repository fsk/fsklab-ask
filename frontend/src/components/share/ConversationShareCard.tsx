import { useEffect, useRef, useState, type KeyboardEvent } from 'react'
import { Check, Copy, Download, Loader2 } from 'lucide-react'
import { toast } from 'sonner'
import { Button } from '@/components/ui/button'
import { cn } from '@/lib/utils'
import { PROFILE_CARD_THEMES, readProfileCardPreference, writeProfileCardPreference, type ProfileCardTheme } from './profileCardOptions'
import { conversationCardFileName, conversationCardImagePath, supportsImageCopy } from './conversationCardOptions'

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
  if (event.key === 'ArrowLeft' || event.key === 'ArrowUp') next = (index - 1) % radios.length
  if (event.key === 'Home') next = 0
  if (event.key === 'End') next = radios.length - 1
  radios[next].focus()
  radios[next].click()
}

function ThemeSwatch({ theme }: { theme: ProfileCardTheme }) {
  if (theme === 'aurora') {
    return (
      <span aria-hidden className="relative block aspect-[1200/630] w-full overflow-hidden rounded-lg bg-[linear-gradient(135deg,#0b1433_0%,#24164f_50%,#3a1d68_100%)]">
        <span className="absolute inset-x-1.5 top-2 h-3 rounded bg-white/20" />
        <span className="absolute bottom-1.5 left-1.5 h-1.5 w-8 rounded-full bg-white/80" />
      </span>
    )
  }
  if (theme === 'minimal') {
    return (
      <span aria-hidden className="relative block aspect-[1200/630] w-full overflow-hidden rounded-lg bg-[#f6f1e8]">
        <span className="absolute inset-y-0 left-0 w-1 bg-brand" />
        <span className="absolute inset-x-1.5 top-2 h-3 rounded bg-white" />
        <span className="absolute bottom-1.5 left-2 h-1.5 w-8 rounded-full bg-[#1e1a17]" />
      </span>
    )
  }
  return (
    <span aria-hidden className="relative block aspect-[1200/630] w-full overflow-hidden rounded-lg bg-[#0b0b0e]">
      <span className="absolute -right-1 -top-2 size-10 rounded-full bg-violet-500/45 blur-md" />
      <span className="absolute inset-x-1.5 top-2 h-3 rounded bg-white/15" />
      <span className="absolute bottom-1.5 left-2 h-1.5 w-8 rounded-full bg-white/85" />
    </span>
  )
}

export function useConversationCardTheme(username: string) {
  const [theme, setTheme] = useState<ProfileCardTheme>(() => readProfileCardPreference(username).theme)
  function chooseTheme(next: ProfileCardTheme) {
    setTheme(next)
    const stored = readProfileCardPreference(username)
    writeProfileCardPreference(username, next, stored.title)
  }
  return { theme, chooseTheme }
}

export function ConversationShareCard({
  conversationId,
  username,
  theme,
  onThemeChange,
  version,
  disabled = false,
  beforeExport,
}: {
  conversationId: string
  username: string
  theme: ProfileCardTheme
  onThemeChange: (theme: ProfileCardTheme) => void
  version?: string | null
  disabled?: boolean
  beforeExport?: () => Promise<boolean>
}) {
  const [preview, setPreview] = useState<string | null>(null)
  const [blob, setBlob] = useState<Blob | null>(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [copied, setCopied] = useState(false)
  const [attempt, setAttempt] = useState(0)
  const [canCopy, setCanCopy] = useState(false)
  const actionRef = useRef(false)
  const imagePath = conversationCardImagePath(conversationId, theme, version)

  useEffect(() => {
    setCanCopy(supportsImageCopy())
  }, [])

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
          if (response.status === 404) {
            throw new Error('unavailable')
          }
          if (!response.ok || !type.startsWith('image/png')) {
            throw new Error('preview')
          }
          next = await response.blob()
          if (previewCache.size >= 12) previewCache.clear()
          previewCache.set(imagePath, next)
        }
        if (disposed) return
        objectUrl = URL.createObjectURL(next)
        setBlob(next)
        setPreview(objectUrl)
      } catch (cause) {
        if (disposed) return
        setBlob(null)
        setPreview(null)
        setError(cause instanceof Error && cause.message === 'unavailable'
          ? 'Bu konuşma artık paylaşıma uygun değil.'
          : 'Paylaşım kartı oluşturulamadı. Tekrar deneyebilirsin.')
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

  async function download() {
    if (!blob || actionRef.current || loading || disabled) return
    actionRef.current = true
    setBusy(true)
    try {
      if (beforeExport && !(await beforeExport())) return
      const url = URL.createObjectURL(blob)
      const link = document.createElement('a')
      link.href = url
      link.download = conversationCardFileName(username, theme)
      document.body.appendChild(link)
      link.click()
      link.remove()
      window.setTimeout(() => URL.revokeObjectURL(url), 2000)
      toast.success('Görsel indirildi.')
    } finally {
      window.setTimeout(() => {
        actionRef.current = false
        setBusy(false)
      }, 500)
    }
  }

  async function copyImage() {
    if (!blob || actionRef.current || loading || disabled) return
    actionRef.current = true
    setBusy(true)
    try {
      if (beforeExport && !(await beforeExport())) return
      await navigator.clipboard.write([new ClipboardItem({ 'image/png': blob })])
      setCopied(true)
      toast.success('Görsel kopyalandı.')
    } catch {
      toast.error('Görsel kopyalanamadı. Görseli indirerek kaydedebilirsin.')
    } finally {
      actionRef.current = false
      setBusy(false)
    }
  }

  return (
    <div className="min-w-0 space-y-3">
      <div className="relative aspect-[1200/630] w-full overflow-hidden rounded-2xl bg-secondary">
        {preview && (
          <img
            src={preview}
            alt={`@${username} için soru ve cevap paylaşım kartı`}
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
        <legend className="mb-2 text-sm font-semibold">Kart teması</legend>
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
                onClick={() => onThemeChange(item.id)}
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

      <div className={cn('grid gap-2', canCopy ? 'grid-cols-2' : 'grid-cols-1')}>
        <Button type="button" variant="outline" onClick={() => void download()} disabled={!blob || loading || busy || disabled}>
          <Download /> Görseli indir
        </Button>
        {canCopy && (
          <Button type="button" variant="outline" onClick={() => void copyImage()} disabled={!blob || loading || busy || disabled}>
            {copied ? <Check /> : <Copy />}
            {copied ? 'Kopyalandı' : 'Görseli kopyala'}
          </Button>
        )}
      </div>
    </div>
  )
}
