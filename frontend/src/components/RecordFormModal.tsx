import { useEffect, useState } from 'react';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { z } from 'zod';
import { CalendarClock, Info } from 'lucide-react';
import { todayIso } from '@/lib/format';
import { Alert, Button, Field, Input, Modal, Select, Textarea } from '@/components/ui';
import type { Money } from '@/types/api';

export interface AccountOption {
  id: number;
  fullName: string;
  email: string;
  kycStatus?: string;
  status?: string;
}

export interface RecordFormPayload {
  accountUserId: number;
  amount: number;
  date: string;
  annualRate: number;
  tenureMonths: number;
  firstDueDate: string;
  calculationMethod: 'REDUCING_BALANCE';
  remarks: string | null;
}

export interface RecordFormInitial {
  accountUserId: number;
  amount: Money;
  date: string;
  annualRate: Money;
  tenureMonths: number;
  firstDueDate: string;
  remarks?: string | null;
}

const AMOUNT_REGEX = /^\d{1,12}(\.\d{1,2})?$/;
const RATE_REGEX = /^\d{1,3}(\.\d{1,4})?$/;

function buildSchema(kind: 'received' | 'disbursed') {
  const who = kind === 'received' ? 'Provider' : 'Recipient';
  return z
    .object({
      accountUserId: z.string().min(1, `${who} is required`),
      amount: z
        .string()
        .trim()
        .min(1, 'Amount is required')
        .regex(AMOUNT_REGEX, 'Enter an amount up to 12 digits with at most 2 decimal places')
        .refine((value) => Number(value) > 0, 'Amount must be greater than zero'),
      date: z.string().min(1, 'Date is required').refine((value) => value <= todayIso(), 'Date cannot be in the future'),
      annualRate: z
        .string()
        .trim()
        .min(1, 'Annual rate is required')
        .regex(RATE_REGEX, 'Enter a rate between 0 and 100 with at most 4 decimal places')
        .refine((value) => Number(value) >= 0 && Number(value) <= 100, 'Annual rate must be between 0 and 100'),
      tenureMonths: z
        .string()
        .trim()
        .min(1, 'Tenure is required')
        .regex(/^\d{1,3}$/, 'Tenure must be a whole number of months')
        .refine((value) => Number(value) >= 1 && Number(value) <= 600, 'Tenure must be between 1 and 600 months'),
      firstDueDate: z.string().min(1, 'First due date is required'),
      remarks: z.string().max(500, 'Remarks must be at most 500 characters'),
    })
    .refine((values) => !values.date || !values.firstDueDate || values.firstDueDate > values.date, {
      path: ['firstDueDate'],
      message: 'First due date must be after the start date',
    });
}

type FormValues = {
  accountUserId: string;
  amount: string;
  date: string;
  annualRate: string;
  tenureMonths: string;
  firstDueDate: string;
  remarks: string;
};

