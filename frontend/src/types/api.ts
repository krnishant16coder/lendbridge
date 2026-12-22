// TypeScript mirrors of the LendBridge backend DTOs (/api/v1). Amounts arrive as JSON numbers.

export type Role = 'ADMIN' | 'FUNDS_PROVIDER' | 'FUNDS_RECIPIENT';
export type UserStatus = 'ACTIVE' | 'INACTIVE';
export type KycStatus = 'NOT_SUBMITTED' | 'PENDING' | 'APPROVED' | 'REJECTED';
export type KycIdType = 'AADHAAR' | 'PAN' | 'PASSPORT' | 'DRIVING_LICENSE' | 'VOTER_ID';
export type InvitationStatus = 'PENDING' | 'ACCEPTED' | 'EXPIRED' | 'REVOKED';
export type LedgerStatus = 'DRAFT' | 'ACTIVE' | 'COMPLETED' | 'CANCELLED';
export type SchedulePaymentStatus = 'UPCOMING' | 'DUE' | 'PARTIALLY_PAID' | 'PAID' | 'OVERDUE';
export type PaymentStatus = 'POSTED' | 'REVERSED';
export type PaymentMethod = 'BANK_TRANSFER' | 'UPI' | 'CHEQUE' | 'CASH' | 'OTHER';
export type PaymentType = 'PROVIDER' | 'RECIPIENT';
export type CalculationMethod = 'REDUCING_BALANCE';
export type LedgerKind = 'PROVIDER' | 'RECIPIENT';
export type NotificationType =
  | 'INVITATION_SENT'
  | 'INVITATION_ACCEPTED'
  | 'WELCOME'
  | 'KYC_SUBMITTED'
  | 'KYC_APPROVED'
  | 'KYC_REJECTED'
  | 'FINANCIAL_RECORD_ACTIVATED'
  | 'UPCOMING_DUE'
  | 'PAYMENT_RECORDED'
  | 'PAYMENT_REVERSED';

export type Money = number | string;

export interface PageResponse<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface ApiErrorBody {
  timestamp: string;
  status: number;
  errorCode: string;
  message: string;
  fieldErrors?: { field: string; message: string }[];
  requestId?: string;
  path?: string;
}

export interface MessageResponse {
  message: string;
}

// ------------------------------------------------------------------ auth & users

export interface UserResponse {
  id: number;
  fullName: string;
  email: string;
  phone?: string | null;
  role: Role;
  status: UserStatus;
  kycStatus: KycStatus;
  lastLoginAt?: string | null;
  createdAt: string;
}

export interface AuthResponse {
  user: UserResponse;
  tokenType: string;
  accessToken?: string;
  refreshToken?: string;
  expiresIn?: number;
  csrfToken?: string;
}

export interface LoginRequest {
  email: string;
  password: string;
}

// ------------------------------------------------------------------ invitations

export interface InvitationResponse {
  id: number;
  name: string;
  email: string;
  role: Role;
  status: InvitationStatus;
  expiresAt: string;
  acceptedAt?: string | null;
  revokedAt?: string | null;
  createdAt: string;
  invitedByName?: string | null;
  inviteUrl?: string | null;
}

export interface InvitationPreviewResponse {
  name: string;
  email: string;
  role: Role;
  expiresAt: string;
  status: InvitationStatus;
}

export interface CreateInvitationRequest {
  name: string;
  email: string;
  role: Role;
}

// ------------------------------------------------------------------ KYC

export interface KycDocumentResponse {
  id: number;
  originalFileName: string;
  contentType: string;
  fileSize: number;
  documentType?: string | null;
  uploadedAt: string;
}

export interface KycReviewResponse {
  id: number;
  action: string;
  actorUserId: number;
  actorName?: string | null;
  reason?: string | null;
  createdAt: string;
}

export interface KycResponse {
  id?: number | null;
  userId: number;
  userName?: string | null;
  userEmail?: string | null;
  fullName?: string | null;
  dateOfBirth?: string | null;
  phone?: string | null;
  address?: string | null;
  idDocumentType?: KycIdType | null;
  idDocumentNumber?: string | null;
  status: KycStatus;
  rejectionReason?: string | null;
  submittedAt?: string | null;
  reviewedByName?: string | null;
  reviewedAt?: string | null;
  documentCount: number;
  documents: KycDocumentResponse[];
  history: KycReviewResponse[];
}

// ------------------------------------------------------------------ financial records

export interface InstallmentResponse {
  installmentNumber: number;
  dueDate: string;
  openingPrincipal: Money;
  scheduledAmount: Money;
  principalComponent: Money;
  accruedAmountComponent: Money;
  closingPrincipal: Money;
  paidAmount: Money;
  remainingAmount: Money;
  paymentStatus: SchedulePaymentStatus;
}

