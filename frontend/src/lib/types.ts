export type VisibilityMode = 'AUTOMATIC_PUBLICATION' | 'MANUAL_APPROVAL' | 'ANSWERED_ONLY'

export interface AppConfig {
  devLoginEnabled: boolean
  localMailCaptureEnabled?: boolean
  captcha: {
    enabled: boolean
    provider: string
    siteKey: string | null
    alwaysRequired: boolean
  }
  publicBaseUrl: string
  messageMaxLength: number
}

export interface OwnerProfile {
  id: string
  username: string
  displayName: string
  avatarUrl: string | null
  avatarSource: 'NONE' | 'GOOGLE' | 'UPLOAD'
  biography: string | null
  questionPrompt: string
  profileUrl: string
  visibilityMode: VisibilityMode
  anonymousMessagesEnabled: boolean
}

export interface Me {
  authenticated: boolean
  onboarded: boolean
  isAdmin: boolean
  user: { name: string | null; email: string | null; pictureUrl: string | null } | null
  profile: OwnerProfile | null
}

export interface PublicProfile {
  username: string
  displayName: string
  avatarUrl: string | null
  biography: string | null
  questionPrompt: string
  publishedConversationCount: number
  anonymousMessagesEnabled: boolean
  profileUrl: string
  isOwner: boolean
}

export interface SearchResult {
  username: string
  displayName: string
  avatarUrl: string | null
  biography: string | null
  profileUrl: string
}

export interface MessageView {
  id: string
  senderType: 'ANONYMOUS' | 'OWNER'
  authorLabel: string
  content: string
  createdAt: string
  moderationStatus: 'PENDING' | 'APPROVED' | 'REJECTED'
  flagged: boolean
  moderationRevision?: number | null
}

export interface ConversationView {
  id: string
  profile: {
    username: string
    displayName: string
    avatarUrl: string | null
    profileUrl: string
  }
  category: string
  categoryLabel: string
  status: 'PENDING' | 'PUBLISHED' | 'HIDDEN' | 'DELETED'
  pinned: boolean
  closed: boolean
  answered: boolean
  createdAt: string
  lastActivityAt: string
  messages: MessageView[]
  viewer: {
    role: 'OWNER' | 'ANONYMOUS_SENDER' | 'VISITOR'
    canReply: boolean
    canEnd: boolean
    canManage: boolean
  }
  pendingMessageCount: number
  senderBlocked: boolean
  publicUrl: string
  hiddenFromPublic: boolean
}

export interface Page<T> {
  items: T[]
  nextCursor: string | null
  hasMore: boolean
}

export interface SubmissionResult {
  conversationId: string
  status: string
  message: string
  pendingApproval: boolean
}

export interface OwnerStats {
  totalProfileViews: number
  totalReceivedConversations: number
  totalPublishedConversations: number
  totalAnsweredConversations: number
  totalShareActions: number
  pendingConversations: number
  hiddenConversations: number
  blockedSenders: number
  unreadNotifications: number
  viewsLast14Days: { day: string; count: number }[]
}

export interface NotificationView {
  id: string
  type: string
  text: string
  conversationId: string | null
  createdAt: string
  read: boolean
}

export interface BlockedSender {
  id: string
  sourceConversationId: string | null
  createdAt: string
}

export interface AdminMetrics {
  dailyActiveUsers: number
  registeredUsers: number
  newUsersToday: number
  anonymousSessions: number
  anonymousSessionsToday: number
  activeAnonymousSessionsToday: number
  dailyMessages: number
  totalConversations: number
  publishedConversations: number
  conversationReplyRate: number
  shareActions: number
  shareActionsToday: number
  openReports: number
  activeUsersLast14Days: { day: string; count: number }[]
  sharesLast14Days: { day: string; count: number }[]
}

export interface ReportView {
  id: string
  conversationId: string
  messageId: string | null
  reason: string
  details: string | null
  reporterType: string
  status: 'OPEN' | 'RESOLVED' | 'DISMISSED'
  resolutionNote: string | null
  createdAt: string
  username: string | null
  conversationStatus: string | null
}

export const VISIBILITY_OPTIONS: { value: VisibilityMode; label: string; description: string }[] = [
  {
    value: 'MANUAL_APPROVAL',
    label: 'Manuel onay',
    description: 'Mesajlar ve sonraki anonim yanıtlar sen onaylayana kadar yayınlanmaz.',
  },
  {
    value: 'AUTOMATIC_PUBLICATION',
    label: 'Otomatik yayın',
    description: 'Gelen mesajlar doğrudan profilinde yayınlanır. Uygunsuz içerik yine onaya düşer.',
  },
  {
    value: 'ANSWERED_ONLY',
    label: 'Yalnızca cevaplananlar',
    description: 'Konuşmalar ancak sen cevap verdiğinde herkese açık olur.',
  },
]

export const REPORT_REASONS = [
  { value: 'SPAM', label: 'Spam' },
  { value: 'HARASSMENT', label: 'Taciz veya zorbalık' },
  { value: 'HATE', label: 'Nefret söylemi' },
  { value: 'SEXUAL', label: 'Cinsel içerik' },
  { value: 'PERSONAL_INFO', label: 'Kişisel bilgi paylaşımı' },
  { value: 'VIOLENCE', label: 'Şiddet veya tehdit' },
  { value: 'OTHER', label: 'Diğer' },
]
