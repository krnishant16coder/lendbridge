import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { ScrollText, Search, ShieldCheck } from 'lucide-react';
import { api } from '@/lib/api';
import { cleanParams, formatDateTime, titleCase } from '@/lib/format';
import { errorMessage } from '@/lib/errors';
import { AUDIT_ACTION_OPTIONS } from '@/lib/constants';
import { useDebouncedValue } from '@/hooks/useDebouncedValue';
import {
  Alert,
  Badge,
  Button,
  Card,
  DetailItem,
  EmptyState,
  Input,
  Modal,
  PageHeader,
  Pagination,
  Select,
  TableStateRow,
  Td,
  Th,
} from '@/components/ui';
import type { AuditLogResponse, PageResponse } from '@/types/api';

function actionTone(action: string): 'success' | 'warning' | 'danger' | 'info' | 'purple' | 'neutral' {
  if (action.includes('REVERSED') || action.includes('REJECTED') || action.includes('CANCELLED') || action.includes('DEACTIVATED') || action.includes('REVOKED')) {
    return 'danger';
  }
  if (action.includes('PAYMENT_RECORDED') || action.includes('POSTED') || action.includes('APPROVED') || action.includes('ACTIVATED')) {
    return 'success';
  }
  if (action.includes('KYC') || action.includes('INVITATION')) return 'info';
  if (action.includes('SETTINGS') || action.includes('PASSWORD')) return 'purple';
  return 'neutral';
}

