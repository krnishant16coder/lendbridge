import { beforeEach, describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { ProfilePage } from '@/pages/ProfilePage';
import { ToastProvider } from '@/components/toast';
import { useAuth } from '@/auth/AuthContext';
import type { Role, UserResponse } from '@/types/api';

vi.mock('@/auth/AuthContext', () => ({ useAuth: vi.fn() }));

const mockedUseAuth = vi.mocked(useAuth);

beforeEach(() => {
  const user: UserResponse = {
    id: 1,
    fullName: 'Test Admin',
    email: 'admin@example.com',
    role: 'ADMIN',
    status: 'ACTIVE',
    kycStatus: 'NOT_SUBMITTED',
    createdAt: '2026-01-01T00:00:00',
    lastLoginAt: '2026-01-02T09:15:00',
  };
  mockedUseAuth.mockReturnValue({
    user,
    loading: false,
    login: vi.fn(),
    logout: vi.fn(),
    setUser: vi.fn(),
    reloadUser: vi.fn(),
  });
});

function renderProfile(role: Role, kycStatus: UserResponse['kycStatus']) {
  mockedUseAuth.mockReturnValue({
    ...mockedUseAuth(),
    user: {
      ...(mockedUseAuth().user as UserResponse),
      role,
      kycStatus,
    },
  });
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={queryClient}>
      <ToastProvider>
        <ProfilePage />
      </ToastProvider>
    </QueryClientProvider>,
  );
}

describe('ProfilePage KYC details', () => {
  it('shows administrators that KYC is not applicable instead of a not-submitted status', () => {
    renderProfile('ADMIN', 'NOT_SUBMITTED');

    expect(screen.getByText('Not applicable for administrators')).toBeInTheDocument();
    expect(screen.queryByText('KYC status')).not.toBeInTheDocument();
    expect(screen.queryByText(/not submitted/i)).not.toBeInTheDocument();
  });

  it('keeps the KYC status visible for funds providers', () => {
    renderProfile('FUNDS_PROVIDER', 'PENDING');

    expect(screen.getByText('KYC status')).toBeInTheDocument();
    expect(screen.getByText('Pending')).toBeInTheDocument();
  });
});
