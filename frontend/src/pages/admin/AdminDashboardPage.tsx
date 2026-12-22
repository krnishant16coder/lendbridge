import { useQuery } from '@tanstack/react-query';
import { Link } from 'react-router-dom';
import {
  Activity,
  AlertTriangle,
  ArrowDownToLine,
  ArrowUpFromLine,
  CalendarClock,
  Clock,
  Landmark,
  ShieldCheck,
  TrendingUp,
  UserCheck,
  Users,
} from 'lucide-react';
import { api } from '@/lib/api';
import { errorMessage } from '@/lib/errors';
import { formatDate, formatDateTime, relativeTime } from '@/lib/format';
import { Alert, Badge, Button, Card, CardHeader, EmptyState, PageHeader, Spinner, StatCard, StatusBadge, TableStateRow, Td, Th } from '@/components/ui';
import { AdminFlowsChart } from '@/components/charts';
import { DueList, LedgerPill, MoneyText, paymentMethodLabel } from '@/components/domain';
import type { AdminDashboardResponse, LedgerStats } from '@/types/api';

function LedgerSummary({
  title,
  subtitle,
  icon: Icon,
  accent,
  stats,
  currencySymbol,
  dueSoonDays,
  recordsHref,
  paymentsHref,
}: {
  title: string;
  subtitle: string;
  icon: typeof Landmark;
  accent: 'brand' | 'violet';
  stats: LedgerStats;
  currencySymbol: string;
  dueSoonDays: number;
  recordsHref: string;
  paymentsHref: string;
}) {
  return (
    <Card className="overflow-hidden">
      <div className={`flex flex-wrap items-center justify-between gap-3 border-b border-slate-100 px-5 py-4 ${accent === 'brand' ? 'bg-gradient-to-r from-brand-50/80 to-transparent' : 'bg-gradient-to-r from-violet-50/80 to-transparent'}`}>
        <div className="flex items-center gap-3">
          <div className={`flex h-10 w-10 items-center justify-center rounded-xl ${accent === 'brand' ? 'bg-brand-600 text-white' : 'bg-violet-600 text-white'}`}>
            <Icon className="h-5 w-5" aria-hidden />
          </div>
          <div>
            <h2 className="text-[15px] font-semibold text-slate-900">{title}</h2>
            <p className="text-xs text-slate-500">{subtitle}</p>
          </div>
        </div>
        <div className="flex flex-wrap gap-2">
          <Link to={recordsHref}><Button size="sm" variant="outline">View records</Button></Link>
          <Link to={paymentsHref}><Button size="sm" variant="outline">View payments</Button></Link>
        </div>
      </div>
      <div className="grid gap-px bg-slate-100 sm:grid-cols-2 lg:grid-cols-4">
        <div className="bg-white p-5">
          <div className="text-[11px] font-semibold uppercase tracking-wide text-slate-500">Total principal posted</div>
          <div className="mt-1.5 text-xl font-bold tabular-nums text-slate-900">{formatCurrency(stats.totalPrincipalPosted, currencySymbol)}</div>
          <div className="mt-1 text-xs text-slate-500">{stats.activeRecords} active · {stats.completedRecords} completed</div>
        </div>
        <div className="bg-white p-5">
          <div className="text-[11px] font-semibold uppercase tracking-wide text-slate-500">Total outstanding</div>
          <div className="mt-1.5 text-xl font-bold tabular-nums text-slate-900">{formatCurrency(stats.totalOutstanding, currencySymbol)}</div>
          <div className="mt-1 text-xs text-slate-500">Principal {formatCurrency(stats.principalOutstanding, currencySymbol)} · accrued {formatCurrency(stats.accruedOutstanding, currencySymbol)}</div>
        </div>
        <div className="bg-white p-5">
          <div className="text-[11px] font-semibold uppercase tracking-wide text-slate-500">Total paid</div>
          <div className="mt-1.5 text-xl font-bold tabular-nums text-emerald-700">{formatCurrency(stats.totalPaid, currencySymbol)}</div>
          <div className="mt-1 text-xs text-slate-500">Posted payments, reversals excluded</div>
        </div>
        <div className="bg-white p-5">
          <div className="flex items-center justify-between">
            <div className="text-[11px] font-semibold uppercase tracking-wide text-slate-500">Next due</div>
            <Clock className="h-4 w-4 text-slate-300" aria-hidden />
          </div>
          <div className="mt-1.5 text-xl font-bold tabular-nums text-slate-900">{stats.nextDueDate ? formatCurrency(stats.nextDueAmount, currencySymbol) : '—'}</div>
          <div className="mt-1 text-xs text-slate-500">{stats.nextDueDate ? formatDate(stats.nextDueDate) : 'No open installments'}</div>
        </div>
      </div>
      <div className="grid gap-3 border-t border-slate-100 p-4 sm:grid-cols-2">
        <div className={`flex items-center justify-between gap-3 rounded-xl border px-4 py-3 ${stats.overdueCount > 0 ? 'border-rose-200 bg-rose-50/70' : 'border-slate-200 bg-slate-50/60'}`}>
          <div className="flex items-center gap-2.5">
            <AlertTriangle className={`h-4 w-4 ${stats.overdueCount > 0 ? 'text-rose-600' : 'text-slate-400'}`} aria-hidden />
            <div>
              <div className="text-xs font-semibold uppercase tracking-wide text-slate-500">Overdue</div>
              <div className="text-xs text-slate-500">{stats.overdueCount} open installment{stats.overdueCount === 1 ? '' : 's'}</div>
            </div>
          </div>
          <div className={`text-base font-bold tabular-nums ${stats.overdueCount > 0 ? 'text-rose-700' : 'text-slate-500'}`}>{formatCurrency(stats.overdueAmount, currencySymbol)}</div>
        </div>
        <div className="flex items-center justify-between gap-3 rounded-xl border border-amber-200/70 bg-amber-50/50 px-4 py-3">
          <div className="flex items-center gap-2.5">
            <CalendarClock className="h-4 w-4 text-amber-600" aria-hidden />
            <div>
              <div className="text-xs font-semibold uppercase tracking-wide text-slate-500">Due within {dueSoonDays} days</div>
              <div className="text-xs text-slate-500">{stats.dueSoonCount} open installment{stats.dueSoonCount === 1 ? '' : 's'}</div>
            </div>
          </div>
          <div className="text-base font-bold tabular-nums text-amber-800">{formatCurrency(stats.dueSoonAmount, currencySymbol)}</div>
        </div>
      </div>
    </Card>
  );
}

