import { useEffect, useMemo, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { z } from 'zod';
import { Eye, HandCoins, Plus, RotateCcw } from 'lucide-react';
import { api } from '@/lib/api';
import { cleanParams, formatDate, formatDateTime, formatMoney, todayIso } from '@/lib/format';
import { errorMessage, toApiError } from '@/lib/errors';
import { PAYMENT_METHOD_OPTIONS, PAYMENT_STATUS_OPTIONS } from '@/lib/constants';
import { usePublicSettings } from '@/hooks/usePublicSettings';
import {
  PaymentAllocationsCell,
  PaymentDetailModal,
  RateText,
  TenureText,
  paymentMethodLabel,
  type AnyPayment,
} from '@/components/domain';
import {
  Alert,
  Button,
  Card,
  EmptyState,
  Field,
  Input,
  Modal,
  PageHeader,
  Pagination,
  Select,
  TableStateRow,
  Td,
  Textarea,
  Th,
} from '@/components/ui';
import { useToast } from '@/components/toast';
import type {
  FundsDisbursedResponse,
  FundsReceivedResponse,
  Money,
  PageResponse,
  PaymentMethod,
  PaymentStatus,
  PaymentType,
  ProviderPaymentResponse,
  RecipientPaymentResponse,
  UserResponse,
} from '@/types/api';

interface PaymentRecordOption {
  id: number;
  reference: string;
  accountUserId: number;
  accountName: string;
  accountEmail: string;
  principal: Money;
  startDate: string;
  annualRate: Money;
  tenureMonths: number;
  firstDueDate: string;
  outstanding: Money;
}

const amountPattern = /^\d{1,12}(\.\d{1,2})?$/;

const paymentSchema = z.object({
  recordId: z.string().min(1, 'Select a record to record a payment against'),
  paymentDate: z
    .string()
    .min(1, 'Payment date is required')
    .refine((value) => value <= todayIso(), 'Payment date cannot be in the future'),
  amount: z
    .string()
    .trim()
    .min(1, 'Amount is required')
    .regex(amountPattern, 'Enter an amount up to 12 digits with at most 2 decimal places')
    .refine((value) => Number(value) > 0, 'Amount must be greater than zero'),
  method: z.enum(['BANK_TRANSFER', 'UPI', 'CHEQUE', 'CASH', 'OTHER']),
  reference: z.string().trim().max(100, 'Reference must be at most 100 characters'),
  remarks: z.string().trim().max(500, 'Remarks must be at most 500 characters'),
});

type PaymentFormValues = {
  recordId: string;
  paymentDate: string;
  amount: string;
  method: PaymentMethod;
  reference: string;
  remarks: string;
};

function normalizeRecord(raw: FundsReceivedResponse | FundsDisbursedResponse, provider: boolean): PaymentRecordOption {
  if (provider) {
    const r = raw as FundsReceivedResponse;
    return {
      id: r.id,
      reference: r.reference,
      accountUserId: r.providerUserId,
      accountName: r.providerName ?? '—',
      accountEmail: r.providerEmail ?? '',
      principal: r.amountProvided,
      startDate: r.dateReceived,
      annualRate: r.annualRate,
      tenureMonths: r.tenureMonths,
      firstDueDate: r.firstDueDate,
      outstanding: r.outstandingAmount,
    };
  }
  const r = raw as FundsDisbursedResponse;
  return {
    id: r.id,
    reference: r.reference,
    accountUserId: r.recipientUserId,
    accountName: r.recipientName ?? '—',
    accountEmail: r.recipientEmail ?? '',
    principal: r.amountDisbursed,
    startDate: r.disbursementDate,
    annualRate: r.annualRate,
    tenureMonths: r.tenureMonths,
    firstDueDate: r.firstDueDate,
    outstanding: r.outstandingAmount,
  };
}

function paymentAccountName(payment: AnyPayment, provider: boolean): string {
  return (provider ? (payment as ProviderPaymentResponse).providerName : (payment as RecipientPaymentResponse).recipientName) ?? '—';
}

function paymentRecord(payment: AnyPayment, provider: boolean): { id: number; reference: string } {
  return provider
    ? { id: (payment as ProviderPaymentResponse).fundsReceivedId, reference: (payment as ProviderPaymentResponse).fundsReceivedReference }
    : { id: (payment as RecipientPaymentResponse).fundsDisbursedId, reference: (payment as RecipientPaymentResponse).fundsDisbursedReference };
}

export function AdminPaymentsPage({ ledger }: { ledger: PaymentType }) {
  const provider = ledger === 'PROVIDER';
  const [searchParams, setSearchParams] = useSearchParams();
  const recordFilter = searchParams.get('recordId') ?? '';

  const config = provider
    ? {
        api: '/admin/provider-payments',
        recordApi: '/admin/funds-received',
        recordIdParam: 'fundsReceivedId',
        accountIdParam: 'providerUserId',
        accountRole: 'FUNDS_PROVIDER' as const,
        title: 'Provider payments',
        description:
          'Amounts returned to Funds Providers, allocated oldest-first across open installments of a funds received record. Overpayments are rejected; posted payments can only be corrected by reversal.',
        accountLabel: 'Provider',
        recordLabel: 'Funds received record',
        actionLabel: 'Record provider payment',
      }
    : {
        api: '/admin/recipient-payments',
        recordApi: '/admin/funds-disbursed',
        recordIdParam: 'fundsDisbursedId',
        accountIdParam: 'recipientUserId',
        accountRole: 'FUNDS_RECIPIENT' as const,
        title: 'Recipient payments',
        description:
          'Repayments received from Funds Recipients, allocated oldest-first across open installments of a funds disbursed record. Overpayments are rejected; posted payments can only be corrected by reversal.',
        accountLabel: 'Recipient',
        recordLabel: 'Funds disbursed record',
        actionLabel: 'Record recipient payment',
      };

  const toast = useToast();
  const queryClient = useQueryClient();
  const settingsQuery = usePublicSettings();
  const currencySymbol = settingsQuery.data?.currencySymbol ?? '₹';

  const [status, setStatus] = useState<'' | PaymentStatus>('');
  const [accountFilter, setAccountFilter] = useState('');
  const [from, setFrom] = useState('');
  const [to, setTo] = useState('');
  const [page, setPage] = useState(0);

  const [recordModalOpen, setRecordModalOpen] = useState(false);
  const [selectedPayment, setSelectedPayment] = useState<AnyPayment | null>(null);
  const [serverError, setServerError] = useState<string | null>(null);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});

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

  const recordsQuery = useQuery({
    queryKey: ['admin-payable-records', ledger],
    queryFn: async () => {
      const { data } = await api.get<PageResponse<FundsReceivedResponse | FundsDisbursedResponse>>(config.recordApi, {
        params: { status: 'ACTIVE', page: 0, size: 200, sort: 'createdAt,desc' },
      });
      return data.content.map((item) => normalizeRecord(item, provider));
    },
    staleTime: 30_000,
  });

  const accounts = accountsQuery.data ?? [];
  const records = recordsQuery.data ?? [];

  const listQuery = useQuery({
    queryKey: ['admin-payments', ledger, { status, accountFilter, recordFilter, from, to, page }],
    queryFn: async () => {
      const { data } = await api.get<PageResponse<ProviderPaymentResponse | RecipientPaymentResponse>>(config.api, {
        params: cleanParams({
          status,
          [config.accountIdParam]: accountFilter,
          [config.recordIdParam]: recordFilter,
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

  const {
    register,
    handleSubmit,
    reset,
    watch,
    formState: { errors },
  } = useForm<PaymentFormValues>({
    resolver: zodResolver(paymentSchema),
    defaultValues: {
      recordId: '',
      paymentDate: todayIso(),
      amount: '',
      method: 'BANK_TRANSFER',
      reference: '',
      remarks: '',
    },
  });

  const watchedRecordId = watch('recordId');
  const selectedRecord = useMemo(
    () => records.find((item) => String(item.id) === watchedRecordId) ?? null,
    [records, watchedRecordId],
  );

  const invalidate = () => {
    queryClient.invalidateQueries({ queryKey: ['admin-payments', ledger] });
    queryClient.invalidateQueries({ queryKey: ['admin-payable-records', ledger] });
    queryClient.invalidateQueries({ queryKey: ['admin-dashboard'] });
    queryClient.invalidateQueries({ queryKey: ['admin-schedules'] });
    queryClient.invalidateQueries({ queryKey: ['admin-funds'] });
    queryClient.invalidateQueries({ queryKey: ['admin-funds-detail'] });
  };

  const recordMutation = useMutation({
    mutationFn: async (values: PaymentFormValues) => {
      const body: Record<string, unknown> = {
        [config.recordIdParam]: Number(values.recordId),
        paymentDate: values.paymentDate,
        amount: Number(values.amount),
        method: values.method,
        reference: values.reference.trim() || null,
        remarks: values.remarks.trim() || null,
      };
      return (await api.post<AnyPayment>(config.api, body)).data;
    },
    onSuccess: (created) => {
      setRecordModalOpen(false);
      setServerError(null);
      setFieldErrors({});
      invalidate();
      toast.success('Payment recorded', `${created.systemReference} was posted and allocated oldest-first.`);
      setSelectedPayment(created);
    },
    onError: (error) => {
      const apiError = toApiError(error);
      setServerError(apiError.message);
      const map: Record<string, string> = {};
      for (const item of apiError.fieldErrors) map[item.field] = item.message;
      setFieldErrors(map);
    },
  });

  const openRecordModal = () => {
    setServerError(null);
    setFieldErrors({});
    const presetRecord = recordFilter ? records.find((item) => String(item.id) === recordFilter) : undefined;
    reset({
      recordId: presetRecord ? String(presetRecord.id) : '',
      paymentDate: todayIso(),
      amount: '',
      method: 'BANK_TRANSFER',
      reference: '',
      remarks: '',
    });
    setRecordModalOpen(true);
  };

  // When arriving from a record detail page via ?recordId=, open the form pre-selected once loaded.
  useEffect(() => {
    if (!recordFilter) return;
    if (!recordsQuery.isSuccess) return;
    const preset = records.find((item) => String(item.id) === recordFilter);
    setServerError(null);
    setFieldErrors({});
    reset({
      recordId: preset ? String(preset.id) : '',
      paymentDate: todayIso(),
      amount: '',
      method: 'BANK_TRANSFER',
      reference: '',
      remarks: '',
    });
    setRecordModalOpen(true);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [recordFilter, recordsQuery.isSuccess]);

  const onSubmit = (values: PaymentFormValues) => {
    setServerError(null);
    setFieldErrors({});
    recordMutation.mutate(values);
  };

  const clearRecordFilter = () => {
    const next = new URLSearchParams(searchParams);
    next.delete('recordId');
    setSearchParams(next, { replace: true });
    setPage(0);
  };

  const data = listQuery.data;
  const hasFilters = Boolean(status || accountFilter || recordFilter || from || to);
  const formError = (name: keyof PaymentFormValues): string | undefined => {
    if (name === 'recordId') {
      return errors.recordId?.message ?? fieldErrors[config.recordIdParam] ?? fieldErrors.recordId;
    }
    return errors[name]?.message ?? fieldErrors[name];
  };

  return (
    <div>
      <PageHeader
        eyebrow={provider ? 'Provider ledger' : 'Recipient ledger'}
        title={config.title}
        description={config.description}
        actions={
          <Button icon={Plus} onClick={openRecordModal} disabled={recordsQuery.isLoading}>
            Record payment
          </Button>
        }
      />

      {recordFilter ? (
        <Alert variant="info" className="mb-4">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <span>
              Showing payments for record <span className="font-semibold">#{recordFilter}</span>.
            </span>
            <Button size="sm" variant="outline" onClick={clearRecordFilter}>
              Show all payments
            </Button>
          </div>
        </Alert>
      ) : null}

      <Card className="mb-5 p-4">
        <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-[170px_220px_160px_160px_auto]">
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
          <Button
            variant="ghost"
            onClick={() => {
              setStatus('');
              setAccountFilter('');
              setFrom('');
              setTo('');
              clearRecordFilter();
              setPage(0);
            }}
            disabled={!hasFilters}
          >
            Clear filters
          </Button>
        </div>
      </Card>

      {listQuery.isError ? (
        <Alert variant="danger" title={`Unable to load ${config.title.toLowerCase()}`} className="mb-4">
          {errorMessage(listQuery.error)}
        </Alert>
      ) : null}

      <Card className="overflow-hidden">
        <div className="overflow-x-auto">
          <table className="table-base">
            <thead>
              <tr>
                <Th>Reference</Th>
                <Th>{config.accountLabel}</Th>
                <Th>Record</Th>
                <Th>Payment date</Th>
                <Th className="text-right">Amount</Th>
                <Th>Method</Th>
                <Th>Allocations</Th>
                <Th>Status</Th>
                <Th className="text-right">Actions</Th>
              </tr>
            </thead>
            <tbody>
              {listQuery.isLoading ? (
                <TableStateRow colSpan={9}>Loading payments…</TableStateRow>
              ) : !data || data.content.length === 0 ? (
                <tr>
                  <td colSpan={9}>
                    <EmptyState
                      icon={HandCoins}
                      title={hasFilters ? 'No payments match the filters' : 'No payments recorded yet'}
                      description={
                        hasFilters
                          ? 'Try widening the date range or clearing the status, account and record filters.'
                          : `Record a payment against an active posted ${config.recordLabel.toLowerCase()} to allocate it across open installments.`
                      }
                      action={!hasFilters ? <Button size="sm" icon={Plus} onClick={openRecordModal}>Record payment</Button> : undefined}
                    />
                  </td>
                </tr>
              ) : (
                data.content.map((payment) => {
                  const rec = paymentRecord(payment, provider);
                  return (
                    <tr key={payment.id} className="transition hover:bg-slate-50/70">
                      <Td>
                        <div className="font-semibold text-slate-900">{payment.systemReference}</div>
                        <div className="text-[11px] text-slate-500">Recorded {formatDateTime(payment.createdAt)}</div>
                      </Td>
                      <Td className="font-medium text-slate-800">{paymentAccountName(payment, provider)}</Td>
                      <Td>
                        <div className="font-medium text-slate-800">{rec.reference}</div>
                        {payment.reference ? <div className="text-[11px] text-slate-500">Ext. ref: {payment.reference}</div> : null}
                      </Td>
                      <Td className="whitespace-nowrap">{formatDate(payment.paymentDate)}</Td>
                      <Td className="text-right font-semibold tabular-nums text-slate-900">{formatMoney(payment.amount, currencySymbol)}</Td>
                      <Td>{paymentMethodLabel(payment.method)}</Td>
                      <Td><PaymentAllocationsCell allocations={payment.allocations ?? []} currencySymbol={currencySymbol} /></Td>
                      <Td>
                        <span className="inline-flex items-center gap-1.5">
                          <span
                            className={
                              payment.status === 'POSTED'
                                ? 'inline-flex items-center gap-1 rounded-full bg-emerald-50 px-2.5 py-0.5 text-[11px] font-semibold text-emerald-700 ring-1 ring-inset ring-emerald-600/15'
                                : 'inline-flex items-center gap-1 rounded-full bg-rose-50 px-2.5 py-0.5 text-[11px] font-semibold text-rose-700 ring-1 ring-inset ring-rose-600/15'
                            }
                          >
                            {payment.status === 'POSTED' ? null : <RotateCcw className="h-3 w-3" aria-hidden />}
                            {payment.status === 'POSTED' ? 'Posted' : 'Reversed'}
                          </span>
                        </span>
                      </Td>
                      <Td className="text-right">
                        <Button size="sm" variant="outline" icon={Eye} onClick={() => setSelectedPayment(payment)}>
                          View
                        </Button>
                      </Td>
                    </tr>
                  );
                })
              )}
            </tbody>
          </table>
        </div>
        {data ? <Pagination page={data.page} totalPages={data.totalPages} totalElements={data.totalElements} onChange={setPage} /> : null}
      </Card>

      <Modal
        open={recordModalOpen}
        onClose={() => (recordMutation.isPending ? undefined : setRecordModalOpen(false))}
        size="lg"
        title={config.actionLabel}
        description="Payments are allocated oldest-first across unpaid installments. Partial and early payments are allowed; overpayment is rejected by the server."
        footer={
          <>
            <Button variant="outline" onClick={() => setRecordModalOpen(false)} disabled={recordMutation.isPending}>
              Cancel
            </Button>
            <Button icon={HandCoins} loading={recordMutation.isPending} onClick={handleSubmit(onSubmit)}>
              Post payment
            </Button>
          </>
        }
      >
        <form onSubmit={handleSubmit(onSubmit)} className="space-y-5" noValidate>
          {serverError ? <Alert variant="danger" title="Payment could not be recorded">{serverError}</Alert> : null}

          <Field label={config.recordLabel} htmlFor="pay-record" error={formError('recordId')} required>
            <Select id="pay-record" invalid={Boolean(formError('recordId'))} {...register('recordId')}>
              <option value="">{recordsQuery.isLoading ? 'Loading active records…' : 'Select an active posted record…'}</option>
              {records.map((item) => (
                <option key={item.id} value={item.id}>
                  {item.reference} · {item.accountName} · outstanding {formatMoney(item.outstanding, currencySymbol)}
                </option>
              ))}
            </Select>
          </Field>

          {selectedRecord ? (
            <div className="grid gap-3 rounded-xl border border-slate-200 bg-slate-50/70 p-4 sm:grid-cols-4">
              <div>
                <div className="text-[11px] font-semibold uppercase tracking-wide text-slate-500">{config.accountLabel}</div>
                <div className="mt-0.5 text-sm font-semibold text-slate-900">{selectedRecord.accountName}</div>
                <div className="text-xs text-slate-500">{selectedRecord.accountEmail}</div>
              </div>
              <div>
                <div className="text-[11px] font-semibold uppercase tracking-wide text-slate-500">Outstanding</div>
                <div className="mt-0.5 text-sm font-bold tabular-nums text-slate-900">{formatMoney(selectedRecord.outstanding, currencySymbol)}</div>
                <div className="text-xs text-slate-500">Principal {formatMoney(selectedRecord.principal, currencySymbol)}</div>
              </div>
              <div>
                <div className="text-[11px] font-semibold uppercase tracking-wide text-slate-500">Rate / tenure</div>
                <div className="mt-0.5 text-sm text-slate-800"><RateText value={selectedRecord.annualRate} /> · <TenureText months={selectedRecord.tenureMonths} /></div>
                <div className="text-xs text-slate-500">First due {formatDate(selectedRecord.firstDueDate)}</div>
              </div>
              <div>
                <div className="text-[11px] font-semibold uppercase tracking-wide text-slate-500">Start date</div>
                <div className="mt-0.5 text-sm text-slate-800">{formatDate(selectedRecord.startDate)}</div>
                <div className="text-xs text-slate-500">Payments cannot predate this</div>
              </div>
            </div>
          ) : records.length === 0 && !recordsQuery.isLoading ? (
            <Alert variant="warning">
              No active posted records are available for the {provider ? 'provider' : 'recipient'} ledger. Create and post a record first.
            </Alert>
          ) : null}

          <div className="grid gap-4 sm:grid-cols-2">
            <Field label="Payment date" htmlFor="pay-date" error={formError('paymentDate')} required>
              <Input
                id="pay-date"
                type="date"
                max={todayIso()}
                min={selectedRecord?.startDate}
                invalid={Boolean(formError('paymentDate'))}
                {...register('paymentDate')}
              />
            </Field>
            <Field
              label="Amount"
              htmlFor="pay-amount"
              error={formError('amount')}
              hint={selectedRecord ? `Maximum allowed is the outstanding balance of ${formatMoney(selectedRecord.outstanding, currencySymbol)}.` : 'Enter the amount actually paid.'}
              required
            >
              <Input id="pay-amount" inputMode="decimal" placeholder="e.g. 25000.00" invalid={Boolean(formError('amount'))} {...register('amount')} />
            </Field>
            <Field label="Payment method" htmlFor="pay-method" error={formError('method')} required>
              <Select id="pay-method" invalid={Boolean(formError('method'))} {...register('method')}>
                {PAYMENT_METHOD_OPTIONS.map((option) => (
                  <option key={option.value} value={option.value}>{option.label}</option>
                ))}
              </Select>
            </Field>
            <Field label="External reference" htmlFor="pay-reference" error={formError('reference')} hint="Optional. Bank transaction ID, cheque number or receipt reference.">
              <Input id="pay-reference" maxLength={100} placeholder="e.g. UTR-20261221-001" invalid={Boolean(formError('reference'))} {...register('reference')} />
            </Field>
          </div>

          <Field label="Remarks" htmlFor="pay-remarks" error={formError('remarks')} hint="Optional. Up to 500 characters.">
            <Textarea id="pay-remarks" rows={2} maxLength={500} placeholder="Optional notes about this payment…" invalid={Boolean(formError('remarks'))} {...register('remarks')} />
          </Field>

          <div className="rounded-xl border border-slate-200 bg-slate-50/80 px-4 py-3 text-xs leading-relaxed text-slate-600">
            The server validates the amount against the record&apos;s outstanding scheduled balance, allocates it oldest-first and posts an immutable payment row. If the record is fully settled it becomes COMPLETED automatically.
          </div>
        </form>
      </Modal>

      <PaymentDetailModal
        payment={selectedPayment}
        paymentType={ledger}
        currencySymbol={currencySymbol}
        canReverse
        onClose={() => setSelectedPayment(null)}
        onReversed={(updated) => {
          setSelectedPayment(updated);
          invalidate();
        }}
      />
    </div>
  );
}
