import { useEffect, useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { z } from 'zod';
import { Building2, Coins, RotateCcw, Save, Settings2, Timer } from 'lucide-react';
import { api } from '@/lib/api';
import { formatDateTime } from '@/lib/format';
import { errorMessage, toApiError } from '@/lib/errors';
import { EMAIL_REGEX } from '@/lib/constants';
import {
  Alert,
  Button,
  Card,
  CardHeader,
  Field,
  Input,
  PageHeader,
  Spinner,
  Textarea,
} from '@/components/ui';
import { useToast } from '@/components/toast';
import type { SettingItem } from '@/types/api';

const schema = z.object({
  organizationName: z.string().trim().min(1, 'Organization name is required').max(150, 'Organization name must be at most 150 characters'),
  currencyCode: z.string().trim().regex(/^[A-Za-z]{3}$/, 'Currency code must be a 3-letter ISO code such as INR or USD'),
  currencySymbol: z.string().trim().min(1, 'Currency symbol is required').max(8, 'Currency symbol must be at most 8 characters'),
  dueSoonDays: z
    .string()
    .trim()
    .regex(/^\d{1,3}$/, 'Enter a whole number of days')
    .refine((value) => Number(value) >= 1 && Number(value) <= 180, 'Due soon window must be between 1 and 180 days'),
  dueReminderDays: z
    .string()
    .trim()
    .regex(/^\d{1,3}$/, 'Enter a whole number of days')
    .refine((value) => Number(value) >= 1 && Number(value) <= 60, 'Reminder window must be between 1 and 60 days'),
  supportEmail: z.string().trim().min(1, 'Support email is required').regex(EMAIL_REGEX, 'Enter a valid support email address'),
  statementFooter: z.string().trim().min(1, 'Statement footer is required').max(500, 'Statement footer must be at most 500 characters'),
});

type FormValues = {
  organizationName: string;
  currencyCode: string;
  currencySymbol: string;
  dueSoonDays: string;
  dueReminderDays: string;
  supportEmail: string;
  statementFooter: string;
};

const KEYS = {
  organizationName: 'organization.name',
  currencyCode: 'currency.code',
  currencySymbol: 'currency.symbol',
  dueSoonDays: 'due_soon_days',
  dueReminderDays: 'due_reminder_days',
  supportEmail: 'support.email',
  statementFooter: 'statement.footer',
} as const;

function valuesFromSettings(items: SettingItem[]): FormValues {
  const map = new Map(items.map((item) => [item.key, item.value]));
  return {
    organizationName: map.get(KEYS.organizationName) ?? '',
    currencyCode: map.get(KEYS.currencyCode) ?? 'INR',
    currencySymbol: map.get(KEYS.currencySymbol) ?? '₹',
    dueSoonDays: map.get(KEYS.dueSoonDays) ?? '30',
    dueReminderDays: map.get(KEYS.dueReminderDays) ?? '7',
    supportEmail: map.get(KEYS.supportEmail) ?? '',
    statementFooter: map.get(KEYS.statementFooter) ?? '',
  };
}

export function AdminSettingsPage() {
  const toast = useToast();
  const queryClient = useQueryClient();
  const [serverError, setServerError] = useState<string | null>(null);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});

  const query = useQuery({
    queryKey: ['admin-settings'],
    queryFn: async () => (await api.get<SettingItem[]>('/admin/settings')).data,
  });

  const serverValues = useMemo(() => (query.data ? valuesFromSettings(query.data) : null), [query.data]);

  const {
    register,
    handleSubmit,
    reset,
    watch,
    formState: { errors, isDirty },
  } = useForm<FormValues>({
    resolver: zodResolver(schema),
    defaultValues: {
      organizationName: '',
      currencyCode: 'INR',
      currencySymbol: '₹',
      dueSoonDays: '30',
      dueReminderDays: '7',
      supportEmail: '',
      statementFooter: '',
    },
  });

  useEffect(() => {
    if (serverValues) reset(serverValues);
  }, [serverValues, reset]);

  const mutation = useMutation({
    mutationFn: async (values: FormValues) => {
      const payload = {
        organizationName: values.organizationName.trim(),
        currencyCode: values.currencyCode.trim().toUpperCase(),
        currencySymbol: values.currencySymbol.trim(),
        dueSoonDays: Number(values.dueSoonDays),
        dueReminderDays: Number(values.dueReminderDays),
        supportEmail: values.supportEmail.trim(),
        statementFooter: values.statementFooter.trim(),
      };
      return (await api.put<SettingItem[]>('/admin/settings', payload)).data;
    },
    onSuccess: (updated) => {
      queryClient.setQueryData(['admin-settings'], updated);
      queryClient.invalidateQueries({ queryKey: ['public-settings'] });
      queryClient.invalidateQueries({ queryKey: ['admin-dashboard'] });
      queryClient.invalidateQueries({ queryKey: ['provider-dashboard'] });
      queryClient.invalidateQueries({ queryKey: ['recipient-dashboard'] });
      setServerError(null);
      setFieldErrors({});
      toast.success('Settings saved', 'Display settings and report defaults have been updated across LendBridge.');
    },
    onError: (error) => {
      const apiError = toApiError(error);
      setServerError(apiError.message);
      const map: Record<string, string> = {};
      for (const item of apiError.fieldErrors) map[item.field] = item.message;
      setFieldErrors(map);
    },
  });

  const watched = watch();
  const currencyCode = (watched.currencyCode ?? '').trim().toUpperCase();
  const currencySymbol = (watched.currencySymbol ?? '').trim();
  const effectiveSymbol = currencySymbol || '₹';
  const isIndian = effectiveSymbol.includes('₹') || /^(rs\.?|inr)$/i.test(effectiveSymbol);
  const previewAmount = isIndian ? '12,34,567.89' : '1,234,567.89';

  const onSubmit = (values: FormValues) => {
    setServerError(null);
    setFieldErrors({});
    mutation.mutate(values);
  };

  const latestUpdate = useMemo(() => {
    const items = query.data ?? [];
    const timestamps = items
      .map((item) => item.updatedAt)
      .filter((value): value is string => Boolean(value))
      .sort();
    return timestamps.length > 0 ? timestamps[timestamps.length - 1] : null;
  }, [query.data]);

  if (query.isLoading) {
    return (
      <div>
        <PageHeader title="Settings" description="Organisation display settings, currency, due windows and statement defaults." />
        <Card><div className="flex items-center justify-center gap-2 py-16 text-sm text-slate-500"><Spinner /> Loading settings…</div></Card>
      </div>
    );
  }

  if (query.isError) {
    return (
      <div>
        <PageHeader title="Settings" />
        <Alert variant="danger" title="Unable to load settings">{errorMessage(query.error)}</Alert>
      </div>
    );
  }

  const err = (name: keyof FormValues) => errors[name]?.message ?? fieldErrors[name];

  return (
    <div className="mx-auto max-w-5xl">
      <PageHeader
        eyebrow="System configuration"
        title="Settings"
        description="Organisation display settings, currency, due-date windows and statement defaults. Changes are audited and immediately applied to dashboards, reports and statements."
        actions={
          <div className="flex items-center gap-2 rounded-lg border border-slate-200 bg-white px-3 py-2 text-xs font-medium text-slate-500 shadow-sm">
            <Settings2 className="h-4 w-4 text-brand-500" aria-hidden />
            {latestUpdate ? `Last updated ${formatDateTime(latestUpdate)}` : 'Defaults'}
          </div>
        }
      />

      <form onSubmit={handleSubmit(onSubmit)} noValidate className="space-y-6">
        {serverError ? <Alert variant="danger" title="Settings could not be saved">{serverError}</Alert> : null}

        <Card>
          <CardHeader
            title={<span className="flex items-center gap-2"><Building2 className="h-4 w-4 text-slate-400" aria-hidden /> Organisation</span>}
            subtitle="Shown across the application, on exported reports and in PDF statements."
          />
          <div className="grid gap-5 p-5 sm:grid-cols-2">
            <Field label="Organisation name" htmlFor="set-org" error={err('organizationName')} className="sm:col-span-2" required>
              <Input id="set-org" maxLength={150} invalid={Boolean(err('organizationName'))} {...register('organizationName')} />
            </Field>
            <Field label="Support email" htmlFor="set-email" error={err('supportEmail')} hint="Displayed to account holders on statements and account screens." required>
              <Input id="set-email" type="email" maxLength={150} invalid={Boolean(err('supportEmail'))} {...register('supportEmail')} />
            </Field>
            <Field
              label="Statement footer"
              htmlFor="set-footer"
              error={err('statementFooter')}
              hint={`${(watched.statementFooter ?? '').length}/500 characters — printed at the bottom of PDF statements.`}
              className="sm:col-span-2"
              required
            >
              <Textarea id="set-footer" rows={3} maxLength={500} invalid={Boolean(err('statementFooter'))} {...register('statementFooter')} />
            </Field>
          </div>
        </Card>

        <Card>
          <CardHeader
            title={<span className="flex items-center gap-2"><Coins className="h-4 w-4 text-slate-400" aria-hidden /> Currency</span>}
            subtitle="Used for display only — no currency conversion is performed. Amounts are stored as DECIMAL(19,2) in a single currency."
          />
          <div className="grid gap-5 p-5 sm:grid-cols-2">
            <Field label="ISO 4217 currency code" htmlFor="set-code" error={err('currencyCode')} hint="Three letters, e.g. INR, USD, EUR, GBP." required>
              <Input id="set-code" maxLength={3} className="uppercase" invalid={Boolean(err('currencyCode'))} {...register('currencyCode')} />
            </Field>
            <Field
              label="Currency symbol"
              htmlFor="set-symbol"
              error={err('currencySymbol')}
              hint="Use ₹ (or INR) for Indian rupee grouping (lakhs/crores), or $, £, € etc. for international grouping. Maximum 8 characters."
              required
            >
              <Input id="set-symbol" maxLength={8} invalid={Boolean(err('currencySymbol'))} {...register('currencySymbol')} />
            </Field>
            <div className="rounded-xl border border-slate-200 bg-slate-50/70 p-4 sm:col-span-2">
              <div className="text-[11px] font-semibold uppercase tracking-wide text-slate-500">Display preview</div>
              <div className="mt-1.5 flex flex-wrap items-baseline gap-x-3 gap-y-1">
                <span className="text-xl font-bold tabular-nums text-slate-900">
                  {effectiveSymbol} {previewAmount}
                </span>
                <span className="text-xs text-slate-500">
                  {isIndian ? 'Indian grouping (lakh / crore)' : 'International thousands grouping'} · {currencyCode || '—'}
                </span>
              </div>
              <p className="mt-2 text-xs leading-relaxed text-slate-500">
                Exported PDF files render the rupee symbol as &quot;Rs.&quot; because standard PDF base fonts do not contain ₹. CSV and on-screen amounts use the configured symbol.
              </p>
            </div>
            <div className="sm:col-span-2">
              <Alert variant="info">
                Changing the currency symbol or code does not recalculate any stored financial record, schedule or payment — all amounts remain as originally posted.
              </Alert>
            </div>
          </div>
        </Card>

        <Card>
          <CardHeader
            title={<span className="flex items-center gap-2"><Timer className="h-4 w-4 text-slate-400" aria-hidden /> Due-date windows</span>}
            subtitle="Controls how dashboards, the daily reminder job and notifications classify upcoming dues."
          />
          <div className="grid gap-5 p-5 sm:grid-cols-2">
            <Field
              label="Due soon window (days)"
              htmlFor="set-soon"
              error={err('dueSoonDays')}
              hint="Installments due within this many days are counted as due soon on dashboards and reports. 1–180 days."
              required
            >
              <Input id="set-soon" inputMode="numeric" invalid={Boolean(err('dueSoonDays'))} {...register('dueSoonDays')} />
            </Field>
            <Field
              label="Due reminder window (days)"
              htmlFor="set-reminder"
              error={err('dueReminderDays')}
              hint="The daily maintenance job sends an in-app reminder when an unpaid installment falls due within this many days. 1–60 days."
              required
            >
              <Input id="set-reminder" inputMode="numeric" invalid={Boolean(err('dueReminderDays'))} {...register('dueReminderDays')} />
            </Field>
            <div className="sm:col-span-2">
              <Alert variant="warning">
                Shortening the reminder window does not remove reminders already sent. Each installment receives at most one upcoming-due reminder per due date, tracked by the server.
              </Alert>
            </div>
          </div>
        </Card>

        <div className="sticky bottom-4 flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-slate-200 bg-white/95 px-5 py-3.5 shadow-lift backdrop-blur">
          <span className="text-xs text-slate-500">
            {isDirty ? 'You have unsaved changes.' : 'All changes are saved.'}
          </span>
          <div className="flex flex-wrap gap-2">
            <Button
              type="button"
              variant="outline"
              icon={RotateCcw}
              disabled={!isDirty || mutation.isPending}
              onClick={() => {
                if (serverValues) reset(serverValues);
                setServerError(null);
                setFieldErrors({});
              }}
            >
              Discard changes
            </Button>
            <Button type="submit" icon={Save} loading={mutation.isPending} disabled={!isDirty}>
              Save settings
            </Button>
          </div>
        </div>
      </form>
    </div>
  );
}
