import { Link } from 'react-router-dom'
import { useInfiniteQuery } from '@tanstack/react-query'
import { Inbox, Info, Loader2 } from 'lucide-react'
import { api, queryString } from '@/lib/api'
import type { ConversationView, Page } from '@/lib/types'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/form'
import { ConversationCard } from './ProfilePage'
import { Badge } from '@/components/ui/form'

export function InboxPage() {
  const feed = useInfiniteQuery({
    queryKey: ['anonymous-inbox'],
    queryFn: ({ pageParam }) =>
      api.get<Page<ConversationView>>(`/api/anonymous/conversations${queryString({ cursor: pageParam, limit: 10 })}`),
    initialPageParam: null as string | null,
    getNextPageParam: (last) => (last.hasMore ? last.nextCursor : undefined),
  })
  const conversations = feed.data?.pages.flatMap((page) => page.items) ?? []

  return (
    <div className="space-y-6">
      <div>
        <h1 className="font-serif text-3xl font-bold">Anonim gelen kutum</h1>
        <p className="mt-2 text-muted-foreground">Bu tarayıcıdan başlattığın anonim konuşmalar.</p>
      </div>

      <div className="flex gap-3 rounded-3xl border border-border bg-secondary/50 p-4 text-sm leading-relaxed">
        <Info className="mt-0.5 size-5 shrink-0 text-brand" aria-hidden />
        <p>
          Konuşmalarına erişim, bu tarayıcıda saklanan anonim oturuma bağlıdır. Tarayıcı verilerini temizlersen, gizli sekme kullanırsan veya başka bir tarayıcıya ya da cihaza geçersen bu konuşmalara erişimini kaybedebilirsin.
        </p>
      </div>

      {feed.isLoading && (
        <div className="space-y-4">
          <Skeleton className="h-44 rounded-3xl" />
          <Skeleton className="h-44 rounded-3xl" />
        </div>
      )}

      {!feed.isLoading && conversations.length === 0 && (
        <div className="rounded-3xl border border-dashed border-border px-6 py-14 text-center">
          <Inbox className="mx-auto mb-3 size-8 text-muted-foreground" aria-hidden />
          <p className="font-semibold">Henüz anonim konuşman yok.</p>
          <p className="mt-1 text-sm text-muted-foreground">Bir profile anonim mesaj gönderdiğinde konuşma burada görünür.</p>
          <Button className="mt-5" asChild><Link to="/">Profil keşfet</Link></Button>
        </div>
      )}

      <div className="space-y-4">
        {conversations.map((conversation) => (
          <ConversationCard
            key={conversation.id}
            conversation={conversation}
            linkToProfile
            footer={
              conversation.answered ? <Badge tone="success">Yanıtlandı</Badge> : <Badge>Yanıt bekleniyor</Badge>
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
    </div>
  )
}
