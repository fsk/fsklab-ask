import { useState } from 'react'
import { Link } from 'react-router-dom'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { EyeOff, Loader2 } from 'lucide-react'
import { toast } from 'sonner'
import { api, errorMessage } from '@/lib/api'
import type { AdminMetrics, ConversationView, ReportView } from '@/lib/types'
import { REPORT_REASONS } from '@/lib/types'
import { cn, formatRelative } from '@/lib/utils'
import { Button } from '@/components/ui/button'
import { Badge, Skeleton } from '@/components/ui/form'
import { ConversationThread } from '@/components/conversation/Thread'

function reasonLabel(reason: string) {
  return REPORT_REASONS.find((item) => item.value === reason)?.label ?? reason
}

function statusLabel(status: string) {
  if (status === 'OPEN') return 'Açık'
  if (status === 'RESOLVED') return 'Çözüldü'
  return 'Reddedildi'
}

export function AdminPage() {
  const queryClient = useQueryClient()
  const [status, setStatus] = useState('OPEN')
  const [expanded, setExpanded] = useState<string | null>(null)
  const metrics = useQuery({ queryKey: ['admin-metrics'], queryFn: () => api.get<AdminMetrics>('/api/admin/metrics') })
  const reports = useQuery({
    queryKey: ['admin-reports', status],
    queryFn: () => api.get<ReportView[]>(`/api/admin/reports?status=${status}`),
  })
  const detail = useQuery({
    queryKey: ['admin-conversation', expanded],
    queryFn: () => api.get<ConversationView>(`/api/admin/conversations/${expanded}`),
    enabled: Boolean(expanded),
  })

  async function resolve(report: ReportView, next: string, hideConversation: boolean) {
    try {
      await api.post(`/api/admin/reports/${report.id}/resolve`, { status: next, hideConversation })
      toast.success('Bildirim güncellendi.')
      queryClient.invalidateQueries({ queryKey: ['admin-reports'] })
      queryClient.invalidateQueries({ queryKey: ['admin-metrics'] })
      queryClient.invalidateQueries({ queryKey: ['admin-conversation'] })
    } catch (error) {
      toast.error(errorMessage(error))
    }
  }

  const items = metrics.data
    ? [
        ['Günlük aktif kullanıcı', metrics.data.dailyActiveUsers],
        ['Kayıtlı kullanıcı', metrics.data.registeredUsers],
        ['Anonim oturum', metrics.data.anonymousSessions],
        ['Günlük mesaj', metrics.data.dailyMessages],
        ['Konuşma yanıt oranı', `%${metrics.data.conversationReplyRate.toLocaleString('tr-TR')}`],
        ['Paylaşım', metrics.data.shareActions],
        ['Bugünkü anonim oturum', metrics.data.anonymousSessionsToday],
        ['Bugünkü paylaşım', metrics.data.shareActionsToday],
        ['Açık bildirim', metrics.data.openReports],
      ]
    : []

  return (
    <div className="space-y-8">
      <div>
        <p className="text-sm font-semibold text-brand">Yönetim</p>
        <h1 className="font-serif text-3xl font-bold">Moderasyon paneli</h1>
        <p className="mt-1 text-sm text-muted-foreground">Toplu metrikler anonim kullanıcıların kimliğini içermez.</p>
      </div>

      <section aria-label="Toplu metrikler" className="grid grid-cols-2 gap-3 sm:grid-cols-3">
        {metrics.isLoading && Array.from({ length: 6 }).map((_, index) => <Skeleton key={index} className="h-24" />)}
        {items.map(([label, value]) => (
          <div key={String(label)} className="rounded-3xl border border-border bg-card p-4">
            <p className="font-serif text-3xl font-bold">{typeof value === 'number' ? value.toLocaleString('tr-TR') : value}</p>
            <p className="mt-1 text-xs text-muted-foreground">{label}</p>
          </div>
        ))}
      </section>

      {metrics.data && (
        <section className="grid gap-4 sm:grid-cols-2">
          <DailyChart title="Son 14 gün aktif kullanıcı" data={metrics.data.activeUsersLast14Days} />
          <DailyChart title="Son 14 gün paylaşım" data={metrics.data.sharesLast14Days} />
        </section>
      )}

      <section className="space-y-4" aria-labelledby="reports-title">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <h2 id="reports-title" className="font-serif text-2xl font-bold">Bildirimler</h2>
          <div className="flex gap-1 rounded-full bg-secondary p-1" role="tablist">
            {[['OPEN', 'Açık'], ['RESOLVED', 'Çözülen'], ['DISMISSED', 'Reddedilen'], ['ALL', 'Tümü']].map(([value, label]) => (
              <button
                key={value}
                type="button"
                role="tab"
                aria-selected={status === value}
                onClick={() => setStatus(value)}
                className={cn('rounded-full px-3 py-1.5 text-sm font-semibold', status === value ? 'bg-card shadow-sm' : 'text-muted-foreground')}
              >
                {label}
              </button>
            ))}
          </div>
        </div>

        {reports.isLoading && <Skeleton className="h-32" />}
        {reports.data?.length === 0 && <p className="rounded-3xl border border-dashed border-border p-8 text-center text-muted-foreground">Bu durumda bildirim yok.</p>}

        <div className="space-y-3">
          {reports.data?.map((report) => (
            <article key={report.id} className="rounded-3xl border border-border bg-card p-4">
              <div className="flex flex-wrap items-center gap-2">
                <Badge tone="brand">{reasonLabel(report.reason)}</Badge>
                <Badge>{statusLabel(report.status)}</Badge>
                {report.conversationStatus && <Badge tone={report.conversationStatus === 'HIDDEN' ? 'danger' : 'neutral'}>{report.conversationStatus}</Badge>}
                <span className="ml-auto text-xs text-muted-foreground">{formatRelative(report.createdAt)}</span>
              </div>
              <p className="mt-3 text-sm">
                Profil: {report.username ? <Link className="font-semibold underline-offset-4 hover:underline" to={`/${report.username}`}>@{report.username}</Link> : 'bilinmiyor'}
              </p>
              {report.details && <p className="message-text mt-2 rounded-2xl bg-secondary/60 p-3 text-sm">{report.details}</p>}
              <div className="mt-3 flex flex-wrap gap-2">
                <Button size="sm" variant="outline" onClick={() => setExpanded(expanded === report.conversationId ? null : report.conversationId)}>
                  {expanded === report.conversationId ? 'Konuşmayı kapat' : 'Konuşmayı incele'}
                </Button>
                {report.status === 'OPEN' && (
                  <>
                    <Button size="sm" variant="destructive" onClick={() => resolve(report, 'RESOLVED', true)}><EyeOff /> Gizle ve çöz</Button>
                    <Button size="sm" onClick={() => resolve(report, 'RESOLVED', false)}>Çözüldü</Button>
                    <Button size="sm" variant="ghost" onClick={() => resolve(report, 'DISMISSED', false)}>Reddet</Button>
                  </>
                )}
              </div>
              {expanded === report.conversationId && (
                <div className="mt-4 rounded-2xl border border-border p-4">
                  {detail.isLoading && <Loader2 className="animate-spin" />}
                  {detail.data && <ConversationThread conversation={detail.data} compact />}
                </div>
              )}
            </article>
          ))}
        </div>
      </section>
    </div>
  )
}

function DailyChart({ title, data }: { title: string; data: { day: string; count: number }[] }) {
  const max = Math.max(1, ...data.map((item) => item.count))
  return (
    <figure className="rounded-3xl border border-border bg-card p-4">
      <figcaption className="mb-3 text-sm font-semibold">{title}</figcaption>
      {data.length === 0 ? (
        <p className="text-sm text-muted-foreground">Henüz veri yok.</p>
      ) : (
        <div className="flex h-28 items-end gap-1" role="img" aria-label={`${title}: ${data.map((item) => `${item.day} ${item.count}`).join(', ')}`}>
          {data.map((item) => (
            <div key={item.day} className="flex flex-1 flex-col items-center justify-end gap-1" title={`${item.day}: ${item.count}`}>
              <div className="w-full rounded-t-md bg-brand/80" style={{ height: `${Math.max(4, (item.count / max) * 100)}%` }} />
            </div>
          ))}
        </div>
      )}
    </figure>
  )
}
