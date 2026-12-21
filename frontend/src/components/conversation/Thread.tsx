import { motion } from 'framer-motion'
import { Link } from 'react-router-dom'
import { AlertTriangle, Clock, Pin } from 'lucide-react'
import type { ConversationView, MessageView } from '@/lib/types'
import { cn, formatRelative } from '@/lib/utils'
import { UserAvatar } from '@/components/common/Avatar'
import { Badge } from '@/components/ui/form'

export function MessageBubble({
  message,
  avatarUrl,
  ownerName,
  compact = false,
  actions,
}: {
  message: MessageView
  avatarUrl?: string | null
  ownerName: string
  compact?: boolean
  actions?: React.ReactNode
}) {
  const owner = message.senderType === 'OWNER'
  const showModerationStatus = message.moderationStatus !== 'APPROVED' || message.flagged
  return (
    <motion.div
      initial={{ opacity: 0, y: 6 }}
      animate={{ opacity: 1, y: 0 }}
      transition={{ duration: 0.22 }}
      className={cn('flex gap-2.5', owner ? 'flex-row-reverse' : 'flex-row')}
    >
      <UserAvatar
        src={avatarUrl}
        name={owner ? ownerName : 'Anonim'}
        anonymous={!owner}
        size="sm"
        className="mt-1"
      />
      <div className={cn('flex min-w-0 max-w-[85%] flex-col', owner ? 'items-end' : 'items-start')}>
        <div className={cn('mb-1 flex items-center gap-2 px-1 text-xs', owner ? 'flex-row-reverse' : '')}>
          <span className={cn('font-semibold', owner ? 'text-foreground' : 'text-brand')}>{message.authorLabel}</span>
          <time dateTime={message.createdAt} className="text-muted-foreground">
            {formatRelative(message.createdAt)}
          </time>
        </div>
        <div
          className={cn(
            'message-text rounded-3xl px-4 py-3 leading-relaxed',
            compact ? 'text-[15px]' : 'text-base',
            owner
              ? 'rounded-tr-md bg-owner text-owner-foreground'
              : 'rounded-tl-md border border-border bg-card text-card-foreground',
            message.moderationStatus === 'REJECTED' && 'opacity-55 line-through decoration-1',
            message.moderationStatus === 'PENDING' && 'border-dashed border-amber-500/60',
          )}
        >
          {message.content}
        </div>
        {showModerationStatus && (
          <div className="mt-1.5 flex flex-wrap items-center gap-1.5">
            {message.moderationStatus === 'PENDING' && (
              <Badge tone="warning"><Clock className="size-3" /> Mesaj onay bekliyor</Badge>
            )}
            {message.moderationStatus === 'REJECTED' && <Badge tone="danger">Reddedildi</Badge>}
            {message.flagged && (
              <Badge tone="warning"><AlertTriangle className="size-3" /> İnceleme için işaretlendi</Badge>
            )}
          </div>
        )}
        {actions}
      </div>
    </motion.div>
  )
}

export function ConversationThread({
  conversation,
  compact = false,
  renderActions,
  limit,
}: {
  conversation: ConversationView
  compact?: boolean
  renderActions?: (message: MessageView) => React.ReactNode
  limit?: number
}) {
  const messages = limit ? conversation.messages.slice(0, limit) : conversation.messages
  return (
    <div className={cn('flex flex-col', compact ? 'gap-3' : 'gap-5')} role="list" aria-label="Konuşma mesajları">
      {messages.map((message, index) => (
        <div key={message.id} role="listitem" className="relative">
          {index > 0 && (
            <span
              aria-hidden
              className={cn(
                'absolute -top-4 h-4 w-px bg-border',
                message.senderType === 'OWNER' ? 'right-4' : 'left-4',
              )}
            />
          )}
          <MessageBubble
            message={message}
            avatarUrl={conversation.profile.avatarUrl}
            ownerName={conversation.profile.displayName}
            compact={compact}
            actions={renderActions?.(message)}
          />
        </div>
      ))}
      {limit && conversation.messages.length > limit && (
        <p className="text-center text-xs text-muted-foreground">
          +{conversation.messages.length - limit} mesaj daha
        </p>
      )}
    </div>
  )
}

export function ConversationMeta({ conversation, linkToProfile = false }: { conversation: ConversationView; linkToProfile?: boolean }) {
  const hasStatus =
    conversation.pinned ||
    conversation.closed ||
    (conversation.status === 'PENDING' && conversation.viewer.role !== 'VISITOR') ||
    conversation.status === 'HIDDEN' ||
    (conversation.pendingMessageCount > 0 && conversation.viewer.canManage && conversation.status !== 'PENDING') ||
    (conversation.senderBlocked && conversation.viewer.canManage)

  if (!hasStatus && !linkToProfile) {
    return null
  }

  return (
    <div className="flex flex-wrap items-center gap-1.5">
      {conversation.pinned && (
        <Badge><Pin className="size-3" /> Sabitlendi</Badge>
      )}
      {conversation.closed && <Badge>Sonlandırıldı</Badge>}
      {conversation.status === 'PENDING' && conversation.viewer.role !== 'VISITOR' && <Badge tone="warning">Konuşma onay bekliyor</Badge>}
      {conversation.status === 'HIDDEN' && <Badge tone="danger">Gizli</Badge>}
      {conversation.pendingMessageCount > 0 && conversation.viewer.canManage && conversation.status !== 'PENDING' && (
        <Badge tone="warning">{conversation.pendingMessageCount} yanıt onay bekliyor</Badge>
      )}
      {conversation.senderBlocked && conversation.viewer.canManage && <Badge tone="danger">Gönderici engelli</Badge>}
      {linkToProfile && (
        <Link to={`/${conversation.profile.username}`} className="ml-auto text-xs font-semibold text-muted-foreground hover:text-foreground">
          @{conversation.profile.username}
        </Link>
      )}
    </div>
  )
}
