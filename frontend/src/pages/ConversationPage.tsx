import { lazy, Suspense, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowLeft, EyeOff, Flag, Lock, Share2, Square } from 'lucide-react'
import { toast } from 'sonner'
import { api, ApiError } from '@/lib/api'
import type { ConversationView, PublicProfile } from '@/lib/types'
import { UserAvatar } from '@/components/common/Avatar'
import { Button } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/form'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { ConversationMeta, ConversationThread } from '@/components/conversation/Thread'
import { ReplyComposer } from '@/components/conversation/Composer'
import { MessageModeration, OwnerActions, invalidateConversations, useConversationAction } from '@/components/conversation/OwnerActions'
import { ReportDialog } from '@/components/conversation/ReportDialog'
import { ShareDialog } from '@/components/share/ShareDialog'
import { AnonymousComposer } from '@/components/conversation/Composer'

const ConversationShareDialog = lazy(() => import('@/components/share/ConversationShareDialog').then((module) => ({ default: module.ConversationShareDialog })))

export function ConversationPage() {
  const { username = '', conversationId = '' } = useParams()
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const [shareOpen, setShareOpen] = useState(false)
  const [conversationShareOpen, setConversationShareOpen] = useState(false)
  const [reportOpen, setReportOpen] = useState(false)
  const [endOpen, setEndOpen] = useState(false)
  const endAction = useConversationAction()

  const query = useQuery({
    queryKey: ['conversation', conversationId],
    queryFn: () => api.get<ConversationView>(`/api/public/conversations/${encodeURIComponent(conversationId)}`),
    retry: (count, error) => {
      const notFound = error instanceof ApiError && error.status === 404
      return !notFound && count < 2
    },
  })

  const profileQuery = useQuery({
    queryKey: ['public-profile', username.toLowerCase()],
    queryFn: () => api.get<PublicProfile>(`/api/public/profiles/${encodeURIComponent(username)}`),
    enabled: Boolean(username),
  })

  if (query.isLoading) {
    return (
      <div className="space-y-5" aria-busy="true" aria-label="Konuşma yükleniyor">
        <Skeleton className="h-16 w-2/3" />
        <Skeleton className="h-28 rounded-3xl" />
        <Skeleton className="ml-auto h-24 w-3/4 rounded-3xl" />
      </div>
    )
  }

  if (query.isError || !query.data) {
    return (
      <div className="py-16 text-center">
        <EyeOff className="mx-auto mb-4 size-10 text-muted-foreground" aria-hidden />
        <h1 className="font-serif text-3xl font-bold">Konuşma bulunamadı</h1>
        <p className="mx-auto mt-3 max-w-sm text-muted-foreground">
          Bu konuşma silinmiş, gizlenmiş veya henüz yayınlanmamış olabilir.
        </p>
        <Button className="mt-6" asChild>
          <Link to={`/${username}`}>Profile dön</Link>
        </Button>
      </div>
    )
  }

  const conversation = query.data
  const role = conversation.viewer.role
  const isOwner = role === 'OWNER'
  const isSender = role === 'ANONYMOUS_SENDER'
  const profileUrl = conversation.profile.profileUrl

  function openShare() {
    if (isOwner && conversation.status === 'PUBLISHED' && conversation.answered) setConversationShareOpen(true)
    else setShareOpen(true)
  }

  function updateConversation(updated: ConversationView) {
    queryClient.setQueryData(['conversation', conversationId], updated)
    invalidateConversations(queryClient)
  }

  return (
    <div className="space-y-6">
      <Link to={`/${conversation.profile.username}`} className="inline-flex min-h-10 items-center gap-1.5 text-sm font-semibold text-muted-foreground hover:text-foreground">
        <ArrowLeft className="size-4" aria-hidden /> @{conversation.profile.username} profiline dön
      </Link>

      <header className="flex items-center gap-3">
        <Link to={`/${conversation.profile.username}`}>
          <UserAvatar src={conversation.profile.avatarUrl} name={conversation.profile.displayName} size="lg" />
        </Link>
        <div className="min-w-0">
          <h1 className="truncate font-serif text-2xl font-bold">{conversation.profile.displayName}</h1>
          <Link to={`/${conversation.profile.username}`} className="text-sm text-muted-foreground hover:text-foreground">
            @{conversation.profile.username}
          </Link>
        </div>
        <div className="ml-auto flex gap-1">
          {conversation.status === 'PUBLISHED' && (
            <Button variant="outline" size="icon" onClick={openShare} aria-label="Konuşmayı paylaş">
              <Share2 />
            </Button>
          )}
          {!isOwner && (
            <Button variant="ghost" size="icon" onClick={() => setReportOpen(true)} aria-label="Konuşmayı bildir">
              <Flag />
            </Button>
          )}
        </div>
      </header>

      <ConversationMeta conversation={conversation} />

      {conversation.hiddenFromPublic && (isOwner || isSender) && (
        <p className="rounded-2xl bg-secondary px-4 py-3 text-sm text-muted-foreground">
          Bu konuşma profil sahibi tarafından gizlendi ve herkese açık olarak görünmüyor.
        </p>
      )}
      {conversation.status === 'PENDING' && isSender && (
        <p className="rounded-2xl bg-amber-500/10 px-4 py-3 text-sm">
          Mesajın profil sahibinin onayını bekliyor. Yayınlandığında herkes tarafından görülebilir.
        </p>
      )}

      <section className="rounded-3xl border border-border bg-background/40 p-4 sm:p-6" aria-label="Konuşma">
        <ConversationThread
          conversation={conversation}
          renderActions={isOwner ? (message) => <MessageModeration message={message} /> : undefined}
        />
      </section>

      {isOwner && (
        <div className="flex justify-end">
          <OwnerActions conversation={conversation} onShare={openShare} onDeleted={() => navigate('/panel')} />
        </div>
      )}

      {conversation.viewer.canReply ? (
        <div className="space-y-2">
          <ReplyComposer
            conversationId={conversation.id}
            placeholder={isOwner ? 'Anonim mesaja yanıtını yaz...' : 'Anonim yanıtını yaz...'}
            submitLabel={isOwner ? 'Yanıtla ve yayınla' : 'Anonim yanıtla'}
            anonymous={isSender}
            onReplied={(updated) => {
              updateConversation(updated)
              toast.success(isOwner ? 'Yanıtın yayınlandı.' : 'Yanıtın gönderildi.')
            }}
          />
          {isSender && (
            <p className="px-2 text-xs leading-relaxed text-muted-foreground">
              Yanıtın anonim kalır ve profil sahibinin görünürlük ayarlarına göre herkese açık yayınlanabilir.
            </p>
          )}
          {isOwner && conversation.pendingMessageCount > 0 && (
            <p className="px-2 text-xs text-muted-foreground">Yanıt verdiğinde bekleyen anonim mesajlar onaylanır.</p>
          )}
        </div>
      ) : conversation.closed ? (
        <div className="flex items-center justify-center gap-2 rounded-3xl border border-dashed border-border p-5 text-sm text-muted-foreground">
          <Lock className="size-4" aria-hidden /> Bu konuşma sonlandırıldı.
        </div>
      ) : isSender ? (
        <div className="rounded-3xl border border-dashed border-border p-5 text-center text-sm text-muted-foreground">
          {conversation.hiddenFromPublic
            ? 'Gizlenmiş konuşmaya yanıt verilemez.'
            : 'Profil sahibi yanıt verdiğinde sen de anonim olarak cevap yazabilirsin.'}
        </div>
      ) : (
        <div className="space-y-4">
          <div className="rounded-3xl border border-dashed border-border p-5 text-center text-sm leading-relaxed text-muted-foreground">
            Bu konuşma yalnızca okunabilir. Konuşmaya sadece profil sahibi ve mesajı gönderen anonim kişi katılabilir.
            {profileQuery.data?.anonymousMessagesEnabled && ' Sen de kendi anonim konuşmanı başlatabilirsin.'}
          </div>
          {profileQuery.data?.anonymousMessagesEnabled && !profileQuery.data.isOwner && (
            <AnonymousComposer
              username={conversation.profile.username}
              prompt={profileQuery.data.questionPrompt}
              onSubmitted={(result) => navigate(`/${conversation.profile.username}/c/${result.conversationId}`)}
            />
          )}
        </div>
      )}

      {isSender && conversation.viewer.canEnd && (
        <div className="flex justify-center">
          <Button variant="ghost" size="sm" onClick={() => setEndOpen(true)}>
            <Square /> Konuşmayı sonlandır
          </Button>
        </div>
      )}

      <Dialog open={endOpen} onOpenChange={setEndOpen}>
        <DialogContent>
          <DialogHeader>
            <DialogTitle>Konuşma sonlandırılsın mı?</DialogTitle>
            <DialogDescription>Sonlandırılan konuşmaya yeni yanıt gönderilemez.</DialogDescription>
          </DialogHeader>
          <DialogFooter>
            <Button variant="ghost" onClick={() => setEndOpen(false)}>Vazgeç</Button>
            <Button
              onClick={() => {
                setEndOpen(false)
                endAction.mutate({ path: `/api/conversations/${conversation.id}/end`, success: 'Konuşma sonlandırıldı.' })
              }}
            >
              Sonlandır
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>

      <ReportDialog conversationId={conversation.id} open={reportOpen} onOpenChange={setReportOpen} />
      {conversationShareOpen && (
        <Suspense fallback={null}>
          <ConversationShareDialog conversationId={conversation.id} open={conversationShareOpen} onOpenChange={setConversationShareOpen} />
        </Suspense>
      )}
      <ShareDialog
        open={shareOpen}
        onOpenChange={setShareOpen}
        target={{
          username: conversation.profile.username,
          displayName: conversation.profile.displayName,
          profileUrl,
          invitationText: profileQuery.data?.questionPrompt,
          conversation,
          initialType: conversation.answered ? 'QUESTION_ANSWER' : 'QUESTION',
        }}
      />
    </div>
  )
}
