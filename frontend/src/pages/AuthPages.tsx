import { useState } from 'react'
import { Link, Navigate, useNavigate, useSearchParams } from 'react-router-dom'
import { useQueryClient } from '@tanstack/react-query'
import { Loader2 } from 'lucide-react'
import { DevLoginButton, useMe } from '@/components/common/Auth'
import { ApiError, api, errorMessage } from '@/lib/api'
import type { Me } from '@/lib/types'
import { Button } from '@/components/ui/button'
import { Input, Label } from '@/components/ui/form'
import { cn } from '@/lib/utils'

export function LoginPage() {
  const { data: me, isLoading } = useMe()
  const [params, setParams] = useSearchParams()
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const registerMode = params.get('kayit') === '1'

  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [name, setName] = useState('')
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [fields, setFields] = useState<Record<string, string>>({})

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
    setLoading(true)
    setError(null)
    setFields({})
    try {
      const result = registerMode
        ? await api.post<Me>('/api/auth/register', { email: email.trim(), password, name: name.trim() })
        : await api.post<Me>('/api/auth/login', { email: email.trim(), password })
      queryClient.setQueryData(['me'], result)
      navigate(result.onboarded ? '/panel' : '/baslangic', { replace: true })
    } catch (err) {
      if (err instanceof ApiError) setFields(err.fields)
      setError(errorMessage(err))
    } finally {
      setLoading(false)
    }
  }

  return (
    <div className="mx-auto max-w-md py-8 sm:py-16">
      <div className="text-center">
        <div className="mx-auto mb-6 flex size-16 items-center justify-center rounded-[20px] bg-brand font-serif text-4xl font-bold text-white" aria-hidden>?</div>
        <h1 className="font-serif text-4xl font-bold tracking-tight">Ask'e hoş geldin</h1>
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
          <div className="space-y-2">
            <Label htmlFor="auth-name">Ad</Label>
            <Input id="auth-name" value={name} onChange={(e) => setName(e.target.value)} maxLength={80} autoComplete="name" />
          </div>
        )}
        <div className="space-y-2">
          <Label htmlFor="auth-email">E-posta</Label>
          <Input
            id="auth-email"
            type="email"
            value={email}
            onChange={(e) => setEmail(e.target.value)}
            required
            autoComplete="email"
            aria-invalid={Boolean(fields.email)}
          />
          {fields.email && <p className="text-sm text-destructive">{fields.email}</p>}
        </div>
        <div className="space-y-2">
          <Label htmlFor="auth-password">Şifre</Label>
          <Input
            id="auth-password"
            type="password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            required
            minLength={registerMode ? 8 : undefined}
            autoComplete={registerMode ? 'new-password' : 'current-password'}
            aria-invalid={Boolean(fields.password)}
            aria-describedby={registerMode ? 'auth-password-help' : undefined}
          />
          {registerMode && <p id="auth-password-help" className="text-xs text-muted-foreground">En az 8 karakter.</p>}
          {fields.password && <p className="text-sm text-destructive">{fields.password}</p>}
        </div>

        {error && !fields.email && !fields.password && (
          <p role="alert" className="rounded-2xl bg-destructive/10 p-3 text-sm text-destructive">{error}</p>
        )}

        <Button type="submit" variant="brand" size="lg" className="w-full" disabled={loading}>
          {loading && <Loader2 className="animate-spin" />}
          {registerMode ? 'Hesap oluştur' : 'Giriş yap'}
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
