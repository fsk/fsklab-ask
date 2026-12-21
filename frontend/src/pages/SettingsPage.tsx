import { useEffect, useRef, useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowLeft, ImagePlus, Loader2, LogOut, Trash2 } from 'lucide-react'
import { toast } from 'sonner'
import { api, ApiError, errorMessage, queryString } from '@/lib/api'
import { VISIBILITY_OPTIONS, type BlockedSender, type OwnerProfile, type VisibilityMode } from '@/lib/types'
import { cn, formatRelative } from '@/lib/utils'
import { Button } from '@/components/ui/button'
import { FieldError, Input, Label, Switch, Textarea } from '@/components/ui/form'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { UserAvatar } from '@/components/common/Avatar'
import { useMe } from '@/components/common/Auth'

export function UsernameField({
  value,
  onChange,
  error,
}: {
  value: string
  onChange: (value: string) => void
  error?: string | null
}) {
  const [status, setStatus] = useState<{ available: boolean; reason: string | null } | null>(null)
  const [checking, setChecking] = useState(false)

  useEffect(() => {
    if (value.length < 1) {
      setStatus(null)
      return
    }
    setChecking(true)
    const timer = setTimeout(() => {
      api
        .get<{ available: boolean; reason: string | null }>(`/api/public/usernames/${encodeURIComponent(value)}/availability${queryString({})}`)
        .then(setStatus)
        .catch(() => setStatus(null))
        .finally(() => setChecking(false))
    }, 350)
    return () => clearTimeout(timer)
  }, [value])

  const unavailableReason = status && !status.available ? status.reason : null
  const message = error ?? unavailableReason

  let helpClass = 'text-muted-foreground'
  if (message) {
    helpClass = 'text-destructive'
  } else if (status?.available) {
    helpClass = 'text-emerald-700 dark:text-emerald-300'
  }

  let helpText = '1–30 karakter; harf, rakam ve alt çizgi. En az bir harf içermelidir. Profil bağlantın bu adla oluşturulur.'
  if (message) {
    helpText = message
  } else if (checking) {
    helpText = 'Kontrol ediliyor…'
  } else if (status?.available) {
    helpText = 'Bu kullanıcı adı kullanılabilir.'
  }

  return (
    <div className="space-y-2">
      <Label htmlFor="username">Kullanıcı adı</Label>
      <div className="relative">
        <span className="pointer-events-none absolute left-4 top-1/2 -translate-y-1/2 text-muted-foreground">@</span>
        <Input
          id="username"
          value={value}
          onChange={(event) => onChange(event.target.value)}
          className="pl-9"
          minLength={1}
          pattern="(?=.*[A-Za-z])[A-Za-z0-9_]{1,30}"
          title="1–30 karakter; yalnızca harf, rakam ve alt çizgi. En az bir harf içermelidir."
          maxLength={30}
          autoComplete="username"
          autoCapitalize="none"
          autoCorrect="off"
          spellCheck={false}
          aria-invalid={Boolean(message)}
          aria-describedby="username-help"
          required
        />
      </div>
      <p id="username-help" className={cn('text-xs', helpClass)}>
        {helpText}
      </p>
    </div>
  )
}

function ProfileFields({
  displayName,
  setDisplayName,
  biography,
  setBiography,
  prompt,
  setPrompt,
}: {
  displayName: string
  setDisplayName: (value: string) => void
  biography: string
  setBiography: (value: string) => void
  prompt: string
  setPrompt: (value: string) => void
}) {
  return (
    <>
      <div className="space-y-2">
        <Label htmlFor="displayName">Görünen ad</Label>
        <Input id="displayName" value={displayName} onChange={(e) => setDisplayName(e.target.value)} maxLength={50} required />
      </div>
      <div className="space-y-2">
        <Label htmlFor="biography">Kısa biyografi <span className="font-normal text-muted-foreground">(isteğe bağlı)</span></Label>
        <Textarea id="biography" value={biography} onChange={(e) => setBiography(e.target.value)} maxLength={200} className="min-h-20" />
        <p className="text-right text-xs text-muted-foreground">{Array.from(biography).length}/200</p>
      </div>
      <div className="space-y-2">
        <Label htmlFor="prompt">Anonim soru metni</Label>
        <Input id="prompt" value={prompt} onChange={(e) => setPrompt(e.target.value)} maxLength={160} placeholder="Bana anonim olarak bir şey sor..." />
        <p className="text-xs text-muted-foreground">Ziyaretçilerin mesaj kutusunda görünecek yönlendirme metni.</p>
      </div>
    </>
  )
}

