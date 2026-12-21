import { useState } from 'react'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import {
  Ban, Check, Eye, EyeOff, Flag, MoreHorizontal, Pin, PinOff, Share2, Square, Trash2, Undo2,
} from 'lucide-react'
import { toast } from 'sonner'
import { ApiError, api, errorMessage } from '@/lib/api'
import type { ConversationView, MessageView } from '@/lib/types'
import { Button } from '@/components/ui/button'
import {
  DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuSeparator, DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu'
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from '@/components/ui/dialog'
import { ReportDialog } from './ReportDialog'

export function invalidateConversations(queryClient: ReturnType<typeof useQueryClient>) {
  queryClient.invalidateQueries({ queryKey: ['conversation'] })
  queryClient.invalidateQueries({ queryKey: ['owner-conversations'] })
  queryClient.invalidateQueries({ queryKey: ['public-conversations'] })
  queryClient.invalidateQueries({ queryKey: ['anonymous-inbox'] })
  queryClient.invalidateQueries({ queryKey: ['owner-stats'] })
  queryClient.invalidateQueries({ queryKey: ['public-profile'] })
  queryClient.invalidateQueries({ queryKey: ['notifications'] })
}

export function useConversationAction(onDone?: (conversation: ConversationView | null) => void) {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: async ({ path, method = 'POST', body }: { path: string; method?: 'POST' | 'DELETE'; success: string; body?: unknown }) => {
      if (method === 'DELETE') {
        return api.delete<ConversationView | undefined>(path)
      }
      return api.post<ConversationView>(path, body)
    },
    onSuccess: (data, variables) => {
      toast.success(variables.success)
      invalidateConversations(queryClient)
      onDone?.(data ?? null)
    },
    onError: (error) => {
      if (error instanceof ApiError && error.code === 'MODERATION_STATE_CHANGED') {
        invalidateConversations(queryClient)
        toast.error('Bu mesajın moderasyon durumu değişti. Mesaj güncel durumuyla yeniden yüklendi.')
        return
      }
      toast.error(errorMessage(error))
    },
  })
}

