import type { ReactNode } from 'react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';
import { ProtectedRoute, PublicOnlyRoute, RoleHomeRedirect } from '@/auth/ProtectedRoute';
import { useAuth } from '@/auth/AuthContext';
import type { Role, UserResponse } from '@/types/api';

vi.mock('@/auth/AuthContext', () => ({ useAuth: vi.fn() }));

const mockedUseAuth = vi.mocked(useAuth);

function makeUser(role: Role): UserResponse {
  return {
    id: 1,
    fullName: 'Test User',
    email: 'user@example.com',
    role,
    status: 'ACTIVE',
    kycStatus: 'APPROVED',
    createdAt: '2026-01-01T00:00:00',
  };
}

function LoginProbe() {
  const location = useLocation();
  return <div>Login page: {JSON.stringify((location.state as { from?: string } | null)?.from ?? null)}</div>;
}

function renderRoutes(initialEntry: string, element: ReactNode) {
  return render(
    <MemoryRouter initialEntries={[initialEntry]}>
      <Routes>
        <Route path="/login" element={<LoginProbe />} />
        <Route path="/forbidden" element={<div>Forbidden page</div>} />
        <Route path="/admin" element={element} />
        <Route path="/admin/*" element={element} />
        <Route path="/provider" element={element} />
        <Route path="/recipient" element={element} />
        <Route path="/" element={element} />
      </Routes>
    </MemoryRouter>,
  );
}

function setAuth(user: UserResponse | null, loading = false) {
  mockedUseAuth.mockReturnValue({
    user,
    loading,
    login: vi.fn(),
    logout: vi.fn(),
    setUser: vi.fn(),
    reloadUser: vi.fn(),
  });
}

beforeEach(() => {
  mockedUseAuth.mockReset();
});

describe('ProtectedRoute', () => {
  it('shows a full-screen loader while the session is being restored', () => {
    setAuth(null, true);
    renderRoutes('/admin', <ProtectedRoute><div>Secret admin</div></ProtectedRoute>);
    expect(screen.getByText('Loading LendBridge…')).toBeInTheDocument();
    expect(screen.queryByText('Secret admin')).not.toBeInTheDocument();
  });

  it('redirects anonymous visitors to login and remembers where they were going', () => {
    setAuth(null);
    renderRoutes('/admin/users?status=ACTIVE', <ProtectedRoute><div>Secret admin</div></ProtectedRoute>);
    expect(screen.getByText('Login page: "/admin/users?status=ACTIVE"')).toBeInTheDocument();
    expect(screen.queryByText('Secret admin')).not.toBeInTheDocument();
  });

  it('sends a signed-in user without the required role to the forbidden page', () => {
    setAuth(makeUser('FUNDS_PROVIDER'));
    renderRoutes('/admin', <ProtectedRoute roles={['ADMIN']}><div>Secret admin</div></ProtectedRoute>);
    expect(screen.getByText('Forbidden page')).toBeInTheDocument();
    expect(screen.queryByText('Secret admin')).not.toBeInTheDocument();
  });

  it('renders the page when the role is allowed', () => {
    setAuth(makeUser('FUNDS_RECIPIENT'));
    renderRoutes('/recipient', <ProtectedRoute roles={['FUNDS_RECIPIENT']}><div>Recipient portal</div></ProtectedRoute>);
    expect(screen.getByText('Recipient portal')).toBeInTheDocument();
  });

  it('renders the page when no specific roles are required', () => {
    setAuth(makeUser('ADMIN'));
    renderRoutes('/admin', <ProtectedRoute><div>Any authenticated page</div></ProtectedRoute>);
    expect(screen.getByText('Any authenticated page')).toBeInTheDocument();
  });
});

describe('RoleHomeRedirect', () => {
  it.each([
    ['ADMIN', '/admin', 'Admin home'],
    ['FUNDS_PROVIDER', '/provider', 'Provider home'],
    ['FUNDS_RECIPIENT', '/recipient', 'Recipient home'],
  ] as const)('sends %s to its own portal', (role, _path, label) => {
    setAuth(makeUser(role));
    render(
      <MemoryRouter initialEntries={['/']}>
        <Routes>
          <Route path="/" element={<RoleHomeRedirect />} />
          <Route path="/admin" element={<div>Admin home</div>} />
          <Route path="/provider" element={<div>Provider home</div>} />
          <Route path="/recipient" element={<div>Recipient home</div>} />
        </Routes>
      </MemoryRouter>,
    );
    expect(screen.getByText(label)).toBeInTheDocument();
  });
});

describe('PublicOnlyRoute', () => {
  it('shows the public page to anonymous visitors', () => {
    setAuth(null);
    render(
      <MemoryRouter initialEntries={['/login']}>
        <Routes>
          <Route path="/login" element={<PublicOnlyRoute><div>Login form</div></PublicOnlyRoute>} />
        </Routes>
      </MemoryRouter>,
    );
    expect(screen.getByText('Login form')).toBeInTheDocument();
  });

  it('redirects a signed-in provider away from public auth pages', () => {
    setAuth(makeUser('FUNDS_PROVIDER'));
    render(
      <MemoryRouter initialEntries={['/login']}>
        <Routes>
          <Route path="/login" element={<PublicOnlyRoute><div>Login form</div></PublicOnlyRoute>} />
          <Route path="/provider" element={<div>Provider home</div>} />
        </Routes>
      </MemoryRouter>,
    );
    expect(screen.getByText('Provider home')).toBeInTheDocument();
    expect(screen.queryByText('Login form')).not.toBeInTheDocument();
  });
});
