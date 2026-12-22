import { describe, expect, it } from 'vitest';
import { render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import {
  AmortizationTable,
  DueList,
  LedgerPill,
  MoneyText,
  PaymentAllocationsCell,
  ScheduleItemsTable,
  calculationLabel,
  paymentMethodLabel,
} from '@/components/domain';
import type { InstallmentResponse, ScheduleItemResponse, UpcomingDue } from '@/types/api';

const installments: InstallmentResponse[] = [
  {
    installmentNumber: 1,
    dueDate: '2026-01-05',
    openingPrincipal: '100000.00',
    scheduledAmount: '8884.88',
    principalComponent: '7884.88',
    accruedAmountComponent: '1000.00',
    closingPrincipal: '92115.12',
    paidAmount: '8884.88',
    remainingAmount: '0.00',
    paymentStatus: 'PAID',
  },
  {
    installmentNumber: 2,
    dueDate: '2026-02-05',
    openingPrincipal: '92115.12',
    scheduledAmount: '8884.88',
    principalComponent: '7963.73',
    accruedAmountComponent: '921.15',
    closingPrincipal: '84151.39',
    paidAmount: '2000.00',
    remainingAmount: '6884.88',
    paymentStatus: 'PARTIALLY_PAID',
  },
];

const scheduleItem: ScheduleItemResponse = {
  ledger: 'PROVIDER',
  scheduleId: 42,
  recordId: 7,
  recordReference: 'FR-000007',
  accountUserId: 9,
  accountName: 'Asha Provider',
  accountEmail: 'asha@example.com',
  recordStatus: 'ACTIVE',
  scheduleVersion: 1,
  installmentNumber: 2,
  dueDate: '2026-02-05',
  openingPrincipal: '92115.12',
  scheduledAmount: '8884.88',
  principalComponent: '7963.73',
  accruedAmountComponent: '921.15',
  closingPrincipal: '84151.39',
  paidAmount: '0.00',
  remainingAmount: '8884.88',
  paymentStatus: 'OVERDUE',
  daysOverdue: 3,
};

const upcomingDue: UpcomingDue = {
  ledger: 'RECIPIENT',
  scheduleId: 11,
  recordId: 3,
  recordReference: 'FD-000003',
  accountUserId: 5,
  accountName: 'Ravi Recipient',
  installmentNumber: 1,
  dueDate: '2026-03-10',
  scheduledAmount: '5000.00',
  paidAmount: '1000.00',
  remainingAmount: '4000.00',
  paymentStatus: 'OVERDUE',
  daysOverdue: 4,
};

describe('formatting helpers in domain components', () => {
  it('maps payment methods and calculation methods to labels', () => {
    expect(paymentMethodLabel('BANK_TRANSFER')).toBe('Bank Transfer');
    expect(paymentMethodLabel('UPI')).toBe('UPI');
    expect(paymentMethodLabel('SOMETHING_NEW')).toBe('Something New');
    expect(paymentMethodLabel(null)).toBe('—');
    expect(calculationLabel('REDUCING_BALANCE')).toBe('Reducing Balance (EMI)');
    expect(calculationLabel(null)).toBe('—');
  });

  it('renders missing money as an em dash and zero amounts in a muted tone', () => {
    const { container, rerender } = render(<MoneyText value={null} />);
    expect(screen.getByText('—')).toBeInTheDocument();
    rerender(<MoneyText value="0.00" symbol="₹" />);
    expect(screen.getByText('₹ 0.00')).toBeInTheDocument();
    expect(container.querySelector('span')?.className).toContain('text-slate-400');
  });

  it('renders ledger pills', () => {
    const { rerender } = render(<LedgerPill ledger="PROVIDER" />);
    expect(screen.getByText('Provider ledger')).toBeInTheDocument();
    rerender(<LedgerPill ledger="RECIPIENT" />);
    expect(screen.getByText('Recipient ledger')).toBeInTheDocument();
  });
});

describe('AmortizationTable', () => {
  it('renders every installment with formatted amounts, statuses and totals', () => {
    render(<AmortizationTable installments={installments} currencySymbol="₹" />);

    expect(screen.getByText('05 Jan 2026')).toBeInTheDocument();
    expect(screen.getByText('05 Feb 2026')).toBeInTheDocument();
    expect(screen.getAllByText('Paid').length).toBeGreaterThanOrEqual(1);
    expect(screen.getByText('Partially Paid')).toBeInTheDocument();
    expect(screen.getAllByText('₹ 8,884.88').length).toBeGreaterThanOrEqual(2);
    expect(screen.getByText('Totals')).toBeInTheDocument();
    // Total scheduled = 8884.88 * 2
    expect(screen.getByText('₹ 17,769.76')).toBeInTheDocument();
    // Total paid = 8884.88 + 2000.00
    expect(screen.getByText('₹ 10,884.88')).toBeInTheDocument();
    // Total remaining = 6884.88
    expect(screen.getAllByText('₹ 6,884.88').length).toBeGreaterThanOrEqual(2);
  });

  it('shows loading and empty states', () => {
    const { rerender } = render(<AmortizationTable installments={[]} currencySymbol="₹" loading />);
    expect(screen.getByText('Loading schedule…')).toBeInTheDocument();
    rerender(<AmortizationTable installments={[]} currencySymbol="₹" />);
    expect(screen.getByText('No schedule installments.')).toBeInTheDocument();
  });
});

describe('ScheduleItemsTable', () => {
  it('renders schedule rows with ledger, account, link and overdue days', () => {
    render(
      <MemoryRouter>
        <ScheduleItemsTable
          items={[scheduleItem]}
          currencySymbol="₹"
          showLedger
          recordHref={(item) => `/admin/schedules/${item.recordId}`}
        />
      </MemoryRouter>,
    );
    expect(screen.getByText('Provider ledger')).toBeInTheDocument();
    const link = screen.getByRole('link', { name: 'FR-000007' });
    expect(link).toHaveAttribute('href', '/admin/schedules/7');
    expect(screen.getByText('Asha Provider')).toBeInTheDocument();
    expect(screen.getByText('asha@example.com')).toBeInTheDocument();
    expect(screen.getByText('v1 · Active')).toBeInTheDocument();
    expect(screen.getByText('Overdue')).toBeInTheDocument();
    expect(screen.getByText('3')).toBeInTheDocument();
  });

  it('renders loading and empty messages', () => {
    const { rerender } = render(<ScheduleItemsTable items={[]} loading currencySymbol="₹" />);
    expect(screen.getByText('Loading schedule…')).toBeInTheDocument();
    rerender(<ScheduleItemsTable items={[]} currencySymbol="₹" emptyMessage="Nothing here" />);
    expect(screen.getByText('Nothing here')).toBeInTheDocument();
  });
});

describe('DueList', () => {
  it('renders upcoming and overdue rows across ledgers', () => {
    render(<DueList items={[upcomingDue]} currencySymbol="₹" showLedger />);
    expect(screen.getByText('FD-000003')).toBeInTheDocument();
    expect(screen.getByText('Ravi Recipient')).toBeInTheDocument();
    expect(screen.getByText('#1')).toBeInTheDocument();
    expect(screen.getByText('₹ 4,000.00')).toBeInTheDocument();
    // One "Overdue" column header and one status badge.
    expect(screen.getAllByText('Overdue')).toHaveLength(2);
    expect(screen.getByText('4 d')).toBeInTheDocument();
    expect(screen.getByText('Recipient ledger')).toBeInTheDocument();
  });

  it('renders the empty state', () => {
    render(<DueList items={[]} currencySymbol="₹" />);
    expect(screen.getByText('Nothing due in this window.')).toBeInTheDocument();
  });
});

describe('PaymentAllocationsCell', () => {
  it('renders one chip per allocation and marks reversed allocations', () => {
    const { container } = render(
      <PaymentAllocationsCell
        currencySymbol="₹"
        allocations={[
          { scheduleId: 1, installmentNumber: 1, amountAllocated: '6000.00', reversed: false },
          { scheduleId: 2, installmentNumber: 2, amountAllocated: '2000.00', reversed: true },
        ]}
      />,
    );
    const applied = screen.getByText('#1: ₹ 6,000');
    expect(applied).toHaveAttribute('title', 'Instalment #1: ₹ 6,000.00');
    const reversed = screen.getByText('#2: ₹ 2,000');
    expect(reversed.className).toContain('line-through');
    expect(container.querySelectorAll('span[title]')).toHaveLength(2);
  });

  it('renders an em dash when there are no allocations', () => {
    render(<PaymentAllocationsCell currencySymbol="₹" allocations={[]} />);
    expect(screen.getByText('—')).toBeInTheDocument();
  });
});
