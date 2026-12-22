import { useEffect, useMemo, useState, type ReactNode } from 'react';
import { Link } from 'react-router-dom';
import { useMutation } from '@tanstack/react-query';
import { ArrowDownRight, ArrowUpRight, Landmark, RotateCcw, Undo2 } from 'lucide-react';
import { api } from '@/lib/api';
import { cn } from '@/lib/cn';
import { formatDate, formatDateTime, formatMoney, formatRate, formatQuantity, titleCase } from '@/lib/format';
import { CALCULATION_METHOD_LABEL, PAYMENT_METHOD_OPTIONS } from '@/lib/constants';
import { errorMessage } from '@/lib/errors';
import type {
  AllocationResponse,
  CalculationMethod,
  InstallmentResponse,
  LedgerKind,
  Money,
  PaymentMethod,
  ProviderPaymentResponse,
  RecipientPaymentResponse,
  ScheduleItemResponse,
  UpcomingDue,
} from '@/types/api';
import { Alert, Badge, Button, DetailItem, Field, Modal, StatusBadge, TableStateRow, Td, Textarea, Th } from '@/components/ui';
import { useToast } from '@/components/toast';

export function MoneyText({
  value,
  symbol = '₹',
  className,
  muted = false,
}: {
  value: Money | null | undefined;
  symbol?: string;
  className?: string;
  muted?: boolean;
}) {
  const numeric = value === null || value === undefined ? NaN : Number(value);
  const zero = Number.isFinite(numeric) && numeric === 0;
  return (
    <span className={cn('tabular-nums', (muted || zero) && 'text-slate-400', className)}>
      {formatMoney(value, symbol)}
    </span>
  );
}

export function paymentMethodLabel(method: PaymentMethod | string | null | undefined): string {
  if (!method) return '—';
  return PAYMENT_METHOD_OPTIONS.find((option) => option.value === method)?.label ?? titleCase(String(method));
}

export function calculationLabel(method: CalculationMethod | string | null | undefined): string {
  if (!method) return '—';
  return CALCULATION_METHOD_LABEL[method as CalculationMethod] ?? titleCase(String(method));
}

export function LedgerPill({ ledger }: { ledger: LedgerKind | string }) {
  const provider = ledger === 'PROVIDER';
  return (
    <span
      className={cn(
        'inline-flex items-center gap-1 rounded-full px-2 py-0.5 text-[10px] font-semibold uppercase tracking-wide ring-1 ring-inset',
        provider ? 'bg-brand-50 text-brand-700 ring-brand-600/15' : 'bg-violet-50 text-violet-700 ring-violet-600/15',
      )}
    >
      {provider ? <ArrowDownRight className="h-3 w-3" aria-hidden /> : <ArrowUpRight className="h-3 w-3" aria-hidden />}
      {provider ? 'Provider ledger' : 'Recipient ledger'}
    </span>
  );
}

