import { lazy, Suspense, useEffect, useRef, useState } from 'react'
import { Link } from 'react-router-dom'
import { useInfiniteQuery, useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowUpRight, Bell, ChevronDown, Loader2, MessageCircle, Share2, Settings } from 'lucide-react'
import { api, queryString } from '@/lib/api'
import type { ConversationView, NotificationView, OwnerStats, Page } from '@/lib/types'
import { cn, formatRelative } from '@/lib/utils'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/form'
import { useMe } from '@/components/common/Auth'
import { UserAvatar } from '@/components/common/Avatar'
import { ConversationMeta, ConversationThread } from '@/components/conversation/Thread'
import { ReplyComposer } from '@/components/conversation/Composer'
import { MessageModeration, OwnerActions, invalidateConversations } from '@/components/conversation/OwnerActions'
import { ShareDialog } from '@/components/share/ShareDialog'
import { displayHost } from '@/lib/utils'

const ProfileShareDialog = lazy(() => import('@/components/share/ProfileSharing').then((module) => ({ default: module.ProfileShareDialog })))
const ConversationShareDialog = lazy(() => import('@/components/share/ConversationShareDialog').then((module) => ({ default: module.ConversationShareDialog })))
const tabs = [
  { value: 'ALL', label: 'Gelen mesajlar' },
  { value: 'PENDING', label: 'Bekleyenler' },
  { value: 'PUBLISHED', label: 'Yayınlananlar' },
  { value: 'ANSWERED', label: 'Cevaplananlar' },
  { value: 'HIDDEN', label: 'Gizlenenler' },
]

const emptyMessages: Record<string, string> = {
  ALL: 'Gelen mesajlarında şu an konuşma yok.',
  PENDING: 'Onay bekleyen bir sorun yok.',
  PUBLISHED: 'Henüz bir soru yayınlamadın.',
  ANSWERED: 'Henüz bir soruyu cevaplamadın.',
  HIDDEN: 'Henüz gizlediğin bir konuşma yok.',
}

function moveTabFocus(event: React.KeyboardEvent<HTMLDivElement>, values: string[], current: string, select: (value: string) => void) {
  const keys = ['ArrowRight', 'ArrowLeft', 'Home', 'End']
  if (!keys.includes(event.key)) return
  event.preventDefault()
  const index = values.indexOf(current)
  let next = index
  if (event.key === 'ArrowRight') next = (index + 1) % values.length
  if (event.key === 'ArrowLeft') next = (index - 1 + values.length) % values.length
  if (event.key === 'Home') next = 0
  if (event.key === 'End') next = values.length - 1
  select(values[next])
  const buttons = event.currentTarget.querySelectorAll<HTMLButtonElement>('[role="tab"]')
  buttons[next]?.focus()
}

