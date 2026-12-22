import { describe, expect, it } from 'vitest';
import {
  AUDIT_ACTION_OPTIONS,
  NOTIFICATION_TYPE_LABEL,
  ROLE_HOME,
  passwordSatisfiesPolicy,
  statusTone,
} from '@/lib/constants';

describe('role home routes', () => {
  it('maps each of the three roles to its own portal', () => {
    expect(ROLE_HOME).toEqual({
      ADMIN: '/admin',
      FUNDS_PROVIDER: '/provider',
      FUNDS_RECIPIENT: '/recipient',
    });
  });
});

describe('statusTone', () => {
  it('groups financial and account statuses into visual tones', () => {
    expect(statusTone('ACTIVE')).toBe('success');
    expect(statusTone('COMPLETED')).toBe('success');
    expect(statusTone('PAID')).toBe('success');
    expect(statusTone('POSTED')).toBe('success');
    expect(statusTone('DUE')).toBe('warning');
    expect(statusTone('PARTIALLY_PAID')).toBe('warning');
    expect(statusTone('OVERDUE')).toBe('danger');
    expect(statusTone('REVERSED')).toBe('danger');
    expect(statusTone('REJECTED')).toBe('danger');
    expect(statusTone('UPCOMING')).toBe('info');
    expect(statusTone('PENDING')).toBe('info');
    expect(statusTone('DRAFT')).toBe('neutral');
    expect(statusTone(null)).toBe('neutral');
  });
});

describe('passwordSatisfiesPolicy', () => {
  it('requires length, mixed case, digit, special character and no whitespace', () => {
    expect(passwordSatisfiesPolicy('Member@2026!')).toBe(true);
    expect(passwordSatisfiesPolicy('Short@1a')).toBe(false);
    expect(passwordSatisfiesPolicy('alllowercase@2026')).toBe(false);
    expect(passwordSatisfiesPolicy('ALLUPPERCASE@2026')).toBe(false);
    expect(passwordSatisfiesPolicy('NoDigitsHere@abc')).toBe(false);
    expect(passwordSatisfiesPolicy('NoSpecial2026ab')).toBe(false);
    expect(passwordSatisfiesPolicy('Has Space@2026')).toBe(false);
    expect(passwordSatisfiesPolicy(`A1@${'a'.repeat(98)}`)).toBe(false);
  });
});

describe('display option metadata', () => {
  it('exposes labels for every notification type and audit action', () => {
    expect(Object.keys(NOTIFICATION_TYPE_LABEL)).toEqual(
      expect.arrayContaining(['WELCOME', 'KYC_APPROVED', 'PAYMENT_RECORDED', 'PAYMENT_REVERSED', 'UPCOMING_DUE']),
    );
    expect(AUDIT_ACTION_OPTIONS).toEqual(expect.arrayContaining(['SETTINGS_UPDATED', 'PAYMENT_REVERSED', 'KYC_APPROVED']));
  });
});