/** Amortization schedule of a Funds Received / Funds Disbursed record. */
export function AmortizationTable({
  installments,
  currencySymbol,
  loading = false,
}: {
  installments: InstallmentResponse[];
  currencySymbol: string;
  loading?: boolean;
}) {
  const totals = useMemo(() => {
    return installments.reduce(
      (acc, item) => {
        acc.scheduled += Number(item.scheduledAmount ?? 0);
        acc.principal += Number(item.principalComponent ?? 0);
        acc.interest += Number(item.accruedAmountComponent ?? 0);
        acc.paid += Number(item.paidAmount ?? 0);
        acc.remaining += Number(item.remainingAmount ?? 0);
        return acc;
      },
      { scheduled: 0, principal: 0, interest: 0, paid: 0, remaining: 0 },
    );
  }, [installments]);

  return (
    <div className="overflow-x-auto">
      <table className="table-base min-w-[900px]">
        <thead>
          <tr>
            <Th className="text-right">#</Th>
            <Th>Due date</Th>
            <Th className="text-right">Opening principal</Th>
            <Th className="text-right">Scheduled amount</Th>
            <Th className="text-right">Principal</Th>
            <Th className="text-right">Interest / accrued</Th>
            <Th className="text-right">Closing principal</Th>
            <Th className="text-right">Paid</Th>
            <Th className="text-right">Remaining</Th>
            <Th>Status</Th>
          </tr>
        </thead>
        <tbody>
          {loading ? (
            <TableStateRow colSpan={10}>Loading schedule…</TableStateRow>
          ) : installments.length === 0 ? (
            <TableStateRow colSpan={10}>No schedule installments.</TableStateRow>
          ) : (
            installments.map((item) => (
              <tr key={item.installmentNumber} className={cn('transition hover:bg-slate-50/70', item.paymentStatus === 'PAID' && 'bg-emerald-50/30')}>
                <Td className="text-right font-semibold tabular-nums text-slate-900">{item.installmentNumber}</Td>
                <Td className="whitespace-nowrap">{formatDate(item.dueDate)}</Td>
                <Td className="text-right"><MoneyText value={item.openingPrincipal} symbol={currencySymbol} /></Td>
                <Td className="text-right font-semibold text-slate-900"><MoneyText value={item.scheduledAmount} symbol={currencySymbol} /></Td>
                <Td className="text-right"><MoneyText value={item.principalComponent} symbol={currencySymbol} /></Td>
                <Td className="text-right"><MoneyText value={item.accruedAmountComponent} symbol={currencySymbol} /></Td>
                <Td className="text-right"><MoneyText value={item.closingPrincipal} symbol={currencySymbol} /></Td>
                <Td className="text-right text-emerald-700"><MoneyText value={item.paidAmount} symbol={currencySymbol} muted /></Td>
                <Td className="text-right font-medium"><MoneyText value={item.remainingAmount} symbol={currencySymbol} muted /></Td>
                <Td><StatusBadge status={item.paymentStatus} /></Td>
              </tr>
            ))
          )}
        </tbody>
        {!loading && installments.length > 0 ? (
          <tfoot>
            <tr className="bg-slate-50 text-xs font-semibold text-slate-700">
              <Td colSpan={3} className="text-right uppercase tracking-wide">Totals</Td>
              <Td className="text-right tabular-nums">{formatMoney(totals.scheduled, currencySymbol)}</Td>
              <Td className="text-right tabular-nums">{formatMoney(totals.principal, currencySymbol)}</Td>
              <Td className="text-right tabular-nums">{formatMoney(totals.interest, currencySymbol)}</Td>
              <Td />
              <Td className="text-right tabular-nums text-emerald-700">{formatMoney(totals.paid, currencySymbol)}</Td>
              <Td className="text-right tabular-nums">{formatMoney(totals.remaining, currencySymbol)}</Td>
              <Td />
            </tr>
          </tfoot>
        ) : null}
      </table>
    </div>
  );
}

/** Schedule rows across records (admin and portal due-schedule pages). */
export function ScheduleItemsTable({
  items,
  loading,
  currencySymbol,
  showAccount = true,
  showLedger = false,
  recordHref,
  emptyMessage = 'No installments match the current filters.',
}: {
  items: ScheduleItemResponse[];
  loading?: boolean;
  currencySymbol: string;
  showAccount?: boolean;
  showLedger?: boolean;
  recordHref?: (item: ScheduleItemResponse) => string;
  emptyMessage?: string;
}) {
  const columns = 8 + (showAccount ? 1 : 0) + (showLedger ? 1 : 0);
  return (
    <div className="overflow-x-auto">
      <table className="table-base min-w-[980px]">
        <thead>
          <tr>
            {showLedger ? <Th>Ledger</Th> : null}
            <Th>Record</Th>
            {showAccount ? <Th>Account</Th> : null}
            <Th className="text-right">#</Th>
            <Th>Due date</Th>
            <Th className="text-right">Scheduled</Th>
            <Th className="text-right">Paid</Th>
            <Th className="text-right">Remaining</Th>
            <Th>Status</Th>
            <Th className="text-right">Days overdue</Th>
          </tr>
        </thead>
        <tbody>
          {loading ? (
            <TableStateRow colSpan={columns}>Loading schedule…</TableStateRow>
          ) : items.length === 0 ? (
            <TableStateRow colSpan={columns}>{emptyMessage}</TableStateRow>
          ) : (
            items.map((item) => (
              <tr key={`${item.ledger}-${item.scheduleId}`} className="transition hover:bg-slate-50/70">
                {showLedger ? <Td><LedgerPill ledger={item.ledger} /></Td> : null}
                <Td>
                  {recordHref ? (
                    <Link
                      to={recordHref(item)}
                      className="font-semibold text-brand-700 underline-offset-2 hover:underline"
                    >
                      {item.recordReference}
                    </Link>
                  ) : (
                    <div className="font-semibold text-slate-900">{item.recordReference}</div>
                  )}
                  <div className="text-[11px] text-slate-500">v{item.scheduleVersion} · {titleCase(item.recordStatus)}</div>
                </Td>
                {showAccount ? (
                  <Td>
                    <div className="font-medium text-slate-800">{item.accountName}</div>
                    <div className="text-[11px] text-slate-500">{item.accountEmail}</div>
                  </Td>
                ) : null}
                <Td className="text-right font-semibold tabular-nums text-slate-900">{item.installmentNumber}</Td>
                <Td className="whitespace-nowrap">{formatDate(item.dueDate)}</Td>
                <Td className="text-right"><MoneyText value={item.scheduledAmount} symbol={currencySymbol} /></Td>
                <Td className="text-right text-emerald-700"><MoneyText value={item.paidAmount} symbol={currencySymbol} muted /></Td>
                <Td className="text-right font-medium"><MoneyText value={item.remainingAmount} symbol={currencySymbol} muted /></Td>
                <Td><StatusBadge status={item.paymentStatus} /></Td>
                <Td className="text-right tabular-nums">
                  {item.daysOverdue > 0 ? <span className="font-semibold text-rose-600">{item.daysOverdue}</span> : <span className="text-slate-400">—</span>}
                </Td>
              </tr>
            ))
          )}
        </tbody>
      </table>
    </div>
  );
}