export function DashboardPage() {
  const { data: me } = useMe()
  const queryClient = useQueryClient()
  const [tab, setTab] = useState('ALL')
  const [shareConversation, setShareConversation] = useState<ConversationView | null>(null)
  const [showNotifications, setShowNotifications] = useState(false)
  const [profileShareOpen, setProfileShareOpen] = useState(false)
  const [showAllStats, setShowAllStats] = useState(false)
  const [conversationShareId, setConversationShareId] = useState<string | null>(null)
  const tabsRef = useRef<HTMLDivElement>(null)

  const stats = useQuery({ queryKey: ['owner-stats'], queryFn: () => api.get<OwnerStats>('/api/owner/stats') })
  const notifications = useQuery({
    queryKey: ['notifications'],
    queryFn: () => api.get<NotificationView[]>('/api/owner/notifications'),
    enabled: showNotifications,
  })
  const feed = useInfiniteQuery({
    queryKey: ['owner-conversations', tab],
    queryFn: ({ pageParam }) =>
      api.get<Page<ConversationView>>(`/api/owner/conversations${queryString({ status: tab, cursor: pageParam, limit: 10 })}`),
    initialPageParam: null as string | null,
    getNextPageParam: (last) => (last.hasMore ? last.nextCursor : undefined),
  })

  const profile = me?.profile
  const conversations = feed.data?.pages.flatMap((page) => page.items) ?? []
  const neverReceived = Boolean(
    stats.data
    && stats.data.totalReceivedConversations === 0
    && stats.data.hiddenConversations === 0
    && stats.data.pendingConversations === 0,
  )
  const showConversationTools = !stats.isLoading && !neverReceived
  const primaryStats = [
    { label: 'Görüntülenme', value: stats.data?.totalProfileViews },
    { label: 'Gelen soru', value: stats.data?.totalReceivedConversations },
    { label: 'Cevaplanan', value: stats.data?.totalAnsweredConversations },
  ]
  const additionalStats = [
    { label: 'Yayınlanan', value: stats.data?.totalPublishedConversations },
    { label: 'Paylaşım', value: stats.data?.totalShareActions },
    { label: 'Bekleyen', value: stats.data?.pendingConversations },
    { label: 'Gizlenen', value: stats.data?.hiddenConversations },
    { label: 'Engellenen gönderici', value: stats.data?.blockedSenders },
  ]

  useEffect(() => {
    const selected = tabsRef.current?.querySelector<HTMLElement>('[aria-selected="true"]')
    if (!selected || !tabsRef.current) return
    const container = tabsRef.current
    const left = selected.offsetLeft - (container.clientWidth - selected.offsetWidth) / 2
    if (typeof container.scrollTo === 'function') {
      container.scrollTo({ left: Math.max(0, left), behavior: 'auto' })
    } else {
      container.scrollLeft = Math.max(0, left)
    }
  }, [tab])

  async function toggleNotifications() {
    const next = !showNotifications
    setShowNotifications(next)
    if (next && (stats.data?.unreadNotifications ?? 0) > 0) {
      await api.post('/api/owner/notifications/read').catch(() => undefined)
      queryClient.invalidateQueries({ queryKey: ['owner-stats'] })
    }
  }

  return (
    <div className="min-w-0 space-y-3">
      <header className="grid min-w-0 grid-cols-[auto_minmax(0,1fr)_auto_auto] items-center gap-x-2 gap-y-2 sm:grid-cols-[auto_minmax(0,1fr)_auto_auto] lg:grid-cols-[auto_minmax(10rem,1fr)_auto_auto_minmax(0,auto)] sm:gap-x-3">
        {profile ? (
          <UserAvatar src={profile.avatarUrl} name={profile.displayName} size="md" className="col-start-1 row-start-1 size-12 shrink-0 sm:size-14" />
        ) : (
          <span className="col-start-1 row-start-1" aria-hidden />
        )}
        <div className="col-start-2 row-start-1 min-w-0">
          <h1
            className={cn(
              'font-serif font-bold leading-tight',
              (profile?.username.length ?? 0) > 20 && '[overflow-wrap:anywhere]',
              (profile?.username.length ?? 0) > 20
                ? 'text-[clamp(0.95rem,4vw,1.375rem)]'
                : 'text-[clamp(1.15rem,5.2vw,1.625rem)]',
              (profile?.username.length ?? 0) <= 20 && 'break-normal [overflow-wrap:normal]',
            )}
          >
            {profile ? `@${profile.username}` : 'Hoş geldin'}
          </h1>
          {profile && (
            <Link to={`/${profile.username}`} className="block break-all text-[13px] leading-snug text-muted-foreground hover:text-foreground sm:text-sm">
              {displayHost(profile.profileUrl)}
            </Link>
          )}
        </div>
        <Button variant="outline" size="icon" onClick={toggleNotifications} aria-label="Bildirimler" aria-expanded={showNotifications} className="relative col-start-3 row-start-1">
          <Bell />
          {(stats.data?.unreadNotifications ?? 0) > 0 && (
            <span className="absolute -right-1 -top-1 flex min-w-5 items-center justify-center rounded-full bg-brand px-1 text-[11px] font-bold text-white">
              {stats.data!.unreadNotifications}
            </span>
          )}
        </Button>
        <Button variant="outline" size="icon" asChild aria-label="Profil ayarları" className="col-start-4 row-start-1">
          <Link to="/panel/ayarlar"><Settings /></Link>
        </Button>
        {profile && (
          <div className="col-span-4 row-start-2 hidden items-center justify-end gap-2 sm:flex lg:col-span-2 lg:col-start-5 lg:row-start-1">
            {showConversationTools && (
              <Button variant="brand" onClick={() => setProfileShareOpen(true)}>
                <Share2 /> Bağlantımı paylaş
              </Button>
            )}
            <Button variant="outline" asChild>
              <Link to={`/${profile.username}`}>Profilimi gör</Link>
            </Button>
          </div>
        )}
      </header>

      {showNotifications && (
        <section className="rounded-3xl border border-border bg-card p-4" aria-label="Bildirimler">
          <h2 className="mb-2 font-semibold">Bildirimler</h2>
          {notifications.isLoading && <Skeleton className="h-16" />}
          {notifications.data?.length === 0 && <p className="text-sm text-muted-foreground">Henüz bildirim yok.</p>}
          <ul className="divide-y divide-border">
            {notifications.data?.map((item) => (
              <li key={item.id} className="py-2.5 text-sm">
                {item.conversationId && profile ? (
                  <Link to={`/${profile.username}/c/${item.conversationId}`} className="flex items-center justify-between gap-3 hover:underline">
                    <span className={cn(!item.read && 'font-semibold')}>{item.text}</span>
                    <span className="shrink-0 text-xs text-muted-foreground">{formatRelative(item.createdAt)}</span>
                  </Link>
                ) : (
                  <span>{item.text}</span>
                )}
              </li>
            ))}
          </ul>
        </section>
      )}

      <section aria-label="İstatistikler" className="grid min-w-0 grid-cols-[minmax(0,1fr)_auto] items-center rounded-2xl bg-card px-2 py-1.5 ring-1 ring-border/70">
        <dl className="grid min-w-0 grid-cols-3 divide-x divide-border/70">
          {primaryStats.map((item) => (
            <div key={item.label} className="flex min-w-0 flex-col-reverse items-center px-1 text-center [overflow-wrap:anywhere]">
              <dt className="text-xs leading-tight text-muted-foreground">{item.label}</dt>
              <dd>{item.value === undefined ? <Skeleton className="h-6 w-10" /> : <span className="font-serif text-xl font-bold tabular-nums leading-tight">{item.value.toLocaleString('tr-TR')}</span>}</dd>
            </div>
          ))}
        </dl>
        <div className="flex justify-center">
          <button
            type="button"
            className="inline-flex min-h-11 items-center gap-1 rounded-full px-2 text-xs font-semibold text-muted-foreground hover:bg-secondary hover:text-foreground sm:px-3"
            aria-expanded={showAllStats}
            aria-controls="all-statistics"
            onClick={() => setShowAllStats((value) => !value)}
          >
            <span aria-hidden className="max-[359px]:hidden">Tüm istatistikler</span>
            <span aria-hidden className="hidden max-[359px]:inline">Tümü</span>
            <span className="sr-only">Tüm istatistikler</span>
            <ChevronDown className={cn('size-3.5 transition-transform', showAllStats && 'rotate-180')} aria-hidden />
          </button>
        </div>
        {showAllStats && (
          <dl id="all-statistics" className="mt-2 grid w-full grid-cols-2 gap-x-4 gap-y-2 border-t border-border/70 px-3 pt-3 col-span-2 sm:grid-cols-3">
            {additionalStats.map((item) => (
              <div key={item.label} className="flex min-w-0 items-baseline justify-between gap-2 sm:flex-col sm:items-start">
                <dt className="min-w-0 text-xs text-muted-foreground">{item.label}</dt>
                <dd className="font-semibold tabular-nums">{item.value === undefined ? '–' : item.value.toLocaleString('tr-TR')}</dd>
              </div>
            ))}
          </dl>
        )}
      </section>

      {profile && showConversationTools && (
        <div className="grid grid-cols-[minmax(0,1fr)_auto] gap-2 sm:hidden">
          <Button variant="brand" className="min-h-11 min-w-0 px-3" onClick={() => setProfileShareOpen(true)}>
            <Share2 /> Bağlantımı paylaş
          </Button>
          <Button variant="outline" className="min-h-11 px-3" asChild>
            <Link to={`/${profile.username}`}>Profilimi gör</Link>
          </Button>
        </div>
      )}
      <section className="space-y-3" aria-labelledby="manage-title">
        <div className="flex items-center justify-between">
          <h2 id="manage-title" className="font-serif text-xl font-bold">Konuşma yönetimi</h2>
          {(stats.data?.pendingConversations ?? 0) > 0 && (
            <button type="button" onClick={() => setTab('PENDING')} className="rounded-full bg-amber-500/15 px-3 py-1 text-xs font-semibold text-amber-800 dark:text-amber-200">
              {stats.data!.pendingConversations} bekleyen
            </button>
          )}
        </div>
        {showConversationTools && <div
          ref={tabsRef}
          className="conversation-tabs scrollbar-none -mx-4 flex gap-2 overflow-x-auto overscroll-x-contain px-4 pb-1 sm:mx-0 sm:px-0"
          role="tablist"
          aria-label="Konuşma durumu"
          onKeyDown={(event) => moveTabFocus(event, tabs.map((item) => item.value), tab, setTab)}
        >
          {tabs.map((item) => (
            <button
              key={item.value}
              type="button"
              role="tab"
              aria-selected={tab === item.value}
              tabIndex={tab === item.value ? 0 : -1}
              onClick={() => setTab(item.value)}
              className={cn(
                'min-h-10 shrink-0 rounded-full border px-4 text-sm font-semibold transition-colors',
                tab === item.value ? 'border-primary bg-primary text-primary-foreground' : 'border-border bg-card hover:bg-secondary',
              )}
            >
              {item.label}
              {item.value === 'HIDDEN' && stats.data ? ` (${stats.data.hiddenConversations})` : ''}
            </button>
          ))}
        </div>}

        {feed.isLoading && (
          <div className="space-y-4">
            <Skeleton className="h-56 rounded-3xl" />
            <Skeleton className="h-56 rounded-3xl" />
          </div>
        )}
        {!feed.isLoading && conversations.length === 0 && tab === 'ALL' && neverReceived && profile ? (
          <div className="rounded-3xl bg-card px-5 py-7 text-center ring-1 ring-border">
            <h3 className="font-serif text-xl font-bold">İlk sorunu bekliyorsun 👀</h3>
            <p className="mx-auto mt-2 max-w-md text-sm leading-relaxed text-muted-foreground">
              Bağlantını paylaş ve arkadaşlarının sana anonim sorular sormasını sağla.
            </p>
            <Button variant="brand" className="mt-4" onClick={() => setProfileShareOpen(true)}>
              <Share2 /> Bağlantımı paylaş
            </Button>
          </div>
        ) : !feed.isLoading && conversations.length === 0 && (
          <div className="rounded-3xl border border-dashed border-border px-5 py-7 text-center">
            <MessageCircle className="mx-auto mb-2 size-6 text-muted-foreground" aria-hidden />
            <p className="font-semibold">{neverReceived && tab === 'ALL' ? 'İlk sorunu bekliyorsun 👀' : emptyMessages[tab] ?? 'Burada henüz konuşma yok.'}</p>
          </div>
        )}

        <div className="space-y-3">
          {conversations.map((conversation) => (
            <article key={conversation.id} className="min-w-0 space-y-3 rounded-3xl border border-border bg-card p-3.5 sm:p-4">
              <div className="flex min-h-9 items-center justify-between gap-2">
                <ConversationMeta conversation={conversation} />
                <Link
                  to={`/${conversation.profile.username}/c/${conversation.id}`}
                  className="ml-auto inline-flex min-h-11 shrink-0 items-center gap-1 rounded-full px-3 text-sm font-semibold text-muted-foreground hover:bg-secondary hover:text-foreground"
                >
                  Konuşmayı aç
                  <ArrowUpRight className="size-4" aria-hidden />
                </Link>
              </div>
              <ConversationThread conversation={conversation} compact renderActions={(message) => <MessageModeration message={message} />} />
              <div className="flex flex-wrap items-center justify-between gap-2 border-t border-border/70 pt-2.5">
                {conversation.viewer.canReply && (
                  <ReplyComposer
                    conversationId={conversation.id}
                    placeholder="Yanıtını yaz..."
                    submitLabel="Yanıtla"
                    collapsible
                    onReplied={(updated) => {
                      queryClient.setQueryData(['conversation', conversation.id], updated)
                      invalidateConversations(queryClient)
                    }}
                  />
                )}
                <div className="ml-auto">
                  <OwnerActions
                    conversation={conversation}
                    compact
                    onShare={() => {
                      if (conversation.status === 'PUBLISHED' && conversation.answered) setConversationShareId(conversation.id)
                      else setShareConversation(conversation)
                    }}
                  />
                </div>
              </div>
            </article>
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

      {profile && profileShareOpen && (
        <Suspense fallback={null}>
          <ProfileShareDialog
            open={profileShareOpen}
            onOpenChange={setProfileShareOpen}
            profile={{
              username: profile.username,
              displayName: profile.displayName,
              profileUrl: profile.profileUrl,
              avatarUrl: profile.avatarUrl,
            }}
          />
        </Suspense>
      )}

      {conversationShareId && (
        <Suspense fallback={null}>
          <ConversationShareDialog
            conversationId={conversationShareId}
            open={Boolean(conversationShareId)}
            onOpenChange={(open) => !open && setConversationShareId(null)}
          />
        </Suspense>
      )}

      {profile && shareConversation && (
        <ShareDialog
          open={Boolean(shareConversation)}
          onOpenChange={(open) => !open && setShareConversation(null)}
          target={{
            username: profile.username,
            displayName: profile.displayName,
            profileUrl: profile.profileUrl,
            invitationText: profile.questionPrompt,
            conversation: shareConversation,
            initialType: shareConversation.answered ? 'QUESTION_ANSWER' : 'QUESTION',
          }}
        />
      )}
    </div>
  )
}
