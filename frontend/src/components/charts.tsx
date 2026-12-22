import {
  Area,
  AreaChart,
  Bar,
  BarChart,
  CartesianGrid,
  Legend,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts';
import type { AdminMonthlyPoint, Money, MonthlyPoint } from '@/types/api';
import { formatMoney, formatMonth } from '@/lib/format';

const GRID = '#e2e8f0';
const AXIS = '#94a3b8';
const axisStyle = { fontSize: 11, fill: AXIS };

function isIndian(symbol: string): boolean {
  return symbol.includes('₹') || /^(rs\.?|inr)$/i.test(symbol.trim());
}

/** Display-only compact axis formatting (e.g. ₹1.2L / $1.2K). Never used for balances. */
function compact(value: number, symbol: string): string {
  if (!Number.isFinite(value)) return '';
  const indian = isIndian(symbol);
  const abs = Math.abs(value);
  let out: string;
  if (indian) {
    if (abs >= 1e7) out = `${(value / 1e7).toFixed(abs >= 1e8 ? 0 : 1)}Cr`;
    else if (abs >= 1e5) out = `${(value / 1e5).toFixed(abs >= 1e6 ? 0 : 1)}L`;
    else if (abs >= 1e3) out = `${(value / 1e3).toFixed(0)}K`;
    else out = String(Math.round(value));
  } else {
    out = new Intl.NumberFormat('en-US', { notation: 'compact', maximumFractionDigits: 1 }).format(value);
  }
  const sym = symbol.trim();
  return sym ? `${sym}${out}` : out;
}

interface TooltipEntry {
  name?: string | number;
  value?: number | string;
  color?: string;
  payload?: Record<string, unknown>;
}

function ChartTooltip({
  active,
  payload,
  label,
  currencySymbol,
}: {
  active?: boolean;
  payload?: TooltipEntry[];
  label?: string | number;
  currencySymbol: string;
}) {
  if (!active || !payload?.length) return null;
  return (
    <div className="rounded-xl border border-slate-200 bg-white px-3 py-2 text-xs shadow-lift">
      <div className="mb-1 font-semibold text-slate-700">{formatMonth(String(label ?? ''))}</div>
      {payload.map((entry) => (
        <div key={String(entry.name)} className="flex items-center justify-between gap-4 py-0.5">
          <span className="flex items-center gap-1.5 text-slate-500">
            <span className="h-2 w-2 rounded-full" style={{ background: entry.color }} aria-hidden />
            {entry.name}
          </span>
          <span className="font-semibold tabular-nums text-slate-800">{formatMoney(Number(entry.value ?? 0), currencySymbol)}</span>
        </div>
      ))}
    </div>
  );
}

/** Single-series monthly area chart (portal dashboards). */
export function MonthlyPaidChart({
  data,
  currencySymbol,
  seriesName,
}: {
  data: MonthlyPoint[];
  currencySymbol: string;
  seriesName: string;
}) {
  return (
    <div className="h-64 w-full">
      <ResponsiveContainer width="100%" height="100%">
        <AreaChart data={data} margin={{ top: 12, right: 12, left: 4, bottom: 0 }}>
          <defs>
            <linearGradient id="lbArea" x1="0" y1="0" x2="0" y2="1">
              <stop offset="0%" stopColor="#2563eb" stopOpacity={0.28} />
              <stop offset="100%" stopColor="#2563eb" stopOpacity={0.02} />
            </linearGradient>
          </defs>
          <CartesianGrid strokeDasharray="3 3" stroke={GRID} vertical={false} />
          <XAxis dataKey="month" tickFormatter={formatMonth} tick={axisStyle} axisLine={false} tickLine={false} />
          <YAxis tickFormatter={(v: number) => compact(v, currencySymbol)} tick={axisStyle} axisLine={false} tickLine={false} width={64} />
          <Tooltip
            content={({ active, payload, label }) => (
              <ChartTooltip
                active={active}
                payload={payload as TooltipEntry[] | undefined}
                label={label as string | undefined}
                currencySymbol={currencySymbol}
              />
            )}
          />
          <Area
            type="monotone"
            dataKey="amount"
            name={seriesName}
            stroke="#2563eb"
            strokeWidth={2.5}
            fill="url(#lbArea)"
            dot={{ r: 2.5, fill: '#2563eb', strokeWidth: 0 }}
            activeDot={{ r: 4.5 }}
          />
        </AreaChart>
      </ResponsiveContainer>
    </div>
  );
}

/** Grouped bar chart of the four separate monthly flows on the admin dashboard. */
export function AdminFlowsChart({
  data,
  currencySymbol,
}: {
  data: AdminMonthlyPoint[];
  currencySymbol: string;
}) {
  const series: { key: keyof AdminMonthlyPoint; name: string; color: string }[] = [
    { key: 'fundsReceived', name: 'Funds received', color: '#2563eb' },
    { key: 'fundsDisbursed', name: 'Funds disbursed', color: '#7c3aed' },
    { key: 'providerPayments', name: 'Provider payments', color: '#059669' },
    { key: 'recipientPayments', name: 'Recipient payments', color: '#d97706' },
  ];
  return (
    <div className="h-72 w-full">
      <ResponsiveContainer width="100%" height="100%">
        <BarChart data={data} margin={{ top: 12, right: 12, left: 4, bottom: 0 }} barGap={2}>
          <CartesianGrid strokeDasharray="3 3" stroke={GRID} vertical={false} />
          <XAxis dataKey="month" tickFormatter={formatMonth} tick={axisStyle} axisLine={false} tickLine={false} />
          <YAxis tickFormatter={(v: number) => compact(v, currencySymbol)} tick={axisStyle} axisLine={false} tickLine={false} width={64} />
          <Tooltip
            cursor={{ fill: 'rgba(148,163,184,0.12)' }}
            content={({ active, payload, label }) => (
              <ChartTooltip
                active={active}
                payload={payload as TooltipEntry[] | undefined}
                label={label as string | undefined}
                currencySymbol={currencySymbol}
              />
            )}
          />
          <Legend wrapperStyle={{ fontSize: 12, paddingTop: 8 }} iconType="circle" iconSize={8} />
          {series.map((item) => (
            <Bar key={item.key} dataKey={item.key} name={item.name} fill={item.color} radius={[4, 4, 0, 0]} maxBarSize={14} />
          ))}
        </BarChart>
      </ResponsiveContainer>
    </div>
  );
}

/** Tiny bar preview used inside record detail views if needed. */
export function MoneyBars({ data, currencySymbol }: { data: { label: string; amount: Money }[]; currencySymbol: string }) {
  return (
    <div className="h-48 w-full">
      <ResponsiveContainer width="100%" height="100%">
        <BarChart data={data} margin={{ top: 8, right: 8, left: 4, bottom: 0 }}>
          <CartesianGrid strokeDasharray="3 3" stroke={GRID} vertical={false} />
          <XAxis dataKey="label" tick={axisStyle} axisLine={false} tickLine={false} />
          <YAxis tickFormatter={(v: number) => compact(v, currencySymbol)} tick={axisStyle} axisLine={false} tickLine={false} width={64} />
          <Tooltip
            cursor={{ fill: 'rgba(148,163,184,0.12)' }}
            formatter={(value) => formatMoney(Number(value), currencySymbol)}
          />
          <Bar dataKey="amount" fill="#2563eb" radius={[4, 4, 0, 0]} maxBarSize={28} />
        </BarChart>
      </ResponsiveContainer>
    </div>
  );
}
