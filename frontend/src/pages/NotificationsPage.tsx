import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  ArrowUpFromLine,
  BadgeCheck,
  Bell,
  BellRing,
  CalendarClock,
  CheckCheck,
  HandCoins,
  MailPlus,
  RotateCcw,
  ShieldAlert,
  Sparkles,
  UserPlus,
} from 'lucide-react';
import { api } from '@/lib/api';
import { cn } from '@/lib/cn';
import { errorMessage } from '@/lib/errors';
import { formatDateTime, relativeTime } from '@/lib/format';
import { NOTIFICATION_TYPE_LABEL } from '@/lib/constants';
import { Alert, Button, Card, EmptyState, PageHeader, Pagination, Tabs } from '@/components/ui';
import { useToast } from '@/components/toast';
import { cleanParams } from '@/lib/format';
import type { NotificationResponse, NotificationType, PageResponse } from '@/types/api';

const typeIcon: Record<NotificationType, { icon: typeof Bell; className: string }> = {
  INVITATION_SENT: { icon: MailPlus, className: 'bg-brand-50 text-brand-600' },
  INVITATION_ACCEPTED: { icon: UserPlus, className: 'bg-emerald-50 text-emerald-600' },
  WELCOME: { icon: Sparkles, className: 'bg-brand-50 text-brand-600' },
  KYC_SUBMITTED: { icon: BellRing, className: 'bg-sky-50 text-sky-600' },
  KYC_APPROVED: { icon: BadgeCheck, className: 'bg-emerald-50 text-emerald-600' },
  KYC_REJECTED: { icon: ShieldAlert, className: 'bg-rose-50 text-rose-600' },
  FINANCIAL_RECORD_ACTIVATED: { icon: ArrowUpFromLine, className: 'bg-violet-50 text-violet-600' },
  UPCOMING_DUE: { icon: CalendarClock, className: 'bg-amber-50 text-amber-600' },
  PAYMENT_RECORDED: { icon: HandCoins, className: 'bg-emerald-50 text-emerald-600' },
  PAYMENT_REVERSED: { icon: RotateCcw, className: 'bg-rose-50 text-rose-600' },
};

export function NotificationsPage() {
  const toast = useToast();
  const queryClient = useQueryClient();
  const [tab, setTab] = useState<'all' | 'unread'>('all');
  const [page, setPage] = useState(0);

  const listQuery = useQuery({
    queryKey: ['notifications', 'list', tab, page],
    queryFn: async () => {
      const { data } = await api.get<PageResponse<NotificationResponse>>('/notifications', {
        params: cleanParams({ unreadOnly: tab === 'unread' ? true : undefined, page, size: 15 }),
      });
      return data;
    },
  });

  const unreadQuery = useQuery({
    queryKey: ['notifications', 'unread-count'],
    queryFn: async () => (await api.get<{ count: number }>('/notifications/unread-count')).data.count,
  });

  const refreshAll = () => {
    queryClient.invalidateQueries({ queryKey: ['notifications'] });
  };

  const markReadMutation = useMutation({
    mutationFn: async (id: number) => (await api.patch<NotificationResponse>(`/notifications/${id}/read`)).data,
    onSuccess: refreshAll,
    onError: (error) => toast.error('Could not update notification', errorMessage(error)),
  });

  const markAllMutation = useMutation({
    mutationFn: async () => (await api.post<{ updated: number }>('/notifications/read-all')).data,
    onSuccess: (result) => {
      refreshAll();
      toast.success('Notifications updated', result.updated > 0 ? `${result.updated} notification${result.updated === 1 ? '' : 's'} marked as read.` : 'Everything was already read.');
    },
    onError: (error) => toast.error('Could not update notifications', errorMessage(error)),
  });

  const unread = unreadQuery.data ?? 0;
  const data = listQuery.data;

  return (
    <div className="mx-auto max-w-4xl">
      <PageHeader
        title="Notifications"
        description="In-app alerts about your account, KYC review, payments and upcoming dues."
        actions={
          <Button
            variant="outline"
            icon={CheckCheck}
            loading={markAllMutation.isPending}
            disabled={unread === 0}
            onClick={() => markAllMutation.mutate()}
          >
            Mark all as read
          </Button>
        }
      />

      <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
        <Tabs
          value={tab}
          onChange={(value) => {
            setTab(value);
            setPage(0);
          }}
          items={[
            { value: 'all', label: 'All notifications' },
            { value: 'unread', label: 'Unread', count: unread },
          ]}
        />
        <span className="text-xs text-slate-500">Newest first · updates automatically</span>
      </div>

      <Card>
        {listQuery.isError ? (
          <div className="p-5"><Alert variant="danger">{errorMessage(listQuery.error)}</Alert></div>
        ) : listQuery.isLoading ? (
          <div className="space-y-3 p-5">
            {[0, 1, 2].map((i) => (
              <div key={i} className="flex animate-pulse items-start gap-3 rounded-xl border border-slate-100 p-4">
                <div className="h-9 w-9 rounded-xl bg-slate-100" />
                <div className="flex-1 space-y-2">
                  <div className="h-3.5 w-1/3 rounded bg-slate-100" />
                  <div className="h-3 w-2/3 rounded bg-slate-100" />
                </div>
              </div>
            ))}
          </div>
        ) : !data || data.content.length === 0 ? (
          <EmptyState
            icon={Bell}
            title={tab === 'unread' ? 'No unread notifications' : 'No notifications yet'}
            description={tab === 'unread' ? 'You are all caught up. Switch to “All notifications” to review earlier messages.' : 'Important account and payment updates will appear here.'}
          />
        ) : (
          <>
            <ul className="divide-y divide-slate-100">
              {data.content.map((item) => {
                const config = typeIcon[item.type] ?? { icon: Bell, className: 'bg-slate-100 text-slate-500' };
                const Icon = config.icon;
                return (
                  <li key={item.id} className={cn('flex items-start gap-3.5 px-5 py-4 transition', !item.read && 'bg-brand-50/40')}>
                    <div className={cn('mt-0.5 flex h-10 w-10 shrink-0 items-center justify-center rounded-xl', config.className)}>
                      <Icon className="h-[18px] w-[18px]" aria-hidden />
                    </div>
                    <div className="min-w-0 flex-1">
                      <div className="flex flex-wrap items-center gap-2">
                        <span className={cn('text-sm', item.read ? 'font-medium text-slate-700' : 'font-semibold text-slate-900')}>{item.title}</span>
                        {!item.read ? <span className="h-2 w-2 rounded-full bg-brand-500" aria-label="Unread" /> : null}
                        <span className="rounded-full bg-slate-100 px-2 py-0.5 text-[10px] font-semibold uppercase tracking-wide text-slate-500">
                          {NOTIFICATION_TYPE_LABEL[item.type] ?? item.type}
                        </span>
                      </div>
                      <p className="mt-1 whitespace-pre-line text-sm leading-relaxed text-slate-600">{item.message}</p>
                      <div className="mt-1.5 text-xs text-slate-400" title={formatDateTime(item.createdAt)}>{relativeTime(item.createdAt)}</div>
                    </div>
                    {!item.read ? (
                      <Button
                        size="sm"
                        variant="ghost"
                        onClick={() => markReadMutation.mutate(item.id)}
                        loading={markReadMutation.isPending && markReadMutation.variables === item.id}
                      >
                        Mark read
                      </Button>
                    ) : null}
                  </li>
                );
              })}
            </ul>
            <Pagination page={data.page} totalPages={data.totalPages} totalElements={data.totalElements} onChange={setPage} />
          </>
        )}
      </Card>
    </div>
  );
}
