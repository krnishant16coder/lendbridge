import { useEffect, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { CalendarClock } from 'lucide-react';
import { api } from '@/lib/api';
import { cleanParams } from '@/lib/format';
import { errorMessage } from '@/lib/errors';
import { SCHEDULE_STATUS_OPTIONS } from '@/lib/constants';
import { usePublicSettings } from '@/hooks/usePublicSettings';
import { portalConfig } from '@/pages/portal/portalConfig';
import { ScheduleItemsTable } from '@/components/domain';
import { Alert, Button, Card, Input, PageHeader, Pagination, Select } from '@/components/ui';
import type { LedgerKind, PageResponse, ScheduleItemResponse, SchedulePaymentStatus } from '@/types/api';

function validStatus(value: string | null): '' | SchedulePaymentStatus {
  return SCHEDULE_STATUS_OPTIONS.some((option) => option.value === value) ? (value as SchedulePaymentStatus) : '';
}

export function PortalSchedulePage({ ledger }: { ledger: LedgerKind }) {
  const config = portalConfig(ledger);
  const settingsQuery = usePublicSettings();
  const symbol = settingsQuery.data?.currencySymbol ?? '₹';
  const [searchParams, setSearchParams] = useSearchParams();

  const [status, setStatus] = useState<'' | SchedulePaymentStatus>(() => validStatus(searchParams.get('status')));
  const [from, setFrom] = useState('');
  const [to, setTo] = useState('');
  const [page, setPage] = useState(0);

  // Keep the status filter in sync when navigating from the dashboard (e.g. ?status=OVERDUE).
  const statusParam = searchParams.get('status');
  useEffect(() => {
    const next = validStatus(statusParam);
    if (next) {
      setStatus(next);
      setPage(0);
    }
  }, [statusParam]);

  const query = useQuery({
    queryKey: [`${ledger.toLowerCase()}-schedule`, { status, from, to, page }],
    queryFn: async () => {
      const { data } = await api.get<PageResponse<ScheduleItemResponse>>(config.scheduleApi, {
        params: cleanParams({ status, from, to, page, size: 20, sort: 'dueDate,asc' }),
      });
      return data;
    },
  });

  const hasFilters = Boolean(status || from || to);
  const clearFilters = () => {
    setStatus('');
    setFrom('');
    setTo('');
    setPage(0);
    if (searchParams.has('status')) {
      const next = new URLSearchParams(searchParams);
      next.delete('status');
      setSearchParams(next, { replace: true });
    }
  };

  const data = query.data;

  return (
    <div>
      <PageHeader
        eyebrow={config.eyebrow}
        title="Due schedule"
        description={config.scheduleDescription}
        actions={
          <div className="flex items-center gap-2 rounded-lg border border-slate-200 bg-white px-3 py-2 text-xs font-medium text-slate-500 shadow-sm">
            <CalendarClock className="h-4 w-4 text-brand-500" aria-hidden />
            {data ? `${data.totalElements.toLocaleString()} installment${data.totalElements === 1 ? '' : 's'}` : 'Loading…'}
          </div>
        }
      />

      <Card className="mb-5 p-4">
        <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-[200px_170px_170px_auto]">
          <Select
            value={status}
            onChange={(event) => {
              setStatus(event.target.value as '' | SchedulePaymentStatus);
              setPage(0);
            }}
            aria-label="Filter by payment status"
          >
            <option value="">All statuses</option>
            {SCHEDULE_STATUS_OPTIONS.map((option) => (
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
            aria-label="Due date from"
            title="Due date from"
          />
          <Input
            type="date"
            value={to}
            min={from || undefined}
            onChange={(event) => {
              setTo(event.target.value);
              setPage(0);
            }}
            aria-label="Due date to"
            title="Due date to"
          />
          <Button variant="ghost" onClick={clearFilters} disabled={!hasFilters}>
            Clear filters
          </Button>
        </div>
      </Card>

      {query.isError ? (
        <Alert variant="danger" title="Unable to load your due schedule" className="mb-4">
          {errorMessage(query.error)}
        </Alert>
      ) : null}

      <Card className="overflow-hidden">
        <ScheduleItemsTable
          items={data?.content ?? []}
          loading={query.isLoading}
          currencySymbol={symbol}
          showAccount={false}
          recordHref={(item) => config.recordDetailPath(item.recordId)}
          emptyMessage={
            hasFilters
              ? 'No installments match the current filters.'
              : `No schedule installments yet. They are generated when a ${config.recordSingular} is posted for your account.`
          }
        />
        {data ? <Pagination page={data.page} totalPages={data.totalPages} totalElements={data.totalElements} onChange={setPage} /> : null}
      </Card>

      <p className="mt-3 text-xs text-slate-500">
        Statuses are derived by the server: UPCOMING (not yet due), DUE (due today), PARTIALLY_PAID (some amount paid), PAID (fully settled) and
        OVERDUE (past due with an outstanding balance). Payments are allocated oldest-first.
      </p>
    </div>
  );
}