/** Upcoming / overdue installment list used on dashboards. */
export function DueList({
  items,
  currencySymbol,
  showLedger = false,
  showStatus = true,
  emptyMessage = 'Nothing due in this window.',
}: {
  items: UpcomingDue[];
  currencySymbol: string;
  showLedger?: boolean;
  showStatus?: boolean;
  emptyMessage?: string;
}) {
  if (items.length === 0) {
    return (
      <div className="flex flex-col items-center justify-center px-4 py-10 text-center text-sm text-slate-500">
        <Landmark className="mb-2 h-6 w-6 text-slate-300" aria-hidden />
        {emptyMessage}
      </div>
    );
  }
  return (
    <div className="overflow-x-auto">
      <table className="table-base">
        <thead>
          <tr>
            {showLedger ? <Th>Ledger</Th> : null}
            <Th>Record</Th>
            <Th className="text-right">Instalment</Th>
            <Th>Due date</Th>
            <Th className="text-right">Remaining</Th>
            {showStatus ? <Th>Status</Th> : null}
            <Th className="text-right">Overdue</Th>
          </tr>
        </thead>
        <tbody>
          {items.map((item) => (
            <tr key={`${item.ledger}-${item.scheduleId}`} className="transition hover:bg-slate-50/70">
              {showLedger ? <Td><LedgerPill ledger={item.ledger} /></Td> : null}
              <Td>
                <div className="font-semibold text-slate-900">{item.recordReference}</div>
                <div className="text-[11px] text-slate-500">{item.accountName}</div>
              </Td>
              <Td className="text-right font-semibold tabular-nums">#{item.installmentNumber}</Td>
              <Td className="whitespace-nowrap">{formatDate(item.dueDate)}</Td>
              <Td className="text-right font-semibold text-slate-900"><MoneyText value={item.remainingAmount} symbol={currencySymbol} /></Td>
              {showStatus ? <Td><StatusBadge status={item.paymentStatus} /></Td> : null}
              <Td className="text-right tabular-nums">
                {item.daysOverdue > 0 ? <span className="font-semibold text-rose-600">{item.daysOverdue} d</span> : <span className="text-slate-400">—</span>}
              </Td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

export type AnyPayment = ProviderPaymentResponse | RecipientPaymentResponse;

/** Payment detail with allocation breakdown and optional reversal (ADMIN only). */
export function PaymentDetailModal({
  payment,
  paymentType,
  currencySymbol,
  canReverse = false,
  onClose,
  onReversed,
}: {
  payment: AnyPayment | null;
  paymentType: 'PROVIDER' | 'RECIPIENT';
  currencySymbol: string;
  canReverse?: boolean;
  onClose: () => void;
  onReversed?: (updated: AnyPayment) => void;
}) {
  const toast = useToast();
  const [showReverse, setShowReverse] = useState(false);
  const [reason, setReason] = useState('');
  const [localError, setLocalError] = useState<string | null>(null);

  useEffect(() => {
    setShowReverse(false);
    setReason('');
    setLocalError(null);
  }, [payment?.id]);

  const reverseMutation = useMutation({
    mutationFn: async () => {
      if (!payment) throw new Error('No payment selected');
      const { data } = await api.post<AnyPayment>(`/admin/payments/${payment.id}/reverse`, {
        paymentType,
        reason: reason.trim(),
      });
      return data;
    },
    onSuccess: (updated) => {
      toast.success('Payment reversed', 'The installments were restored and the reversal was recorded in the audit trail.');
      setShowReverse(false);
      onReversed?.(updated);
    },
    onError: (error) => setLocalError(errorMessage(error, 'Unable to reverse this payment.')),
  });

  if (!payment) return null;

  const isProvider = paymentType === 'PROVIDER';
  const providerPayment = payment as ProviderPaymentResponse;
  const recipientPayment = payment as RecipientPaymentResponse;
  const accountName = isProvider ? providerPayment.providerName : recipientPayment.recipientName;
  const recordId = isProvider ? providerPayment.fundsReceivedId : recipientPayment.fundsDisbursedId;
  const recordReference = isProvider ? providerPayment.fundsReceivedReference : recipientPayment.fundsDisbursedReference;
  const allocationTotal = (payment.allocations ?? []).reduce((sum, a) => sum + Number(a.amountAllocated ?? 0), 0);

  return (
    <Modal
      open={Boolean(payment)}
      onClose={onClose}
      size="lg"
      title={
        <span className="flex flex-wrap items-center gap-2">
          <span>{payment.systemReference}</span>
          <StatusBadge status={payment.status} />
        </span>
      }
      description={`${isProvider ? 'Provider payment received' : 'Recipient payment made'} · ${formatDate(payment.paymentDate)}`}
    >
      <div className="space-y-5">
        {payment.status === 'REVERSED' ? (
          <Alert variant="warning" title="This payment has been reversed">
            Reversed {formatDateTime(payment.reversedAt)} by {payment.reversedByName ?? 'an administrator'}
            {payment.reversalReason ? <> — reason: <span className="font-medium">{payment.reversalReason}</span></> : null}
          </Alert>
        ) : null}

        <dl className="grid grid-cols-2 gap-x-5 gap-y-4 sm:grid-cols-3">
          <DetailItem label="Amount">
            <span className="text-base font-bold text-slate-900">{formatMoney(payment.amount, currencySymbol)}</span>
          </DetailItem>
          <DetailItem label="Payment date">{formatDate(payment.paymentDate)}</DetailItem>
          <DetailItem label="Method">{paymentMethodLabel(payment.method)}</DetailItem>
          <DetailItem label="Account">{accountName ?? '—'}</DetailItem>
          <DetailItem label="Record">
            <span className="font-semibold text-slate-900">{recordReference}</span>
            <span className="ml-1 text-xs text-slate-400">(#{recordId})</span>
          </DetailItem>
          <DetailItem label="External reference">{payment.reference || '—'}</DetailItem>
          <DetailItem label="Recorded by">{payment.createdByName ?? '—'}</DetailItem>
          <DetailItem label="Recorded at">{formatDateTime(payment.createdAt)}</DetailItem>
          {payment.remarks ? <DetailItem label="Remarks" className="col-span-2 sm:col-span-3">{payment.remarks}</DetailItem> : null}
        </dl>

        <div>
          <h3 className="mb-2 text-sm font-semibold text-slate-900">Allocation across installments</h3>
          <div className="overflow-hidden rounded-xl border border-slate-200">
            <table className="table-base">
              <thead>
                <tr>
                  <Th>Instalment</Th>
                  <Th className="text-right">Amount allocated</Th>
                  <Th>Allocation state</Th>
                </tr>
              </thead>
              <tbody>
                {(payment.allocations ?? []).length === 0 ? (
                  <TableStateRow colSpan={3}>No allocation rows recorded.</TableStateRow>
                ) : (
                  payment.allocations.map((allocation: AllocationResponse) => (
                    <tr key={allocation.scheduleId}>
                      <Td className="font-semibold text-slate-900">#{allocation.installmentNumber}</Td>
                      <Td className="text-right tabular-nums">{formatMoney(allocation.amountAllocated, currencySymbol)}</Td>
                      <Td>
                        {allocation.reversed ? (
                          <Badge tone="danger" dot>Reversed</Badge>
                        ) : (
                          <Badge tone={payment.status === 'POSTED' ? 'success' : 'neutral'} dot>
                            {payment.status === 'POSTED' ? 'Applied' : 'Released'}
                          </Badge>
                        )}
                      </Td>
                    </tr>
                  ))
                )}
              </tbody>
              {(payment.allocations ?? []).length > 0 ? (
                <tfoot>
                  <tr className="bg-slate-50 text-xs font-semibold text-slate-700">
                    <Td className="text-right uppercase tracking-wide">Total allocated</Td>
                    <Td className="text-right tabular-nums">{formatMoney(allocationTotal, currencySymbol)}</Td>
                    <Td />
                  </tr>
                </tfoot>
              ) : null}
            </table>
          </div>
          <p className="mt-2 text-xs text-slate-500">
            Payments are allocated oldest-first across open installments. Posted payments are never edited or deleted — corrections are made by reversing the payment with a reason.
          </p>
        </div>

        {canReverse && payment.status === 'POSTED' ? (
          <div className="rounded-xl border border-rose-200 bg-rose-50/60 p-4">
            {!showReverse ? (
              <div className="flex flex-wrap items-center justify-between gap-3">
                <div className="text-sm text-rose-800">
                  <div className="font-semibold">Need to correct this payment?</div>
                  <div className="text-xs text-rose-700">Reversing releases the allocated amounts and reopens affected installments.</div>
                </div>
                <Button variant="danger" icon={RotateCcw} onClick={() => setShowReverse(true)}>
                  Reverse payment
                </Button>
              </div>
            ) : (
              <div className="space-y-3">
                <div className="flex items-center gap-2 text-sm font-semibold text-rose-900">
                  <Undo2 className="h-4 w-4" aria-hidden /> Reverse {payment.systemReference}
                </div>
                <Field label="Reason for reversal" htmlFor="reversal-reason" required error={localError}>
                  <Textarea
                    id="reversal-reason"
                    value={reason}
                    onChange={(event) => setReason(event.target.value)}
                    maxLength={500}
                    placeholder="Explain why this payment is being reversed (recorded permanently in the audit trail)"
                    invalid={Boolean(localError)}
                  />
                </Field>
                <div className="flex flex-wrap justify-end gap-2">
                  <Button variant="outline" onClick={() => { setShowReverse(false); setLocalError(null); }} disabled={reverseMutation.isPending}>
                    Cancel
                  </Button>
                  <Button
                    variant="danger"
                    loading={reverseMutation.isPending}
                    disabled={reason.trim().length === 0}
                    onClick={() => {
                      if (reason.trim().length === 0) {
                        setLocalError('A reversal reason is required.');
                        return;
                      }
                      setLocalError(null);
                      reverseMutation.mutate();
                    }}
                  >
                    Confirm reversal
                  </Button>
                </div>
              </div>
            )}
          </div>
        ) : null}
      </div>
    </Modal>
  );
}

export function PaymentAllocationsCell({ allocations, currencySymbol }: { allocations: AllocationResponse[]; currencySymbol: string }) {
  if (!allocations || allocations.length === 0) return <span className="text-slate-400">—</span>;
  return (
    <div className="flex flex-wrap gap-1">
      {allocations.map((allocation) => (
        <span
          key={allocation.scheduleId}
          className={cn(
            'inline-flex items-center rounded-md px-1.5 py-0.5 text-[11px] font-medium tabular-nums ring-1 ring-inset',
            allocation.reversed ? 'bg-slate-50 text-slate-400 line-through ring-slate-200' : 'bg-slate-100 text-slate-700 ring-slate-200',
          )}
          title={`Instalment #${allocation.installmentNumber}: ${formatMoney(allocation.amountAllocated, currencySymbol)}`}
        >
          #{allocation.installmentNumber}: {formatMoney(allocation.amountAllocated, currencySymbol, { decimals: false })}
        </span>
      ))}
    </div>
  );
}

export function SummaryTile({ label, value, hint, tone = 'default' }: { label: string; value: ReactNode; hint?: ReactNode; tone?: 'default' | 'danger' | 'warning' | 'success' }) {
  return (
    <div
      className={cn(
        'rounded-xl border px-4 py-3',
        tone === 'danger' && 'border-rose-200 bg-rose-50/60',
        tone === 'warning' && 'border-amber-200 bg-amber-50/60',
        tone === 'success' && 'border-emerald-200 bg-emerald-50/60',
        tone === 'default' && 'border-slate-200 bg-slate-50/70',
      )}
    >
      <div className="text-[11px] font-semibold uppercase tracking-wide text-slate-500">{label}</div>
      <div className="mt-1 text-lg font-bold tabular-nums text-slate-900">{value}</div>
      {hint ? <div className="mt-0.5 text-xs text-slate-500">{hint}</div> : null}
    </div>
  );
}

export function RateText({ value }: { value: Money | null | undefined }) {
  return <span className="tabular-nums">{formatRate(value)}</span>;
}

export function TenureText({ months }: { months: number | null | undefined }) {
  return <span className="tabular-nums">{formatQuantity(months)} {months === 1 ? 'month' : 'months'}</span>;
}

export function PaymentLink({ to, children }: { to: string; children: ReactNode }) {
  return (
    <Link to={to} className="font-medium text-brand-600 hover:text-brand-700 hover:underline">
      {children}
    </Link>
  );
}
