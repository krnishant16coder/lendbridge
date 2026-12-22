import type {
  CalculationMethod,
  InvitationStatus,
  KycIdType,
  KycStatus,
  LedgerStatus,
  NotificationType,
  PaymentMethod,
  PaymentStatus,
  Role,
  SchedulePaymentStatus,
  UserStatus,
} from '@/types/api';

export type Tone = 'success' | 'warning' | 'danger' | 'info' | 'neutral' | 'purple';

export const ROLE_LABEL: Record<Role, string> = {
  ADMIN: 'Administrator',
  FUNDS_PROVIDER: 'Funds Provider',
  FUNDS_RECIPIENT: 'Funds Recipient',
};

export const ROLE_SHORT_LABEL: Record<Role, string> = {
  ADMIN: 'Admin',
  FUNDS_PROVIDER: 'Provider',
  FUNDS_RECIPIENT: 'Recipient',
};

export const ROLE_HOME: Record<Role, string> = {
  ADMIN: '/admin',
  FUNDS_PROVIDER: '/provider',
  FUNDS_RECIPIENT: '/recipient',
};

export const ROLE_OPTIONS: { value: Role; label: string }[] = [
  { value: 'ADMIN', label: 'Administrator' },
  { value: 'FUNDS_PROVIDER', label: 'Funds Provider' },
  { value: 'FUNDS_RECIPIENT', label: 'Funds Recipient' },
];

export const USER_STATUS_OPTIONS: { value: UserStatus; label: string }[] = [
  { value: 'ACTIVE', label: 'Active' },
  { value: 'INACTIVE', label: 'Inactive' },
];

export const KYC_STATUS_OPTIONS: { value: KycStatus; label: string }[] = [
  { value: 'NOT_SUBMITTED', label: 'Not submitted' },
  { value: 'PENDING', label: 'Pending review' },
  { value: 'APPROVED', label: 'Approved' },
  { value: 'REJECTED', label: 'Rejected' },
];

export const KYC_ID_TYPES: { value: KycIdType; label: string }[] = [
  { value: 'AADHAAR', label: 'Aadhaar' },
  { value: 'PAN', label: 'PAN' },
  { value: 'PASSPORT', label: 'Passport' },
  { value: 'DRIVING_LICENSE', label: 'Driving License' },
  { value: 'VOTER_ID', label: 'Voter ID' },
];

export const LEDGER_STATUS_OPTIONS: { value: LedgerStatus; label: string }[] = [
  { value: 'DRAFT', label: 'Draft' },
  { value: 'ACTIVE', label: 'Active' },
  { value: 'COMPLETED', label: 'Completed' },
  { value: 'CANCELLED', label: 'Cancelled' },
];

export const SCHEDULE_STATUS_OPTIONS: { value: SchedulePaymentStatus; label: string }[] = [
  { value: 'UPCOMING', label: 'Upcoming' },
  { value: 'DUE', label: 'Due' },
  { value: 'PARTIALLY_PAID', label: 'Partially Paid' },
  { value: 'PAID', label: 'Paid' },
  { value: 'OVERDUE', label: 'Overdue' },
];

export const PAYMENT_STATUS_OPTIONS: { value: PaymentStatus; label: string }[] = [
  { value: 'POSTED', label: 'Posted' },
  { value: 'REVERSED', label: 'Reversed' },
];

export const PAYMENT_METHOD_OPTIONS: { value: PaymentMethod; label: string }[] = [
  { value: 'BANK_TRANSFER', label: 'Bank Transfer' },
  { value: 'UPI', label: 'UPI' },
  { value: 'CHEQUE', label: 'Cheque' },
  { value: 'CASH', label: 'Cash' },
  { value: 'OTHER', label: 'Other' },
];

export const CALCULATION_METHOD_LABEL: Record<CalculationMethod, string> = {
  REDUCING_BALANCE: 'Reducing Balance (EMI)',
};

export const INVITATION_STATUS_OPTIONS: { value: InvitationStatus; label: string }[] = [
  { value: 'PENDING', label: 'Pending' },
  { value: 'ACCEPTED', label: 'Accepted' },
  { value: 'EXPIRED', label: 'Expired' },
  { value: 'REVOKED', label: 'Revoked' },
];

export const NOTIFICATION_TYPE_LABEL: Record<NotificationType, string> = {
  INVITATION_SENT: 'Invitation sent',
  INVITATION_ACCEPTED: 'Invitation accepted',
  WELCOME: 'Welcome',
  KYC_SUBMITTED: 'KYC submitted',
  KYC_APPROVED: 'KYC approved',
  KYC_REJECTED: 'KYC rejected',
  FINANCIAL_RECORD_ACTIVATED: 'Record activated',
  UPCOMING_DUE: 'Upcoming due',
  PAYMENT_RECORDED: 'Payment recorded',
  PAYMENT_REVERSED: 'Payment reversed',
};

export const AUDIT_ACTION_OPTIONS = [
  'INVITATION_CREATED',
  'INVITATION_REVOKED',
  'INVITATION_ACCEPTED',
  'USER_ACTIVATED',
  'USER_DEACTIVATED',
  'USER_PROFILE_UPDATED',
  'PASSWORD_RESET_REQUESTED',
  'PASSWORD_RESET_COMPLETED',
  'KYC_SUBMITTED',
  'KYC_APPROVED',
  'KYC_REJECTED',
  'KYC_DOCUMENT_ACCESSED',
  'FUNDS_RECEIVED_CREATED',
  'FUNDS_RECEIVED_POSTED',
  'FUNDS_RECEIVED_CANCELLED',
  'FUNDS_DISBURSED_CREATED',
  'FUNDS_DISBURSED_POSTED',
  'FUNDS_DISBURSED_CANCELLED',
  'PROVIDER_PAYMENT_RECORDED',
  'RECIPIENT_PAYMENT_RECORDED',
  'PAYMENT_REVERSED',
  'SETTINGS_UPDATED',
] as const;

export function statusTone(status?: string | null): Tone {
  switch (status) {
    case 'ACTIVE':
    case 'COMPLETED':
    case 'PAID':
    case 'POSTED':
    case 'APPROVED':
    case 'ACCEPTED':
      return 'success';
    case 'DUE':
    case 'PARTIALLY_PAID':
      return 'warning';
    case 'OVERDUE':
    case 'REJECTED':
    case 'CANCELLED':
    case 'REVERSED':
    case 'EXPIRED':
    case 'INACTIVE':
    case 'REVOKED':
      return 'danger';
    case 'PENDING':
    case 'UPCOMING':
      return 'info';
    case 'DRAFT':
    case 'NOT_SUBMITTED':
    default:
      return 'neutral';
  }
}

export const PASSWORD_RULES = [
  'At least 10 characters (maximum 100)',
  'At least one uppercase and one lowercase letter',
  'At least one digit and one special character',
  'No spaces or whitespace characters',
];

export function passwordSatisfiesPolicy(password: string): boolean {
  if (password.length < 10 || password.length > 100) return false;
  if (/\s/.test(password)) return false;
  return /[A-Z]/.test(password) && /[a-z]/.test(password) && /[0-9]/.test(password) && /[^A-Za-z0-9]/.test(password);
}

export const EMAIL_REGEX = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
export const PHONE_REGEX = /^[0-9+()\- ]{7,20}$/;
