import { useState } from 'react'
import { EyeOff, Globe2, Loader2, Send, Smartphone, Sparkles } from 'lucide-react'
import { ApiError, api, errorMessage } from '@/lib/api'
import type { SubmissionResult } from '@/lib/types'
import { cn } from '@/lib/utils'
import { Button } from '@/components/ui/button'
import { Textarea } from '@/components/ui/form'
import { Captcha } from '@/components/common/Captcha'
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { useConfig } from '@/components/common/Auth'

export function AnonymousComposer({
  username,
  prompt,
  onSubmitted,
}: {
  username: string
  prompt: string
  onSubmitted: (result: SubmissionResult) => void
}) {
  const { data: config } = useConfig()
  const max = config?.messageMaxLength ?? 1000
  const [content, setContent] = useState('')
  const [noticeOpen, setNoticeOpen] = useState(false)
  const [captchaToken, setCaptchaToken] = useState<string | null>(null)
  const [captchaVisible, setCaptchaVisible] = useState(Boolean(config?.captcha.alwaysRequired))
  const [captchaReset, setCaptchaReset] = useState(0)
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const length = Array.from(content).length
  function submit(event: React.FormEvent) {
    event.preventDefault()
    setError(null)
    if (!content.trim()) {
      setError('Mesajını yazmalısın.')
      return
    }
    setNoticeOpen(true)
  }

  async function sendConfirmed() {
    setLoading(true)
    setError(null)
    try {
      const result = await api.post<SubmissionResult>(`/api/public/profiles/${encodeURIComponent(username)}/conversations`, {
        content,
        acknowledgedPublic: true,
        captchaToken,
      })
      setNoticeOpen(false)
      setContent('')
      setCaptchaToken(null)
      setCaptchaReset((value) => value + 1)
      onSubmitted(result)
    } catch (err) {
      if (err instanceof ApiError && (err.code === 'CAPTCHA_REQUIRED' || err.code === 'CAPTCHA_FAILED')) {
        setCaptchaVisible(true)
        setCaptchaReset((value) => value + 1)
      }
      setError(errorMessage(err))
    } finally {
      setLoading(false)
    }
  }

  return (
    <form onSubmit={submit} className="rounded-3xl border border-border bg-card p-4 shadow-[0_1px_0_rgba(0,0,0,0.03),0_18px_40px_-28px_rgba(40,25,15,0.35)] sm:p-5" aria-labelledby="composer-title">
      <div className="mb-3 flex items-center justify-between gap-3">
        <h2 id="composer-title" className="font-serif text-lg font-bold">Anonim mesaj gönder</h2>
        <span className="rounded-full bg-accent px-2.5 py-1 text-xs font-semibold text-accent-foreground">Kimliğin gizli</span>
      </div>

      <label htmlFor="anonymous-message" className="sr-only">Anonim mesaj</label>
      <Textarea
        id="anonymous-message"
        value={content}
        onChange={(event) => setContent(event.target.value)}
        placeholder={prompt}
        maxLength={max + 50}
        className="min-h-32 border-0 bg-background/70 focus-visible:bg-background"
        aria-describedby="anonymous-message-help"
      />
      <div id="anonymous-message-help" className="mt-1.5 flex items-center justify-between text-xs text-muted-foreground">
        <span>Mesajın anonim olarak iletilir.</span>
        <span className={cn(length > max && 'text-destructive')}>{length}/{max}</span>
      </div>

      <div className="mt-3">
        <Captcha visible={captchaVisible || Boolean(config?.captcha.alwaysRequired)} onToken={setCaptchaToken} resetKey={captchaReset} />
      </div>

      {error && <p role="alert" className="mt-3 text-sm text-destructive">{error}</p>}

      <Button type="submit" variant="brand" size="lg" className="mt-4 w-full" disabled={loading || length > max}>
        {loading ? <Loader2 className="animate-spin" /> : <Send />}
        Anonim gönder
      </Button>

      <Dialog open={noticeOpen} onOpenChange={(open) => { if (!loading) setNoticeOpen(open) }}>
        <DialogContent className="gap-5">
          <DialogHeader className="items-center text-center sm:items-center">
            <div className="relative mx-auto mb-1 flex size-16 items-center justify-center rounded-[22px] bg-gradient-to-br from-[#ff8a65] to-[#ff5c7a] text-white shadow-lg shadow-rose-500/20" aria-hidden>
              <EyeOff className="size-7" />
              <Sparkles className="absolute -right-1.5 -top-1.5 size-5 text-amber-400" />
            </div>
            <DialogTitle className="text-center">Göndermeden önce küçük bir not</DialogTitle>
            <DialogDescription className="text-center">
              Mesajın anonim olarak iletilecek. Birkaç şeyi bilmen yeterli.
            </DialogDescription>
          </DialogHeader>

          <ul className="space-y-2.5">
            <li className="flex items-start gap-3 rounded-2xl bg-secondary/60 p-3.5">
              <span className="flex size-9 shrink-0 items-center justify-center rounded-xl bg-background text-brand" aria-hidden>
                <EyeOff className="size-4" />
              </span>
              <p className="text-sm leading-relaxed">
                <strong className="font-semibold">Kimliğin gizli kalır.</strong> Profil sahibi adını veya hesabını göremez. Mesajına seni tanıtabilecek bilgiler yazmamaya dikkat et.
              </p>
            </li>
            <li className="flex items-start gap-3 rounded-2xl bg-secondary/60 p-3.5">
              <span className="flex size-9 shrink-0 items-center justify-center rounded-xl bg-background text-brand" aria-hidden>
                <Globe2 className="size-4" />
              </span>
              <p className="text-sm leading-relaxed">
                <strong className="font-semibold">Mesajın herkese açık olabilir.</strong> Mesajın ve bu konuşmadaki yanıtların, profil sahibinin ayarlarına göre herkese açık yayınlanabilir.
              </p>
            </li>
            <li className="flex items-start gap-3 rounded-2xl bg-secondary/60 p-3.5">
              <span className="flex size-9 shrink-0 items-center justify-center rounded-xl bg-background text-brand" aria-hidden>
                <Smartphone className="size-4" />
              </span>
              <p className="text-sm leading-relaxed">
                <strong className="font-semibold">Konuşman bu tarayıcıda kalır.</strong> Siteye tekrar geldiğinde konuşmana <span className="font-medium text-foreground">Anonim gelen kutum</span> sayfasından ulaşabilir ve profil sahibi yanıt verince cevap yazabilirsin. Tarayıcı verilerini silersen, gizli sekme kullanırsan ya da başka bir tarayıcıya veya cihaza geçersen bu konuşmaya erişimini kaybedebilirsin.
              </p>
            </li>
          </ul>

          {error && <p role="alert" className="text-sm text-destructive">{error}</p>}

          <div className="sticky bottom-0 -mx-5 -mb-[max(1.25rem,env(safe-area-inset-bottom))] flex flex-col-reverse gap-2 border-t border-border bg-popover px-5 pb-[max(1.25rem,env(safe-area-inset-bottom))] pt-3 sm:-mx-6 sm:-mb-6 sm:flex-row sm:justify-end sm:px-6 sm:pb-6">
            <Button type="button" variant="outline" size="lg" onClick={() => setNoticeOpen(false)} disabled={loading}>
              Vazgeç
            </Button>
            <Button type="button" variant="brand" size="lg" onClick={sendConfirmed} disabled={loading}>
              {loading ? <Loader2 className="animate-spin" /> : <Send />}
              Anladım, anonim gönder
            </Button>
          </div>
        </DialogContent>
      </Dialog>
    </form>
  )
}

