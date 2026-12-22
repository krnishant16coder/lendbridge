import { describe, expect, it, vi, afterEach } from 'vitest';
import {
  addDaysIso,
  addMonthsIso,
  cleanParams,
  formatDate,
  formatDateTime,
  formatFileSize,
  formatMoney,
  formatMonth,
  formatQuantity,
  formatRate,
  initials,
  monthStartIso,
  relativeTime,
  titleCase,
} from '@/lib/format';

describe('formatMoney', () => {
  it('formats Indian rupee grouping for the default symbol', () => {
    expect(formatMoney('1234567.5', '₹')).toBe('₹ 12,34,567.50');
    expect(formatMoney('100000.00')).toBe('₹ 1,00,000.00');
    expect(formatMoney('999.9', '₹')).toBe('₹ 999.90');
  });

  it('treats INR / Rs / ₹ symbols as Indian grouping and other symbols as western grouping', () => {
    expect(formatMoney('1234567.89', 'INR')).toBe('INR 12,34,567.89');
    expect(formatMoney('1234567.89', 'Rs.')).toBe('Rs. 12,34,567.89');
    expect(formatMoney('1234567.89', '$')).toBe('$ 1,234,567.89');
    expect(formatMoney('1234567.89', '')).toBe('1,234,567.89');
  });

  it('handles negatives, rounding display to two decimals and decimals:false', () => {
    expect(formatMoney('-1234.5', '₹')).toBe('-₹ 1,234.50');
    expect(formatMoney('12.005', '₹')).toBe('₹ 12.00');
    expect(formatMoney('1234.56', '₹', { decimals: false })).toBe('₹ 1,234');
  });

  it('accepts numbers and renders an em dash for missing values', () => {
    expect(formatMoney(42, '₹')).toBe('₹ 42.00');
    expect(formatMoney(null)).toBe('—');
    expect(formatMoney(undefined)).toBe('—');
    expect(formatMoney('')).toBe('—');
    expect(formatMoney(Number.NaN)).toBe('—');
  });
});

describe('quantity, rate and date formatting', () => {
  it('trims trailing zeros from quantities and rates', () => {
    expect(formatQuantity('12.0000')).toBe('12');
    expect(formatQuantity('12.5000')).toBe('12.5');
    expect(formatQuantity(24)).toBe('24');
    expect(formatQuantity(null)).toBe('—');
    expect(formatRate('12.0000')).toBe('12%');
    expect(formatRate('10.5000')).toBe('10.5%');
    expect(formatRate(null)).toBe('—');
  });

  it('formats calendar dates without timezone drift', () => {
    expect(formatDate('2026-03-05')).toBe('05 Mar 2026');
    expect(formatDate('not-a-date')).toBe('not-a-date');
    expect(formatDate(null)).toBe('—');
    expect(formatDateTime('2026-03-05T10:30:00Z')).toMatch(/^\d{2} Mar 2026, \d{2}:\d{2}$/);
    expect(formatDateTime(null)).toBe('—');
    expect(formatDateTime('garbage')).toBe('—');
  });

  it('formats months, file sizes, initials and titles', () => {
    expect(formatMonth('2026-03')).toBe('Mar 26');
    expect(formatFileSize(512)).toBe('512 B');
    expect(formatFileSize(2048)).toBe('2.0 KB');
    expect(formatFileSize(5 * 1024 * 1024)).toBe('5.00 MB');
    expect(formatFileSize(null)).toBe('—');
    expect(initials('Asha Rao Verma')).toBe('AR');
    expect(initials(null)).toBe('?');
    expect(titleCase('PARTIALLY_PAID')).toBe('Partially Paid');
    expect(titleCase('')).toBe('');
  });

  it('computes safe ISO date helpers', () => {
    expect(monthStartIso('2026-03-19')).toBe('2026-03-01');
    expect(addDaysIso('2026-02-27', 2)).toBe('2026-03-01');
    expect(addDaysIso('2026-12-31', 1)).toBe('2027-01-01');
    expect(addMonthsIso('2025-12-15', 1)).toBe('2026-01-15');
    expect(addMonthsIso('2026-03-15', -3)).toBe('2025-12-15');
  });

  it('cleans empty filter parameters but keeps zero and false', () => {
    expect(
      cleanParams({
        q: '',
        page: 0,
        size: 20,
        active: false,
        missing: undefined,
        nothing: null,
        ledger: 'PROVIDER',
      }),
    ).toEqual({ page: 0, size: 20, active: false, ledger: 'PROVIDER' });
  });
});

describe('relativeTime', () => {
  afterEach(() => {
    vi.useRealTimers();
  });

  it('describes recent timestamps relative to now', () => {
    vi.useFakeTimers();
    vi.setSystemTime(new Date('2026-03-05T12:00:00Z'));
    expect(relativeTime('2026-03-05T11:59:40Z')).toBe('just now');
    expect(relativeTime('2026-03-05T11:55:00Z')).toBe('5m ago');
    expect(relativeTime('2026-03-05T09:00:00Z')).toBe('3h ago');
    expect(relativeTime('2026-03-03T12:00:00Z')).toBe('2d ago');
    expect(relativeTime(null)).toBe('—');
    expect(relativeTime('2026-01-15T12:00:00Z')).toContain('2026');
  });
});