export function OwnerActions({
  conversation,
  onShare,
  onDeleted,
  compact = false,
}: {
  conversation: ConversationView
  onShare?: () => void
  onDeleted?: () => void
  compact?: boolean
}) {
  const [confirmDelete, setConfirmDelete] = useState(false)
  const [reportOpen, setReportOpen] = useState(false)
  const action = useConversationAction((result) => {
    if (result === null) onDeleted?.()
  })
  const id = conversation.id
  const needsApproval = conversation.status === 'PENDING' || conversation.pendingMessageCount > 0
  const busy = action.isPending

  return (
    <div className="flex flex-wrap items-center gap-2">
      {needsApproval && conversation.status !== 'HIDDEN' && (
        <Button
          size={compact ? 'sm' : 'default'}
          variant="brand"
          disabled={busy}
          onClick={() => action.mutate({ path: `/api/owner/conversations/${id}/approve`, success: 'Mesajlar onaylandı.' })}
        >
          <Check /> {conversation.pendingMessageCount > 1 ? 'Bekleyen mesajları onayla' : 'Konuşmayı onayla'}
        </Button>
      )}
      {conversation.status === 'PUBLISHED' && onShare && (
        <Button size={compact ? 'sm' : 'default'} variant="outline" onClick={onShare}>
          <Share2 /> Paylaş
        </Button>
      )}
      <DropdownMenu>
        <DropdownMenuTrigger asChild>
          <Button size={compact ? 'icon-sm' : 'icon'} variant="outline" aria-label="Konuşma işlemleri" disabled={busy}>
            <MoreHorizontal />
          </Button>
        </DropdownMenuTrigger>
        <DropdownMenuContent align="end">
          {conversation.status === 'PUBLISHED' && (
            conversation.pinned ? (
              <DropdownMenuItem onSelect={() => action.mutate({ path: `/api/owner/conversations/${id}/pin`, method: 'DELETE', success: 'Sabitleme kaldırıldı.' })}>
                <PinOff /> Sabitlemeyi kaldır
              </DropdownMenuItem>
            ) : (
              <DropdownMenuItem onSelect={() => action.mutate({ path: `/api/owner/conversations/${id}/pin`, success: 'Konuşma sabitlendi.' })}>
                <Pin /> Sabitle
              </DropdownMenuItem>
            )
          )}
          {conversation.status === 'HIDDEN' ? (
            <DropdownMenuItem onSelect={() => action.mutate({ path: `/api/owner/conversations/${id}/unhide`, success: 'Konuşma yeniden görünür yapıldı.' })}>
              <Eye /> Gizlemeyi kaldır
            </DropdownMenuItem>
          ) : (
            <DropdownMenuItem onSelect={() => action.mutate({ path: `/api/owner/conversations/${id}/hide`, success: 'Konuşma gizlendi.' })}>
              <EyeOff /> Gizle
            </DropdownMenuItem>
          )}
          {!conversation.closed && (
            <DropdownMenuItem onSelect={() => action.mutate({ path: `/api/conversations/${id}/end`, success: 'Konuşma sonlandırıldı.' })}>
              <Square /> Konuşmayı sonlandır
            </DropdownMenuItem>
          )}
          {conversation.senderBlocked ? (
            <DropdownMenuItem onSelect={() => action.mutate({ path: `/api/owner/conversations/${id}/block-sender`, method: 'DELETE', success: 'Göndericinin engeli kaldırıldı.' })}>
              <Undo2 /> Engeli kaldır
            </DropdownMenuItem>
          ) : (
            <DropdownMenuItem onSelect={() => action.mutate({ path: `/api/owner/conversations/${id}/block-sender`, success: 'Anonim gönderici engellendi.' })}>
              <Ban /> Anonim göndericiyi engelle
            </DropdownMenuItem>
          )}
          <DropdownMenuItem onSelect={() => setReportOpen(true)}>
            <Flag /> Bildir
          </DropdownMenuItem>
          <DropdownMenuSeparator />
          <DropdownMenuItem destructive onSelect={() => setConfirmDelete(true)}>
            <Trash2 /> Sil
          </DropdownMenuItem>
        </DropdownMenuContent>
      </DropdownMenu>

      <Dialog open={confirmDelete} onOpenChange={setConfirmDelete}>
        <DialogContent>
          <DialogHeader>
            <DialogTitle>Konuşma silinsin mi?</DialogTitle>
            <DialogDescription>
              Konuşma profilinden ve gelen kutundan kaldırılır. Bu işlem geri alınamaz.
            </DialogDescription>
          </DialogHeader>
          <DialogFooter>
            <Button variant="ghost" onClick={() => setConfirmDelete(false)}>Vazgeç</Button>
            <Button
              variant="destructive"
              onClick={() => {
                setConfirmDelete(false)
                action.mutate({ path: `/api/owner/conversations/${id}`, method: 'DELETE', success: 'Konuşma silindi.' })
              }}
            >
              Sil
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
      <ReportDialog conversationId={id} open={reportOpen} onOpenChange={setReportOpen} />
    </div>
  )
}

export function MessageModeration({ message }: { message: MessageView }) {
  const action = useConversationAction()
  if (message.senderType !== 'ANONYMOUS' || message.moderationStatus === 'APPROVED') return null
  return (
    <div className="mt-2 flex gap-2">
      {message.moderationStatus === 'PENDING' && (
        <>
          <Button size="sm" variant="secondary" disabled={action.isPending} onClick={() => action.mutate({ path: `/api/owner/messages/${message.id}/approve`, success: 'Mesaj onaylandı.', body: { expectedModerationRevision: message.moderationRevision ?? 0 } })}>
            <Check /> Mesajı onayla
          </Button>
          <Button size="sm" variant="ghost" disabled={action.isPending} onClick={() => action.mutate({ path: `/api/owner/messages/${message.id}/reject`, success: 'Mesaj reddedildi.', body: { expectedModerationRevision: message.moderationRevision ?? 0 } })}>
            Mesajı reddet
          </Button>
        </>
      )}
      {message.moderationStatus === 'REJECTED' && (
        <Button size="sm" variant="ghost" disabled={action.isPending} onClick={() => action.mutate({ path: `/api/owner/messages/${message.id}/approve`, success: 'Mesaj onaylandı.', body: { expectedModerationRevision: message.moderationRevision ?? 0 } })}>
          <Undo2 /> Yine de onayla
        </Button>
      )}
    </div>
  )
}
