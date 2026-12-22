import { Route, Routes } from 'react-router-dom';
import { ProtectedRoute, PublicOnlyRoute, RoleHomeRedirect } from '@/auth/ProtectedRoute';
import { AppLayout } from '@/components/layout/AppLayout';
import { LoginPage } from '@/pages/auth/LoginPage';
import { ForgotPasswordPage } from '@/pages/auth/ForgotPasswordPage';
import { ResetPasswordPage } from '@/pages/auth/ResetPasswordPage';
import { AcceptInvitationPage } from '@/pages/auth/AcceptInvitationPage';
import { ForbiddenPage } from '@/pages/ForbiddenPage';
import { NotFoundPage } from '@/pages/NotFoundPage';
import { NotificationsPage } from '@/pages/NotificationsPage';
import { ProfilePage } from '@/pages/ProfilePage';
import { KycPage } from '@/pages/KycPage';
import { AdminDashboardPage } from '@/pages/admin/AdminDashboardPage';
import { AdminUsersPage } from '@/pages/admin/AdminUsersPage';
import { AdminInvitationsPage } from '@/pages/admin/AdminInvitationsPage';
import { AdminKycPage } from '@/pages/admin/AdminKycPage';
import { AdminFundsRecordsPage } from '@/pages/admin/AdminFundsRecordsPage';
import { AdminPaymentsPage } from '@/pages/admin/AdminPaymentsPage';
import { AdminSchedulesPage } from '@/pages/admin/AdminSchedulesPage';
import { AdminReportsPage } from '@/pages/admin/AdminReportsPage';
import { AdminAuditPage } from '@/pages/admin/AdminAuditPage';
import { AdminSettingsPage } from '@/pages/admin/AdminSettingsPage';
import { PortalDashboardPage } from '@/pages/portal/PortalDashboardPage';
import { PortalRecordsPage } from '@/pages/portal/PortalRecordsPage';
import { PortalRecordDetailPage } from '@/pages/portal/PortalRecordDetailPage';
import { PortalSchedulePage } from '@/pages/portal/PortalSchedulePage';
import { PortalPaymentsPage } from '@/pages/portal/PortalPaymentsPage';
import { PortalStatementPage } from '@/pages/portal/PortalStatementPage';

export default function App() {
  return (
    <Routes>
      <Route path="/" element={<RoleHomeRedirect />} />

      {/* Public authentication flows (invitation-only registration; no public sign-up). */}
      <Route
        path="/login"
        element={
          <PublicOnlyRoute>
            <LoginPage />
          </PublicOnlyRoute>
        }
      />
      <Route path="/forgot-password" element={<ForgotPasswordPage />} />
      <Route path="/reset-password" element={<ResetPasswordPage />} />
      <Route path="/accept-invitation" element={<AcceptInvitationPage />} />

      {/* Administration workspace */}
      <Route
        element={
          <ProtectedRoute roles={['ADMIN']}>
            <AppLayout />
          </ProtectedRoute>
        }
      >
        <Route path="/admin" element={<AdminDashboardPage />} />
        <Route path="/admin/users" element={<AdminUsersPage />} />
        <Route path="/admin/invitations" element={<AdminInvitationsPage />} />
        <Route path="/admin/kyc" element={<AdminKycPage />} />
        <Route path="/admin/funds-received" element={<AdminFundsRecordsPage kind="received" />} />
        <Route path="/admin/provider-payments" element={<AdminPaymentsPage ledger="PROVIDER" />} />
        <Route path="/admin/funds-disbursed" element={<AdminFundsRecordsPage kind="disbursed" />} />
        <Route path="/admin/recipient-payments" element={<AdminPaymentsPage ledger="RECIPIENT" />} />
        <Route path="/admin/schedules" element={<AdminSchedulesPage />} />
        <Route path="/admin/reports" element={<AdminReportsPage />} />
        <Route path="/admin/audit" element={<AdminAuditPage />} />
        <Route path="/admin/settings" element={<AdminSettingsPage />} />
      </Route>

      {/* Funds Provider workspace */}
      <Route
        element={
          <ProtectedRoute roles={['FUNDS_PROVIDER']}>
            <AppLayout />
          </ProtectedRoute>
        }
      >
        <Route path="/provider" element={<PortalDashboardPage ledger="PROVIDER" />} />
        <Route path="/provider/funds" element={<PortalRecordsPage ledger="PROVIDER" />} />
        <Route path="/provider/funds/:id" element={<PortalRecordDetailPage ledger="PROVIDER" />} />
        <Route path="/provider/schedule" element={<PortalSchedulePage ledger="PROVIDER" />} />
        <Route path="/provider/payments" element={<PortalPaymentsPage ledger="PROVIDER" />} />
        <Route path="/provider/statement" element={<PortalStatementPage ledger="PROVIDER" />} />
      </Route>

      {/* Funds Recipient workspace */}
      <Route
        element={
          <ProtectedRoute roles={['FUNDS_RECIPIENT']}>
            <AppLayout />
          </ProtectedRoute>
        }
      >
        <Route path="/recipient" element={<PortalDashboardPage ledger="RECIPIENT" />} />
        <Route path="/recipient/disbursements" element={<PortalRecordsPage ledger="RECIPIENT" />} />
        <Route path="/recipient/disbursements/:id" element={<PortalRecordDetailPage ledger="RECIPIENT" />} />
        <Route path="/recipient/schedule" element={<PortalSchedulePage ledger="RECIPIENT" />} />
        <Route path="/recipient/payments" element={<PortalPaymentsPage ledger="RECIPIENT" />} />
        <Route path="/recipient/statement" element={<PortalStatementPage ledger="RECIPIENT" />} />
      </Route>

      {/* Shared account routes */}
      <Route
        element={
          <ProtectedRoute roles={['ADMIN', 'FUNDS_PROVIDER', 'FUNDS_RECIPIENT']}>
            <AppLayout />
          </ProtectedRoute>
        }
      >
        <Route path="/notifications" element={<NotificationsPage />} />
        <Route path="/profile" element={<ProfilePage />} />
      </Route>
      <Route
        element={
          <ProtectedRoute roles={['FUNDS_PROVIDER', 'FUNDS_RECIPIENT']}>
            <AppLayout />
          </ProtectedRoute>
        }
      >
        <Route path="/kyc" element={<KycPage />} />
      </Route>

      <Route
        path="/forbidden"
        element={
          <ProtectedRoute>
            <ForbiddenPage />
          </ProtectedRoute>
        }
      />
      <Route path="*" element={<NotFoundPage />} />
    </Routes>
  );
}
