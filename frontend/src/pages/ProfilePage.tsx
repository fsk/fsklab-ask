import { lazy, Suspense, useEffect, useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { useInfiniteQuery, useQuery, useQueryClient } from '@tanstack/react-query'
import { motion } from 'framer-motion'
import { Check, Inbox, Link2, Loader2, MessageCircle, MessagesSquare, Share2 } from 'lucide-react'
import { toast } from 'sonner'
import { api, errorMessage, queryString, ApiError } from '@/lib/api'
import type { ConversationView, Page, PublicProfile, SubmissionResult } from '@/lib/types'
import { cn, copyText } from '@/lib/utils'
import { UserAvatar } from '@/components/common/Avatar'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/form'
import { AnonymousComposer } from '@/components/conversation/Composer'
import { ConversationMeta, ConversationThread } from '@/components/conversation/Thread'
import { ShareDialog } from '@/components/share/ShareDialog'

const ProfileShareDialog = lazy(() => import('@/components/share/ProfileSharing').then((module) => ({ default: module.ProfileShareDialog })))

const filters = [
  { value: 'ALL', label: 'Tümü' },
  { value: 'ANSWERED', label: 'Cevaplananlar' },
  { value: 'UNANSWERED', label: 'Cevaplanmayanlar' },
]

function ProfileSkeleton() {
  return (
    <div className="space-y-6" aria-busy="true" aria-label="Profil yükleniyor">
      <div className="flex flex-col items-center gap-3">
        <Skeleton className="size-24 rounded-full" />
        <Skeleton className="h-7 w-40" />
        <Skeleton className="h-4 w-24" />
        <Skeleton className="h-4 w-64" />
      </div>
      <Skeleton className="h-72 w-full rounded-3xl" />
      <Skeleton className="h-44 w-full rounded-3xl" />
      <Skeleton className="h-44 w-full rounded-3xl" />
    </div>
  )
}

export function ConversationCard({
  conversation,
  linkToProfile = false,
  footer,
}: {
  conversation: ConversationView
  linkToProfile?: boolean
  footer?: React.ReactNode
}) {
  const href = `/${conversation.profile.username}/c/${conversation.id}`
  return (
    <motion.article
      initial={{ opacity: 0, y: 10 }}
      animate={{ opacity: 1, y: 0 }}
      className="rounded-3xl border border-border bg-card/80 p-4 transition-shadow hover:shadow-[0_16px_40px_-30px_rgba(30,20,10,0.5)] sm:p-5"
    >
      <ConversationMeta conversation={conversation} linkToProfile={linkToProfile} />
      <Link to={href} className="mt-4 block rounded-2xl first:mt-0" aria-label="Konuşmayı aç">
        <ConversationThread conversation={conversation} compact limit={4} />
      </Link>
      <div className="mt-4 flex items-center justify-between gap-2 border-t border-border/70 pt-3">
        <Link to={href} className="inline-flex items-center gap-1.5 text-sm font-semibold text-muted-foreground hover:text-foreground">
          <MessagesSquare className="size-4" aria-hidden />
          {conversation.messages.length} mesaj · Konuşmayı aç
        </Link>
        {footer}
      </div>
    </motion.article>
  )
}

export function ProfilePage() {
  const { username = '' } = useParams()
  const queryClient = useQueryClient()
  const [filter, setFilter] = useState('ALL')
  const [shareOpen, setShareOpen] = useState(false)
  const [legacyShareOpen, setLegacyShareOpen] = useState(false)
  const [shareConversation, setShareConversation] = useState<ConversationView | null>(null)
  const [submitted, setSubmitted] = useState<SubmissionResult | null>(null)

  const profileQuery = useQuery({
    queryKey: ['public-profile', username.toLowerCase()],
    queryFn: () => api.get<PublicProfile>(`/api/public/profiles/${encodeURIComponent(username)}`),
    retry: (count, error) => {
      const notFound = error instanceof ApiError && error.status === 404
      return !notFound && count < 2
    },
  })

  const feed = useInfiniteQuery({
    queryKey: ['public-conversations', username.toLowerCase(), filter],
    queryFn: ({ pageParam }) =>
      api.get<Page<ConversationView>>(
        `/api/public/profiles/${encodeURIComponent(username)}/conversations${queryString({ filter, cursor: pageParam, limit: 10 })}`,
      ),
    initialPageParam: null as string | null,
    getNextPageParam: (last) => (last.hasMore ? last.nextCursor : undefined),
    enabled: profileQuery.isSuccess,
  })

  useEffect(() => {
    const skipView = !profileQuery.isSuccess || profileQuery.data.isOwner
    if (skipView) return
    api.post(`/api/public/profiles/${encodeURIComponent(username)}/views`).catch(() => undefined)
  }, [profileQuery.isSuccess, profileQuery.data?.isOwner, username])

  if (profileQuery.isLoading) return <ProfileSkeleton />

  if (profileQuery.isError) {
    const notFound = profileQuery.error instanceof ApiError && profileQuery.error.status === 404
    return (
      <div className="py-16 text-center">
        <div className="mx-auto mb-5 flex size-16 items-center justify-center rounded-3xl bg-secondary font-serif text-3xl">?</div>
        <h1 className="font-serif text-3xl font-bold">{notFound ? 'Profil bulunamadı' : 'Profil yüklenemedi'}</h1>
        <p className="mx-auto mt-3 max-w-sm text-muted-foreground">
          {notFound ? 'Bu kullanıcı adına ait bir profil yok. Yazımı kontrol edebilir veya yeni bir profil arayabilirsin.' : errorMessage(profileQuery.error)}
        </p>
        <Button className="mt-6" asChild><Link to="/">Ana sayfaya dön</Link></Button>
      </div>
    )
  }

  const profile = profileQuery.data!
  const conversations = feed.data?.pages.flatMap((page) => page.items) ?? []

  let emptyFeedMessage = 'Cevaplanmamış konuşma yok.'
  if (filter === 'ALL') {
    emptyFeedMessage = 'Henüz yayınlanmış konuşma yok.'
  } else if (filter === 'ANSWERED') {
    emptyFeedMessage = 'Henüz cevaplanmış konuşma yok.'
  }
  const visitorCanSend = profile.anonymousMessagesEnabled && !profile.isOwner
  const emptyFeedHint = visitorCanSend
    ? 'İlk anonim mesajı sen gönderebilirsin.'
    : 'Yeni konuşmalar burada görünecek.'

  let shareInitialType: 'QUESTION_ANSWER' | 'QUESTION' | 'PROFILE_INVITATION' = 'PROFILE_INVITATION'
  if (shareConversation) {
    shareInitialType = shareConversation.answered ? 'QUESTION_ANSWER' : 'QUESTION'
  }

  return (
    <div className="space-y-8">
      <section className="text-center">
        <motion.div initial={{ opacity: 0, scale: 0.94 }} animate={{ opacity: 1, scale: 1 }} className="flex justify-center">
          <UserAvatar src={profile.avatarUrl} name={profile.displayName} size="xl" className="ring-4 ring-card shadow-lg" />
        </motion.div>
        <h1 className="mt-4 font-serif text-3xl font-bold tracking-tight sm:text-4xl">{profile.displayName}</h1>
        <p className="mt-1 text-muted-foreground">@{profile.username}</p>
        {profile.biography && <p className="message-text mx-auto mt-3 max-w-md leading-relaxed">{profile.biography}</p>}
        <p className="mt-3 inline-flex items-center gap-1.5 text-sm text-muted-foreground">
          <MessageCircle className="size-4" aria-hidden />
          {profile.publishedConversationCount} yayınlanmış konuşma
        </p>
        <div className="mt-5 flex flex-wrap justify-center gap-2">
          <Button variant="brand" onClick={() => { setShareConversation(null); setShareOpen(true) }}>
            <Share2 /> Profili paylaş
          </Button>
          <Button
            variant="outline"
            onClick={async () => {
              try {
                await copyText(profile.profileUrl)
                toast.success('Profil bağlantısı kopyalandı.')
              } catch {
                toast.error('Bağlantı kopyalanamadı.')
              }
            }}
          >
            <Link2 /> Bağlantıyı kopyala
          </Button>
          {profile.isOwner && (
            <Button variant="outline" asChild><Link to="/panel"><Inbox /> Panelim</Link></Button>
          )}
        </div>
      </section>

      {profile.isOwner ? (
        <div className="rounded-3xl border border-dashed border-border bg-card/60 p-5 text-center text-sm text-muted-foreground">
          Bu senin profilin. Ziyaretçiler burada sana anonim mesaj gönderebilir. Gelen mesajları <Link to="/panel" className="font-semibold text-foreground underline-offset-4 hover:underline">panelinden</Link> yönetebilirsin.
        </div>
      ) : profile.anonymousMessagesEnabled ? (
        <div className="space-y-3">
          <AnonymousComposer
            username={profile.username}
            prompt={profile.questionPrompt}
            onSubmitted={(result) => {
              setSubmitted(result)
              queryClient.invalidateQueries({ queryKey: ['public-conversations'] })
              queryClient.invalidateQueries({ queryKey: ['anonymous-inbox'] })
              queryClient.invalidateQueries({ queryKey: ['public-profile'] })
            }}
          />
          {submitted && (
            <motion.div initial={{ opacity: 0, y: 6 }} animate={{ opacity: 1, y: 0 }} role="status" className="flex items-start gap-3 rounded-3xl border border-emerald-500/30 bg-emerald-500/10 p-4">
              <Check className="mt-0.5 size-5 shrink-0 text-emerald-600 dark:text-emerald-300" aria-hidden />
              <div className="text-sm leading-relaxed">
                <p className="font-semibold">{submitted.message}</p>
                <p className="mt-1 text-muted-foreground">
                  Konuşmayı <Link className="font-semibold text-foreground underline underline-offset-4" to={`/${profile.username}/c/${submitted.conversationId}`}>buradan</Link> veya{' '}
                  <Link className="font-semibold text-foreground underline underline-offset-4" to="/gelen-kutum">anonim gelen kutundan</Link> takip edebilirsin.
                </p>
              </div>
            </motion.div>
          )}
        </div>
      ) : (
        <div className="rounded-3xl border border-border bg-card p-6 text-center">
          <p className="font-semibold">Bu profil şu anda anonim mesaj kabul etmiyor.</p>
          <p className="mt-1 text-sm text-muted-foreground">Yayınlanmış konuşmaları okuyabilirsin.</p>
        </div>
      )}

      <section aria-labelledby="feed-title" className="space-y-4">
        <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
          <h2 id="feed-title" className="font-serif text-2xl font-bold">Konuşmalar</h2>
          <div className="scrollbar-none flex gap-1 overflow-x-auto rounded-full bg-secondary/70 p-1" role="tablist" aria-label="Konuşma filtresi">
            {filters.map((item) => (
              <button
                key={item.value}
                type="button"
                role="tab"
                aria-selected={filter === item.value}
                onClick={() => setFilter(item.value)}
                className={cn(
                  'min-h-9 flex-1 whitespace-nowrap rounded-full px-4 text-sm font-semibold transition-colors',
                  filter === item.value ? 'bg-card text-foreground shadow-sm' : 'text-muted-foreground hover:text-foreground',
                )}
              >
                {item.label}
              </button>
            ))}
          </div>
        </div>

        {feed.isLoading && (
          <div className="space-y-4" aria-busy="true">
            <Skeleton className="h-44 rounded-3xl" />
            <Skeleton className="h-44 rounded-3xl" />
          </div>
        )}

        {!feed.isLoading && conversations.length === 0 && (
          <div className="rounded-3xl border border-dashed border-border px-6 py-12 text-center">
            <MessagesSquare className="mx-auto mb-3 size-8 text-muted-foreground" aria-hidden />
            <p className="font-semibold">
              {emptyFeedMessage}
            </p>
            <p className="mt-1 text-sm text-muted-foreground">
              {emptyFeedHint}
            </p>
          </div>
        )}

        <div className="space-y-4">
          {conversations.map((conversation) => (
            <ConversationCard
              key={conversation.id}
              conversation={conversation}
              footer={
                <Button
                  variant="ghost"
                  size="sm"
                  onClick={() => { setShareConversation(conversation); setShareOpen(true) }}
                  aria-label="Konuşmayı paylaş"
                >
                  <Share2 /> Paylaş
                </Button>
              }
            />
          ))}
        </div>

        {feed.hasNextPage && (
          <div className="flex justify-center">
            <Button variant="outline" onClick={() => feed.fetchNextPage()} disabled={feed.isFetchingNextPage}>
              {feed.isFetchingNextPage && <Loader2 className="animate-spin" />} Daha fazla göster
            </Button>
          </div>
        )}
      </section>

      {shareOpen && !shareConversation && (
        <Suspense fallback={null}>
          <ProfileShareDialog
            open={shareOpen}
            onOpenChange={setShareOpen}
            profile={{
              username: profile.username,
              displayName: profile.displayName,
              profileUrl: profile.profileUrl,
              avatarUrl: profile.avatarUrl,
            }}
            onMoreFormats={() => {
              setShareOpen(false)
              setLegacyShareOpen(true)
            }}
          />
        </Suspense>
      )}
      <ShareDialog
        open={legacyShareOpen || (shareOpen && shareConversation !== null)}
        onOpenChange={(open) => {
          setLegacyShareOpen(open)
          if (!open) setShareOpen(false)
        }}
        target={{
          username: profile.username,
          displayName: profile.displayName,
          profileUrl: profile.profileUrl,
          invitationText: profile.questionPrompt,
          conversation: shareConversation ?? undefined,
          initialType: shareInitialType,
        }}
      />
    </div>
  )
}