export function OnboardingPage() {
  const { data: me } = useMe()
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const [username, setUsername] = useState('')
  const [displayName, setDisplayName] = useState('')
  const [biography, setBiography] = useState('')
  const [prompt, setPrompt] = useState('Bana anonim olarak bir şey sor...')
  const [loading, setLoading] = useState(false)
  const [errors, setErrors] = useState<Record<string, string>>({})
  const initialized = useRef(false)

  useEffect(() => {
    if (me?.user?.name && !initialized.current) {
      setDisplayName(me.user.name)
      initialized.current = true
    }
    if (me?.onboarded) navigate('/panel', { replace: true })
  }, [me, navigate])

  async function submit(event: React.FormEvent) {
    event.preventDefault()
    setLoading(true)
    setErrors({})
    try {
      const profile = await api.post<OwnerProfile>('/api/auth/onboarding', {
        username,
        displayName,
        biography,
        questionPrompt: prompt,
      })
      await queryClient.invalidateQueries({ queryKey: ['me'] })
      toast.success('Profilin hazır!')
      navigate(`/${profile.username}`, { replace: true })
    } catch (error) {
      if (error instanceof ApiError) setErrors({ ...error.fields, form: error.message })
      else setErrors({ form: errorMessage(error) })
    } finally {
      setLoading(false)
    }
  }

  return (
    <div className="mx-auto max-w-lg space-y-6">
      <div>
        <p className="text-sm font-semibold text-brand">Son adım</p>
        <h1 className="mt-1 font-serif text-3xl font-bold">Profilini oluştur</h1>
        <p className="mt-2 text-muted-foreground">Bu bilgiler herkese açık profilinde görünür.</p>
      </div>
      <form onSubmit={submit} className="space-y-5 rounded-3xl border border-border bg-card p-5 sm:p-6">
        <div className="flex items-center gap-4">
          <UserAvatar src={null} name={displayName || 'Profil'} size="lg" />
          <p className="text-sm text-muted-foreground">Profil fotoğrafını oluşturduktan sonra ayarlardan yükleyebilirsin.</p>
        </div>
        <UsernameField value={username} onChange={setUsername} error={errors.username} />
        <ProfileFields
          displayName={displayName}
          setDisplayName={setDisplayName}
          biography={biography}
          setBiography={setBiography}
          prompt={prompt}
          setPrompt={setPrompt}
        />
        <FieldError>{errors.displayName}</FieldError>
        {errors.form && !errors.username && <FieldError>{errors.form}</FieldError>}
        <p className="text-xs leading-relaxed text-muted-foreground">
          Varsayılan olarak gelen mesajlar sen onaylayana kadar yayınlanmaz. Bunu daha sonra ayarlardan değiştirebilirsin.
        </p>
        <Button type="submit" variant="brand" size="lg" className="w-full" disabled={loading}>
          {loading && <Loader2 className="animate-spin" />} Profili oluştur
        </Button>
      </form>
    </div>
  )
}

