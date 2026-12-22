import { useMemo, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import {
  AlertTriangle,
  BadgeCheck,
  BarChart3,
  CalendarClock,
  CircleDollarSign,
  FileDown,
  FileSearch,
  FileSpreadsheet,
  FileText,
  HandCoins,
  Landmark,
  RefreshCw,
  ScrollText,
  TrendingDown,
  TrendingUp,
  Users,
  Wallet,
  type LucideIcon,
} from 'lucide-react';
import { api } from '@/lib/api';
import { cleanParams, formatDate, formatDateTime, formatMoney, formatRate, titleCase } from '@/lib/format';
import { errorMessage } from '@/lib/errors';
import { downloadFile } from '@/lib/download';
import { cn } from '@/lib/cn';
import {
  AUDIT_ACTION_OPTIONS,
  KYC_STATUS_OPTIONS,
  LEDGER_STATUS_OPTIONS,
  PAYMENT_STATUS_OPTIONS,
  ROLE_OPTIONS,
  SCHEDULE_STATUS_OPTIONS,
  USER_STATUS_OPTIONS,
  type Tone,
} from '@/lib/constants';
import {
  Alert,
  Badge,
  Button,
  Card,
  CardHeader,
  EmptyState,
  Field,
  Input,
  PageHeader,
  Select,
  Spinner,
  Td,
  Th,
} from '@/components/ui';
import { useToast } from '@/components/toast';
import type { Money, ReportColumn, ReportResponse } from '@/types/api';

type StatusKind = 'payment' | 'received' | 'disbursed' | 'schedule' | 'user' | 'kyc' | 'none';

interface ReportDef {
  key: string;
  title: string;
  description: string;
  group: 'Financial' | 'Registers' | 'Administration';
  icon: LucideIcon;
  period?: boolean;
  ledger?: boolean;
  statusKind?: StatusKind;
  role?: boolean;
  audit?: boolean;
  statusAllLabel?: string;
}

const REPORTS: ReportDef[] = [
  {
    key: 'overview',
    title: 'Financial overview',
    description: 'High-level position of both independent ledgers for the selected period, including principal posted, payments and current outstanding.',
    group: 'Financial',
    icon: BarChart3,
    period: true,
  },
  {
    key: 'collections',
    title: 'Collections',
    description: 'Payments recorded in both ledgers during a period, listed separately and never netted.',
    group: 'Financial',
    icon: HandCoins,
    period: true,
    statusKind: 'payment',
    statusAllLabel: 'Posted only (default)',
  },
  {
    key: 'outstanding',
    title: 'Outstanding balances',
    description: 'Current outstanding principal and accrued amounts per open posted record.',
    group: 'Financial',
    icon: Wallet,
    ledger: true,
  },
  {
    key: 'overdue',
    title: 'Overdue installments',
    description: 'Unpaid installments past their due date, with days overdue and remaining amounts.',
    group: 'Financial',
    icon: AlertTriangle,
    ledger: true,
  },
  {
    key: 'due-schedules',
    title: 'Due schedules',
    description: 'Schedule installments with derived payment status, filterable by ledger, status and due-date range.',
    group: 'Financial',
    icon: CalendarClock,
    ledger: true,
    statusKind: 'schedule',
    period: true,
  },
  {
    key: 'funds-received',
    title: 'Funds received register',
    description: 'All provider-ledger records created in the period, including drafts, active, completed and cancelled records.',
    group: 'Registers',
    icon: TrendingUp,
    period: true,
    statusKind: 'received',
  },
  {
    key: 'funds-disbursed',
    title: 'Funds disbursed register',
    description: 'All recipient-ledger records created in the period, including drafts, active, completed and cancelled records.',
    group: 'Registers',
    icon: TrendingDown,
    period: true,
    statusKind: 'disbursed',
  },
  {
    key: 'provider-payments',
    title: 'Provider payments',
    description: 'Amounts returned to Funds Providers during the period, with posted/reversed status.',
    group: 'Registers',
    icon: CircleDollarSign,
    period: true,
    statusKind: 'payment',
  },
  {
    key: 'recipient-payments',
    title: 'Recipient payments',
    description: 'Repayments received from Funds Recipients during the period, with posted/reversed status.',
    group: 'Registers',
    icon: Landmark,
    period: true,
    statusKind: 'payment',
  },
  {
    key: 'users',
    title: 'Users',
    description: 'Registered users with role, account status and KYC state.',
    group: 'Administration',
    icon: Users,
    statusKind: 'user',
    role: true,
  },
  {
    key: 'kyc',
    title: 'KYC submissions',
    description: 'Manual KYC submissions and decisions. Identity numbers are masked.',
    group: 'Administration',
    icon: BadgeCheck,
    statusKind: 'kyc',
  },
  {
    key: 'audit',
    title: 'Audit extract',
    description: 'The most recent 5,000 matching audit trail entries. Use the Audit Logs page for paged search.',
    group: 'Administration',
    icon: ScrollText,
    audit: true,
    period: true,
  },
];

function statusOptionsFor(def: ReportDef): { value: string; label: string }[] {
  switch (def.statusKind) {
    case 'payment':
      return PAYMENT_STATUS_OPTIONS;
    case 'received':
    case 'disbursed':
      return LEDGER_STATUS_OPTIONS;
    case 'schedule':
      return SCHEDULE_STATUS_OPTIONS;
    case 'user':
      return USER_STATUS_OPTIONS;
    case 'kyc':
      return KYC_STATUS_OPTIONS;
    default:
      return [];
  }
}

function looksLikeStatusColumn(column: ReportColumn): boolean {
  return ['status', 'ledger', 'method', 'role', 'kycStatus', 'idDocumentType', 'action'].includes(column.key);
}

function cellTone(value: string): Tone {
  switch (value) {
    case 'POSTED':
    case 'ACTIVE':
    case 'COMPLETED':
    case 'PAID':
    case 'APPROVED':
    case 'ACCEPTED':
      return 'success';
    case 'OVERDUE':
    case 'REJECTED':
    case 'REVERSED':
    case 'CANCELLED':
    case 'INACTIVE':
    case 'REVOKED':
    case 'EXPIRED':
      return 'danger';
    case 'PENDING':
    case 'PARTIALLY_PAID':
    case 'DUE':
      return 'warning';
    case 'DRAFT':
    case 'UPCOMING':
      return 'info';
    case 'PROVIDER':
      return 'info';
    case 'RECIPIENT':
      return 'purple';
    default:
      return 'neutral';
  }
}

function textOf(value: unknown): string {
  if (value === null || value === undefined) return '';
  if (typeof value === 'string') return value;
  if (typeof value === 'number' || typeof value === 'boolean') return String(value);
  return JSON.stringify(value);
}

function CellValue({ value, column, currencySymbol }: { value: unknown; column: ReportColumn; currencySymbol: string }) {
  if (value === null || value === undefined || value === '') return <span className="text-slate-300">—</span>;
  switch (column.type) {
    case 'MONEY':
      return <span className="font-medium tabular-nums text-slate-900">{formatMoney(value as Money, currencySymbol)}</span>;
    case 'RATE':
      return <span className="tabular-nums">{formatRate(value as Money)}</span>;
    case 'INTEGER': {
      const n = Number(value);
      return <span className="tabular-nums">{Number.isFinite(n) ? n.toLocaleString() : String(value)}</span>;
    }
    case 'DATE':
      return <span className="whitespace-nowrap">{formatDate(String(value))}</span>;
    case 'DATETIME':
      return <span className="whitespace-nowrap">{formatDateTime(String(value))}</span>;
    case 'TEXT':
    default: {
      const text = textOf(value);
      if (looksLikeStatusColumn(column) && /^[A-Z_]+$/.test(text)) {
        return <Badge tone={cellTone(text)}>{titleCase(text)}</Badge>;
      }
      return <span className={cn(column.key === 'reference' || column.key === 'recordReference' || column.key === 'paymentReference' || column.key === 'systemReference' ? 'font-semibold text-slate-900' : '')}>{text}</span>;
    }
  }
}

function ReportPreview({
  report,
  isFetching,
  onRefresh,
  onDownload,
  downloading,
}: {
  report: ReportResponse;
  isFetching: boolean;
  onRefresh: () => void;
  onDownload: (format: 'csv' | 'pdf') => void;
  downloading: 'csv' | 'pdf' | null;
}) {
  return (
    <Card className="overflow-hidden">
      <div className="border-b border-slate-100 px-5 py-4">
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div className="min-w-0">
            <div className="flex flex-wrap items-center gap-2">
              <h2 className="text-lg font-bold tracking-tight text-slate-900">{report.title}</h2>
              <Badge tone="neutral">{report.organizationName}</Badge>
            </div>
            {report.subtitle ? <p className="mt-1 max-w-3xl text-sm text-slate-500">{report.subtitle}</p> : null}
            <div className="mt-2 flex flex-wrap items-center gap-x-4 gap-y-1 text-xs text-slate-500">
              <span>Generated {formatDateTime(report.generatedAt)}</span>
              {report.from || report.to ? (
                <span>
                  Period: {report.from ? formatDate(report.from) : 'start'} → {report.to ? formatDate(report.to) : 'today'}
                </span>
              ) : null}
              <span>Currency: {report.currencyCode}</span>
              <span>{report.rows.length.toLocaleString()} row{report.rows.length === 1 ? '' : 's'}</span>
            </div>
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <Button variant="outline" size="sm" icon={RefreshCw} onClick={onRefresh} loading={isFetching && downloading === null}>
              Refresh
            </Button>
            <Button
              variant="outline"
              size="sm"
              icon={FileSpreadsheet}
              loading={downloading === 'csv'}
              disabled={downloading !== null}
              onClick={() => onDownload('csv')}
            >
              Download CSV
            </Button>
            <Button
              size="sm"
              icon={FileDown}
              loading={downloading === 'pdf'}
              disabled={downloading !== null}
              onClick={() => onDownload('pdf')}
            >
              Download PDF
            </Button>
          </div>
        </div>
      </div>

      {report.summary.length > 0 ? (
        <div className="grid gap-px border-b border-slate-100 bg-slate-100 sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-4">
          {report.summary.map((item, index) => (
            <div key={`${item.label}-${index}`} className="bg-white px-5 py-4">
              <div className="text-[11px] font-semibold uppercase tracking-wide text-slate-500">{item.label}</div>
              <div className="mt-1 break-words text-base font-bold leading-snug text-slate-900">{item.value}</div>
            </div>
          ))}
        </div>
      ) : null}

      <div className="relative">
        {isFetching ? (
          <div className="absolute inset-x-0 top-0 h-0.5 overflow-hidden bg-brand-100">
            <div className="h-full w-1/3 animate-pulse bg-brand-500" />
          </div>
        ) : null}
        <div className="overflow-x-auto">
          <table className="table-base min-w-max">
            <thead>
              <tr>
                {report.columns.map((column) => (
                  <Th
                    key={column.key}
                    className={cn(
                      column.type === 'MONEY' || column.type === 'RATE' || column.type === 'INTEGER' ? 'text-right' : '',
                      'whitespace-nowrap',
                    )}
                  >
                    {column.label}
                  </Th>
                ))}
              </tr>
            </thead>
            <tbody>
              {report.rows.length === 0 ? (
                <tr>
                  <td colSpan={Math.max(report.columns.length, 1)}>
                    <EmptyState
                      icon={FileSearch}
                      title="No rows match this report"
                      description="No data was found for the selected report and filters. Try widening the date range or clearing a filter."
                    />
                  </td>
                </tr>
              ) : (
                report.rows.map((row, rowIndex) => (
                  <tr key={rowIndex} className="transition hover:bg-slate-50/70">
                    {report.columns.map((column) => (
                      <Td
                        key={column.key}
                        className={cn(
                          'align-top',
                          column.type === 'MONEY' || column.type === 'RATE' || column.type === 'INTEGER' ? 'text-right' : '',
                          column.type === 'TEXT' && textOf(row[column.key]).length > 60 ? 'max-w-[360px] whitespace-normal break-words' : 'whitespace-nowrap',
                        )}
                      >
                        <CellValue value={row[column.key]} column={column} currencySymbol={report.currencySymbol} />
                      </Td>
                    ))}
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
      </div>

      <div className="border-t border-slate-100 bg-slate-50/70 px-5 py-3 text-xs text-slate-500">
        Exports are generated by the server: CSV is UTF-8 with formula-injection protection; PDF is rendered by OpenPDF. Both contain the same rows and summary as this preview.
      </div>
    </Card>
  );
}

export function AdminReportsPage() {
  const toast = useToast();
  const [searchParams, setSearchParams] = useSearchParams();
  const requestedKey = searchParams.get('report');
  const selectedKey = REPORTS.some((item) => item.key === requestedKey) ? (requestedKey as string) : 'overview';
  const def = REPORTS.find((item) => item.key === selectedKey) ?? REPORTS[0];

  const [from, setFrom] = useState('');
  const [to, setTo] = useState('');
  const [ledger, setLedger] = useState('');
  const [statusValue, setStatusValue] = useState('');
  const [role, setRole] = useState('');
  const [action, setAction] = useState('');
  const [entityType, setEntityType] = useState('');
  const [actor, setActor] = useState('');
  const [downloading, setDownloading] = useState<'csv' | 'pdf' | null>(null);

  const resetFilters = () => {
    setFrom('');
    setTo('');
    setLedger('');
    setStatusValue('');
    setRole('');
    setAction('');
    setEntityType('');
    setActor('');
  };

  const chooseReport = (key: string) => {
    if (key === selectedKey) return;
    resetFilters();
    const next = new URLSearchParams(searchParams);
    next.set('report', key);
    setSearchParams(next, { replace: true });
  };

  const params = useMemo(
    () =>
      cleanParams({
        from: def.period ? from : undefined,
        to: def.period ? to : undefined,
        ledger: def.ledger ? ledger : undefined,
        status: def.statusKind && def.statusKind !== 'none' ? statusValue : undefined,
        role: def.role ? role : undefined,
        action: def.audit ? action : undefined,
        entityType: def.audit ? entityType.trim() : undefined,
        actor: def.audit ? actor.trim() : undefined,
      }),
    [def, from, to, ledger, statusValue, role, action, entityType, actor],
  );

  const query = useQuery({
    queryKey: ['admin-report', selectedKey, params],
    queryFn: async () => {
      const { data } = await api.get<ReportResponse>(`/admin/reports/${selectedKey}`, {
        params: { ...params, format: 'json' },
      });
      return data;
    },
  });

  const statusOptions = statusOptionsFor(def);
  const hasFilters = Boolean(from || to || ledger || statusValue || role || action || entityType || actor);

  const handleDownload = async (format: 'csv' | 'pdf') => {
    setDownloading(format);
    try {
      await downloadFile(`/admin/reports/${selectedKey}`, { ...params, format }, `${selectedKey}-report-${new Date().toISOString().slice(0, 10)}.${format}`);
      toast.success('Download ready', `${def.title} was exported as ${format.toUpperCase()}.`);
    } catch (error) {
      toast.error('Download failed', errorMessage(error, 'The report could not be exported.'));
    } finally {
      setDownloading(null);
    }
  };

  const groups: ReportDef['group'][] = ['Financial', 'Registers', 'Administration'];

  return (
    <div>
      <PageHeader
        eyebrow="Insights"
        title="Reports & exports"
        description="Generate financial and administrative reports as on-screen previews or downloadable CSV and PDF files. The provider ledger and recipient ledger are always reported separately and never netted."
      />

      <div className="grid gap-6 xl:grid-cols-[290px_minmax(0,1fr)]">
        <aside>
          <Card className="overflow-hidden xl:sticky xl:top-24">
            <CardHeader title="Report catalogue" subtitle={`${REPORTS.length} reports available`} />
            <div className="max-h-[70vh] overflow-y-auto p-2">
              {groups.map((group) => (
                <div key={group} className="mb-2 last:mb-0">
                  <div className="px-3 pb-1 pt-2 text-[10px] font-semibold uppercase tracking-[0.14em] text-slate-400">{group}</div>
                  <div className="space-y-0.5">
                    {REPORTS.filter((item) => item.group === group).map((item) => {
                      const Icon = item.icon;
                      const active = item.key === selectedKey;
                      return (
                        <button
                          key={item.key}
                          type="button"
                          onClick={() => chooseReport(item.key)}
                          className={cn(
                            'flex w-full items-center gap-2.5 rounded-lg px-3 py-2 text-left text-sm font-medium transition',
                            active
                              ? 'bg-brand-50 text-brand-800 ring-1 ring-inset ring-brand-600/15'
                              : 'text-slate-600 hover:bg-slate-50 hover:text-slate-900',
                          )}
                          aria-current={active ? 'page' : undefined}
                        >
                          <Icon className={cn('h-4 w-4 shrink-0', active ? 'text-brand-600' : 'text-slate-400')} aria-hidden />
                          <span className="min-w-0 truncate">{item.title}</span>
                        </button>
                      );
                    })}
                  </div>
                </div>
              ))}
            </div>
          </Card>
        </aside>

        <div className="min-w-0 space-y-5">
          <Card className="p-5">
            <div className="flex flex-wrap items-start justify-between gap-3">
              <div className="flex min-w-0 items-start gap-3">
                <div className="flex h-10 w-10 shrink-0 items-center justify-center rounded-xl bg-brand-50 text-brand-600">
                  {(() => {
                    const Icon = def.icon;
                    return <Icon className="h-5 w-5" aria-hidden />;
                  })()}
                </div>
                <div className="min-w-0">
                  <h2 className="text-base font-semibold text-slate-900">{def.title}</h2>
                  <p className="mt-0.5 max-w-2xl text-sm text-slate-500">{def.description}</p>
                </div>
              </div>
              {hasFilters ? (
                <Button variant="ghost" size="sm" onClick={resetFilters}>Clear filters</Button>
              ) : null}
            </div>

            <div className="mt-5 grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
              {def.period ? (
                <>
                  <Field label="From date" htmlFor="rpt-from" hint="Leave blank for the start of the current month.">
                    <Input
                      id="rpt-from"
                      type="date"
                      value={from}
                      max={to || undefined}
                      onChange={(event) => setFrom(event.target.value)}
                    />
                  </Field>
                  <Field label="To date" htmlFor="rpt-to" hint="Leave blank for today.">
                    <Input
                      id="rpt-to"
                      type="date"
                      value={to}
                      min={from || undefined}
                      onChange={(event) => setTo(event.target.value)}
                    />
                  </Field>
                </>
              ) : null}

              {def.ledger ? (
                <Field label="Ledger" htmlFor="rpt-ledger">
                  <Select id="rpt-ledger" value={ledger} onChange={(event) => setLedger(event.target.value)}>
                    <option value="">Both ledgers</option>
                    <option value="PROVIDER">Provider ledger</option>
                    <option value="RECIPIENT">Recipient ledger</option>
                  </Select>
                </Field>
              ) : null}

              {def.role ? (
                <Field label="Role" htmlFor="rpt-role">
                  <Select id="rpt-role" value={role} onChange={(event) => setRole(event.target.value)}>
                    <option value="">All roles</option>
                    {ROLE_OPTIONS.map((option) => (
                      <option key={option.value} value={option.value}>{option.label}</option>
                    ))}
                  </Select>
                </Field>
              ) : null}

              {statusOptions.length > 0 ? (
                <Field label={def.statusKind === 'kyc' ? 'KYC status' : def.statusKind === 'schedule' ? 'Payment status' : 'Status'} htmlFor="rpt-status">
                  <Select id="rpt-status" value={statusValue} onChange={(event) => setStatusValue(event.target.value)}>
                    <option value="">{def.statusAllLabel ?? 'All statuses'}</option>
                    {statusOptions.map((option) => (
                      <option key={option.value} value={option.value}>{option.label}</option>
                    ))}
                  </Select>
                </Field>
              ) : null}

              {def.audit ? (
                <>
                  <Field label="Action" htmlFor="rpt-action">
                    <Select id="rpt-action" value={action} onChange={(event) => setAction(event.target.value)}>
                      <option value="">All actions</option>
                      {AUDIT_ACTION_OPTIONS.map((option) => (
                        <option key={option} value={option}>{titleCase(option)}</option>
                      ))}
                    </Select>
                  </Field>
                  <Field label="Entity type" htmlFor="rpt-entity">
                    <Input
                      id="rpt-entity"
                      value={entityType}
                      maxLength={60}
                      placeholder="e.g. PAYMENT, USER, KYC"
                      onChange={(event) => setEntityType(event.target.value)}
                    />
                  </Field>
                  <Field label="Actor email contains" htmlFor="rpt-actor">
                    <Input
                      id="rpt-actor"
                      value={actor}
                      maxLength={150}
                      placeholder="e.g. admin@"
                      onChange={(event) => setActor(event.target.value)}
                    />
                  </Field>
                </>
              ) : null}
            </div>

            {def.period ? (
              <p className="mt-3 text-xs text-slate-500">
                If both dates are blank, the server uses the first day of the month containing the end date through today. A from date after the to date is rejected.
              </p>
            ) : null}
          </Card>

          {query.isError ? (
            <Alert variant="danger" title="Report could not be generated">
              {errorMessage(query.error, 'The report could not be generated.')}
            </Alert>
          ) : null}

          {query.isLoading && !query.data ? (
            <Card>
              <div className="flex flex-col items-center justify-center gap-2 py-20 text-sm text-slate-500">
                <Spinner className="h-6 w-6" />
                Generating {def.title.toLowerCase()}…
              </div>
            </Card>
          ) : query.data ? (
            <ReportPreview
              report={query.data}
              isFetching={query.isFetching}
              onRefresh={() => {
                void query.refetch();
              }}
              onDownload={handleDownload}
              downloading={downloading}
            />
          ) : (
            <Card>
              <div className="flex flex-col items-center justify-center gap-2 py-20 text-sm text-slate-500">
                <FileText className="h-6 w-6 text-slate-300" aria-hidden />
                Select a report to preview its data.
              </div>
            </Card>
          )}
        </div>
      </div>
    </div>
  );
}
