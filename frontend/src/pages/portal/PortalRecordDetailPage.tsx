import { Link, useParams } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { ArrowLeft, CalendarClock, CheckCircle2, FileText, HandCoins } from 'lucide-react';
import { api } from '@/lib/api';
import { errorMessage } from '@/lib/errors';
import { formatDate, formatDateTime, formatMoney } from '@/lib/format';
import { usePublicSettings } from '@/hooks/usePublicSettings';
import { portalConfig } from '@/pages/portal/portalConfig';
import { AmortizationTable, RateText, TenureText, calculationLabel } from '@/components/domain';
import {
  Alert,
  Button,
  Card,
  CardHeader,
  DetailItem,
  PageHeader,
  Spinner,
  StatusBadge,
} from '@/components/ui';
import type { FundsDisbursedResponse, FundsReceivedResponse, LedgerKind } from '@/types/api';

export function PortalRecordDetailPage({ ledger }: { ledger: LedgerKind }) {
  const config = portalConfig(ledger);
  const { id } = useParams<{ id: string }>();
  const settingsQuery = usePublicSettings();
  const symbol = settingsQuery.data?.currencySymbol ?? '₹';

  const query = useQuery({
    queryKey: [`${ledger.toLowerCase()}-record-detail`, id],
    enabled: Boolean(id),
    queryFn: async () => {
      const { data } = await api.get<FundsReceivedResponse | FundsDisbursedResponse>(`${config.recordsApi}/${id}`);
      return data;
    },
  });

  const backLink = (
    <Link
      to={config.recordsPath}
      className="mb-4 inline-flex items-center gap-1.5 text-sm font-medium text-slate-500 transition hover:text-slate-800"
    >
      <ArrowLeft className="h-4 w-4" aria-hidden /> Back to {config.recordLabel.toLowerCase()}
    </Link>
  );

  if (query.isLoading) {
    return (
      <div>
        {backLink}
        <div className="flex min-h-[40vh] items-center justify-center gap-2 text-sm text-slate-500">
          <Spinner /> Loading {config.recordSingular}…
        </div>
      </div>
    );
  }

  if (query.isError || !query.data) {
    return (
      <div>
        {backLink}
        <PageHeader eyebrow={config.eyebrow} title={config.recordSingular.charAt(0).toUpperCase() + config.recordSingular.slice(1)} />
        <Alert variant="danger" title="Unable to load this record">
          {errorMessage(query.error, 'The record could not be found or does not belong to your account.')}
        </Alert>
      </div>
    );
  }

  const record = query.data;
  const providerRecord = record as FundsReceivedResponse;
  const recipientRecord = record as FundsDisbursedResponse;
  const principal = config.isProvider ? providerRecord.amountProvided : recipientRecord.amountDisbursed;
  const startDate = config.isProvider ? providerRecord.dateReceived : recipientRecord.disbursementDate;
  const paymentsHref = `${config.paymentsPath}?recordId=${record.id}`;

  return (
    <div>
      {backLink}
      <PageHeader
        eyebrow={`${config.eyebrow} · Record #${record.id}`}
        title={record.reference}
        description={
          <span className="inline-flex flex-wrap items-center gap-x-2 gap-y-1">
            <StatusBadge status={record.status} />
            <span>
              Posted {formatDate(record.postedAt)} · {calculationLabel(record.calculationMethod)} · Schedule v{record.scheduleVersion}
            </span>
          </span>
        }
        actions={
          <>
            <Link to={config.statementPath}>
              <Button variant="outline" icon={FileText}>
                Statement
              </Button>
            </Link>
            <Link to={paymentsHref}>
              <Button icon={HandCoins}>Payments for this record</Button>
            </Link>
          </>
        }
      />

      {record.status === 'COMPLETED' ? (
        <Alert variant="success" title="This record is fully settled" className="mb-5">
          <span className="inline-flex items-center gap-1.5">
            <CheckCircle2 className="h-4 w-4" aria-hidden /> All scheduled installments have been paid in full and the outstanding balance is zero.
          </span>
        </Alert>
      ) : null}

      <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">
        <div className="card-base p-5">
          <div className="text-[11px] font-semibold uppercase tracking-wide text-slate-500">{config.principalLabel}</div>
          <div className="mt-1.5 text-xl font-bold tabular-nums text-slate-900">{formatMoney(principal, symbol)}</div>
          <div className="mt-1 text-xs text-slate-500">{config.startLabel}: {formatDate(startDate)}</div>
        </div>
        <div className="card-base p-5">
          <div className="text-[11px] font-semibold uppercase tracking-wide text-slate-500">Total repayable</div>
          <div className="mt-1.5 text-xl font-bold tabular-nums text-slate-900">{formatMoney(record.totalScheduledAmount, symbol)}</div>
          <div className="mt-1 text-xs text-slate-500">Across {record.schedule.length} installment{record.schedule.length === 1 ? '' : 's'}</div>
        </div>
        <div className="card-base p-5">
          <div className="text-[11px] font-semibold uppercase tracking-wide text-slate-500">Total paid</div>
          <div className="mt-1.5 text-xl font-bold tabular-nums text-emerald-700">{formatMoney(record.totalPaidAmount, symbol)}</div>
          <div className="mt-1 text-xs text-slate-500">Posted payments, reversals excluded</div>
        </div>
        <div className="card-base p-5">
          <div className="text-[11px] font-semibold uppercase tracking-wide text-slate-500">Outstanding</div>
          <div className="mt-1.5 text-xl font-bold tabular-nums text-slate-900">{formatMoney(record.outstandingAmount, symbol)}</div>
          <div className="mt-1 text-xs text-slate-500">Server-calculated remaining balance</div>
        </div>
      </div>

      <Card className="mt-5">
        <CardHeader
          title="Record details"
          subtitle="Terms recorded by LendBridge administrators. Posted records are immutable."
        />
        <dl className="grid grid-cols-2 gap-x-6 gap-y-4 p-5 sm:grid-cols-3 lg:grid-cols-5">
          <DetailItem label="Annual interest rate">
            <RateText value={record.annualRate} />
          </DetailItem>
          <DetailItem label="Tenure">
            <TenureText months={record.tenureMonths} />
          </DetailItem>
          <DetailItem label="First due date">{formatDate(record.firstDueDate)}</DetailItem>
          <DetailItem label="Calculation method">{calculationLabel(record.calculationMethod)}</DetailItem>
          <DetailItem label="Posted at">{formatDateTime(record.postedAt)}</DetailItem>
          <DetailItem label="Created by">{record.createdByName ?? '—'}</DetailItem>
          <DetailItem label="Created at">{formatDateTime(record.createdAt)}</DetailItem>
          <DetailItem label="Schedule version">v{record.scheduleVersion}</DetailItem>
          <DetailItem label="Remarks" className="col-span-2 lg:col-span-3">
            {record.remarks || '—'}
          </DetailItem>
        </dl>
      </Card>

      <Card className="mt-5 overflow-hidden">
        <CardHeader
          title="Repayment schedule"
          subtitle="Reducing-balance EMI installments with the final installment adjusted so the schedule closes exactly. Payments are allocated oldest-first."
          action={
            <span className="inline-flex items-center gap-1.5 text-xs font-medium text-slate-500">
              <CalendarClock className="h-4 w-4 text-brand-500" aria-hidden /> {record.schedule.length} installments
            </span>
          }
        />
        <AmortizationTable installments={record.schedule} currencySymbol={symbol} />
        <div className="border-t border-slate-100 px-5 py-3 text-xs text-slate-500">
          Paid and remaining amounts reflect all posted payments. If a payment was reversed, the affected installments are reopened automatically and
          shown here.
        </div>
      </Card>
    </div>
  );
}
