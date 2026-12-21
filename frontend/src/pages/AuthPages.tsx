import { useRef, useState } from 'react'
import { Link, Navigate, useNavigate, useSearchParams } from 'react-router-dom'
import { useQueryClient } from '@tanstack/react-query'
import { Eye, EyeOff, Loader2 } from 'lucide-react'
import { DevLoginButton, useMe } from '@/components/common/Auth'
import { ApiError, api, errorMessage } from '@/lib/api'
import type { Me } from '@/lib/types'
import { Button } from '@/components/ui/button'
import { Input, Label } from '@/components/ui/form'
import { cn } from '@/lib/utils'
import { UsernameField } from '@/pages/SettingsPage'
import { consumeWelcomeAfterLogin, markWelcomePending } from '@/components/share/socialSharing'

export function LoginPage() {
  const { data: me, isLoading } = useMe()
  const [params, setParams] = useSearchParams()
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const registerMode = params.get('kayit') === '1'

  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [username, setUsername] = useState('')
  const [loading, setLoading] = useState(false)
  const submitting = useRef(false)
  const [passwordVisible, setPasswordVisible] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [fields, setFields] = useState<Record<string, string>>({})
  const [verificationRequired, setVerificationRequired] = useState(false)
  const resetCompleted = params.get('sifre') === 'guncellendi'
  const accountCreated = params.get('hesap') === 'olusturuldu'

  if (!isLoading && me?.authenticated) {
    return <Navigate to={me.onboarded ? '/panel' : '/baslangic'} replace />
  }

  function switchMode(register: boolean) {
    setError(null)
    setFields({})
    setParams(register ? { kayit: '1' } : {}, { replace: true })
  }

  async function submit(event: React.FormEvent) {
    event.preventDefault()
    if (submitting.current) return
    submitting.current = true
    setLoading(true)
    setError(null)
    setFields({})
    setVerificationRequired(false)
    try {
      if (registerMode) {
        await api.post('/api/auth/register', { email: email.trim(), username: username.trim() })
        sessionStorage.setItem('ask.pendingVerificationEmail', email.trim().toLowerCase())
        navigate(`/eposta-dogrulama-bekleniyor?eposta=${encodeURIComponent(email.trim().toLowerCase())}`, { replace: true })
        return
      }
      const result = await api.post<Me>('/api/auth/login', { email: email.trim(), password })
      queryClient.setQueryData(['me'], result)
      if (result.onboarded && consumeWelcomeAfterLogin(result.profile?.username)) {
        if (result.profile?.username) markWelcomePending(result.profile.username)
        navigate('/hos-geldin', { replace: true })
        return
      }
      navigate(result.onboarded ? '/panel' : '/baslangic', { replace: true })
    } catch (err) {
      if (err instanceof ApiError) {
        setFields(err.fields)
        setVerificationRequired(err.code === 'EMAIL_NOT_VERIFIED')
      }
      setError(errorMessage(err))
    } finally {
      submitting.current = false
      setLoading(false)
    }
  }

  return (
    <div className="mx-auto max-w-md py-8 sm:py-16">
      <div className="text-center">
        <div className="mx-auto mb-6 flex size-16 items-center justify-center rounded-[20px] bg-brand font-serif text-4xl font-bold text-white" aria-hidden>?</div>
        <h1 className="font-serif text-4xl font-bold tracking-tight">ask'e hoş geldin</h1>
        <p className="mt-3 leading-relaxed text-muted-foreground">
          Anonim mesajlar almak için profilini oluştur. Giriş yalnızca profil sahipleri içindir; anonim mesaj göndermek için giriş gerekmez.
        </p>
      </div>

      <div className="mt-8 grid grid-cols-2 rounded-full border border-border bg-card p-1" role="tablist" aria-label="Giriş veya kayıt">
        <button
          type="button"
          role="tab"
          aria-selected={!registerMode}
          onClick={() => switchMode(false)}
          className={cn('min-h-10 rounded-full text-sm font-semibold transition-colors', !registerMode ? 'bg-primary text-primary-foreground' : 'text-muted-foreground')}
        >
          Giriş yap
        </button>
        <button
          type="button"
          role="tab"
          aria-selected={registerMode}
          onClick={() => switchMode(true)}
          className={cn('min-h-10 rounded-full text-sm font-semibold transition-colors', registerMode ? 'bg-primary text-primary-foreground' : 'text-muted-foreground')}
        >
          Kayıt ol
        </button>
      </div>

      <form onSubmit={submit} className="mt-4 space-y-4 rounded-3xl border border-border bg-card p-5 sm:p-6">
        {registerMode && (
          <UsernameField value={username} onChange={setUsername} error={fields.username} />
        )}
        <div className="space-y-2">
          <Label htmlFor="auth-email">{registerMode ? 'E-posta' : 'E-posta veya kullanıcı adı'}</Label>
          <Input
            id="auth-email"
            type={registerMode ? 'email' : 'text'}
            value={email}
            onChange={(e) => setEmail(e.target.value)}
            required
            autoComplete={registerMode ? 'email' : 'username'}
            inputMode={registerMode ? 'email' : 'text'}
            enterKeyHint={registerMode ? 'go' : 'next'}
            autoCapitalize="none"
            spellCheck={false}
            aria-invalid={Boolean(fields.email)}
          />
          {fields.email && <p className="text-sm text-destructive">{fields.email}</p>}
        </div>
        {!registerMode && (
        <div className="space-y-2">
          <Label htmlFor="auth-password">Şifre</Label>
          <div className="relative">
          <Input
            id="auth-password"
            type={passwordVisible ? 'text' : 'password'}
            className="pr-12"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            required
            minLength={registerMode ? 8 : undefined}
            autoComplete={registerMode ? 'new-password' : 'current-password'}
            aria-invalid={Boolean(fields.password)}
            aria-describedby={registerMode ? 'auth-password-help' : undefined}
          />
          <button
            type="button"
            onClick={() => setPasswordVisible((current) => !current)}
            className="absolute inset-y-0 right-0 flex w-12 items-center justify-center text-muted-foreground hover:text-foreground"
            aria-label={passwordVisible ? 'Şifreyi gizle' : 'Şifreyi göster'}
            aria-pressed={passwordVisible}
          >
            {passwordVisible ? <EyeOff className="size-5" /> : <Eye className="size-5" />}
          </button>
        </div>
        {!registerMode && (
          <div className="flex justify-end">
            <Link to="/sifremi-unuttum" className="text-sm text-brand underline-offset-4 hover:underline">Şifremi unuttum</Link>
          </div>
        )}
          {registerMode && <p id="auth-password-help" className="text-xs text-muted-foreground">En az 8 karakter.</p>}
          {fields.password && <p className="text-sm text-destructive">{fields.password}</p>}
        </div>
        )}

        {accountCreated && !registerMode && !error && (
          <p role="status" className="rounded-2xl bg-secondary p-3 text-sm">Hesabın oluşturuldu. Devam etmek için giriş yap.</p>
        )}

        {resetCompleted && !registerMode && !error && (
          <p role="status" className="rounded-2xl bg-secondary p-3 text-sm">Şifren güncellendi. Yeni şifrenle giriş yapabilirsin.</p>
        )}

        {error && !fields.email && !fields.password && !fields.username && (
          <div role="alert" className="space-y-2 rounded-2xl bg-destructive/10 p-3 text-sm text-destructive">
            <p>{error}</p>
            {verificationRequired && (
              <Link
                to={email.includes('@')
                  ? `/eposta-dogrulama-bekleniyor?eposta=${encodeURIComponent(email.trim().toLowerCase())}`
                  : '/eposta-dogrulama-bekleniyor'}
                className="inline-block font-semibold underline underline-offset-4"
              >
                Doğrulama e-postasını yeniden gönder
              </Link>
            )}
          </div>
        )}

        <Button type="submit" variant="brand" size="lg" className="w-full" disabled={loading}>
          {loading && <Loader2 className="animate-spin" />}
          {registerMode ? 'Devam et' : 'Giriş yap'}
        </Button>
      </form>

      <div className="mt-5 flex justify-center">
        <DevLoginButton />
      </div>

      <p className="mt-8 text-center text-xs leading-relaxed text-muted-foreground">
        Devam ederek <Link to="/kosullar" className="underline underline-offset-4">kullanım koşullarını</Link> ve{' '}
        <Link to="/gizlilik" className="underline underline-offset-4">gizlilik açıklamasını</Link> kabul etmiş olursun.
      </p>
    </div>
  )
}
