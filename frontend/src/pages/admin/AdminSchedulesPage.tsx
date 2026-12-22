import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { CalendarClock, Search } from 'lucide-react';
import { api } from '@/lib/api';
import { cleanParams } from '@/lib/format';
import { errorMessage } from '@/lib/errors';
import { SCHEDULE_STATUS_OPTIONS } from '@/lib/constants';
import { useDebouncedValue } from '@/hooks/useDebouncedValue';
import { usePublicSettings } from '@/hooks/usePublicSettings';
import { ScheduleItemsTable } from '@/components/domain';
import { Alert, Button, Card, Input, PageHeader, Pagination, Select } from '@/components/ui';
import type { LedgerKind, PageResponse, ScheduleItemResponse, SchedulePaymentStatus } from '@/types/api';

export function AdminSchedulesPage() {
  const settingsQuery = usePublicSettings();
  const currencySymbol = settingsQuery.data?.currencySymbol ?? '₹';

  const [ledger, setLedger] = useState<'' | LedgerKind>('');
  const [status, setStatus] = useState<'' | SchedulePaymentStatus>('');
  const [from, setFrom] = useState('');
  const [to, setTo] = useState('');
  const [q, setQ] = useState('');
  const [page, setPage] = useState(0);
  const debouncedQ = useDebouncedValue(q.trim(), 350);

  const query = useQuery({
    queryKey: ['admin-schedules', { ledger, status, from, to, q: debouncedQ, page }],
    queryFn: async () => {
      const { data } = await api.get<PageResponse<ScheduleItemResponse>>('/admin/schedules', {
        params: cleanParams({ ledger, status, from, to, q: debouncedQ, page, size: 20, sort: 'dueDate,asc' }),
      });
      return data;
    },
  });

  const hasFilters = Boolean(ledger || status || from || to || q);
  const clearFilters = () => {
    setLedger('');
    setStatus('');
    setFrom('');
    setTo('');
    setQ('');
    setPage(0);
  };

  const data = query.data;

  return (
    <div>
      <PageHeader
        eyebrow="Due schedules"
        title="Installment schedules"
        description="Every repayment installment across both independent ledgers: provider ledger (amounts owed back to providers) and recipient ledger (repayments owed by recipients). Statuses are derived by the server from due dates and payments."
        actions={
          <div className="flex items-center gap-2 rounded-lg border border-slate-200 bg-white px-3 py-2 text-xs font-medium text-slate-500 shadow-sm">
            <CalendarClock className="h-4 w-4 text-brand-500" aria-hidden />
            {data ? `${data.totalElements.toLocaleString()} installment${data.totalElements === 1 ? '' : 's'}` : 'Loading…'}
          </div>
        }
      />

      <Card className="mb-5 p-4">
        <div className="grid gap-3 md:grid-cols-2 xl:grid-cols-[180px_180px_160px_160px_minmax(0,1fr)_auto]">
          <Select
            value={ledger}
            onChange={(event) => {
              setLedger(event.target.value as '' | LedgerKind);
              setPage(0);
            }}
            aria-label="Filter by ledger"
          >
            <option value="">Both ledgers</option>
            <option value="PROVIDER">Provider ledger</option>
            <option value="RECIPIENT">Recipient ledger</option>
          </Select>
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
              <option key={option.value} value={option.value}>{option.label}</option>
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
          <div className="relative">
            <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" aria-hidden />
            <Input
              value={q}
              onChange={(event) => {
                setQ(event.target.value);
                setPage(0);
              }}
              placeholder="Search record, account name or email…"
              className="pl-9"
              aria-label="Search schedules"
            />
          </div>
          <Button variant="ghost" onClick={clearFilters} disabled={!hasFilters}>
            Clear filters
          </Button>
        </div>
      </Card>

      {query.isError ? (
        <Alert variant="danger" title="Unable to load schedules" className="mb-4">
          {errorMessage(query.error)}
        </Alert>
      ) : null}

      <Card className="overflow-hidden">
        <ScheduleItemsTable
          items={data?.content ?? []}
          loading={query.isLoading}
          currencySymbol={currencySymbol}
          showAccount
          showLedger
          emptyMessage={hasFilters ? 'No installments match the current filters.' : 'No schedule installments have been generated yet. Post a funds received or funds disbursed record to create its schedule.'}
        />
        {data ? <Pagination page={data.page} totalPages={data.totalPages} totalElements={data.totalElements} onChange={setPage} /> : null}
      </Card>

      <p className="mt-3 text-xs text-slate-500">
        Statuses: UPCOMING (not yet due), DUE (due today), PARTIALLY_PAID (some amount paid), PAID (fully settled), OVERDUE (past due with an outstanding balance). Installments are allocated oldest-first when a payment is posted.
      </p>
    </div>
  );
}
