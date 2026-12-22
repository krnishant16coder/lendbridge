import { useState } from 'react';
import { Link } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import { AlertCircle, ArrowRight, Layers, Wallet } from 'lucide-react';
import { api } from '@/lib/api';
import { cleanParams, formatDate, formatMoney } from '@/lib/format';
import { errorMessage } from '@/lib/errors';
import { usePublicSettings } from '@/hooks/usePublicSettings';
import { portalConfig } from '@/pages/portal/portalConfig';
import { RateText, TenureText } from '@/components/domain';
import {
  Alert,
  Button,
  Card,
  EmptyState,
  PageHeader,
  StatusBadge,
  Table,
  TableStateRow,
  Tabs,
  Td,
  Th,
} from '@/components/ui';
import type { LedgerKind, PortalRecord } from '@/types/api';

type StatusTab = 'ALL' | 'ACTIVE' | 'COMPLETED';

export function PortalRecordsPage({ ledger }: { ledger: LedgerKind }) {
  const config = portalConfig(ledger);
  const settingsQuery = usePublicSettings();
  const symbol = settingsQuery.data?.currencySymbol ?? '₹';
  const [tab, setTab] = useState<StatusTab>('ALL');

  const query = useQuery({
    queryKey: [`${ledger.toLowerCase()}-records`, tab],
    queryFn: async () => {
      const { data } = await api.get<PortalRecord[]>(config.recordsApi, {
        params: cleanParams({ status: tab === 'ALL' ? undefined : tab }),
      });
      return data;
    },
  });

  const records = query.data ?? [];

  return (
    <div>
      <PageHeader
        eyebrow={config.eyebrow}
        title={config.recordLabel}
        description={config.recordsDescription}
        actions={
          <div className="flex items-center gap-2 rounded-lg border border-slate-200 bg-white px-3 py-2 text-xs font-medium text-slate-500 shadow-sm">
            <Layers className="h-4 w-4 text-brand-500" aria-hidden />
            {query.data ? `${records.length} posted record${records.length === 1 ? '' : 's'}` : 'Loading…'}
          </div>
        }
      />

      <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
        <Tabs<StatusTab>
          value={tab}
          onChange={setTab}
          items={[
            { value: 'ALL', label: 'All records' },
            { value: 'ACTIVE', label: 'Active' },
            { value: 'COMPLETED', label: 'Completed' },
          ]}
        />
        <p className="text-xs text-slate-500">Records are created and posted by LendBridge administrators. Only posted records are shown.</p>
      </div>

      {query.isError ? (
        <Alert variant="danger" title={`Unable to load ${config.recordLabel.toLowerCase()}`} className="mb-4">
          {errorMessage(query.error)}
        </Alert>
      ) : null}

      <Card className="overflow-hidden">
        <div className="overflow-x-auto">
          <Table className="min-w-[1080px]">
            <thead>
              <tr>
                <Th>Reference</Th>
                <Th className="text-right">{config.principalLabel}</Th>
                <Th>{config.startLabel}</Th>
                <Th>Rate / tenure</Th>
                <Th>First due</Th>
                <Th className="text-right">Total repayable</Th>
                <Th className="text-right">Paid</Th>
                <Th className="text-right">Outstanding</Th>
                <Th>Next due</Th>
                <Th className="text-right">Installments</Th>
                <Th>Status</Th>
                <Th className="text-right">Details</Th>
              </tr>
            </thead>
            <tbody>
              {query.isLoading ? (
                <TableStateRow colSpan={12}>Loading {config.recordLabel.toLowerCase()}…</TableStateRow>
              ) : records.length === 0 ? (
                <tr>
                  <td colSpan={12}>
                    <EmptyState
                      icon={Wallet}
                      title={tab === 'ALL' ? `No ${config.recordLabel.toLowerCase()} records yet` : `No ${tab.toLowerCase()} records`}
                      description={
                        tab === 'ALL'
                          ? `Once an administrator posts a ${config.recordSingular} for your account, it will appear here with its full repayment schedule.`
                          : 'Try another tab to see other records.'
                      }
                    />
                  </td>
                </tr>
              ) : (
                records.map((record) => {
                  const overdue = Number(record.overdueAmount ?? 0) > 0;
                  return (
                    <tr key={record.id} className="transition hover:bg-slate-50/70">
                      <Td>
                        <Link
                          to={config.recordDetailPath(record.id)}
                          className="font-semibold text-brand-700 underline-offset-2 hover:underline"
                        >
                          {record.reference}
                        </Link>
                        {record.postedAt ? <div className="text-[11px] text-slate-500">Posted {formatDate(record.postedAt)}</div> : null}
                      </Td>
                      <Td className="text-right font-semibold tabular-nums text-slate-900">{formatMoney(record.principalAmount, symbol)}</Td>
                      <Td className="whitespace-nowrap">{formatDate(record.startDate)}</Td>
                      <Td className="whitespace-nowrap">
                        <RateText value={record.annualRate} /> · <TenureText months={record.tenureMonths} />
                      </Td>
                      <Td className="whitespace-nowrap">{formatDate(record.firstDueDate)}</Td>
                      <Td className="text-right tabular-nums text-slate-700">{formatMoney(record.totalScheduledAmount, symbol)}</Td>
                      <Td className="text-right tabular-nums text-emerald-700">{formatMoney(record.totalPaidAmount, symbol)}</Td>
                      <Td className="text-right font-bold tabular-nums text-slate-900">{formatMoney(record.outstandingAmount, symbol)}</Td>
                      <Td className="whitespace-nowrap">
                        {record.nextDueDate ? (
                          <>
                            <div>{formatDate(record.nextDueDate)}</div>
                            {overdue ? (
                              <div className="mt-0.5 inline-flex items-center gap-1 text-[11px] font-semibold text-rose-600">
                                <AlertCircle className="h-3 w-3" aria-hidden /> {formatMoney(record.overdueAmount, symbol)} overdue
                              </div>
                            ) : null}
                          </>
                        ) : (
                          <span className="text-slate-400">—</span>
                        )}
                      </Td>
                      <Td className="text-right tabular-nums text-slate-700">
                        {record.paidInstallments} / {record.installments}
                        <div className="text-[11px] text-slate-500">{record.remainingInstallments} open</div>
                      </Td>
                      <Td>
                        <StatusBadge status={record.status} />
                      </Td>
                      <Td className="text-right">
                        <Link to={config.recordDetailPath(record.id)}>
                          <Button size="sm" variant="outline">
                            View <ArrowRight className="h-3.5 w-3.5" aria-hidden />
                          </Button>
                        </Link>
                      </Td>
                    </tr>
                  );
                })
              )}
            </tbody>
          </Table>
        </div>
        <div className="border-t border-slate-100 px-5 py-3 text-xs text-slate-500">
          Total repayable is the sum of all scheduled installments for the record. Outstanding is the server-calculated balance after posted payments
          (reversals excluded).
        </div>
      </Card>
    </div>
  );
}