export function RecordFormModal({
  open,
  mode,
  kind,
  accounts,
  initial,
  saving,
  serverError,
  fieldErrors,
  onClose,
  onSubmit,
}: {
  open: boolean;
  mode: 'create' | 'edit';
  kind: 'received' | 'disbursed';
  accounts: AccountOption[];
  initial?: RecordFormInitial | null;
  saving: boolean;
  serverError: string | null;
  fieldErrors: Record<string, string>;
  onClose: () => void;
  onSubmit: (payload: RecordFormPayload) => void;
}) {
  const schema = buildSchema(kind);
  const [accountsError, setAccountsError] = useState<string | null>(null);
  const received = kind === 'received';

  const {
    register,
    handleSubmit,
    reset,
    formState: { errors },
  } = useForm<FormValues>({
    resolver: zodResolver(schema),
    defaultValues: {
      accountUserId: '',
      amount: '',
      date: todayIso(),
      annualRate: '',
      tenureMonths: '12',
      firstDueDate: '',
      remarks: '',
    },
  });

  useEffect(() => {
    if (!open) return;
    setAccountsError(null);
    if (mode === 'edit' && initial) {
      reset({
        accountUserId: String(initial.accountUserId),
        amount: String(initial.amount),
        date: initial.date,
        annualRate: String(initial.annualRate),
        tenureMonths: String(initial.tenureMonths),
        firstDueDate: initial.firstDueDate,
        remarks: initial.remarks ?? '',
      });
    } else {
      reset({
        accountUserId: '',
        amount: '',
        date: todayIso(),
        annualRate: '',
        tenureMonths: '12',
        firstDueDate: '',
        remarks: '',
      });
    }
  }, [open, mode, initial, reset]);

  const submit = (values: FormValues) => {
    if (!values.accountUserId) {
      setAccountsError(`${received ? 'Provider' : 'Recipient'} is required.`);
      return;
    }
    setAccountsError(null);
    onSubmit({
      accountUserId: Number(values.accountUserId),
      amount: Number(values.amount),
      date: values.date,
      annualRate: Number(values.annualRate),
      tenureMonths: Number(values.tenureMonths),
      firstDueDate: values.firstDueDate,
      calculationMethod: 'REDUCING_BALANCE',
      remarks: values.remarks.trim() ? values.remarks.trim() : null,
    });
  };

  const who = received ? 'Provider' : 'Recipient';
  const err = (name: keyof FormValues) => errors[name]?.message ?? fieldErrors[name];

  return (
    <Modal
      open={open}
      onClose={saving ? () => undefined : onClose}
      size="lg"
      title={mode === 'edit' ? `Edit draft — funds ${kind === 'received' ? 'received' : 'disbursed'}` : `New funds ${kind === 'received' ? 'received' : 'disbursed'} record`}
      description={
        mode === 'edit'
          ? 'Drafts can be edited until they are posted. Posting generates the repayment schedule and locks the record.'
          : 'Save the record as a draft first, review it, then post it to activate the repayment schedule.'
      }
      footer={
        <>
          <Button variant="outline" onClick={onClose} disabled={saving}>Cancel</Button>
          <Button loading={saving} onClick={handleSubmit(submit)}>
            {mode === 'edit' ? 'Save draft changes' : 'Save draft'}
          </Button>
        </>
      }
    >
      <form onSubmit={handleSubmit(submit)} className="space-y-5" noValidate>
        {serverError ? <Alert variant="danger" title="Could not save the record">{serverError}</Alert> : null}

        <Field label={`${who} account`} htmlFor="rf-account" error={err('accountUserId') ?? accountsError ?? undefined} required>
          <Select id="rf-account" invalid={Boolean(err('accountUserId') || accountsError)} {...register('accountUserId')}>
            <option value="">Select a {who.toLowerCase()}…</option>
            {accounts.map((account) => (
              <option key={account.id} value={account.id}>
                {account.fullName} · {account.email}
                {account.kycStatus && account.kycStatus !== 'APPROVED' ? ` · KYC ${account.kycStatus.replace('_', ' ').toLowerCase()}` : ''}
                {account.status === 'INACTIVE' ? ' · inactive' : ''}
              </option>
            ))}
          </Select>
        </Field>
        {accounts.length === 0 ? (
          <Alert variant="warning">
            No {who.toLowerCase()} accounts exist yet. Invite a {who.toLowerCase()} from the Invitations page first — records can only be created for active {who.toLowerCase()} accounts.
          </Alert>
        ) : null}

        <div className="grid gap-4 sm:grid-cols-2">
          <Field label={received ? 'Amount provided' : 'Amount disbursed'} htmlFor="rf-amount" error={err('amount')} required>
            <Input id="rf-amount" inputMode="decimal" placeholder="e.g. 500000.00" invalid={Boolean(err('amount'))} {...register('amount')} />
          </Field>
          <Field label={received ? 'Date received' : 'Disbursement date'} htmlFor="rf-date" error={err('date')} required>
            <Input id="rf-date" type="date" max={todayIso()} invalid={Boolean(err('date'))} {...register('date')} />
          </Field>
          <Field label="Agreed annual rate (%)" htmlFor="rf-rate" error={err('annualRate')} hint="0 to 100 with up to 4 decimals. Use 0 for an interest-free record." required>
            <Input id="rf-rate" inputMode="decimal" placeholder="e.g. 12.5" invalid={Boolean(err('annualRate'))} {...register('annualRate')} />
          </Field>
          <Field label="Tenure (months)" htmlFor="rf-tenure" error={err('tenureMonths')} required>
            <Input id="rf-tenure" inputMode="numeric" placeholder="e.g. 12" invalid={Boolean(err('tenureMonths'))} {...register('tenureMonths')} />
          </Field>
          <Field label="First due date" htmlFor="rf-firstDue" error={err('firstDueDate')} hint="Must be after the start date. Later due dates follow month-end consistently." required>
            <Input id="rf-firstDue" type="date" invalid={Boolean(err('firstDueDate'))} {...register('firstDueDate')} />
          </Field>
          <Field label="Calculation method" htmlFor="rf-method">
            <Input id="rf-method" value="Reducing Balance (EMI)" disabled readOnly />
          </Field>
        </div>

        <Field label="Remarks" htmlFor="rf-remarks" error={err('remarks')} hint="Optional notes about this record (maximum 500 characters).">
          <Textarea id="rf-remarks" rows={2} maxLength={500} placeholder="Optional notes…" {...register('remarks')} />
        </Field>

        <div className="flex items-start gap-2.5 rounded-xl border border-slate-200 bg-slate-50/80 px-3.5 py-3 text-xs leading-relaxed text-slate-600">
          <Info className="mt-0.5 h-4 w-4 shrink-0 text-slate-400" aria-hidden />
          <span>
            <CalendarClock className="mr-1 inline h-3.5 w-3.5 -translate-y-px text-slate-400" aria-hidden />
            The reducing-balance EMI schedule is calculated by the server when the draft is posted. {received ? 'Provider ledger' : 'Recipient ledger'} records are completely independent — they are never linked to the other ledger.
          </span>
        </div>
      </form>
    </Modal>
  );
}