export function AdminAuditPage() {
  const [action, setAction] = useState('');
  const [entityType, setEntityType] = useState('');
  const [actor, setActor] = useState('');
  const [from, setFrom] = useState('');
  const [to, setTo] = useState('');
  const [q, setQ] = useState('');
  const [page, setPage] = useState(0);
  const [selected, setSelected] = useState<AuditLogResponse | null>(null);

  const debouncedQ = useDebouncedValue(q.trim(), 350);
  const debouncedActor = useDebouncedValue(actor.trim(), 350);

  const query = useQuery({
    queryKey: ['admin-audit', { action, entityType, actor: debouncedActor, from, to, q: debouncedQ, page }],
    queryFn: async () => {
      const { data } = await api.get<PageResponse<AuditLogResponse>>('/admin/audit-logs', {
        params: cleanParams({
          action,
          entityType,
          actor: debouncedActor,
          from,
          to,
          q: debouncedQ,
          page,
          size: 20,
          sort: 'createdAt,desc',
        }),
      });
      return data;
    },
  });

  const hasFilters = Boolean(action || entityType || actor || from || to || q);
  const clearFilters = () => {
    setAction('');
    setEntityType('');
    setActor('');
    setFrom('');
    setTo('');
    setQ('');
    setPage(0);
  };

  const data = query.data;
  const metadataText = selected?.metadata === null || selected?.metadata === undefined
    ? null
    : typeof selected.metadata === 'string'
      ? selected.metadata
      : JSON.stringify(selected.metadata, null, 2);

  return (
    <div>
      <PageHeader
        eyebrow="Security & compliance"
        title="Audit logs"
        description="Immutable trail of authentication, KYC, financial record, payment and settings actions. Entries are written by the server inside the same transaction as the action they describe."
        actions={
          <div className="flex items-center gap-2 rounded-lg border border-slate-200 bg-white px-3 py-2 text-xs font-medium text-slate-500 shadow-sm">
            <ShieldCheck className="h-4 w-4 text-emerald-500" aria-hidden />
            {data ? `${data.totalElements.toLocaleString()} matching entr${data.totalElements === 1 ? 'y' : 'ies'}` : 'Loading…'}
          </div>
        }
      />

      <Card className="mb-5 p-4">
        <div className="grid gap-3 md:grid-cols-2 xl:grid-cols-[190px_170px_180px_minmax(0,1fr)_auto]">
          <Select
            value={action}
            onChange={(event) => {
              setAction(event.target.value);
              setPage(0);
            }}
            aria-label="Filter by action"
          >
            <option value="">All actions</option>
            {AUDIT_ACTION_OPTIONS.map((option) => (
              <option key={option} value={option}>{titleCase(option)}</option>
            ))}
          </Select>
          <Input
            value={entityType}
            onChange={(event) => {
              setEntityType(event.target.value);
              setPage(0);
            }}
            placeholder="Entity type (e.g. PAYMENT)"
            aria-label="Filter by entity type"
          />
          <Input
            value={actor}
            onChange={(event) => {
              setActor(event.target.value);
              setPage(0);
            }}
            placeholder="Actor email contains…"
            aria-label="Filter by actor"
          />
          <div className="relative">
            <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-slate-400" aria-hidden />
            <Input
              value={q}
              onChange={(event) => {
                setQ(event.target.value);
                setPage(0);
              }}
              placeholder="Search summary text…"
              className="pl-9"
              aria-label="Search audit summaries"
            />
          </div>
          <Button variant="ghost" onClick={clearFilters} disabled={!hasFilters}>
            Clear filters
          </Button>
        </div>
        <div className="mt-3 grid gap-3 sm:grid-cols-2 lg:grid-cols-[180px_180px_1fr]">
          <div>
            <label htmlFor="audit-from" className="label-base">From date</label>
            <Input
              id="audit-from"
              type="date"
              value={from}
              max={to || undefined}
              onChange={(event) => {
                setFrom(event.target.value);
                setPage(0);
              }}
            />
          </div>
          <div>
            <label htmlFor="audit-to" className="label-base">To date</label>
            <Input
              id="audit-to"
              type="date"
              value={to}
              min={from || undefined}
              onChange={(event) => {
                setTo(event.target.value);
                setPage(0);
              }}
            />
          </div>
          <div className="flex items-end pb-1 text-xs text-slate-500">
            Date filters apply to the UTC timestamp of each audit entry. Newest entries appear first.
          </div>
        </div>
      </Card>

      {query.isError ? (
        <Alert variant="danger" title="Unable to load audit logs" className="mb-4">
          {errorMessage(query.error)}
        </Alert>
      ) : null}

      <Card className="overflow-hidden">
        <div className="overflow-x-auto">
          <table className="table-base">
            <thead>
              <tr>
                <Th>Timestamp</Th>
                <Th>Actor</Th>
                <Th>Action</Th>
                <Th>Entity</Th>
                <Th>Summary</Th>
                <Th>IP address</Th>
                <Th className="text-right">Details</Th>
              </tr>
            </thead>
            <tbody>
              {query.isLoading ? (
                <TableStateRow colSpan={7}>Loading audit logs…</TableStateRow>
              ) : !data || data.content.length === 0 ? (
                <tr>
                  <td colSpan={7}>
                    <EmptyState
                      icon={ScrollText}
                      title="No audit entries found"
                      description={hasFilters ? 'Try clearing or widening the filters.' : 'Actions performed in LendBridge will be recorded here.'}
                    />
                  </td>
                </tr>
              ) : (
                data.content.map((entry) => (
                  <tr key={entry.id} className="transition hover:bg-slate-50/70">
                    <Td className="whitespace-nowrap text-xs text-slate-600">{formatDateTime(entry.createdAt)}</Td>
                    <Td className="text-xs text-slate-700">{entry.actorEmail ?? 'system'}</Td>
                    <Td><Badge tone={actionTone(entry.action)}>{titleCase(entry.action)}</Badge></Td>
                    <Td className="whitespace-nowrap text-xs text-slate-600">
                      {entry.entityType ? (
                        <>
                          <span className="font-medium text-slate-700">{titleCase(entry.entityType)}</span>
                          {entry.entityId !== null && entry.entityId !== undefined ? <span className="text-slate-400"> #{entry.entityId}</span> : null}
                        </>
                      ) : (
                        '—'
                      )}
                    </Td>
                    <Td className="max-w-[360px] text-sm text-slate-700">
                      <span className="block truncate" title={entry.summary ?? ''}>{entry.summary ?? '—'}</span>
                    </Td>
                    <Td className="whitespace-nowrap font-mono text-[11px] text-slate-500">{entry.ipAddress ?? '—'}</Td>
                    <Td className="text-right">
                      <Button size="sm" variant="outline" onClick={() => setSelected(entry)}>View</Button>
                    </Td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
        {data ? <Pagination page={data.page} totalPages={data.totalPages} totalElements={data.totalElements} onChange={setPage} /> : null}
      </Card>

      <Modal
        open={Boolean(selected)}
        onClose={() => setSelected(null)}
        size="lg"
        title={selected ? `Audit entry #${selected.id}` : 'Audit entry'}
        description={selected ? formatDateTime(selected.createdAt) : undefined}
        footer={<Button onClick={() => setSelected(null)}>Close</Button>}
      >
        {selected ? (
          <div className="space-y-5">
            <dl className="grid grid-cols-2 gap-x-5 gap-y-4 sm:grid-cols-3">
              <DetailItem label="Action"><Badge tone={actionTone(selected.action)}>{titleCase(selected.action)}</Badge></DetailItem>
              <DetailItem label="Actor">{selected.actorEmail ?? 'system'}{selected.actorUserId ? ` (#${selected.actorUserId})` : ''}</DetailItem>
              <DetailItem label="Entity">
                {selected.entityType ?? '—'}{selected.entityId !== null && selected.entityId !== undefined ? ` #${selected.entityId}` : ''}
              </DetailItem>
              <DetailItem label="IP address">{selected.ipAddress ?? '—'}</DetailItem>
              <DetailItem label="Request ID" className="col-span-2"><span className="break-all font-mono text-xs">{selected.requestId ?? '—'}</span></DetailItem>
              <DetailItem label="Summary" className="col-span-2 sm:col-span-3">{selected.summary ?? '—'}</DetailItem>
            </dl>
            {metadataText ? (
              <div>
                <div className="mb-1.5 flex items-center justify-between">
                  <span className="text-xs font-semibold uppercase tracking-wide text-slate-500">Metadata</span>
                </div>
                <pre className="max-h-72 overflow-auto rounded-xl border border-slate-200 bg-slate-50 p-4 text-xs leading-relaxed text-slate-700">{metadataText}</pre>
              </div>
            ) : null}
          </div>
        ) : null}
      </Modal>
    </div>
  );
}