export function SettingsPage() {
  const { data: me } = useMe()
  const profile = me?.profile
  const queryClient = useQueryClient()
  const navigate = useNavigate()
  const fileInput = useRef<HTMLInputElement>(null)

  const [username, setUsername] = useState('')
  const [displayName, setDisplayName] = useState('')
  const [biography, setBiography] = useState('')
  const [prompt, setPrompt] = useState('')
  const [visibility, setVisibility] = useState<VisibilityMode>('MANUAL_APPROVAL')
  const [enabled, setEnabled] = useState(true)
  const [saving, setSaving] = useState(false)
  const [errors, setErrors] = useState<Record<string, string>>({})
  const [deleteOpen, setDeleteOpen] = useState(false)
  const [confirmation, setConfirmation] = useState('')
  const [loaded, setLoaded] = useState(false)

  const blocked = useQuery({ queryKey: ['blocked-senders'], queryFn: () => api.get<BlockedSender[]>('/api/owner/blocked-senders') })

  useEffect(() => {
    if (profile && !loaded) {
      setUsername(profile.username)
      setDisplayName(profile.displayName)
      setBiography(profile.biography ?? '')
      setPrompt(profile.questionPrompt)
      setVisibility(profile.visibilityMode)
      setEnabled(profile.anonymousMessagesEnabled)
      setLoaded(true)
    }
  }, [profile, loaded])

  async function refresh() {
    await queryClient.invalidateQueries({ queryKey: ['me'] })
    queryClient.invalidateQueries({ queryKey: ['public-profile'] })
  }

  async function saveProfile(event: React.FormEvent) {
    event.preventDefault()
    setSaving(true)
    setErrors({})
    try {
      await api.put('/api/owner/profile', { username, displayName, biography, questionPrompt: prompt })
      await api.put('/api/owner/settings', { visibilityMode: visibility, anonymousMessagesEnabled: enabled })
      await refresh()
      await queryClient.invalidateQueries({ queryKey: ['public-conversations'] })
      await queryClient.invalidateQueries({ queryKey: ['owner-conversations'] })
      await queryClient.invalidateQueries({ queryKey: ['conversation'] })
      await queryClient.invalidateQueries({ queryKey: ['anonymous-inbox'] })
      await queryClient.invalidateQueries({ queryKey: ['profile-search'] })
      toast.success('Ayarlar kaydedildi.')
    } catch (error) {
      if (error instanceof ApiError) setErrors({ ...error.fields, form: error.message })
      toast.error(errorMessage(error))
    } finally {
      setSaving(false)
    }
  }

  async function upload(file: File | undefined) {
    if (!file) return
    const form = new FormData()
    form.append('file', file)
    try {
      await api.upload('/api/auth/avatar', form)
      await refresh()
      toast.success('Profil fotoğrafı güncellendi.')
    } catch (error) {
      toast.error(errorMessage(error))
    } finally {
      if (fileInput.current) fileInput.current.value = ''
    }
  }

  async function avatarAction(path: string, method: 'POST' | 'DELETE', success: string) {
    try {
      if (method === 'POST') await api.post(path)
      else await api.delete(path)
      await refresh()
      toast.success(success)
    } catch (error) {
      toast.error(errorMessage(error))
    }
  }

  async function logout() {
    await api.post('/api/auth/logout').catch(() => undefined)
    queryClient.clear()
    navigate('/')
  }

  async function deleteAccount() {
    try {
      await api.delete('/api/auth/account', { confirmation })
      queryClient.clear()
      toast.success('Hesabın silindi.')
      navigate('/')
    } catch (error) {
      toast.error(errorMessage(error))
    }
  }

  if (!profile) return null

  const confirmationMismatch = confirmation.trim().toLowerCase() !== profile.username.toLowerCase()

  return (
    <div className="space-y-6">
      <Link to="/panel" className="inline-flex min-h-10 items-center gap-1.5 text-sm font-semibold text-muted-foreground hover:text-foreground">
        <ArrowLeft className="size-4" /> Panele dön
      </Link>
      <h1 className="font-serif text-3xl font-bold">Profil ayarları</h1>

      <section className="rounded-3xl border border-border bg-card p-5" aria-labelledby="avatar-title">
        <h2 id="avatar-title" className="mb-4 font-semibold">Profil fotoğrafı</h2>
        <div className="flex flex-wrap items-center gap-4">
          <UserAvatar src={profile.avatarUrl} name={profile.displayName} size="lg" />
          <div className="flex flex-wrap gap-2">
            <input ref={fileInput} type="file" accept="image/png,image/jpeg,image/webp" className="sr-only" id="avatar-file" onChange={(e) => upload(e.target.files?.[0])} />
            <Button variant="outline" size="sm" asChild>
              <label htmlFor="avatar-file" className="cursor-pointer"><ImagePlus /> Fotoğraf yükle</label>
            </Button>
            {profile.avatarUrl && (
              <Button variant="ghost" size="sm" onClick={() => avatarAction('/api/auth/avatar', 'DELETE', 'Profil fotoğrafı kaldırıldı.')}>
                Kaldır
              </Button>
            )}
          </div>
        </div>
        <p className="mt-3 text-xs text-muted-foreground">JPEG, PNG veya WebP, en fazla 5 MB.</p>
      </section>

      <form onSubmit={saveProfile} className="space-y-6">
        <section className="space-y-5 rounded-3xl border border-border bg-card p-5">
          <h2 className="font-semibold">Profil bilgileri</h2>
          <UsernameField value={username} onChange={setUsername} error={errors.username} />
          <ProfileFields displayName={displayName} setDisplayName={setDisplayName} biography={biography} setBiography={setBiography} prompt={prompt} setPrompt={setPrompt} />
        </section>

        <section className="space-y-4 rounded-3xl border border-border bg-card p-5" aria-labelledby="visibility-title">
          <h2 id="visibility-title" className="font-semibold">Görünürlük ve anonim mesajlar</h2>
          <div className="flex items-center justify-between gap-4 rounded-2xl bg-secondary/60 p-4">
            <div>
              <Label htmlFor="messages-enabled">Anonim mesajları kabul et</Label>
              <p className="mt-1 text-xs text-muted-foreground">Kapatırsan yeni anonim mesaj ve yanıt gönderilemez.</p>
            </div>
            <Switch id="messages-enabled" checked={enabled} onCheckedChange={setEnabled} />
          </div>
          <fieldset className="space-y-2">
            <legend className="mb-2 text-sm font-semibold">Yayınlama ayarı</legend>
            {VISIBILITY_OPTIONS.map((option) => (
              <label
                key={option.value}
                className={cn(
                  'flex cursor-pointer gap-3 rounded-2xl border p-4 transition-colors',
                  visibility === option.value ? 'border-brand bg-accent/50' : 'border-border hover:bg-secondary/60',
                )}
              >
                <input
                  type="radio"
                  name="visibility"
                  className="mt-1 accent-[var(--brand)]"
                  checked={visibility === option.value}
                  onChange={() => setVisibility(option.value)}
                />
                <span>
                  <span className="block font-semibold">{option.label}</span>
                  <span className="block text-sm text-muted-foreground">{option.description}</span>
                </span>
              </label>
            ))}
          </fieldset>
        </section>

        <Button type="submit" variant="brand" size="lg" className="w-full" disabled={saving}>
          {saving && <Loader2 className="animate-spin" />} Değişiklikleri kaydet
        </Button>
      </form>

      <section className="rounded-3xl border border-border bg-card p-5" aria-labelledby="blocked-title">
        <h2 id="blocked-title" className="font-semibold">Engellenen anonim göndericiler</h2>
        <p className="mt-1 text-sm text-muted-foreground">Engellenen göndericilerin kimliği gösterilmez.</p>
        {blocked.data?.length === 0 && <p className="mt-4 text-sm text-muted-foreground">Engellenmiş gönderici yok.</p>}
        <ul className="mt-3 divide-y divide-border">
          {blocked.data?.map((item, index) => (
            <li key={item.id} className="flex items-center justify-between gap-3 py-3 text-sm">
              <span>
                Anonim gönderici {index + 1}
                <span className="block text-xs text-muted-foreground">{formatRelative(item.createdAt)}</span>
              </span>
              <Button
                variant="outline"
                size="sm"
                onClick={async () => {
                  await api.delete(`/api/owner/blocked-senders/${item.id}`)
                  queryClient.invalidateQueries({ queryKey: ['blocked-senders'] })
                  queryClient.invalidateQueries({ queryKey: ['owner-conversations'] })
                  toast.success('Engel kaldırıldı.')
                }}
              >
                Engeli kaldır
              </Button>
            </li>
          ))}
        </ul>
      </section>

      <section className="space-y-3 rounded-3xl border border-border bg-card p-5">
        <h2 className="font-semibold">Hesap</h2>
        {me?.user?.email && <p className="text-sm text-muted-foreground">Giriş yapılan hesap: {me.user.email}</p>}
        <div className="flex flex-wrap gap-2">
          <Button variant="outline" onClick={logout}><LogOut /> Çıkış yap</Button>
          <Button variant="ghost" className="text-destructive" onClick={() => setDeleteOpen(true)}><Trash2 /> Hesabı sil</Button>
        </div>
      </section>

      <Dialog open={deleteOpen} onOpenChange={setDeleteOpen}>
        <DialogContent>
          <DialogHeader>
            <DialogTitle>Hesabını sil</DialogTitle>
            <DialogDescription>
              Profilin, aldığın konuşmalar ve ayarların kalıcı olarak silinir. Onaylamak için kullanıcı adını yaz: <strong>{profile.username}</strong>
            </DialogDescription>
          </DialogHeader>
          <Label htmlFor="delete-confirmation" className="sr-only">Kullanıcı adı</Label>
          <Input id="delete-confirmation" value={confirmation} onChange={(e) => setConfirmation(e.target.value)} autoComplete="off" />
          <DialogFooter>
            <Button variant="ghost" onClick={() => setDeleteOpen(false)}>Vazgeç</Button>
            <Button variant="destructive" disabled={confirmationMismatch} onClick={deleteAccount}>
              Hesabı kalıcı olarak sil
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </div>
  )
}
