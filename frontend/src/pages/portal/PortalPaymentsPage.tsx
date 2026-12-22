import { useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { ArrowLeft, Eye, HandCoins } from 'lucide-react';
import { api } from '@/lib/api';
import { cleanParams, formatDate, formatDateTime, formatMoney } from '@/lib/format';
import { errorMessage } from '@/lib/errors';
import { PAYMENT_STATUS_OPTIONS } from '@/lib/constants';
import { usePublicSettings } from '@/hooks/usePublicSettings';
import { portalConfig } from '@/pages/portal/portalConfig';
import {
  PaymentAllocationsCell,
  PaymentDetailModal,
  paymentMethodLabel,
  type AnyPayment,
} from '@/components/domain';
import {
  Alert,
  Button,
  Card,
  EmptyState,
  Input,
  PageHeader,
  Pagination,
  Select,
  StatusBadge,
  Table,
  TableStateRow,
  Td,
  Th,
} from '@/components/ui';
import type {
  LedgerKind,
  PageResponse,
  PaymentStatus,
  ProviderPaymentResponse,
  RecipientPaymentResponse,
} from '@/types/api';

function recordOf(payment: AnyPayment, provider: boolean): { id: number; reference: string } {
  if (provider) {
    const p = payment as ProviderPaymentResponse;
    return { id: p.fundsReceivedId, reference: p.fundsReceivedReference };
  }
  const p = payment as RecipientPaymentResponse;
  return { id: p.fundsDisbursedId, reference: p.fundsDisbursedReference };
}

export function PortalPaymentsPage({ ledger }: { ledger: LedgerKind }) {
  const config = portalConfig(ledger);
  const settingsQuery = usePublicSettings();
  const symbol = settingsQuery.data?.currencySymbol ?? '₹';
  const [searchParams, setSearchParams] = useSearchParams();
  const recordFilter = searchParams.get('recordId') ?? '';

  const [status, setStatus] = useState<'' | PaymentStatus>('');
  const [from, setFrom] = useState('');
  const [to, setTo] = useState('');
  const [page, setPage] = useState(0);
  const [selected, setSelected] = useState<AnyPayment | null>(null);

  const query = useQuery({
    queryKey: [`${ledger.toLowerCase()}-payments`, { status, from, to, recordFilter, page }],
    queryFn: async () => {
      const { data } = await api.get<PageResponse<ProviderPaymentResponse | RecipientPaymentResponse>>(config.paymentsApi, {
        params: cleanParams({
          status,
          [config.paymentRecordIdParam]: recordFilter,
          from,
          to,
          page,
          size: 15,
          sort: 'paymentDate,desc',
        }),
      });
      return data;
    },
  });

  const clearRecordFilter = () => {
    const next = new URLSearchParams(searchParams);
    next.delete('recordId');
    setSearchParams(next, { replace: true });
    setPage(0);
  };

  const clearFilters = () => {
    setStatus('');
    setFrom('');
    setTo('');
    setPage(0);
    if (recordFilter) clearRecordFilter();
  };

  const hasFilters = Boolean(status || from || to || recordFilter);
  const data = query.data;

  return (
    <div>
      <PageHeader
        eyebrow={config.eyebrow}
        title={config.paymentsTitle}
        description={config.paymentsDescription}
        actions={
          <div className="flex items-center gap-2 rounded-lg border border-slate-200 bg-white px-3 py-2 text-xs font-medium text-slate-500 shadow-sm">
            <HandCoins className="h-4 w-4 text-emerald-500" aria-hidden />
            {data ? `${data.totalElements.toLocaleString()} payment${data.totalElements === 1 ? '' : 's'}` : 'Loading…'}
          </div>
        }
      />

      {recordFilter ? (
        <Alert variant="info" className="mb-4">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <span>
              Showing payments allocated to record{' '}
              <span className="font-semibold">{recordFilter}</span>.
            </span>
            <div className="flex flex-wrap gap-2">
              <Link to={config.recordDetailPath(recordFilter)}>
                <Button size="sm" variant="outline" icon={ArrowLeft}>
                  Open record
                </Button>
              </Link>
              <Button size="sm" variant="outline" onClick={clearRecordFilter}>
                Show all payments
              </Button>
            </div>
          </div>
        </Alert>
      ) : null}

      <Card className="mb-5 p-4">
        <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-[180px_160px_160px_auto]">
          <Select
            value={status}
            onChange={(event) => {
              setStatus(event.target.value as '' | PaymentStatus);
              setPage(0);
            }}
            aria-label="Filter by payment status"
          >
            <option value="">All statuses</option>
            {PAYMENT_STATUS_OPTIONS.map((option) => (
              <option key={option.value} value={option.value}>
                {option.label}
              </option>
            ))}
          </Select>
          <Input
            type="date"
            value={from}
            max={to || undefined}
            onChange={(event) => {
              setFrom(event.target.value);
              setPage(0);
            }}
            aria-label="Payment date from"
            title="Payment date from"
          />
          <Input
            type="date"
            value={to}
            min={from || undefined}
            onChange={(event) => {
              setTo(event.target.value);
              setPage(0);
            }}
            aria-label="Payment date to"
            title="Payment date to"
          />
          <Button variant="ghost" onClick={clearFilters} disabled={!hasFilters}>
            Clear filters
          </Button>
        </div>
      </Card>

      {query.isError ? (
        <Alert variant="danger" title="Unable to load payments" className="mb-4">
          {errorMessage(query.error)}
        </Alert>
      ) : null}

      <Card className="overflow-hidden">
        <div className="overflow-x-auto">
          <Table>
            <thead>
              <tr>
                <Th>Reference</Th>
                <Th>Record</Th>
                <Th>Payment date</Th>
                <Th className="text-right">Amount</Th>
                <Th>Method</Th>
                <Th>Allocations</Th>
                <Th>Status</Th>
                <Th className="text-right">Details</Th>
              </tr>
            </thead>
            <tbody>
              {query.isLoading ? (
                <TableStateRow colSpan={8}>Loading payments…</TableStateRow>
              ) : !data || data.content.length === 0 ? (
                <tr>
                  <td colSpan={8}>
                    <EmptyState
                      icon={HandCoins}
                      title={hasFilters ? 'No payments match the filters' : 'No payments recorded yet'}
                      description={
                        hasFilters
                          ? 'Try clearing the status, date or record filters to see more payments.'
                          : `Payments recorded by the LendBridge team for your ${config.recordSingular}s will appear here.`
                      }
                    />
                  </td>
                </tr>
              ) : (
                data.content.map((payment) => {
                  const rec = recordOf(payment, config.isProvider);
                  return (
                    <tr key={payment.id} className="transition hover:bg-slate-50/70">
                      <Td>
                        <div className="font-semibold text-slate-900">{payment.systemReference}</div>
                        <div className="text-[11px] text-slate-500">Recorded {formatDateTime(payment.createdAt)}</div>
                      </Td>
                      <Td>
                        <Link
                          to={config.recordDetailPath(rec.id)}
                          className="font-medium text-brand-700 underline-offset-2 hover:underline"
                        >
                          {rec.reference}
                        </Link>
                        {payment.reference ? <div className="text-[11px] text-slate-500">Ext. ref: {payment.reference}</div> : null}
                      </Td>
                      <Td className="whitespace-nowrap">{formatDate(payment.paymentDate)}</Td>
                      <Td className="text-right font-semibold tabular-nums text-slate-900">{formatMoney(payment.amount, symbol)}</Td>
                      <Td>{paymentMethodLabel(payment.method)}</Td>
                      <Td>
                        <PaymentAllocationsCell allocations={payment.allocations ?? []} currencySymbol={symbol} />
                      </Td>
                      <Td>
                        <StatusBadge status={payment.status} />
                      </Td>
                      <Td className="text-right">
                        <Button size="sm" variant="outline" icon={Eye} onClick={() => setSelected(payment)}>
                          View
                        </Button>
                      </Td>
                    </tr>
                  );
                })
              )}
            </tbody>
          </Table>
        </div>
        {data ? <Pagination page={data.page} totalPages={data.totalPages} totalElements={data.totalElements} onChange={setPage} /> : null}
        <div className="border-t border-slate-100 px-5 py-3 text-xs text-slate-500">
          Payments are allocated oldest-first across open installments. Posted payments are never edited or deleted — if a payment is reversed by an
          administrator it stays listed with a Reversed status and its allocations released.
        </div>
      </Card>

      <PaymentDetailModal
        payment={selected}
        paymentType={ledger}
        currencySymbol={symbol}
        canReverse={false}
        onClose={() => setSelected(null)}
      />
    </div>
  );
}
