import { Link } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import {
  AlertTriangle,
  ArrowRight,
  CalendarClock,
  CheckCircle2,
  Clock,
  FileText,
  IdCard,
  Layers,
  Wallet,
} from 'lucide-react';
import { api } from '@/lib/api';
import { errorMessage } from '@/lib/errors';
import { formatDate, formatMoney } from '@/lib/format';
import { useAuth } from '@/auth/AuthContext';
import { portalConfig } from '@/pages/portal/portalConfig';
import { MonthlyPaidChart } from '@/components/charts';
import { DueList, PaymentLink, paymentMethodLabel } from '@/components/domain';
import {
  Alert,
  Button,
  Card,
  CardHeader,
  EmptyState,
  PageHeader,
  Spinner,
  StatCard,
  StatusBadge,
  Table,
  TableStateRow,
  Td,
  Th,
} from '@/components/ui';
import type { LedgerKind, PortalDashboardResponse } from '@/types/api';

export function PortalDashboardPage({ ledger }: { ledger: LedgerKind }) {
  const config = portalConfig(ledger);
  const { user } = useAuth();

  const query = useQuery({
    queryKey: [`${ledger.toLowerCase()}-dashboard`],
    queryFn: async () => (await api.get<PortalDashboardResponse>(config.dashboardApi)).data,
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
        <PageHeader eyebrow={config.eyebrow} title={config.dashboardTitle} />
        <Alert variant="danger" title="Unable to load dashboard">
          {errorMessage(query.error)}
        </Alert>
      </div>
    );
  }

  const data = query.data;
  const symbol = data.currencySymbol;
  const firstName = (user?.fullName ?? '').trim().split(/\s+/)[0] || 'there';
  const hasRecords = data.totalRecords > 0;

  return (
    <div className="space-y-6">
      <PageHeader
        eyebrow={config.eyebrow}
        title={`Welcome back, ${firstName}`}
        description={
          <>
            {config.dashboardDescription} Position as of{' '}
            <span className="font-medium text-slate-700">{formatDate(data.asOf)}</span>. The {config.isProvider ? 'provider' : 'recipient'} ledger is
            independent and is never netted against the other ledger.
          </>
        }
        actions={
          <>
            <Link to={config.statementPath}>
              <Button variant="outline" icon={FileText}>
                Statement
              </Button>
            </Link>
            <Link to={config.recordsPath}>
              <Button icon={Layers}>View {config.recordLabel.toLowerCase()}</Button>
            </Link>
          </>
        }
      />

      {user && user.kycStatus !== 'APPROVED' ? (
        <Alert variant={user.kycStatus === 'REJECTED' ? 'danger' : 'warning'} title="KYC verification is not complete">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <span>
              {user.kycStatus === 'PENDING'
                ? 'Your KYC submission is awaiting manual review by an administrator.'
                : user.kycStatus === 'REJECTED'
                  ? 'Your KYC submission was rejected. Review the reason and resubmit your documents.'
                  : 'Complete your KYC verification to keep your account compliant.'}
            </span>
            <Link to="/kyc">
              <Button size="sm" variant="outline" icon={IdCard}>
                Go to KYC
              </Button>
            </Link>
          </div>
        </Alert>
      ) : null}

      {data.overdueCount > 0 ? (
        <Alert variant="danger" title={`${data.overdueCount} overdue installment${data.overdueCount === 1 ? '' : 's'}`}>
          <div className="flex flex-wrap items-center justify-between gap-3">
            <span>
              A total of <span className="font-semibold">{formatMoney(data.overdueAmount, symbol)}</span> is past its due date. Please settle it at the earliest.
            </span>
            <Link to={`${config.schedulePath}?status=OVERDUE`}>
              <Button size="sm" variant="danger">
                Review overdue installments
              </Button>
            </Link>
          </div>
        </Alert>
      ) : null}

      <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
        <StatCard
          label="Total outstanding"
          value={formatMoney(data.totalOutstanding, symbol)}
          hint={`Principal ${formatMoney(data.principalOutstanding, symbol)} · accrued ${formatMoney(data.accruedOutstanding, symbol)}`}
          icon={Wallet}
          tone="brand"
        />
        <StatCard
          label="Total paid"
          value={formatMoney(data.totalPaid, symbol)}
          hint={`${formatMoney(data.paidLast30Days, symbol)} in the last 30 days`}
          icon={CheckCircle2}
          tone="emerald"
        />
        <StatCard
          label="Overdue"
          value={formatMoney(data.overdueAmount, symbol)}
          hint={`${data.overdueCount} open installment${data.overdueCount === 1 ? '' : 's'} past due`}
          icon={AlertTriangle}
          tone={data.overdueCount > 0 ? 'rose' : 'slate'}
        />
        <StatCard
          label={`Due within ${data.dueSoonDays} days`}
          value={formatMoney(data.dueSoonAmount, symbol)}
          hint={`${data.dueSoonCount} open installment${data.dueSoonCount === 1 ? '' : 's'}`}
          icon={CalendarClock}
          tone={data.dueSoonCount > 0 ? 'amber' : 'slate'}
        />
      </div>

      <div className="grid gap-6 xl:grid-cols-[minmax(0,1fr)_360px]">
        <Card>
          <CardHeader
            title="Payments over time"
            subtitle={`Posted payments in the last 12 months — ${config.isProvider ? 'amounts returned to you' : 'repayments made by you'}`}
          />
          <div className="p-4">
            {hasRecords ? (
              <MonthlyPaidChart
                data={data.monthlyPaid}
                currencySymbol={symbol}
                seriesName={config.isProvider ? 'Payments received' : 'Payments made'}
              />
            ) : (
              <EmptyState
                icon={Wallet}
                title="No payments yet"
                description={`Once a ${config.recordSingular} is posted and payments are recorded, your monthly payment history will appear here.`}
              />
            )}
          </div>
        </Card>

        <div className="space-y-6">
          <Card>
            <CardHeader title="Account snapshot" subtitle="Server-calculated across all your posted records" />
            <dl className="divide-y divide-slate-100 text-sm">
              <div className="flex items-center justify-between gap-3 px-5 py-3">
                <dt className="text-slate-500">Active records</dt>
                <dd className="font-semibold tabular-nums text-slate-900">{data.activeRecords}</dd>
              </div>
              <div className="flex items-center justify-between gap-3 px-5 py-3">
                <dt className="text-slate-500">Completed records</dt>
                <dd className="font-semibold tabular-nums text-slate-900">{data.completedRecords}</dd>
              </div>
              <div className="flex items-center justify-between gap-3 px-5 py-3">
                <dt className="text-slate-500">Total principal posted</dt>
                <dd className="font-semibold tabular-nums text-slate-900">{formatMoney(data.totalPrincipalPosted, symbol)}</dd>
              </div>
              <div className="flex items-center justify-between gap-3 px-5 py-3">
                <dt className="flex items-center gap-1.5 text-slate-500">
                  <Clock className="h-3.5 w-3.5" aria-hidden /> Next due
                </dt>
                <dd className="text-right">
                  {data.nextDueDate ? (
                    <>
                      <div className="font-semibold tabular-nums text-slate-900">{formatMoney(data.nextDueAmount, symbol)}</div>
                      <div className="text-xs text-slate-500">{formatDate(data.nextDueDate)}</div>
                    </>
                  ) : (
                    <span className="text-slate-400">No open installments</span>
                  )}
                </dd>
              </div>
            </dl>
          </Card>

          <Card>
            <CardHeader
              title={`Upcoming dues`}
              subtitle={`Installments due in the next ${data.dueSoonDays} days`}
              action={
                <Link to={config.schedulePath} className="text-xs font-semibold text-brand-700 hover:underline">
                  Full schedule
                </Link>
              }
            />
            <DueList
              items={data.upcomingDues}
              currencySymbol={symbol}
              emptyMessage="No installments are due in the upcoming window."
            />
          </Card>
        </div>
      </div>

      <Card className="overflow-hidden">
        <CardHeader
          title="Recent payments"
          subtitle={`Latest payments recorded in your ${config.isProvider ? 'provider' : 'recipient'} ledger`}
          action={
            <Link to={config.paymentsPath}>
              <Button size="sm" variant="outline">
                View all payments <ArrowRight className="h-3.5 w-3.5" aria-hidden />
              </Button>
            </Link>
          }
        />
        <div className="overflow-x-auto">
          <Table>
            <thead>
              <tr>
                <Th>Reference</Th>
                <Th>Record</Th>
                <Th>Payment date</Th>
                <Th className="text-right">Amount</Th>
                <Th>Method</Th>
                <Th>Status</Th>
              </tr>
            </thead>
            <tbody>
              {data.recentPayments.length === 0 ? (
                <TableStateRow colSpan={6}>
                  <EmptyState
                    icon={Wallet}
                    title="No payments recorded yet"
                    description={`Payments recorded against your ${config.recordSingular}s will appear here.`}
                    className="py-6"
                  />
                </TableStateRow>
              ) : (
                data.recentPayments.map((payment) => (
                  <tr key={`${payment.ledger}-${payment.paymentId}`} className="transition hover:bg-slate-50/70">
                    <Td>
                      <div className="font-semibold text-slate-900">{payment.systemReference}</div>
                      {payment.reference ? <div className="text-[11px] text-slate-500">Ext. ref: {payment.reference}</div> : null}
                    </Td>
                    <Td className="font-medium text-slate-800">{payment.recordReference}</Td>
                    <Td className="whitespace-nowrap">{formatDate(payment.paymentDate)}</Td>
                    <Td className="text-right font-semibold tabular-nums text-slate-900">{formatMoney(payment.amount, symbol)}</Td>
                    <Td>{paymentMethodLabel(payment.method)}</Td>
                    <Td>
                      <StatusBadge status={payment.status} />
                    </Td>
                  </tr>
                ))
              )}
            </tbody>
          </Table>
        </div>
        <div className="border-t border-slate-100 px-5 py-3 text-xs text-slate-500">
          Looking for one record? Open it from{' '}
          <PaymentLink to={config.recordsPath}>{config.recordLabel}</PaymentLink> to see its schedule and payments.
        </div>
      </Card>
    </div>
  );
}
