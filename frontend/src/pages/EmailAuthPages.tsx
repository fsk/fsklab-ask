import { useEffect, useRef, useState } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router-dom'
import { Eye, EyeOff, Loader2 } from 'lucide-react'
import { ApiError, api, errorMessage } from '@/lib/api'
import { Button } from '@/components/ui/button'
import { Input, Label } from '@/components/ui/form'
import { useConfig } from '@/components/common/Auth'
import { useQueryClient } from '@tanstack/react-query'
import type { Me } from '@/lib/types'
import { UsernameField } from '@/pages/SettingsPage'
import { markWelcomeAfterLogin, markWelcomePending } from '@/components/share/socialSharing'

type TokenState = 'loading' | 'VALID' | 'EXPIRED' | 'CONSUMED' | 'INVALID' | 'success'

const PENDING_EMAIL_KEY = 'ask.pendingVerificationEmail'

const rememberedTokens = new Map<string, string>()

function readFragmentToken() {
  const path = window.location.pathname
  const hash = window.location.hash.startsWith('#') ? window.location.hash.slice(1) : window.location.hash
  const params = new URLSearchParams(hash)
  const fromFragment = params.get('token')
  if (window.location.hash) {
    window.history.replaceState(window.history.state, '', path + window.location.search)
  }
  if (fromFragment) {
    rememberedTokens.set(path, fromFragment)
    return fromFragment
  }
  return rememberedTokens.get(path) ?? ''
}

function useFragmentToken() {
  const token = useRef<string | null>(null)
  if (token.current === null) {
    token.current = readFragmentToken()
  }
  return token.current
}

function forgetToken() {
  rememberedTokens.delete(window.location.pathname)
}

function PageFrame({ title, description, children }: { title: string; description?: string; children?: React.ReactNode }) {
  return (
    <div className="mx-auto max-w-md py-8 sm:py-16">
      <div className="text-center">
        <div className="mx-auto mb-6 flex size-16 items-center justify-center rounded-[20px] bg-brand font-serif text-4xl font-bold text-white" aria-hidden>?</div>
        <h1 className="font-serif text-4xl font-bold tracking-tight">{title}</h1>
        {description && <p className="mt-3 leading-relaxed text-muted-foreground">{description}</p>}
      </div>
      <div className="mt-8 space-y-4 rounded-3xl border border-border bg-card p-5 sm:p-6">{children}</div>
    </div>
  )
}

export function PasswordField({
  id,
  label,
  value,
  onChange,
  autoComplete,
  error,
  describedBy,
}: {
  id: string
  label: string
  value: string
  onChange: (value: string) => void
  autoComplete: string
  error?: string
  describedBy?: string
}) {
  const [visible, setVisible] = useState(false)
  return (
    <div className="space-y-2">
      <Label htmlFor={id}>{label}</Label>
      <div className="relative">
        <Input
          id={id}
          type={visible ? 'text' : 'password'}
          value={value}
          onChange={(event) => onChange(event.target.value)}
          required
          minLength={8}
          autoComplete={autoComplete}
          enterKeyHint="done"
          aria-invalid={Boolean(error)}
          aria-describedby={[describedBy, error ? `${id}-error` : null].filter(Boolean).join(' ') || undefined}
          className="pr-12"
        />
        <button
          type="button"
          onClick={() => setVisible((current) => !current)}
          className="absolute inset-y-0 right-0 flex w-12 items-center justify-center text-muted-foreground hover:text-foreground"
          aria-label={visible ? `${label} alanını gizle` : `${label} alanını göster`}
          aria-pressed={visible}
        >
          {visible ? <EyeOff className="size-5" /> : <Eye className="size-5" />}
        </button>
      </div>
      {error && <p id={`${id}-error`} className="text-sm text-destructive">{error}</p>}
    </div>
  )
}

function validatePasswords(password: string, confirmation: string) {
  const fields: Record<string, string> = {}
  const bytes = new TextEncoder().encode(password).length
  if (password.length < 8 || bytes > 72) {
    fields.password = 'Şifre en az 8 karakter olmalı ve 72 baytı aşmamalı.'
  }
  if (password !== confirmation) {
    fields.passwordConfirmation = 'Şifreler eşleşmiyor.'
  }
  return fields
}