export function ReplyComposer({
  conversationId,
  placeholder,
  onReplied,
  submitLabel = 'Yanıtla',
}: {
  conversationId: string
  placeholder: string
  onReplied: (conversation: import('@/lib/types').ConversationView) => void
  submitLabel?: string
}) {
  const { data: config } = useConfig()
  const max = config?.messageMaxLength ?? 1000
  const [content, setContent] = useState('')
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [captchaToken, setCaptchaToken] = useState<string | null>(null)
  const [captchaVisible, setCaptchaVisible] = useState(false)
  const [resetKey, setResetKey] = useState(0)
  const length = Array.from(content).length

  async function submit(event: React.FormEvent) {
    event.preventDefault()
    if (!content.trim()) {
      setError('Yanıtını yazmalısın.')
      return
    }
    setLoading(true)
    setError(null)
    try {
      const conversation = await api.post<import('@/lib/types').ConversationView>(`/api/conversations/${conversationId}/replies`, {
        content,
        captchaToken,
      })
      setContent('')
      setCaptchaToken(null)
      setResetKey((value) => value + 1)
      onReplied(conversation)
    } catch (err) {
      if (err instanceof ApiError && (err.code === 'CAPTCHA_REQUIRED' || err.code === 'CAPTCHA_FAILED')) {
        setCaptchaVisible(true)
      }
      setError(errorMessage(err))
    } finally {
      setLoading(false)
    }
  }

  return (
    <form onSubmit={submit} className="rounded-3xl border border-border bg-card p-3 sm:p-4">
      <label htmlFor={`reply-${conversationId}`} className="sr-only">Yanıt</label>
      <Textarea
        id={`reply-${conversationId}`}
        value={content}
        onChange={(event) => setContent(event.target.value)}
        placeholder={placeholder}
        className="min-h-24 border-0 bg-transparent px-2 focus-visible:outline-none"
        onFocus={(event) => {
          setTimeout(() => event.target.scrollIntoView({ block: 'center', behavior: 'smooth' }), 250)
        }}
      />
      <Captcha visible={captchaVisible || Boolean(config?.captcha.alwaysRequired)} onToken={setCaptchaToken} resetKey={resetKey} />
      {error && <p role="alert" className="px-2 text-sm text-destructive">{error}</p>}
      <div className="mt-2 flex items-center justify-between gap-3 px-1">
        <span className={cn('text-xs text-muted-foreground', length > max && 'text-destructive')}>{length}/{max}</span>
        <Button type="submit" variant="brand" disabled={loading || !content.trim() || length > max}>
          {loading ? <Loader2 className="animate-spin" /> : <Send />}
          {submitLabel}
        </Button>
      </div>
    </form>
  )
}