function formatCurrency(value: number | string | null | undefined, symbol: string): string {
  const numeric = Number(value ?? 0);
  if (!Number.isFinite(numeric)) return '—';
  const indian = symbol.includes('₹') || /^(rs\.?|inr)$/i.test(symbol.trim());
  const formatted = new Intl.NumberFormat(indian ? 'en-IN' : 'en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 }).format(numeric);
  return symbol.trim() ? `${symbol.trim()} ${formatted}` : formatted;
}

export function AdminDashboardPage() {
  const query = useQuery({
    queryKey: ['admin-dashboard'],
    queryFn: async () => (await api.get<AdminDashboardResponse>('/admin/dashboard')).data,
  });

  if (query.isLoading) {
    return (
      <div className="flex min-h-[50vh] items-center justify-center gap-2 text-sm text-slate-500">
        <Spinner /> Loading dashboard…
      </div>
    );
  }
  if (query.isError || !query.data) {
    return (
      <div>
        <PageHeader title="Dashboard" />
        <Alert variant="danger" title="Unable to load dashboard">{errorMessage(query.error)}</Alert>
      </div>
    );
  }

  const data = query.data;
  const symbol = data.currencySymbol;
  const users = data.users;

  return (
    <div className="space-y-6">
      <PageHeader
        eyebrow="Administration"
        title="Operations dashboard"
        description={
          <>
            Overview of accounts, records and collections as of <span className="font-medium text-slate-700">{formatDate(data.asOf)}</span>. Provider and recipient ledgers are reported separately and never netted.
          </>
        }
        actions={
          <>
            <Link to="/admin/reports"><Button variant="outline" icon={TrendingUp}>Reports</Button></Link>
            <Link to="/admin/invitations"><Button icon={UserCheck}>Invite user</Button></Link>
          </>
        }
      />

      <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
        <StatCard label="Total users" value={users.totalUsers} hint={`${users.activeUsers} active accounts`} icon={Users} tone="brand" />
        <StatCard
          label="Funds providers"
          value={users.providers}
          hint="Provider ledger account holders"
          icon={ArrowDownToLine}
          tone="emerald"
        />
        <StatCard
          label="Funds recipients"
          value={users.recipients}
          hint="Recipient ledger account holders"
          icon={ArrowUpFromLine}
          tone="violet"
        />
        <StatCard
          label="Pending KYC reviews"
          value={users.pendingKyc}
          hint={users.pendingKyc > 0 ? 'Awaiting manual verification' : 'No submissions waiting'}
          icon={ShieldCheck}
          tone={users.pendingKyc > 0 ? 'amber' : 'slate'}
        />
      </div>

      <div className="grid gap-6 xl:grid-cols-2">
        <LedgerSummary
          title="Provider ledger"
          subtitle="Funds received and amounts returned to providers"
          icon={ArrowDownToLine}
          accent="brand"
          stats={data.providerLedger}
          currencySymbol={symbol}
          dueSoonDays={data.dueSoonDays}
          recordsHref="/admin/funds-received"
          paymentsHref="/admin/provider-payments"
        />
        <LedgerSummary
          title="Recipient ledger"
          subtitle="Funds disbursed and repayments made by recipients"
          icon={ArrowUpFromLine}
          accent="violet"
          stats={data.recipientLedger}
          currencySymbol={symbol}
          dueSoonDays={data.dueSoonDays}
          recordsHref="/admin/funds-disbursed"
          paymentsHref="/admin/recipient-payments"
        />
      </div>

      <Card>
        <CardHeader
          title="Monthly flows"
          subtitle="Separate gross flows per ledger for the last 12 months — never netted together."
          action={<Badge tone="neutral">{data.currencyCode}</Badge>}
        />
        <div className="p-4 sm:p-5">
          {data.monthlyFlows.length === 0 ? (
            <EmptyState icon={Activity} title="No flow data yet" description="Monthly flows will appear once records and payments are posted." />
          ) : (
            <AdminFlowsChart data={data.monthlyFlows} currencySymbol={symbol} />
          )}
        </div>
      </Card>

      <div className="grid gap-6 xl:grid-cols-2">
        <Card className="overflow-hidden">
          <CardHeader
            title="Upcoming dues"
            subtitle={`Open installments due within ${data.dueSoonDays} days or already overdue`}
            action={<Link to="/admin/schedules" className="text-xs font-semibold text-brand-600 hover:text-brand-700">All schedules →</Link>}
          />
          <div className="max-h-[420px] overflow-y-auto">
            <DueList items={data.upcomingDues} currencySymbol={symbol} showLedger emptyMessage="No installments due in the near term." />
          </div>
        </Card>

        <Card className="overflow-hidden">
          <CardHeader
            title="Overdue installments"
            subtitle="Installments past their due date with an outstanding balance"
            action={<Badge tone={data.overdueInstallments.length > 0 ? 'danger' : 'success'} dot>{data.overdueInstallments.length} overdue</Badge>}
          />
          <div className="max-h-[420px] overflow-y-auto">
            <DueList items={data.overdueInstallments} currencySymbol={symbol} showLedger emptyMessage="No overdue installments — every installment is on track." />
          </div>
        </Card>
      </div>

      <div className="grid gap-6 xl:grid-cols-[minmax(0,1.5fr)_minmax(0,1fr)]">
        <Card className="overflow-hidden">
          <CardHeader title="Recent payments" subtitle="Latest posted and reversed payments across both ledgers" />
          <div className="overflow-x-auto">
            <table className="table-base">
              <thead>
                <tr>
                  <Th>Reference</Th>
                  <Th>Account</Th>
                  <Th>Date</Th>
                  <Th className="text-right">Amount</Th>
                  <Th>Method</Th>
                  <Th>Status</Th>
                </tr>
              </thead>
              <tbody>
                {data.recentPayments.length === 0 ? (
                  <TableStateRow colSpan={6}>No payments recorded yet.</TableStateRow>
                ) : (
                  data.recentPayments.map((payment) => (
                    <tr key={`${payment.ledger}-${payment.paymentId}`} className="transition hover:bg-slate-50/70">
                      <Td>
                        <div className="font-semibold text-slate-900">{payment.systemReference}</div>
                        <div className="mt-0.5"><LedgerPill ledger={payment.ledger} /></div>
                      </Td>
                      <Td>
                        <div className="font-medium text-slate-800">{payment.accountName}</div>
                        <div className="text-[11px] text-slate-500">{payment.recordReference}</div>
                      </Td>
                      <Td className="whitespace-nowrap">{formatDate(payment.paymentDate)}</Td>
                      <Td className="text-right font-semibold text-slate-900"><MoneyText value={payment.amount} symbol={symbol} /></Td>
                      <Td>{paymentMethodLabel(payment.method)}</Td>
                      <Td><StatusBadge status={payment.status} /></Td>
                    </tr>
                  ))
                )}
              </tbody>
            </table>
          </div>
        </Card>

        <Card className="overflow-hidden">
          <CardHeader
            title="Recent activity"
            subtitle="Latest entries from the immutable audit trail"
            action={<Link to="/admin/audit" className="text-xs font-semibold text-brand-600 hover:text-brand-700">Audit logs →</Link>}
          />
          {data.recentActivity.length === 0 ? (
            <EmptyState icon={Activity} title="No activity recorded" />
          ) : (
            <ul className="divide-y divide-slate-100">
              {data.recentActivity.map((item) => (
                <li key={item.id} className="flex items-start gap-3 px-5 py-3.5">
                  <div className="mt-0.5 flex h-8 w-8 shrink-0 items-center justify-center rounded-lg bg-slate-100 text-slate-500">
                    <Activity className="h-4 w-4" aria-hidden />
                  </div>
                  <div className="min-w-0 flex-1">
                    <div className="text-sm text-slate-800">{item.summary ?? item.action}</div>
                    <div className="mt-0.5 flex flex-wrap items-center gap-x-2 text-[11px] text-slate-500">
                      <span className="font-medium text-slate-600">{item.actorEmail ?? 'system'}</span>
                      <span>·</span>
                      <span>{item.action}</span>
                      <span>·</span>
                      <span title={formatDateTime(item.createdAt)}>{relativeTime(item.createdAt)}</span>
                    </div>
                  </div>
                </li>
              ))}
            </ul>
          )}
        </Card>
      </div>
    </div>
  );
}
