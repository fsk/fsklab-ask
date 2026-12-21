import { useEffect, useRef, useState } from 'react'
import { EyeOff, Globe2, Loader2, Send, Smartphone, Sparkles } from 'lucide-react'
import { ApiError, api, errorMessage } from '@/lib/api'
import type { ConversationView, SubmissionResult } from '@/lib/types'
import { cn } from '@/lib/utils'
import { Button } from '@/components/ui/button'
import { Textarea } from '@/components/ui/form'
import { Captcha } from '@/components/common/Captcha'
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { useConfig } from '@/components/common/Auth'
import { clearIdempotencyKey, idempotencyKeyFor, initializeAnonymousSession } from '@/lib/idempotency'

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
  const sending = useRef(false)
  const storageKey = `ask-idempotency:submit:${username}`

  const length = Array.from(content).length
  const captchaAlwaysRequired = Boolean(config?.captcha.alwaysRequired)
  const showCaptcha = captchaVisible || captchaAlwaysRequired
  const tooLong = length > max
  function submit(event: React.FormEvent) {
    event.preventDefault()
    setError(null)
    const contentMissing = !content.trim()
    if (contentMissing) {
      setError('Mesajını yazmalısın.')
      return
    }
    setNoticeOpen(true)
  }

  async function sendConfirmed() {
    if (sending.current) return
    sending.current = true
    setLoading(true)
    setError(null)
    const key = idempotencyKeyFor(storageKey, content)
    try {
      await initializeAnonymousSession()
      const encodedUsername = encodeURIComponent(username)
      const result = await api.post<SubmissionResult>(`/api/public/profiles/${encodedUsername}/conversations`, {
        content,
        acknowledgedPublic: true,
        captchaToken,
      }, { 'Idempotency-Key': key })
      clearIdempotencyKey(storageKey)
      setNoticeOpen(false)
      setContent('')
      setCaptchaToken(null)
      setCaptchaReset((value) => value + 1)
      onSubmitted(result)
    } catch (err) {
      const captchaError = err instanceof ApiError && (err.code === 'CAPTCHA_REQUIRED' || err.code === 'CAPTCHA_FAILED')
      if (captchaError) {
        setCaptchaVisible(true)
        setCaptchaReset((value) => value + 1)
      }
      const rejectedClientRequest = err instanceof ApiError
        && err.status >= 400
        && err.status < 500
        && err.code !== 'IDEMPOTENCY_KEY_REUSED'
      if (rejectedClientRequest) {
        clearIdempotencyKey(storageKey)
      }
      setError(errorMessage(err))
    } finally {
      sending.current = false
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
        <span className={cn(tooLong && 'text-destructive')}>{length}/{max}</span>
      </div>

      <div className="mt-3">
        <Captcha visible={showCaptcha} onToken={setCaptchaToken} resetKey={captchaReset} />
      </div>

      {error && <p role="alert" className="mt-3 text-sm text-destructive">{error}</p>}

      <Button type="submit" variant="brand" size="lg" className="mt-4 w-full" disabled={loading || tooLong}>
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

const replyDrafts = new Map<string, string>()

export function ReplyComposer({
  conversationId,
  placeholder,
  onReplied,
  submitLabel = 'Yanıtla',
  anonymous = false,
  collapsible = false,
}: {
  conversationId: string
  placeholder: string
  onReplied: (conversation: ConversationView) => void
  submitLabel?: string
  anonymous?: boolean
  collapsible?: boolean
}) {
  const { data: config } = useConfig()
  const max = config?.messageMaxLength ?? 1000
  const [content, setContentState] = useState(() => replyDrafts.get(conversationId) ?? '')
  const [expanded, setExpanded] = useState(!collapsible)
  const textareaRef = useRef<HTMLTextAreaElement>(null)
  const toggleRef = useRef<HTMLButtonElement>(null)
  const focusAfterOpen = useRef(false)
  const focusAfterClose = useRef(false)

  function setContent(value: string) {
    setContentState(value)
    if (value) replyDrafts.set(conversationId, value)
    else replyDrafts.delete(conversationId)
  }

  useEffect(() => {
    const textarea = textareaRef.current
    if (!textarea || !expanded) return
    textarea.style.height = 'auto'
    const nextHeight = Math.min(Math.max(textarea.scrollHeight, 72), 192)
    textarea.style.height = `${nextHeight}px`
    textarea.style.overflowY = textarea.scrollHeight > 192 ? 'auto' : 'hidden'
  }, [content, expanded])

  useEffect(() => {
    if (expanded && focusAfterOpen.current) {
      focusAfterOpen.current = false
      textareaRef.current?.focus({ preventScroll: true })
      textareaRef.current?.scrollIntoView({ block: 'nearest' })
    }
    if (!expanded && focusAfterClose.current) {
      focusAfterClose.current = false
      toggleRef.current?.focus({ preventScroll: true })
    }
  }, [expanded])

  function collapse() {
    if (loading) return
    focusAfterClose.current = true
    setExpanded(false)
  }
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [captchaToken, setCaptchaToken] = useState<string | null>(null)
  const [captchaVisible, setCaptchaVisible] = useState(false)
  const [resetKey, setResetKey] = useState(0)
  const sending = useRef(false)
  const storageKey = `ask-idempotency:reply:${conversationId}`
  const length = Array.from(content).length
  const captchaAlwaysRequired = Boolean(config?.captcha.alwaysRequired)
  const showCaptcha = captchaVisible || captchaAlwaysRequired
  const contentMissing = !content.trim()
  const tooLong = length > max
  const submitDisabled = loading || contentMissing || tooLong

  async function submit(event: React.FormEvent) {
    event.preventDefault()
    const replyMissing = !content.trim()
    const cannotSubmit = replyMissing || sending.current
    if (cannotSubmit) {
      if (replyMissing) setError('Yanıtını yazmalısın.')
      return
    }
    sending.current = true
    setLoading(true)
    setError(null)
    const key = idempotencyKeyFor(storageKey, content)
    try {
      if (anonymous) {
        await initializeAnonymousSession()
      }
      const conversation = await api.post<ConversationView>(`/api/conversations/${conversationId}/replies`, {
        content,
        captchaToken,
      }, { 'Idempotency-Key': key })
      clearIdempotencyKey(storageKey)
      setContent('')
      setCaptchaToken(null)
      setResetKey((value) => value + 1)
      if (collapsible) {
        focusAfterClose.current = true
        setExpanded(false)
      }
      onReplied(conversation)
    } catch (err) {
      const captchaError = err instanceof ApiError && (err.code === 'CAPTCHA_REQUIRED' || err.code === 'CAPTCHA_FAILED')
      if (captchaError) {
        setCaptchaVisible(true)
      }
      const rejectedClientRequest = err instanceof ApiError
        && err.status >= 400
        && err.status < 500
        && err.code !== 'IDEMPOTENCY_KEY_REUSED'
      if (rejectedClientRequest) {
        clearIdempotencyKey(storageKey)
      }
      setError(errorMessage(err))
    } finally {
      sending.current = false
      setLoading(false)
    }
  }

  return (
    <div className={cn('min-w-0', collapsible && !expanded && 'contents', collapsible && expanded && 'order-last basis-full')}>
      {collapsible && !expanded && (
        <Button
          ref={toggleRef}
          type="button"
          variant="outline"
          size="sm"
          className="min-h-11"
          aria-expanded={false}
          aria-controls={`reply-form-${conversationId}`}
          onClick={() => {
            focusAfterOpen.current = true
            setExpanded(true)
          }}
        >
          <Send />
          Yanıtla
          {content.trim() && <span className="font-normal text-muted-foreground">· taslak</span>}
        </Button>
      )}
    <form
      id={`reply-form-${conversationId}`}
      onSubmit={submit}
      hidden={collapsible && !expanded}
      className={cn('rounded-2xl border border-border bg-background/60 p-2 sm:p-3', collapsible && !expanded && 'hidden')}
      onKeyDown={(event) => {
        if (collapsible && event.key === 'Escape') {
          event.preventDefault()
          collapse()
        }
      }}
    >
      <label htmlFor={`reply-${conversationId}`} className="sr-only">Yanıt</label>
      <Textarea
        ref={textareaRef}
        id={`reply-${conversationId}`}
        value={content}
        onChange={(event) => setContent(event.target.value)}
        placeholder={placeholder}
        rows={2}
        className="min-h-[4.5rem] border-0 bg-transparent px-2 focus-visible:outline-none"
        onFocus={(event) => {
          setTimeout(() => event.target.scrollIntoView({ block: 'center', behavior: 'smooth' }), 250)
        }}
      />
      <Captcha visible={showCaptcha} onToken={setCaptchaToken} resetKey={resetKey} />
      {error && <p role="alert" className="px-2 text-sm text-destructive">{error}</p>}
      <div className="mt-2 flex items-center justify-between gap-3 px-1">
        <span className={cn('text-xs text-muted-foreground', tooLong && 'text-destructive')}>{length}/{max}</span>
        <div className="flex items-center gap-2">
          {collapsible && (
            <Button type="button" variant="ghost" onClick={collapse} disabled={loading}>
              Kapat
            </Button>
          )}
          <Button type="submit" variant="brand" disabled={submitDisabled}>
            {loading ? <Loader2 className="animate-spin" /> : <Send />}
            {submitLabel}
          </Button>
        </div>
      </div>
    </form>
    </div>
  )
}
