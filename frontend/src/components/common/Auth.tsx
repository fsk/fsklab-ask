import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Loader2 } from 'lucide-react'
import { toast } from 'sonner'
import { api, errorMessage } from '@/lib/api'
import type { AppConfig, Me } from '@/lib/types'
import { Button } from '@/components/ui/button'
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { Input, Label } from '@/components/ui/form'
import { Link, useNavigate } from 'react-router-dom'
import { useQueryClient } from '@tanstack/react-query'

export function useConfig() {
  return useQuery({
    queryKey: ['config'],
    queryFn: () => api.get<AppConfig>('/api/config'),
    staleTime: 5 * 60 * 1000,
  })
}

export function useMe() {
  return useQuery({
    queryKey: ['me'],
    queryFn: () => api.get<Me>('/api/auth/me'),
    staleTime: 30 * 1000,
  })
}

export function LoginButton({
  label = 'Ücretsiz profilini oluştur',
  className,
  to = '/giris?kayit=1',
}: {
  label?: string
  className?: string
  to?: string
}) {
  return (
    <Button size="lg" variant="brand" className={className} asChild>
      <Link to={to}>{label}</Link>
    </Button>
  )
}

export function DevLoginButton() {
  const { data: config } = useConfig()
  const [open, setOpen] = useState(false)
  if (!config?.devLoginEnabled) return null

  return (
    <>
      <button
        type="button"
        onClick={() => setOpen(true)}
        className="text-sm text-muted-foreground underline-offset-4 hover:underline"
      >
        Geliştirme hesabıyla giriş yap
      </button>
      <DevLoginDialog open={open} onOpenChange={setOpen} />
    </>
  )
}

function DevLoginDialog({ open, onOpenChange }: { open: boolean; onOpenChange: (open: boolean) => void }) {
  const [email, setEmail] = useState('gelistirici@example.com')
  const [name, setName] = useState('Geliştirici')
  const [loading, setLoading] = useState(false)
  const navigate = useNavigate()
  const queryClient = useQueryClient()

  async function submit(event: React.FormEvent) {
    event.preventDefault()
    setLoading(true)
    try {
      const me = await api.post<Me>('/api/auth/dev-login', { email, name })
      queryClient.setQueryData(['me'], me)
      onOpenChange(false)
      navigate(me.onboarded ? '/panel' : '/baslangic')
    } catch (error) {
      toast.error(errorMessage(error))
    } finally {
      setLoading(false)
    }
  }

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>Geliştirme girişi</DialogTitle>
          <DialogDescription>
            Bu giriş yalnızca yerel geliştirme ortamında kullanılabilir ve üretimde devre dışıdır.
          </DialogDescription>
        </DialogHeader>
        <form onSubmit={submit} className="space-y-4">
          <div className="space-y-2">
            <Label htmlFor="dev-email">E-posta</Label>
            <Input id="dev-email" type="email" value={email} onChange={(e) => setEmail(e.target.value)} required autoComplete="email" />
          </div>
          <div className="space-y-2">
            <Label htmlFor="dev-name">Ad</Label>
            <Input id="dev-name" value={name} onChange={(e) => setName(e.target.value)} maxLength={80} />
          </div>
          <Button type="submit" className="w-full" disabled={loading}>
            {loading && <Loader2 className="animate-spin" />} Giriş yap
          </Button>
        </form>
      </DialogContent>
    </Dialog>
  )
}
