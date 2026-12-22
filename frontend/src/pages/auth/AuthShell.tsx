import type { ReactNode } from 'react';
import { CheckCircle2, FileText, Landmark, Lock, ShieldCheck } from 'lucide-react';
import { BrandMark } from '@/components/layout/AppLayout';

const highlights = [
  { icon: ShieldCheck, title: 'Two independent ledgers', text: 'Provider funds and recipient funds are tracked separately — never linked, never netted.' },
  { icon: Landmark, title: 'Server-side financial engine', text: 'Reducing-balance schedules, allocations and balances are computed only by the API.' },
  { icon: FileText, title: 'Statements & reports', text: 'Export polished PDF and CSV statements and audit-ready reports in one click.' },
  { icon: Lock, title: 'Invitation-only access', text: 'Rotating sessions, role-based access and an immutable audit trail on every action.' },
];

export function AuthShell({
  children,
  title,
  subtitle,
  footer,
}: {
  children: ReactNode;
  title: string;
  subtitle?: ReactNode;
  footer?: ReactNode;
}) {
  return (
    <div className="flex min-h-screen bg-slate-50">
      {/* Brand panel */}
      <div className="relative hidden w-[46%] max-w-[640px] flex-col justify-between overflow-hidden bg-gradient-to-br from-navy-950 via-navy-900 to-brand-900 p-10 text-white lg:flex xl:p-14">
        <div className="pointer-events-none absolute -right-24 -top-24 h-96 w-96 rounded-full bg-brand-500/20 blur-3xl" aria-hidden />
        <div className="pointer-events-none absolute -bottom-32 -left-16 h-96 w-96 rounded-full bg-indigo-500/20 blur-3xl" aria-hidden />
        <div className="relative">
          <BrandMark />
        </div>
        <div className="relative">
          <h1 className="max-w-md text-4xl font-bold leading-[1.15] tracking-tight">
            Financial records,
            <span className="block bg-gradient-to-r from-brand-300 to-sky-200 bg-clip-text text-transparent">clearly separated.</span>
          </h1>
          <p className="mt-4 max-w-md text-[15px] leading-relaxed text-slate-300">
            LendBridge keeps every rupee accounted for across the provider ledger and the recipient ledger — with auditable, server-calculated schedules and payments.
          </p>
          <ul className="mt-9 space-y-5">
            {highlights.map((item) => {
              const Icon = item.icon;
              return (
                <li key={item.title} className="flex gap-3.5">
                  <span className="mt-0.5 flex h-9 w-9 shrink-0 items-center justify-center rounded-xl bg-white/10 text-brand-200 ring-1 ring-inset ring-white/10">
                    <Icon className="h-[18px] w-[18px]" aria-hidden />
                  </span>
                  <div>
                    <div className="text-sm font-semibold text-white">{item.title}</div>
                    <div className="mt-0.5 max-w-sm text-[13px] leading-relaxed text-slate-400">{item.text}</div>
                  </div>
                </li>
              );
            })}
          </ul>
        </div>
        <div className="relative flex items-center gap-2 text-xs text-slate-400">
          <CheckCircle2 className="h-4 w-4 text-emerald-400" aria-hidden />
          Role-based access · Admin · Funds Provider · Funds Recipient
        </div>
      </div>

      {/* Form panel */}
      <div className="flex flex-1 flex-col items-center justify-center px-5 py-10 sm:px-8">
        <div className="w-full max-w-[420px] animate-fade-in">
          <div className="mb-8 flex items-center gap-3 lg:hidden">
            <div className="flex h-10 w-10 items-center justify-center rounded-xl bg-gradient-to-br from-brand-500 to-brand-700 text-white shadow-lg">
              <Landmark className="h-5 w-5" aria-hidden />
            </div>
            <div className="leading-tight">
              <div className="text-lg font-bold tracking-tight text-slate-900">LendBridge</div>
              <div className="text-[11px] font-medium uppercase tracking-[0.14em] text-slate-500">Finance Records</div>
            </div>
          </div>
          <h2 className="text-2xl font-bold tracking-tight text-slate-900">{title}</h2>
          {subtitle ? <div className="mt-1.5 text-sm leading-relaxed text-slate-500">{subtitle}</div> : null}
          <div className="mt-7">{children}</div>
          {footer ? <div className="mt-6 text-center text-sm text-slate-500">{footer}</div> : null}
        </div>
      </div>
    </div>
  );
}
