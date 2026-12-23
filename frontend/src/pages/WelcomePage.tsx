import { lazy, Suspense, useState } from 'react'
import { Link, Navigate } from 'react-router-dom'
import { Check, Copy } from 'lucide-react'
import { toast } from 'sonner'
import { useMe } from '@/components/common/Auth'
import { UserAvatar } from '@/components/common/Avatar'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/form'
import { SocialShareActions } from '@/components/share/ProfileSharing'
import { finishWelcome, welcomeIsPending } from '@/components/share/socialSharing'
import { cn, copyText, displayHost } from '@/lib/utils'

const ProfileShareDialog = lazy(() => import('@/components/share/ProfileSharing').then((module) => ({ default: module.ProfileShareDialog })))

export function WelcomePage() {
  const { data: me, isLoading } = useMe()
  const [storyOpen, setStoryOpen] = useState(false)
  const [cardOpen, setCardOpen] = useState(false)
  const [copied, setCopied] = useState(false)
  const [copyFailed, setCopyFailed] = useState(false)
  const profile = me?.profile

  if (isLoading) {
    return (
      <div className="mx-auto max-w-md space-y-4" aria-busy="true">
        <Skeleton className="mx-auto size-20 rounded-full" />
        <Skeleton className="h-64" />
      </div>
    )
  }
  if (!me?.authenticated) return <Navigate to="/giris" replace />
  if (!profile) return <Navigate to="/baslangic" replace />
  if (!welcomeIsPending(profile.username)) return <Navigate to="/panel" replace />

  const sharingProfile = {
    username: profile.username,
    displayName: profile.displayName,
    profileUrl: profile.profileUrl,
    avatarUrl: profile.avatarUrl,
  }

  async function copyProfileUrl() {
    let success = true
    try {
      await copyText(profile!.profileUrl)
    } catch {
      success = false
    }
    if (!success) {
      setCopyFailed(true)
      toast.error('Bağlantı kopyalanamadı. Bağlantıyı seçip kopyalayabilirsin.')
      return
    }
    setCopyFailed(false)
    setCopied(true)
    toast.success('Bağlantı kopyalandı.')
    window.setTimeout(() => setCopied(false), 2000)
  }

  return (
    <div className="mx-auto flex min-w-0 max-w-md flex-col gap-4 [@media(max-height:640px)]:gap-2.5">
      <header className="text-center">
        <UserAvatar src={profile.avatarUrl} name={profile.displayName || profile.username} size="lg" className="mx-auto mb-2 [@media(max-height:640px)]:mb-1 [@media(max-height:640px)]:size-12" />
        <h1 className="font-serif text-[clamp(1.4rem,6.6vw,2.25rem)] font-bold leading-tight tracking-tight [@media(max-height:640px)]:text-[clamp(1.2rem,6vw,1.6rem)]">
          Artık hazırsın,{' '}
          <br />
          <span className={cn('inline-block max-w-full whitespace-nowrap', profile.username.length > 20 && 'text-[clamp(0.62em,4.1vw,0.82em)]')}>
            @{profile.username}
            <span>! 🎉</span>
          </span>
        </h1>
        <p className="mx-auto mt-2 max-w-sm text-[15px] leading-relaxed text-muted-foreground [@media(max-height:640px)]:mt-1 [@media(max-height:640px)]:text-sm [@media(max-height:640px)]:leading-snug">
          Bağlantını paylaş, arkadaşların sana anonim olarak soru sormaya başlasın.
        </p>
        <button
          type="button"
          onClick={copyProfileUrl}
          aria-label={`Bağlantıyı kopyala: ${displayHost(profile.profileUrl)}`}
          className="mx-auto mt-3 flex min-h-11 max-w-full items-center gap-2 rounded-full bg-secondary px-4 py-2 text-sm font-semibold transition-colors hover:bg-secondary/70 [@media(max-height:640px)]:mt-2"
        >
          <span className="min-w-0 select-all break-all">{displayHost(profile.profileUrl)}</span>
          {copied ? <Check className="size-4 shrink-0 text-brand" aria-hidden /> : <Copy className="size-4 shrink-0 text-muted-foreground" aria-hidden />}
          <span className="sr-only">Bağlantıyı kopyala</span>
        </button>
        {copyFailed && (
          <input
            readOnly
            value={profile.profileUrl}
            aria-label="Elle kopyalanacak profil bağlantısı"
            onFocus={(event) => event.currentTarget.select()}
            className="mx-auto mt-2 block w-full rounded-xl border border-border bg-background px-3 py-2 text-sm"
          />
        )}
      </header>

      <SocialShareActions profile={sharingProfile} onInstagram={() => setStoryOpen(true)} hideCopy />

      <div className="flex justify-center">
        <Button type="button" variant="outline" size="lg" className="w-full sm:w-auto" onClick={() => setCardOpen(true)}>
          Paylaşım kartı oluştur
        </Button>
      </div>

      {cardOpen && (
        <Suspense fallback={null}>
          <ProfileShareDialog open={cardOpen} onOpenChange={setCardOpen} profile={sharingProfile} />
        </Suspense>
      )}

      <div className="flex justify-center">
        <Button variant="outline" size="lg" className="w-full sm:w-auto" asChild>
          <Link to="/panel" onClick={finishWelcome}>Panelime geç</Link>
        </Button>
      </div>

      {storyOpen && (
        <Suspense fallback={null}>
          <ProfileShareDialog open={storyOpen} onOpenChange={setStoryOpen} profile={sharingProfile} initialView="story" />
        </Suspense>
      )}
    </div>
  )
}