export interface FundsReceivedResponse {
  id: number;
  reference: string;
  providerUserId: number;
  providerName?: string | null;
  providerEmail?: string | null;
  amountProvided: Money;
  dateReceived: string;
  annualRate: Money;
  tenureMonths: number;
  firstDueDate: string;
  calculationMethod: CalculationMethod;
  status: LedgerStatus;
  remarks?: string | null;
  scheduleVersion: number;
  createdByName?: string | null;
  createdAt: string;
  postedAt?: string | null;
  cancelledAt?: string | null;
  totalScheduledAmount: Money;
  totalPaidAmount: Money;
  outstandingAmount: Money;
  schedule: InstallmentResponse[];
}

export interface FundsDisbursedResponse {
  id: number;
  reference: string;
  recipientUserId: number;
  recipientName?: string | null;
  recipientEmail?: string | null;
  amountDisbursed: Money;
  disbursementDate: string;
  annualRate: Money;
  tenureMonths: number;
  firstDueDate: string;
  calculationMethod: CalculationMethod;
  status: LedgerStatus;
  remarks?: string | null;
  scheduleVersion: number;
  createdByName?: string | null;
  createdAt: string;
  postedAt?: string | null;
  cancelledAt?: string | null;
  totalScheduledAmount: Money;
  totalPaidAmount: Money;
  outstandingAmount: Money;
  schedule: InstallmentResponse[];
}

export interface AllocationResponse {
  scheduleId: number;
  installmentNumber: number;
  amountAllocated: Money;
  reversed: boolean;
}

export interface ProviderPaymentResponse {
  id: number;
  systemReference: string;
  providerUserId: number;
  providerName?: string | null;
  fundsReceivedId: number;
  fundsReceivedReference: string;
  paymentDate: string;
  amount: Money;
  reference?: string | null;
  method: PaymentMethod;
  remarks?: string | null;
  status: PaymentStatus;
  createdByName?: string | null;
  createdAt: string;
  reversedByName?: string | null;
  reversedAt?: string | null;
  reversalReason?: string | null;
  allocations: AllocationResponse[];
}

export interface RecipientPaymentResponse {
  id: number;
  systemReference: string;
  recipientUserId: number;
  recipientName?: string | null;
  fundsDisbursedId: number;
  fundsDisbursedReference: string;
  paymentDate: string;
  amount: Money;
  reference?: string | null;
  method: PaymentMethod;
  remarks?: string | null;
  status: PaymentStatus;
  createdByName?: string | null;
  createdAt: string;
  reversedByName?: string | null;
  reversedAt?: string | null;
  reversalReason?: string | null;
  allocations: AllocationResponse[];
}

export interface ScheduleItemResponse {
  ledger: LedgerKind;
  scheduleId: number;
  recordId: number;
  recordReference: string;
  accountUserId: number;
  accountName: string;
  accountEmail: string;
  recordStatus: string;
  scheduleVersion: number;
  installmentNumber: number;
  dueDate: string;
  openingPrincipal: Money;
  scheduledAmount: Money;
  principalComponent: Money;
  accruedAmountComponent: Money;
  closingPrincipal: Money;
  paidAmount: Money;
  remainingAmount: Money;
  paymentStatus: SchedulePaymentStatus;
  daysOverdue: number;
}

// ------------------------------------------------------------------ dashboards

export interface UpcomingDue {
  ledger: LedgerKind;
  scheduleId: number;
  recordId: number;
  recordReference: string;
  accountUserId: number;
  accountName: string;
  installmentNumber: number;
  dueDate: string;
  scheduledAmount: Money;
  paidAmount: Money;
  remainingAmount: Money;
  paymentStatus: SchedulePaymentStatus;
  daysOverdue: number;
}

export interface MonthlyPoint {
  month: string;
  amount: Money;
}

export interface AdminMonthlyPoint {
  month: string;
  fundsReceived: Money;
  fundsDisbursed: Money;
  providerPayments: Money;
  recipientPayments: Money;
}

export interface RecentPayment {
  ledger: LedgerKind;
  paymentId: number;
  systemReference: string;
  recordId: number;
  recordReference: string;
  accountUserId: number;
  accountName: string;
  paymentDate: string;
  amount: Money;
  method: PaymentMethod;
  status: PaymentStatus;
  reference?: string | null;
  createdAt: string;
}

export interface ActivityItem {
  id: number;
  actorEmail?: string | null;
  action: string;
  entityType?: string | null;
  entityId?: number | null;
  summary?: string | null;
  createdAt: string;
}

export interface UserStats {
  totalUsers: number;
  activeUsers: number;
  admins: number;
  providers: number;
  recipients: number;
  pendingKyc: number;
}

export interface LedgerStats {
  totalPrincipalPosted: Money;
  activeRecords: number;
  completedRecords: number;
  totalPaid: Money;
  totalOutstanding: Money;
  principalOutstanding: Money;
  accruedOutstanding: Money;
  overdueAmount: Money;
  overdueCount: number;
  dueSoonAmount: Money;
  dueSoonCount: number;
  nextDueDate?: string | null;
  nextDueAmount: Money;
}

export interface AdminDashboardResponse {
  asOf: string;
  organizationName: string;
  currencyCode: string;
  currencySymbol: string;
  dueSoonDays: number;
  dueReminderDays: number;
  users: UserStats;
  providerLedger: LedgerStats;
  recipientLedger: LedgerStats;
  monthlyFlows: AdminMonthlyPoint[];
  upcomingDues: UpcomingDue[];
  overdueInstallments: UpcomingDue[];
  recentPayments: RecentPayment[];
  recentActivity: ActivityItem[];
}

