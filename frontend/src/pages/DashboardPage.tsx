import { useState } from 'react'
import { Link } from 'react-router-dom'
import { useInfiniteQuery, useQuery, useQueryClient } from '@tanstack/react-query'
import { Bell, Eye, Loader2, MessageCircle, MessagesSquare, Share2, CheckCircle2, Globe, Settings } from 'lucide-react'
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

const tabs = [
  { value: 'ALL', label: 'Gelen mesajlar' },
  { value: 'PENDING', label: 'Bekleyenler' },
  { value: 'PUBLISHED', label: 'Yayınlananlar' },
  { value: 'ANSWERED', label: 'Cevaplananlar' },
  { value: 'HIDDEN', label: 'Gizlenenler' },
]

export function DashboardPage() {
  const { data: me } = useMe()
  const queryClient = useQueryClient()
  const [tab, setTab] = useState('ALL')
  const [shareConversation, setShareConversation] = useState<ConversationView | null>(null)
  const [showNotifications, setShowNotifications] = useState(false)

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

  const cards = [
    { label: 'Profil görüntülenme', value: stats.data?.totalProfileViews, icon: Eye },
    { label: 'Alınan konuşma', value: stats.data?.totalReceivedConversations, icon: MessagesSquare },
    { label: 'Yayınlanan', value: stats.data?.totalPublishedConversations, icon: Globe },
    { label: 'Cevaplanan', value: stats.data?.totalAnsweredConversations, icon: CheckCircle2 },
    { label: 'Paylaşım', value: stats.data?.totalShareActions, icon: Share2 },
  ]

  async function toggleNotifications() {
    const next = !showNotifications
    setShowNotifications(next)
    if (next && (stats.data?.unreadNotifications ?? 0) > 0) {
      await api.post('/api/owner/notifications/read').catch(() => undefined)
      queryClient.invalidateQueries({ queryKey: ['owner-stats'] })
    }
  }

  return (
    <div className="space-y-7">
      <header className="flex items-center gap-4">
        {profile && <UserAvatar src={profile.avatarUrl} name={profile.displayName} size="lg" />}
        <div className="min-w-0 flex-1">
          <p className="text-sm text-muted-foreground">Panelim</p>
          <h1 className="truncate font-serif text-3xl font-bold">{profile?.displayName ?? 'Hoş geldin'}</h1>
          {profile && (
            <Link to={`/${profile.username}`} className="text-sm text-muted-foreground hover:text-foreground">
              {profile.profileUrl.replace(/^https?:\/\//, '')}
            </Link>
          )}
        </div>
        <Button variant="outline" size="icon" onClick={toggleNotifications} aria-label="Bildirimler" aria-expanded={showNotifications} className="relative">
          <Bell />
          {(stats.data?.unreadNotifications ?? 0) > 0 && (
            <span className="absolute -right-1 -top-1 flex min-w-5 items-center justify-center rounded-full bg-brand px-1 text-[11px] font-bold text-white">
              {stats.data!.unreadNotifications}
            </span>
          )}
        </Button>
        <Button variant="outline" size="icon" asChild aria-label="Profil ayarları">
          <Link to="/panel/ayarlar"><Settings /></Link>
        </Button>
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

      <section aria-label="İstatistikler" className="grid grid-cols-2 gap-3 sm:grid-cols-5">
        {cards.map((card) => (
          <div key={card.label} className="rounded-3xl border border-border bg-card p-4">
            <card.icon className="mb-3 size-5 text-brand" aria-hidden />
            {card.value === undefined ? <Skeleton className="h-8 w-12" /> : <p className="font-serif text-3xl font-bold">{card.value.toLocaleString('tr-TR')}</p>}
            <p className="mt-1 text-xs text-muted-foreground">{card.label}</p>
          </div>
        ))}
      </section>

      <div className="flex flex-wrap gap-2">
        {profile && (
          <Button variant="brand" asChild>
            <Link to={`/${profile.username}`}><Share2 /> Profilimi gör ve paylaş</Link>
          </Button>
        )}
        <Button variant="outline" asChild><Link to="/panel/ayarlar"><Settings /> Ayarlar</Link></Button>
      </div>

      <section className="space-y-4" aria-labelledby="manage-title">
        <div className="flex items-center justify-between">
          <h2 id="manage-title" className="font-serif text-2xl font-bold">Konuşma yönetimi</h2>
          {(stats.data?.pendingConversations ?? 0) > 0 && (
            <button type="button" onClick={() => setTab('PENDING')} className="rounded-full bg-amber-500/15 px-3 py-1 text-xs font-semibold text-amber-800 dark:text-amber-200">
              {stats.data!.pendingConversations} bekleyen
            </button>
          )}
        </div>
        <div className="scrollbar-none -mx-4 flex gap-2 overflow-x-auto px-4 sm:mx-0 sm:px-0" role="tablist" aria-label="Konuşma durumu">
          {tabs.map((item) => (
            <button
              key={item.value}
              type="button"
              role="tab"
              aria-selected={tab === item.value}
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
        </div>

        {feed.isLoading && (
          <div className="space-y-4">
            <Skeleton className="h-56 rounded-3xl" />
            <Skeleton className="h-56 rounded-3xl" />
          </div>
        )}
        {!feed.isLoading && conversations.length === 0 && (
          <div className="rounded-3xl border border-dashed border-border px-6 py-14 text-center">
            <MessageCircle className="mx-auto mb-3 size-8 text-muted-foreground" aria-hidden />
            <p className="font-semibold">Burada henüz konuşma yok.</p>
            <p className="mt-1 text-sm text-muted-foreground">Profil bağlantını paylaşarak anonim mesaj almaya başlayabilirsin.</p>
          </div>
        )}

        <div className="space-y-4">
          {conversations.map((conversation) => (
            <article key={conversation.id} className="space-y-4 rounded-3xl border border-border bg-card p-4 sm:p-5">
              <div className="flex items-start justify-between gap-2">
                <ConversationMeta conversation={conversation} />
                <Link to={`/${conversation.profile.username}/c/${conversation.id}`} className="shrink-0 text-xs font-semibold text-muted-foreground hover:text-foreground">
                  Aç
                </Link>
              </div>
              <ConversationThread conversation={conversation} renderActions={(message) => <MessageModeration message={message} />} />
              {conversation.viewer.canReply && (
                <ReplyComposer
                  conversationId={conversation.id}
                  placeholder="Yanıtını yaz..."
                  submitLabel="Yanıtla"
                  onReplied={(updated) => {
                    queryClient.setQueryData(['conversation', conversation.id], updated)
                    invalidateConversations(queryClient)
                  }}
                />
              )}
              <div className="flex justify-end border-t border-border/70 pt-3">
                <OwnerActions conversation={conversation} compact onShare={() => setShareConversation(conversation)} />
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
