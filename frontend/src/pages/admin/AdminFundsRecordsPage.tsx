import { useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  ArrowDownToLine,
  ArrowUpFromLine,
  Ban,
  CalendarClock,
  Eye,
  Pencil,
  Plus,
  RotateCcw,
  Send,
} from 'lucide-react';
import { api } from '@/lib/api';
import { cleanParams, formatDate, formatDateTime, formatMoney } from '@/lib/format';
import { errorMessage, toApiError } from '@/lib/errors';
import { LEDGER_STATUS_OPTIONS } from '@/lib/constants';
import { usePublicSettings } from '@/hooks/usePublicSettings';
import { RecordFormModal, type AccountOption, type RecordFormInitial, type RecordFormPayload } from '@/components/RecordFormModal';
import { AmortizationTable, MoneyText, RateText, TenureText, calculationLabel } from '@/components/domain';
import {
  Alert,
  Badge,
  Button,
  Card,
  ConfirmDialog,
  DetailItem,
  EmptyState,
  Input,
  Modal,
  PageHeader,
  Pagination,
  Select,
  Spinner,
  StatusBadge,
  TableStateRow,
  Td,
  Th,
} from '@/components/ui';
import { useToast } from '@/components/toast';
import type {
  FundsDisbursedResponse,
  FundsReceivedResponse,
  LedgerStatus,
  PageResponse,
  UserResponse,
} from '@/types/api';

type Kind = 'received' | 'disbursed';
type AnyRecord = FundsReceivedResponse | FundsDisbursedResponse;

interface RecordView {
  id: number;
  reference: string;
  status: LedgerStatus;
  accountUserId: number;
  accountName?: string | null;
  accountEmail?: string | null;
  amount: number | string;
  date: string;
  annualRate: number | string;
  tenureMonths: number;
  firstDueDate: string;
  calculationMethod: string;
  remarks?: string | null;
  scheduleVersion: number;
  createdByName?: string | null;
  createdAt: string;
  postedAt?: string | null;
  cancelledAt?: string | null;
  totalScheduledAmount: number | string;
  totalPaidAmount: number | string;
  outstandingAmount: number | string;
  schedule: FundsReceivedResponse['schedule'];
}

function normalize(record: AnyRecord): RecordView {
  if ('amountProvided' in record) {
    return {
      id: record.id,
      reference: record.reference,
      status: record.status,
      accountUserId: record.providerUserId,
      accountName: record.providerName,
      accountEmail: record.providerEmail,
      amount: record.amountProvided,
      date: record.dateReceived,
      annualRate: record.annualRate,
      tenureMonths: record.tenureMonths,
      firstDueDate: record.firstDueDate,
      calculationMethod: record.calculationMethod,
      remarks: record.remarks,
      scheduleVersion: record.scheduleVersion,
      createdByName: record.createdByName,
      createdAt: record.createdAt,
      postedAt: record.postedAt,
      cancelledAt: record.cancelledAt,
      totalScheduledAmount: record.totalScheduledAmount,
      totalPaidAmount: record.totalPaidAmount,
      outstandingAmount: record.outstandingAmount,
      schedule: record.schedule,
    };
  }
  return {
    id: record.id,
    reference: record.reference,
    status: record.status,
    accountUserId: record.recipientUserId,
    accountName: record.recipientName,
    accountEmail: record.recipientEmail,
    amount: record.amountDisbursed,
    date: record.disbursementDate,
    annualRate: record.annualRate,
    tenureMonths: record.tenureMonths,
    firstDueDate: record.firstDueDate,
    calculationMethod: record.calculationMethod,
    remarks: record.remarks,
    scheduleVersion: record.scheduleVersion,
    createdByName: record.createdByName,
    createdAt: record.createdAt,
    postedAt: record.postedAt,
    cancelledAt: record.cancelledAt,
    totalScheduledAmount: record.totalScheduledAmount,
    totalPaidAmount: record.totalPaidAmount,
    outstandingAmount: record.outstandingAmount,
    schedule: record.schedule,
  };
}