function useCountdown(initial = 60) {
  const [remaining, setRemaining] = useState(initial)
  useEffect(() => {
    if (remaining <= 0) return
    const timer = window.setTimeout(() => setRemaining((current) => current - 1), 1000)
    return () => window.clearTimeout(timer)
  }, [remaining])
  return { remaining, restart: () => setRemaining(60) }
}

function ResendVerification({ email, startCountdown = true }: { email: string; startCountdown?: boolean }) {
  const [address, setAddress] = useState(email)
  const [sending, setSending] = useState(false)
  const [message, setMessage] = useState<string | null>(null)
  const [error, setError] = useState<string | null>(null)
  const { remaining, restart } = useCountdown(startCountdown ? 60 : 0)
  const { data: config } = useConfig()
  const [localLink, setLocalLink] = useState<string | null>(null)

  async function loadLocalLink(target: string) {
    if (!config?.localMailCaptureEnabled || !target) return
    try {
      const messages = await api.get<{ purpose: string; text: string }[]>(`/api/dev/mail?email=${encodeURIComponent(target)}`)
      const verification = messages.find((item) => item.purpose === 'EMAIL_VERIFICATION')
      const match = verification?.text.match(/https?:\/\/\S+/)
      setLocalLink(match ? match[0] : null)
    } catch {
      setLocalLink(null)
    }
  }

  useEffect(() => {
    void loadLocalLink(address)
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [config?.localMailCaptureEnabled])

  async function resend(event?: React.FormEvent) {
    event?.preventDefault()
    if (sending || remaining > 0) return
    setSending(true)
    setError(null)
    setMessage(null)
    try {
      const result = await api.post<{ message: string }>('/api/auth/email-verification/resend', { email: address.trim() })
      setMessage(result.message)
      restart()
      sessionStorage.setItem(PENDING_EMAIL_KEY, address.trim())
      await loadLocalLink(address.trim())
    } catch (err) {
      setError(errorMessage(err))
    } finally {
      setSending(false)
    }
  }

  return (
    <form onSubmit={resend} className="space-y-3">
      {!email && (
        <div className="space-y-2">
          <Label htmlFor="resend-email">E-posta</Label>
          <Input id="resend-email" type="email" value={address} onChange={(event) => setAddress(event.target.value)} required autoComplete="email" />
        </div>
      )}
      <Button type="submit" variant="outline" className="w-full" disabled={sending || remaining > 0 || !address.trim()}>
        {sending && <Loader2 className="animate-spin" />}
        {remaining > 0 ? `Yeniden gönder (${remaining} sn)` : 'Doğrulama e-postasını yeniden gönder'}
      </Button>
      {message && <p role="status" className="rounded-2xl bg-secondary p-3 text-sm">{message}</p>}
      {error && <p role="alert" className="rounded-2xl bg-destructive/10 p-3 text-sm text-destructive">{error}</p>}
      {localLink && (
        <p className="rounded-2xl border border-dashed border-border p-3 text-sm">
          Yerel geliştirme:{' '}
          <a className="break-all text-brand underline underline-offset-4" href={localLink}>doğrulama bağlantısını aç</a>
        </p>
      )}
    </form>
  )
}

export function VerificationPendingPage() {
  const [params] = useSearchParams()
  const stored = sessionStorage.getItem(PENDING_EMAIL_KEY) ?? ''
  const email = params.get('eposta') ?? stored

  useEffect(() => {
    if (email) sessionStorage.setItem(PENDING_EMAIL_KEY, email)
  }, [email])

  return (
    <PageFrame
      title="E-postanı kontrol et"
      description="E-posta adresine bir doğrulama bağlantısı gönderdik. Hesabını oluşturmak için gelen kutunu kontrol et."
    >
      {email && <p className="break-all text-sm text-muted-foreground">Bağlantının gönderildiği adres: {email}</p>}
      <p className="text-sm leading-relaxed text-muted-foreground">
        Bağlantı 24 saat boyunca geçerlidir. Bağlantıyı bu cihazda veya başka bir cihazda açıp şifreni belirleyebilirsin.
      </p>
      <ResendVerification email={email} />
      <p className="text-center text-sm">
        <Link to="/giris" className="text-brand underline underline-offset-4">Giriş sayfasına dön</Link>
      </p>
    </PageFrame>
  )
}

function TokenProblem({ state, kind }: { state: TokenState; kind: 'verification' | 'reset' }) {
  const verification = kind === 'verification'
  const text = state === 'EXPIRED'
    ? 'Bu bağlantının süresi dolmuş.'
    : state === 'CONSUMED'
      ? 'Bu bağlantı daha önce kullanılmış veya artık geçerli değil.'
      : 'Bu bağlantı geçersiz.'
  return (
    <PageFrame title={verification ? 'E-posta doğrulama' : 'Şifre sıfırlama'} description={text}>
      {verification && <ResendVerification email={sessionStorage.getItem(PENDING_EMAIL_KEY) ?? ''} startCountdown={false} />}
      {!verification && (
        <Button asChild variant="brand" className="w-full">
          <Link to="/sifremi-unuttum">Yeni sıfırlama bağlantısı iste</Link>
        </Button>
      )}
      <p className="text-center text-sm">
        <Link to="/giris" className="text-brand underline underline-offset-4">Giriş sayfasına dön</Link>
      </p>
    </PageFrame>
  )
}

function useTokenStatus(path: string, token: string) {
  const [state, setState] = useState<TokenState>(token ? 'loading' : 'INVALID')
  const [username, setUsername] = useState<string | null>(null)
  useEffect(() => {
    if (!token) return
    let active = true
    api.post<{ status: Exclude<TokenState, 'loading' | 'success'>; username?: string | null }>(path, { token })
      .then((result) => {
        if (active) {
          setState(result.status)
          setUsername(result.username ?? null)
        }
      })
      .catch(() => {
        if (active) setState('INVALID')
      })
    return () => {
      active = false
    }
  }, [path, token])
  return [state, setState, username] as const
}

function statusFromError(error: unknown): TokenState | null {
  if (!(error instanceof ApiError)) return null
  if (error.code === 'TOKEN_EXPIRED') return 'EXPIRED'
  if (error.code === 'TOKEN_USED') return 'CONSUMED'
  if (error.code === 'TOKEN_INVALID') return 'INVALID'
  return null
}

export function VerifyEmailPage() {
  const token = useFragmentToken()
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const [state, setState, proposedUsername] = useTokenStatus('/api/auth/email-verification/status', token)
  const [username, setUsername] = useState('')
  const [usernameEdited, setUsernameEdited] = useState(false)
  const [password, setPassword] = useState('')
  const [confirmation, setConfirmation] = useState('')
  const [fields, setFields] = useState<Record<string, string>>({})
  const [error, setError] = useState<string | null>(null)
  const [submitting, setSubmitting] = useState(false)
  const submittingRef = useRef(false)
  const selectedUsername = usernameEdited ? username : proposedUsername ?? username

  async function submit(event: React.FormEvent) {
    event.preventDefault()
    if (submittingRef.current) return
    submittingRef.current = true
    const validation = validatePasswords(password, confirmation)
    if (!selectedUsername.trim()) {
      validation.username = 'Kullanıcı adı gerekli.'
    }
    setFields(validation)
    if (Object.keys(validation).length > 0) {
      submittingRef.current = false
      return
    }
    setSubmitting(true)
    setError(null)
    try {
      const result = await api.post<Me & { loginRequired?: boolean; message?: string }>('/api/auth/email-verification/confirm', {
        token,
        username: selectedUsername.trim(),
        password,
        passwordConfirmation: confirmation,
      })
      sessionStorage.removeItem(PENDING_EMAIL_KEY)
      forgetToken()
      if (result.loginRequired || !result.authenticated) {
        if (selectedUsername.trim()) markWelcomeAfterLogin(selectedUsername.trim())
        navigate('/giris?hesap=olusturuldu', { replace: true })
        return
      }
      queryClient.setQueryData(['me'], result)
      if (result.onboarded && result.profile?.username) {
        markWelcomePending(result.profile.username)
        navigate('/hos-geldin', { replace: true })
        return
      }
      navigate('/baslangic', { replace: true })
    } catch (err) {
      const tokenState = statusFromError(err)
      if (tokenState) {
        setState(tokenState)
      } else {
        if (err instanceof ApiError) setFields(err.fields)
        setError(errorMessage(err))
      }
    } finally {
      submittingRef.current = false
      setSubmitting(false)
    }
  }

  if (state === 'loading') {
    return (
      <PageFrame title="E-posta doğrulama">
        <p className="flex items-center justify-center gap-2 text-muted-foreground" role="status" aria-live="polite">
          <Loader2 className="size-4 animate-spin" /> Bağlantı kontrol ediliyor...
        </p>
      </PageFrame>
    )
  }
  if (state !== 'VALID') {
    return <TokenProblem state={state} kind="verification" />
  }

  return (
    <PageFrame
      title="Hesabını tamamla"
      description="Şifreni belirle ve ask kullanmaya başla."
    >
      <form onSubmit={submit} className="space-y-4" noValidate>
        <UsernameField
          value={selectedUsername}
          onChange={(value) => {
            setUsernameEdited(true)
            setUsername(value)
          }}
          error={fields.username}
        />
        {proposedUsername && (
          <p className="text-xs text-muted-foreground">
            Kayıt sırasında seçilen kullanıcı adı: <span className="font-semibold text-foreground">@{proposedUsername}</span>. İstersen değiştirebilirsin.
          </p>
        )}
        <PasswordField
          id="verify-password"
          label="Şifre"
          value={password}
          onChange={setPassword}
          autoComplete="new-password"
          error={fields.password}
          describedBy="verify-password-help"
        />
        <p id="verify-password-help" className="text-xs text-muted-foreground">En az 8 karakter.</p>
        <PasswordField
          id="verify-password-confirmation"
          label="Şifre tekrarı"
          value={confirmation}
          onChange={setConfirmation}
          autoComplete="new-password"
          error={fields.passwordConfirmation}
        />
        {error && !fields.username && !fields.password && !fields.passwordConfirmation && (
          <p role="alert" className="rounded-2xl bg-destructive/10 p-3 text-sm text-destructive">{error}</p>
        )}
        <Button type="submit" variant="brand" size="lg" className="w-full" disabled={submitting}>
          {submitting && <Loader2 className="animate-spin" />}
          Hesabımı oluştur
        </Button>
      </form>
    </PageFrame>
  )
}

export function ForgotPasswordPage() {
  const [email, setEmail] = useState('')
  const [sending, setSending] = useState(false)
  const [message, setMessage] = useState<string | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [fieldError, setFieldError] = useState<string | null>(null)
  const { remaining, restart } = useCountdown(0)
  const { data: config } = useConfig()
  const [localLink, setLocalLink] = useState<string | null>(null)

  async function submit(event: React.FormEvent) {
    event.preventDefault()
    if (sending || remaining > 0) return
    setSending(true)
    setError(null)
    setFieldError(null)
    try {
      const result = await api.post<{ message: string }>('/api/auth/password-reset/request', { email: email.trim() })
      setMessage(result.message)
      restart()
      if (config?.localMailCaptureEnabled) {
        const messages = await api.get<{ purpose: string; text: string }[]>(`/api/dev/mail?email=${encodeURIComponent(email.trim())}`)
        const reset = messages.find((item) => item.purpose === 'PASSWORD_RESET')
        const match = reset?.text.match(/https?:\/\/\S+/)
        setLocalLink(match ? match[0] : null)
      }
    } catch (err) {
      if (err instanceof ApiError && err.fields.email) setFieldError(err.fields.email)
      setError(errorMessage(err))
    } finally {
      setSending(false)
    }
  }

  return (
    <PageFrame
      title="Şifreni mi unuttun?"
      description="E-posta adresini gir. Hesabın varsa şifre sıfırlama bağlantısı gönderilir."
    >
      <form onSubmit={submit} className="space-y-4">
        <div className="space-y-2">
          <Label htmlFor="forgot-email">E-posta</Label>
          <Input
            id="forgot-email"
            type="email"
            value={email}
            onChange={(event) => setEmail(event.target.value)}
            required
            autoComplete="email"
            aria-invalid={Boolean(fieldError)}
            aria-describedby={fieldError ? 'forgot-email-error' : undefined}
          />
          {fieldError && <p id="forgot-email-error" className="text-sm text-destructive">{fieldError}</p>}
        </div>
        {message && <p role="status" className="rounded-2xl bg-secondary p-3 text-sm">{message}</p>}
        {error && !fieldError && <p role="alert" className="rounded-2xl bg-destructive/10 p-3 text-sm text-destructive">{error}</p>}
        {localLink && (
          <p className="rounded-2xl border border-dashed border-border p-3 text-sm">
            Yerel geliştirme:{' '}
            <a className="break-all text-brand underline underline-offset-4" href={localLink}>şifre sıfırlama bağlantısını aç</a>
          </p>
        )}
        <Button type="submit" variant="brand" size="lg" className="w-full" disabled={sending || remaining > 0}>
          {sending && <Loader2 className="animate-spin" />}
          {remaining > 0 ? `Tekrar gönder (${remaining} sn)` : 'Sıfırlama bağlantısı gönder'}
        </Button>
      </form>
      <p className="text-center text-sm">
        <Link to="/giris" className="text-brand underline underline-offset-4">Giriş sayfasına dön</Link>
      </p>
    </PageFrame>
  )
}

export function ResetPasswordPage() {
  const token = useFragmentToken()
  const navigate = useNavigate()
  const [state, setState] = useTokenStatus('/api/auth/password-reset/status', token)
  const [password, setPassword] = useState('')
  const [confirmation, setConfirmation] = useState('')
  const [fields, setFields] = useState<Record<string, string>>({})
  const [error, setError] = useState<string | null>(null)
  const [submitting, setSubmitting] = useState(false)

  useEffect(() => {
    if (state !== 'success') return
    const timer = window.setTimeout(() => navigate('/giris?sifre=guncellendi', { replace: true }), 2500)
    return () => window.clearTimeout(timer)
  }, [state, navigate])

  async function submit(event: React.FormEvent) {
    event.preventDefault()
    if (submitting) return
    const validation = validatePasswords(password, confirmation)
    setFields(validation)
    if (Object.keys(validation).length > 0) return
    setSubmitting(true)
    setError(null)
    try {
      await api.post('/api/auth/password-reset/confirm', {
        token,
        password,
        passwordConfirmation: confirmation,
      })
      setPassword('')
      setConfirmation('')
      forgetToken()
      setState('success')
    } catch (err) {
      const tokenState = statusFromError(err)
      if (tokenState) {
        setState(tokenState)
      } else {
        if (err instanceof ApiError) setFields(err.fields)
        setError(errorMessage(err))
      }
    } finally {
      setSubmitting(false)
    }
  }

  if (state === 'loading') {
    return (
      <PageFrame title="Şifre sıfırlama">
        <p className="flex items-center justify-center gap-2 text-muted-foreground" role="status" aria-live="polite">
          <Loader2 className="size-4 animate-spin" /> Bağlantı kontrol ediliyor...
        </p>
      </PageFrame>
    )
  }
  if (state === 'success') {
    return (
      <PageFrame title="Şifren güncellendi" description="Yeni şifrenle giriş yapabilirsin. Açık olan diğer oturumlar kapatıldı.">
        <p role="status" className="text-sm text-muted-foreground">Giriş sayfasına yönlendiriliyorsun.</p>
        <Button asChild variant="brand" size="lg" className="w-full">
          <Link to="/giris">Giriş yap</Link>
        </Button>
      </PageFrame>
    )
  }
  if (state !== 'VALID') {
    return <TokenProblem state={state} kind="reset" />
  }

  return (
    <PageFrame title="Yeni şifreni belirle" description="Yeni şifreni gir ve tekrar yazarak onayla.">
      <form onSubmit={submit} className="space-y-4" noValidate>
        <PasswordField
          id="reset-password"
          label="Yeni şifre"
          value={password}
          onChange={setPassword}
          autoComplete="new-password"
          error={fields.password}
          describedBy="reset-password-help"
        />
        <p id="reset-password-help" className="text-xs text-muted-foreground">En az 8 karakter.</p>
        <PasswordField
          id="reset-password-confirmation"
          label="Yeni şifre tekrarı"
          value={confirmation}
          onChange={setConfirmation}
          autoComplete="new-password"
          error={fields.passwordConfirmation}
        />
        {error && <p role="alert" className="rounded-2xl bg-destructive/10 p-3 text-sm text-destructive">{error}</p>}
        <Button type="submit" variant="brand" size="lg" className="w-full" disabled={submitting}>
          {submitting && <Loader2 className="animate-spin" />}
          Şifremi güncelle
        </Button>
      </form>
    </PageFrame>
  )
}
