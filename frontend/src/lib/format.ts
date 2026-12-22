import type { Money } from '@/types/api';

/**
 * Display-only formatting helpers. No financial arithmetic happens in the browser:
 * every amount, balance, interest component and status is computed by the backend.
 */

const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];

function toPlainString(value: Money | null | undefined): string | null {
  if (value === null || value === undefined || value === '') return null;
  if (typeof value === 'number') {
    if (!Number.isFinite(value)) return null;
    return Math.abs(value) >= 1e21 ? value.toLocaleString('en-US', { useGrouping: false }) : value.toFixed(2);
  }
  const trimmed = value.trim();
  return trimmed === '' ? null : trimmed;
}

function groupDigits(digits: string, indian: boolean): string {
  if (digits.length <= 3) return digits;
  if (!indian) return digits.replace(/\B(?=(\d{3})+(?!\d))/g, ',');
  const last3 = digits.slice(-3);
  const rest = digits.slice(0, -3);
  const parts: string[] = [];
  let i = rest.length;
  while (i > 0) {
    parts.unshift(rest.slice(Math.max(0, i - 2), i));
    i -= 2;
  }
  return parts.join(',') + ',' + last3;
}

export function formatMoney(
  value: Money | null | undefined,
  symbol = '₹',
  options: { decimals?: boolean } = {},
): string {
  const plain = toPlainString(value);
  if (plain === null) return '—';
  const negative = plain.startsWith('-');
  const unsigned = negative ? plain.slice(1) : plain.startsWith('+') ? plain.slice(1) : plain;
  const [intRaw, fracRaw = ''] = unsigned.split('.');
  const intDigits = (intRaw || '0').replace(/^0+(?=\d)/, '');
  const frac = (fracRaw + '00').slice(0, 2);
  const sym = symbol ?? '';
  const indian = sym.includes('₹') || /^(rs\.?|inr)$/i.test(sym.trim());
  const grouped = groupDigits(intDigits.replace(/\D/g, '') || '0', indian);
  const withDecimals = options.decimals === false ? '' : `.${frac}`;
  const number = `${grouped}${withDecimals}`;
  const body = sym.trim() ? `${sym.trim()} ${number}` : number;
  return negative ? `-${body}` : body;
}

export function formatQuantity(value: Money | number | null | undefined): string {
  if (value === null || value === undefined) return '—';
  if (typeof value === 'number') return Number.isFinite(value) ? String(value) : '—';
  const raw = value.trim();
  if (raw === '') return '—';
  const [i, f = ''] = raw.split('.');
  const frac = f.replace(/0+$/, '');
  return frac ? `${i}.${frac}` : i;
}

export function formatRate(value: Money | null | undefined): string {
  if (value === null || value === undefined || value === '') return '—';
  const raw = typeof value === 'number' ? value.toFixed(4) : value.trim();
  const [i, f = ''] = raw.split('.');
  const frac = f.replace(/0+$/, '');
  return `${frac ? `${i}.${frac}` : i}%`;
}

export function formatDate(value?: string | null): string {
  if (!value) return '—';
  const m = /^(\d{4})-(\d{2})-(\d{2})/.exec(value);
  if (!m) return value;
  const month = MONTHS[Number(m[2]) - 1] ?? m[2];
  return `${m[3]} ${month} ${m[1]}`;
}

function parseUtc(value?: string | null): Date | null {
  if (!value) return null;
  let iso = value.trim();
  if (!/[zZ]$|[+-]\d{2}:?\d{2}$/.test(iso)) {
    iso = iso.includes('T') ? `${iso}Z` : `${iso}T00:00:00Z`;
  }
  const date = new Date(iso);
  return Number.isNaN(date.getTime()) ? null : date;
}

export function formatDateTime(value?: string | null): string {
  const date = parseUtc(value);
  if (!date) return '—';
  const d = date.getDate().toString().padStart(2, '0');
  const mon = MONTHS[date.getMonth()];
  const y = date.getFullYear();
  const hh = date.getHours().toString().padStart(2, '0');
  const mm = date.getMinutes().toString().padStart(2, '0');
  return `${d} ${mon} ${y}, ${hh}:${mm}`;
}

export function relativeTime(value?: string | null): string {
  const date = parseUtc(value);
  if (!date) return '—';
  const diffMs = Date.now() - date.getTime();
  const mins = Math.floor(diffMs / 60000);
  if (mins < 1) return 'just now';
  if (mins < 60) return `${mins}m ago`;
  const hours = Math.floor(mins / 60);
  if (hours < 24) return `${hours}h ago`;
  const days = Math.floor(hours / 24);
  if (days < 7) return `${days}d ago`;
  return formatDate(value);
}

export function formatFileSize(bytes?: number | null): string {
  if (bytes === null || bytes === undefined) return '—';
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
}

export function titleCase(value?: string | null): string {
  if (!value) return '';
  return value
    .toLowerCase()
    .split('_')
    .map((part) => part.charAt(0).toUpperCase() + part.slice(1))
    .join(' ');
}

export function todayIso(): string {
  const now = new Date();
  const y = now.getFullYear();
  const m = (now.getMonth() + 1).toString().padStart(2, '0');
  const d = now.getDate().toString().padStart(2, '0');
  return `${y}-${m}-${d}`;
}

export function monthStartIso(baseDate?: string): string {
  const today = baseDate ?? todayIso();
  return `${today.slice(0, 8)}01`;
}

export function addDaysIso(isoDate: string, days: number): string {
  const [y, m, d] = isoDate.split('-').map(Number);
  const dt = new Date(Date.UTC(y, (m ?? 1) - 1, d ?? 1));
  dt.setUTCDate(dt.getUTCDate() + days);
  return `${dt.getUTCFullYear()}-${String(dt.getUTCMonth() + 1).padStart(2, '0')}-${String(dt.getUTCDate()).padStart(2, '0')}`;
}

export function addMonthsIso(isoDate: string, months: number): string {
  const [y, m, d] = isoDate.split('-').map(Number);
  const dt = new Date(Date.UTC(y, (m ?? 1) - 1 + months, d ?? 1));
  return `${dt.getUTCFullYear()}-${String(dt.getUTCMonth() + 1).padStart(2, '0')}-${String(dt.getUTCDate()).padStart(2, '0')}`;
}

export function initials(name?: string | null): string {
  if (!name) return '?';
  return name
    .split(/\s+/)
    .filter(Boolean)
    .slice(0, 2)
    .map((p) => p.charAt(0).toUpperCase())
    .join('');
}

export function formatMonth(ym: string): string {
  const [y, m] = ym.split('-');
  return `${MONTHS[Number(m) - 1] ?? m} ${y?.slice(2) ?? ''}`;
}

/** Converts an empty string filter value into undefined so it is omitted from query strings. */
export function cleanParams(params: Record<string, string | number | boolean | null | undefined>): Record<string, string | number | boolean> {
  const result: Record<string, string | number | boolean> = {};
  for (const [key, value] of Object.entries(params)) {
    if (value === null || value === undefined || value === '') continue;
    result[key] = value;
  }
  return result;
}