export function AdminFundsRecordsPage({ kind }: { kind: Kind }) {
  const received = kind === 'received';
  const config = received
    ? {
        api: '/admin/funds-received',
        title: 'Funds received',
        singular: 'Funds received',
        description:
          'Amounts provided by Funds Providers and the repayment schedule owed back to them. This ledger is completely independent of the recipient ledger.',
        accountLabel: 'Provider',
        accountRole: 'FUNDS_PROVIDER' as const,
        accountParam: 'providerUserId',
        amountLabel: 'Amount provided',
        dateLabel: 'Date received',
        paymentType: 'PROVIDER' as const,
        paymentsHref: '/admin/provider-payments',
        icon: ArrowDownToLine,
      }
    : {
        api: '/admin/funds-disbursed',
        title: 'Funds disbursed',
        singular: 'Funds disbursed',
        description:
          'Amounts disbursed to Funds Recipients and the repayment schedule they owe back. This ledger is completely independent of the provider ledger.',
        accountLabel: 'Recipient',
        accountRole: 'FUNDS_RECIPIENT' as const,
        accountParam: 'recipientUserId',
        amountLabel: 'Amount disbursed',
        dateLabel: 'Disbursement date',
        paymentType: 'RECIPIENT' as const,
        paymentsHref: '/admin/recipient-payments',
        icon: ArrowUpFromLine,
      };
  const HeaderIcon = config.icon;

  const toast = useToast();
  const queryClient = useQueryClient();
  const settingsQuery = usePublicSettings();
  const symbol = settingsQuery.data?.currencySymbol ?? '₹';

  const [status, setStatus] = useState<'' | LedgerStatus>('');
  const [accountFilter, setAccountFilter] = useState('');
  const [from, setFrom] = useState('');
  const [to, setTo] = useState('');
  const [page, setPage] = useState(0);

  const [formOpen, setFormOpen] = useState(false);
  const [formMode, setFormMode] = useState<'create' | 'edit'>('create');
  const [formRecord, setFormRecord] = useState<RecordView | null>(null);
  const [formError, setFormError] = useState<string | null>(null);
  const [formFieldErrors, setFormFieldErrors] = useState<Record<string, string>>({});

  const [detailId, setDetailId] = useState<number | null>(null);
  const [confirmAction, setConfirmAction] = useState<{ type: 'post' | 'cancel'; record: RecordView } | null>(null);
  const [confirmError, setConfirmError] = useState<string | null>(null);

  const accountsQuery = useQuery({
    queryKey: ['admin-accounts', config.accountRole],
    queryFn: async () => {
      const { data } = await api.get<PageResponse<UserResponse>>('/admin/users', {
        params: { role: config.accountRole, page: 0, size: 200, sort: 'fullName,asc' },
      });
      return data.content;
    },
    staleTime: 60_000,
  });

  const accounts: AccountOption[] = useMemo(
    () =>
      (accountsQuery.data ?? []).map((u) => ({
        id: u.id,
        fullName: u.fullName,
        email: u.email,
        kycStatus: u.kycStatus,
        status: u.status,
      })),
    [accountsQuery.data],
  );

  const listQuery = useQuery({
    queryKey: ['admin-funds', kind, { status, accountFilter, from, to, page }],
    queryFn: async () => {
      const { data } = await api.get<PageResponse<AnyRecord>>(config.api, {
        params: cleanParams({
          status,
          [config.accountParam]: accountFilter,
          from,
          to,
          page,
          size: 10,
          sort: 'createdAt,desc',
        }),
      });
      return { ...data, content: data.content.map(normalize) };
    },
  });

  const detailQuery = useQuery({
    queryKey: ['admin-funds-detail', kind, detailId],
    enabled: detailId !== null,
    queryFn: async () => normalize((await api.get<AnyRecord>(`${config.api}/${detailId}`)).data),
  });

  const detail = detailQuery.data ?? null;

  const invalidateAll = () => {
    queryClient.invalidateQueries({ queryKey: ['admin-funds', kind] });
    queryClient.invalidateQueries({ queryKey: ['admin-funds-detail', kind] });
    queryClient.invalidateQueries({ queryKey: ['admin-dashboard'] });
    queryClient.invalidateQueries({ queryKey: ['admin-schedules'] });
  };

  const saveMutation = useMutation({
    mutationFn: async (payload: RecordFormPayload) => {
      const body = received
        ? {
            providerUserId: payload.accountUserId,
            amountProvided: payload.amount,
            dateReceived: payload.date,
            annualRate: payload.annualRate,
            tenureMonths: payload.tenureMonths,
            firstDueDate: payload.firstDueDate,
            calculationMethod: payload.calculationMethod,
            remarks: payload.remarks,
          }
        : {
            recipientUserId: payload.accountUserId,
            amountDisbursed: payload.amount,
            disbursementDate: payload.date,
            annualRate: payload.annualRate,
            tenureMonths: payload.tenureMonths,
            firstDueDate: payload.firstDueDate,
            calculationMethod: payload.calculationMethod,
            remarks: payload.remarks,
          };
      const response =
        formMode === 'edit' && formRecord
          ? await api.put<AnyRecord>(`${config.api}/${formRecord.id}`, body)
          : await api.post<AnyRecord>(config.api, body);
      return normalize(response.data);
    },
    onSuccess: (saved) => {
      setFormOpen(false);
      setFormError(null);
      setFormFieldErrors({});
      invalidateAll();
      queryClient.setQueryData(['admin-funds-detail', kind, saved.id], saved);
      setDetailId(saved.id);
      toast.success(
        formMode === 'edit' ? 'Draft updated' : 'Draft saved',
        `${saved.reference} was saved as a draft. Review the details and post it to generate the repayment schedule.`,
      );
    },
    onError: (error) => {
      const apiError = toApiError(error);
      setFormError(apiError.message);
      const map: Record<string, string> = {};
      for (const item of apiError.fieldErrors) map[item.field] = item.message;
      setFormFieldErrors(map);
    },
  });

  const actionMutation = useMutation({
    mutationFn: async (payload: { type: 'post' | 'cancel'; record: RecordView }) => {
      const { data } = await api.post<AnyRecord>(`${config.api}/${payload.record.id}/${payload.type}`);
      return normalize(data);
    },
    onSuccess: (updated, variables) => {
      setConfirmAction(null);
      setConfirmError(null);
      queryClient.setQueryData(['admin-funds-detail', kind, updated.id], updated);
      invalidateAll();
      if (variables.type === 'post') {
        toast.success('Record posted', `${updated.reference} is now active with ${updated.schedule.length} scheduled installments.`);
      } else {
        toast.success('Draft cancelled', `${updated.reference} was cancelled and will not generate a schedule.`);
      }
    },
    onError: (error) => setConfirmError(errorMessage(error, 'The action could not be completed.')),
  });

  const openCreate = () => {
    setFormMode('create');
    setFormRecord(null);
    setFormError(null);
    setFormFieldErrors({});
    setFormOpen(true);
  };

  const openEdit = (record: RecordView) => {
    setFormMode('edit');
    setFormRecord(record);
    setFormError(null);
    setFormFieldErrors({});
    setFormOpen(true);
  };

  const initial: RecordFormInitial | null = formRecord
    ? {
        accountUserId: formRecord.accountUserId,
        amount: formRecord.amount,
        date: formRecord.date,
        annualRate: formRecord.annualRate,
        tenureMonths: formRecord.tenureMonths,
        firstDueDate: formRecord.firstDueDate,
        remarks: formRecord.remarks,
      }
    : null;

  const data = listQuery.data;
  const hasFilters = Boolean(status || accountFilter || from || to);

  return (
    <div>
      <PageHeader
        eyebrow={received ? 'Provider ledger' : 'Recipient ledger'}
        title={config.title}
        description={config.description}
        actions={
          <Button icon={Plus} onClick={openCreate} disabled={accountsQuery.isLoading}>
            New {received ? 'funds received' : 'funds disbursed'}
          </Button>
        }
      />

      <Card className="mb-5 p-4">
        <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-[170px_220px_160px_160px_auto]">
          <Select
            value={status}
            onChange={(event) => {
              setStatus(event.target.value as '' | LedgerStatus);
              setPage(0);
            }}
            aria-label="Filter by status"
          >
            <option value="">All statuses</option>
            {LEDGER_STATUS_OPTIONS.map((option) => (
              <option key={option.value} value={option.value}>{option.label}</option>
            ))}
          </Select>
          <Select
            value={accountFilter}
            onChange={(event) => {
              setAccountFilter(event.target.value);
              setPage(0);
            }}
            aria-label={`Filter by ${config.accountLabel.toLowerCase()}`}
          >
            <option value="">All {config.accountLabel.toLowerCase()}s</option>
            {accounts.map((account) => (
              <option key={account.id} value={account.id}>{account.fullName}</option>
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
            aria-label={`${config.dateLabel} from`}
            title="From date"
          />
          <Input
            type="date"
            value={to}
            min={from || undefined}
            onChange={(event) => {
              setTo(event.target.value);
              setPage(0);
            }}
            aria-label={`${config.dateLabel} to`}
            title="To date"
          />
          <Button
            variant="ghost"
            onClick={() => {
              setStatus('');
              setAccountFilter('');
              setFrom('');
              setTo('');
              setPage(0);
            }}
            disabled={!hasFilters}
          >
            Clear filters
          </Button>
        </div>
      </Card>

      {listQuery.isError ? <Alert variant="danger" title={`Unable to load ${config.title.toLowerCase()}`} className="mb-4">{errorMessage(listQuery.error)}</Alert> : null}

      <Card className="overflow-hidden">
        <div className="overflow-x-auto">
          <table className="table-base">
            <thead>
              <tr>
                <Th>Reference</Th>
                <Th>{config.accountLabel}</Th>
                <Th>{config.dateLabel}</Th>
                <Th className="text-right">{config.amountLabel}</Th>
                <Th className="text-right">Rate</Th>
                <Th className="text-right">Tenure</Th>
                <Th>First due</Th>
                <Th>Status</Th>
                <Th className="text-right">Outstanding</Th>
                <Th className="text-right">Actions</Th>
              </tr>
            </thead>
            <tbody>
              {listQuery.isLoading ? (
                <TableStateRow colSpan={10}>Loading records…</TableStateRow>
              ) : !data || data.content.length === 0 ? (
                <tr>
                  <td colSpan={10}>
                    <EmptyState
                      icon={HeaderIcon}
                      title={hasFilters ? 'No records match the filters' : `No ${config.title.toLowerCase()} records yet`}
                      description={
                        hasFilters
                          ? 'Try widening the date range or clearing the status and account filters.'
                          : `Create a draft record for a ${config.accountLabel.toLowerCase()}, then post it to activate the repayment schedule.`
                      }
                      action={!hasFilters ? <Button size="sm" icon={Plus} onClick={openCreate}>New {received ? 'funds received' : 'funds disbursed'}</Button> : undefined}
                    />
                  </td>
                </tr>
              ) : (
                data.content.map((record) => (
                  <tr key={record.id} className="transition hover:bg-slate-50/70">
                    <Td>
                      <button type="button" onClick={() => setDetailId(record.id)} className="text-left font-semibold text-brand-700 hover:underline">
                        {record.reference}
                      </button>
                      <div className="text-[11px] text-slate-500">Created {formatDateTime(record.createdAt)}</div>
                    </Td>
                    <Td>
                      <div className="font-medium text-slate-800">{record.accountName ?? '—'}</div>
                      <div className="text-xs text-slate-500">{record.accountEmail ?? '—'}</div>
                    </Td>
                    <Td className="whitespace-nowrap">{formatDate(record.date)}</Td>
                    <Td className="text-right font-semibold text-slate-900"><MoneyText value={record.amount} symbol={symbol} /></Td>
                    <Td className="text-right"><RateText value={record.annualRate} /></Td>
                    <Td className="text-right"><TenureText months={record.tenureMonths} /></Td>
                    <Td className="whitespace-nowrap">{formatDate(record.firstDueDate)}</Td>
                    <Td><StatusBadge status={record.status} /></Td>
                    <Td className="text-right">
                      {record.status === 'DRAFT' || record.status === 'CANCELLED' ? (
                        <span className="text-slate-400">—</span>
                      ) : (
                        <MoneyText value={record.outstandingAmount} symbol={symbol} muted />
                      )}
                    </Td>
                    <Td className="text-right">
                      <div className="flex justify-end gap-1.5">
                        <Button size="sm" variant="outline" icon={Eye} onClick={() => setDetailId(record.id)}>View</Button>
                        {record.status === 'DRAFT' ? (
                          <>
                            <Button size="sm" variant="ghost" icon={Pencil} onClick={() => openEdit(record)} aria-label={`Edit draft ${record.reference}`} />
                            <Button size="sm" icon={Send} onClick={() => { setConfirmError(null); setConfirmAction({ type: 'post', record }); }}>Post</Button>
                          </>
                        ) : null}
                      </div>
                    </Td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
        {data ? <Pagination page={data.page} totalPages={data.totalPages} totalElements={data.totalElements} onChange={setPage} /> : null}
      </Card>

      <RecordFormModal
        open={formOpen}
        mode={formMode}
        kind={kind}
        accounts={accounts}
        initial={initial}
        saving={saveMutation.isPending}
        serverError={formError}
        fieldErrors={formFieldErrors}
        onClose={() => setFormOpen(false)}
        onSubmit={(payload) => {
          setFormError(null);
          setFormFieldErrors({});
          saveMutation.mutate(payload);
        }}
      />

      {/* Record detail: summary + full amortization schedule */}
      <Modal
        open={detailId !== null}
        onClose={() => setDetailId(null)}
        size="full"
        title={
          detail ? (
            <span className="flex flex-wrap items-center gap-2">
              <span>{detail.reference}</span>
              <StatusBadge status={detail.status} />
              {detail.status !== 'DRAFT' ? <Badge tone="neutral">Schedule v{detail.scheduleVersion}</Badge> : null}
            </span>
          ) : (
            'Record details'
          )
        }
        description={detail ? `${config.singular} · ${detail.accountName ?? '—'} (${detail.accountEmail ?? '—'})` : undefined}
        footer={
          detail ? (
            <>
              <Button variant="outline" onClick={() => setDetailId(null)}>Close</Button>
              {detail.status === 'DRAFT' ? (
                <>
                  <Button variant="danger-soft" icon={Ban} onClick={() => { setConfirmError(null); setConfirmAction({ type: 'cancel', record: detail }); }}>
                    Cancel draft
                  </Button>
                  <Button variant="outline" icon={Pencil} onClick={() => openEdit(detail)}>Edit draft</Button>
                  <Button icon={Send} onClick={() => { setConfirmError(null); setConfirmAction({ type: 'post', record: detail }); }}>
                    Post record
                  </Button>
                </>
              ) : null}
              {detail.status === 'ACTIVE' || detail.status === 'COMPLETED' ? (
                <Button variant="outline" icon={RotateCcw} onClick={() => { setDetailId(null); window.location.assign(`${config.paymentsHref}?recordId=${detail.id}`); }}>
                  Payments for this record
                </Button>
              ) : null}
            </>
          ) : undefined
        }
      >
        {detailQuery.isLoading && !detail ? (
          <div className="flex items-center justify-center gap-2 py-16 text-sm text-slate-500"><Spinner /> Loading record…</div>
        ) : detailQuery.isError && !detail ? (
          <Alert variant="danger" title="Unable to load this record">{errorMessage(detailQuery.error)}</Alert>
        ) : detail ? (
          <div className="space-y-6">
            {detail.status === 'DRAFT' ? (
              <Alert variant="info" title="This record is still a draft">
                Drafts can be edited or cancelled. Posting the record activates it, generates the {detail.tenureMonths}-installment repayment schedule and notifies the {config.accountLabel.toLowerCase()}.
              </Alert>
            ) : detail.status === 'CANCELLED' ? (
              <Alert variant="warning" title="This draft was cancelled">
                Cancelled {detail.cancelledAt ? `on ${formatDateTime(detail.cancelledAt)}` : ''}. Cancelled drafts never generate a schedule and do not appear in any ledger balances.
              </Alert>
            ) : detail.status === 'COMPLETED' ? (
              <Alert variant="success" title="This record is fully settled">
                All {detail.tenureMonths} installments have been paid in full. The record is locked and kept for audit and statements.
              </Alert>
            ) : null}

            <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
              <div className="rounded-xl border border-slate-200 bg-slate-50/70 px-4 py-3">
                <div className="text-[11px] font-semibold uppercase tracking-wide text-slate-500">Principal ({config.amountLabel.toLowerCase()})</div>
                <div className="mt-1 text-lg font-bold tabular-nums text-slate-900">{formatMoney(detail.amount, symbol)}</div>
              </div>
              <div className="rounded-xl border border-slate-200 bg-slate-50/70 px-4 py-3">
                <div className="text-[11px] font-semibold uppercase tracking-wide text-slate-500">Total scheduled</div>
                <div className="mt-1 text-lg font-bold tabular-nums text-slate-900">{formatMoney(detail.totalScheduledAmount, symbol)}</div>
              </div>
              <div className="rounded-xl border border-emerald-200 bg-emerald-50/60 px-4 py-3">
                <div className="text-[11px] font-semibold uppercase tracking-wide text-emerald-700">Total paid</div>
                <div className="mt-1 text-lg font-bold tabular-nums text-emerald-800">{formatMoney(detail.totalPaidAmount, symbol)}</div>
              </div>
              <div className="rounded-xl border border-brand-200 bg-brand-50/60 px-4 py-3">
                <div className="text-[11px] font-semibold uppercase tracking-wide text-brand-700">Outstanding</div>
                <div className="mt-1 text-lg font-bold tabular-nums text-brand-900">{formatMoney(detail.outstandingAmount, symbol)}</div>
              </div>
            </div>

            <dl className="grid grid-cols-2 gap-x-5 gap-y-4 rounded-xl border border-slate-200 p-5 sm:grid-cols-4">
              <DetailItem label={config.accountLabel}>{detail.accountName ?? '—'}<div className="text-xs font-normal text-slate-500">{detail.accountEmail}</div></DetailItem>
              <DetailItem label={config.dateLabel}>{formatDate(detail.date)}</DetailItem>
              <DetailItem label="Agreed annual rate"><RateText value={detail.annualRate} /></DetailItem>
              <DetailItem label="Tenure"><TenureText months={detail.tenureMonths} /></DetailItem>
              <DetailItem label="First due date">{formatDate(detail.firstDueDate)}</DetailItem>
              <DetailItem label="Calculation method">{calculationLabel(detail.calculationMethod)}</DetailItem>
              <DetailItem label="Created by">{detail.createdByName ?? '—'}<div className="text-xs font-normal text-slate-500">{formatDateTime(detail.createdAt)}</div></DetailItem>
              <DetailItem label="Posted at">{detail.postedAt ? formatDateTime(detail.postedAt) : 'Not posted yet'}</DetailItem>
              {detail.remarks ? <DetailItem label="Remarks" className="col-span-2 sm:col-span-4">{detail.remarks}</DetailItem> : null}
            </dl>

            <div>
              <div className="mb-2 flex flex-wrap items-center justify-between gap-2">
                <h3 className="flex items-center gap-1.5 text-sm font-semibold text-slate-900">
                  <CalendarClock className="h-4 w-4 text-slate-400" aria-hidden /> Repayment schedule
                </h3>
                <span className="text-xs text-slate-500">
                  Reducing-balance EMI · rounded half-up to 2 decimals · final installment adjusted
                </span>
              </div>
              {detail.schedule.length > 0 ? (
                <div className="overflow-hidden rounded-xl border border-slate-200">
                  <AmortizationTable installments={detail.schedule} currencySymbol={symbol} />
                </div>
              ) : (
                <div className="rounded-xl border border-dashed border-slate-300 px-6 py-10 text-center text-sm text-slate-500">
                  {detail.status === 'DRAFT'
                    ? 'The schedule is generated when this draft is posted.'
                    : detail.status === 'CANCELLED'
                      ? 'No schedule exists for a cancelled draft.'
                      : 'No schedule installments found.'}
                </div>
              )}
            </div>
          </div>
        ) : null}
      </Modal>

      <ConfirmDialog
        open={Boolean(confirmAction)}
        title={confirmAction?.type === 'post' ? 'Post this record?' : 'Cancel this draft?'}
        tone={confirmAction?.type === 'post' ? 'primary' : 'danger'}
        confirmLabel={confirmAction?.type === 'post' ? 'Post and activate' : 'Cancel draft'}
        loading={actionMutation.isPending}
        error={confirmError}
        onClose={() => {
          setConfirmAction(null);
          setConfirmError(null);
        }}
        onConfirm={() => {
          if (confirmAction) {
            setConfirmError(null);
            actionMutation.mutate(confirmAction);
          }
        }}
        message={
          confirmAction ? (
            confirmAction.type === 'post' ? (
              <>
                Posting <span className="font-semibold text-slate-800">{confirmAction.record.reference}</span> will generate a {confirmAction.record.tenureMonths}-installment repayment schedule for{' '}
                {formatMoney(confirmAction.record.amount, symbol)}, activate the record for {confirmAction.record.accountName ?? 'the account holder'} and notify them.
                <div className="mt-2 rounded-lg bg-amber-50 px-3 py-2 text-xs text-amber-900">
                  Once posted, the record becomes immutable. Corrections are only possible by reversing individual payments with a reason.
                </div>
              </>
            ) : (
              <>
                Cancelling the draft <span className="font-semibold text-slate-800">{confirmAction.record.reference}</span> is permanent. It will not generate a schedule and cannot be reopened. You can create a new record instead.
              </>
            )
          ) : null
        }
      />
    </div>
  );
}
