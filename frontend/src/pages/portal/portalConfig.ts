import type { LedgerKind } from '@/types/api';

export interface PortalConfig {
  ledger: LedgerKind;
  isProvider: boolean;
  homePath: string;
  dashboardApi: string;
  recordsApi: string;
  scheduleApi: string;
  paymentsApi: string;
  statementApi: string;
  recordsPath: string;
  schedulePath: string;
  paymentsPath: string;
  statementPath: string;
  recordDetailPath: (id: string | number) => string;
  recordLabel: string;
  recordSingular: string;
  principalLabel: string;
  startLabel: string;
  paymentsTitle: string;
  dashboardTitle: string;
  eyebrow: string;
  dashboardDescription: string;
  recordsDescription: string;
  scheduleDescription: string;
  paymentsDescription: string;
  statementDescription: string;
  /** Query param used by the payments endpoint to filter to one record. */
  paymentRecordIdParam: string;
}

/** Route / endpoint / label mapping for the two independent portal ledgers. */
export function portalConfig(ledger: LedgerKind): PortalConfig {
  if (ledger === 'PROVIDER') {
    return {
      ledger: 'PROVIDER',
      isProvider: true,
      homePath: '/provider',
      dashboardApi: '/provider/dashboard',
      recordsApi: '/provider/funds',
      scheduleApi: '/provider/schedule',
      paymentsApi: '/provider/payments',
      statementApi: '/provider/statements',
      recordsPath: '/provider/funds',
      schedulePath: '/provider/schedule',
      paymentsPath: '/provider/payments',
      statementPath: '/provider/statement',
      recordDetailPath: (id) => `/provider/funds/${id}`,
      recordLabel: 'Funds received',
      recordSingular: 'funds received record',
      principalLabel: 'Amount provided',
      startLabel: 'Date received',
      paymentsTitle: 'Payments received',
      dashboardTitle: 'Provider dashboard',
      eyebrow: 'Provider portal',
      dashboardDescription: 'Your provider-ledger position based only on funds received records and payments returned to you.',
      recordsDescription:
        'Amounts you have provided, recorded by the LendBridge team on your behalf. Each posted record shows the total repayable, what has been returned so far and the current outstanding balance.',
      scheduleDescription:
        'Every installment across your funds received records. Statuses are derived by the server from due dates and posted payments — installments are always settled oldest-first.',
      paymentsDescription:
        'Payments recorded by the LendBridge team as returned to you, allocated oldest-first across open installments of your funds received records. Reversed payments remain visible for transparency but are excluded from balances.',
      statementDescription:
        'Your consolidated provider account statement for any period — opening and closing outstanding, payments received, open installments and posted records. Preview it on screen or download a server-generated CSV or PDF.',
      paymentRecordIdParam: 'fundsReceivedId',
    };
  }
  return {
    ledger: 'RECIPIENT',
    isProvider: false,
    homePath: '/recipient',
    dashboardApi: '/recipient/dashboard',
    recordsApi: '/recipient/disbursements',
    scheduleApi: '/recipient/schedule',
    paymentsApi: '/recipient/payments',
    statementApi: '/recipient/statements',
    recordsPath: '/recipient/disbursements',
    schedulePath: '/recipient/schedule',
    paymentsPath: '/recipient/payments',
    statementPath: '/recipient/statement',
    recordDetailPath: (id) => `/recipient/disbursements/${id}`,
    recordLabel: 'Funds disbursed',
    recordSingular: 'funds disbursed record',
    principalLabel: 'Amount disbursed',
    startLabel: 'Disbursement date',
    paymentsTitle: 'My payments',
    dashboardTitle: 'Recipient dashboard',
    eyebrow: 'Recipient portal',
    dashboardDescription: 'Your recipient-ledger position based only on funds disbursed records and repayments recorded from you.',
    recordsDescription:
      'Amounts disbursed to you, recorded by the LendBridge team. Each posted record shows the total repayable, what you have paid so far and the current outstanding balance.',
    scheduleDescription:
      'Every installment across your funds disbursed records. Statuses are derived by the server from due dates and recorded payments — payments are always allocated oldest-first.',
    paymentsDescription:
      'Repayments recorded by the LendBridge team as received from you, allocated oldest-first across open installments of your funds disbursed records. Reversed payments remain visible for transparency but are excluded from balances.',
    statementDescription:
      'Your consolidated recipient account statement for any period — opening and closing outstanding, payments made, open installments and posted records. Preview it on screen or download a server-generated CSV or PDF.',
    paymentRecordIdParam: 'fundsDisbursedId',
  };
}