export interface PortalDashboardResponse {
  asOf: string;
  ledger: LedgerKind;
  currencyCode: string;
  currencySymbol: string;
  dueSoonDays: number;
  dueReminderDays: number;
  activeRecords: number;
  completedRecords: number;
  totalRecords: number;
  totalPrincipalPosted: Money;
  totalPaid: Money;
  totalOutstanding: Money;
  principalOutstanding: Money;
  accruedOutstanding: Money;
  overdueAmount: Money;
  overdueCount: number;
  dueSoonAmount: Money;
  dueSoonCount: number;
  nextDueDate?: string | null;
  nextDueAmount: Money;
  paidLast30Days: Money;
  monthlyPaid: MonthlyPoint[];
  upcomingDues: UpcomingDue[];
  recentPayments: RecentPayment[];
}

export interface PortalRecord {
  id: number;
  reference: string;
  ledger: LedgerKind;
  principalAmount: Money;
  startDate: string;
  annualRate: Money;
  tenureMonths: number;
  firstDueDate: string;
  calculationMethod: string;
  status: string;
  remarks?: string | null;
  postedAt?: string | null;
  totalScheduledAmount: Money;
  totalPaidAmount: Money;
  outstandingAmount: Money;
  overdueAmount: Money;
  nextDueDate?: string | null;
  installments: number;
  paidInstallments: number;
  remainingInstallments: number;
}

export interface PublicSettings {
  organizationName: string;
  currencyCode: string;
  currencySymbol: string;
  dueSoonDays: number;
  dueReminderDays: number;
  supportEmail: string;
  statementFooter: string;
}

// ------------------------------------------------------------------ reports & statements

export type ReportColumnType = 'TEXT' | 'MONEY' | 'RATE' | 'INTEGER' | 'DATE' | 'DATETIME';

export interface ReportColumn {
  key: string;
  label: string;
  type: ReportColumnType;
}

export interface ReportSummaryItem {
  label: string;
  value: string;
}

export interface ReportResponse {
  reportType: string;
  title: string;
  subtitle?: string | null;
  organizationName: string;
  currencyCode: string;
  currencySymbol: string;
  generatedAt: string;
  from?: string | null;
  to?: string | null;
  filters: Record<string, unknown>;
  summary: ReportSummaryItem[];
  columns: ReportColumn[];
  rows: Record<string, unknown>[];
}

export interface StatementAccount {
  id: number;
  fullName: string;
  email: string;
  phone?: string | null;
  kycStatus: KycStatus;
  memberSince: string;
}

export interface StatementSummary {
  openingOutstanding: Money;
  principalPostedInception: Money;
  principalPostedInPeriod: Money;
  paymentsInPeriod: Money;
  paymentsInPeriodCount: number;
  closingOutstanding: Money;
  overdueAmount: Money;
  overdueCount: number;
  dueSoonAmount: Money;
  dueSoonCount: number;
  nextDueDate?: string | null;
  nextDueAmount: Money;
  activeRecords: number;
  completedRecords: number;
  statementFooter?: string | null;
}

export interface StatementPayment {
  paymentId: number;
  systemReference: string;
  recordId: number;
  recordReference: string;
  paymentDate: string;
  amount: Money;
  method: PaymentMethod;
  status: PaymentStatus;
  reference?: string | null;
  remarks?: string | null;
  createdAt: string;
  reversedAt?: string | null;
  reversalReason?: string | null;
}

export interface StatementInstallment {
  scheduleId: number;
  recordId: number;
  recordReference: string;
  installmentNumber: number;
  dueDate: string;
  scheduledAmount: Money;
  remainingAmount: Money;
  paidAmount: Money;
  paymentStatus: SchedulePaymentStatus;
  daysOverdue: number;
}

export interface StatementResponse {
  ledger: LedgerKind;
  title: string;
  organizationName: string;
  currencyCode: string;
  currencySymbol: string;
  generatedAt: string;
  from: string;
  to: string;
  account: StatementAccount;
  summary: StatementSummary;
  records: PortalRecord[];
  payments: StatementPayment[];
  openInstallments: StatementInstallment[];
}

// ------------------------------------------------------------------ audit, notifications, settings

export interface AuditLogResponse {
  id: number;
  actorUserId?: number | null;
  actorEmail?: string | null;
  action: string;
  entityType?: string | null;
  entityId?: number | null;
  summary?: string | null;
  metadata?: unknown;
  ipAddress?: string | null;
  requestId?: string | null;
  createdAt: string;
}

export interface NotificationResponse {
  id: number;
  type: NotificationType;
  title: string;
  message: string;
  entityType?: string | null;
  entityId?: number | null;
  read: boolean;
  readAt?: string | null;
  createdAt: string;
}

export interface SettingItem {
  key: string;
  value: string;
  description?: string | null;
  updatedBy?: number | null;
  updatedAt?: string | null;
}
