import { beforeEach, describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';
import { LoginPage } from '@/pages/auth/LoginPage';
import { useAuth } from '@/auth/AuthContext';
import { ApiRequestError } from '@/lib/errors';
import type { Role, UserResponse } from '@/types/api';

vi.mock('@/auth/AuthContext', () => ({ useAuth: vi.fn() }));

const mockedUseAuth = vi.mocked(useAuth);

function makeUser(role: Role): UserResponse {
  return {
    id: 1,
    fullName: 'Asha Admin',
    email: 'asha.admin@example.com',
    role,
    status: 'ACTIVE',
    kycStatus: 'APPROVED',
    createdAt: '2026-01-01T00:00:00',
  };
}

function LocationProbe() {
  const location = useLocation();
  return <div data-testid="location">{location.pathname}</div>;
}

function renderLogin(initialEntry: string | { pathname: string; state: unknown } = '/login') {
  return render(
    <MemoryRouter initialEntries={[initialEntry]}>
      <Routes>
        <Route path="/login" element={<LoginPage />} />
        <Route path="/admin" element={<div>Admin home<LocationProbe /></div>} />
        <Route path="/admin/users" element={<div>Admin users page<LocationProbe /></div>} />
        <Route path="/provider" element={<div>Provider home<LocationProbe /></div>} />
        <Route path="/recipient" element={<div>Recipient home<LocationProbe /></div>} />
      </Routes>
    </MemoryRouter>,
  );
}

const loginMock = vi.fn();

beforeEach(() => {
  loginMock.mockReset();
  mockedUseAuth.mockReturnValue({
    user: null,
    loading: false,
    login: loginMock,
    logout: vi.fn(),
    setUser: vi.fn(),
    reloadUser: vi.fn(),
  });
});

describe('LoginPage', () => {
  it('renders the invitation-only sign-in form', () => {
    renderLogin();
    expect(screen.getByRole('heading', { name: 'Welcome back' })).toBeInTheDocument();
    expect(screen.getByText(/Accounts are invitation-only/)).toBeInTheDocument();
    expect(screen.getByLabelText(/Email address/)).toBeInTheDocument();
    expect(screen.getByLabelText(/^Password/)).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Forgot password?' })).toHaveAttribute('href', '/forgot-password');
    expect(screen.queryByRole('link', { name: /register|sign up/i })).not.toBeInTheDocument();
  });

  it('validates email and password before calling the API', async () => {
    renderLogin();
    fireEvent.click(screen.getByRole('button', { name: /sign in/i }));
    expect(await screen.findByText('Email is required')).toBeInTheDocument();
    expect(await screen.findByText('Password is required')).toBeInTheDocument();
    expect(loginMock).not.toHaveBeenCalled();

    fireEvent.change(screen.getByLabelText(/Email address/), { target: { value: 'not-an-email' } });
    fireEvent.change(screen.getByLabelText(/^Password/), { target: { value: 'secret' } });
    fireEvent.click(screen.getByRole('button', { name: /sign in/i }));
    expect(await screen.findByText('Enter a valid email address')).toBeInTheDocument();
    expect(loginMock).not.toHaveBeenCalled();
  });

  it('toggles password visibility', () => {
    renderLogin();
    const passwordInput = screen.getByLabelText(/^Password/) as HTMLInputElement;
    expect(passwordInput.type).toBe('password');
    fireEvent.click(screen.getByRole('button', { name: 'Show password' }));
    expect(passwordInput.type).toBe('text');
    fireEvent.click(screen.getByRole('button', { name: 'Hide password' }));
    expect(passwordInput.type).toBe('password');
  });

  it('signs in and redirects each role to its own home', async () => {
    loginMock.mockResolvedValue(makeUser('FUNDS_PROVIDER'));
    renderLogin();
    fireEvent.change(screen.getByLabelText(/Email address/), { target: { value: '  provider@example.com ' } });
    fireEvent.change(screen.getByLabelText(/^Password/), { target: { value: 'Member@2026!' } });
    fireEvent.click(screen.getByRole('button', { name: /sign in/i }));
    expect(await screen.findByText('Provider home')).toBeInTheDocument();
    expect(screen.getByTestId('location')).toHaveTextContent('/provider');
    expect(loginMock).toHaveBeenCalledWith({ email: 'provider@example.com', password: 'Member@2026!' });
  });

  it('returns to the originally requested page when it belongs to the signed-in role', async () => {
    loginMock.mockResolvedValue(makeUser('ADMIN'));
    renderLogin({ pathname: '/login', state: { from: '/admin/users?status=ACTIVE' } });
    fireEvent.change(screen.getByLabelText(/Email address/), { target: { value: 'admin@example.com' } });
    fireEvent.change(screen.getByLabelText(/^Password/), { target: { value: 'Admin@2026!' } });
    fireEvent.click(screen.getByRole('button', { name: /sign in/i }));
    expect(await screen.findByText('Admin users page')).toBeInTheDocument();
  });

  it('ignores a deep link that belongs to another role portal', async () => {
    loginMock.mockResolvedValue(makeUser('ADMIN'));
    renderLogin({ pathname: '/login', state: { from: '/provider' } });
    fireEvent.change(screen.getByLabelText(/Email address/), { target: { value: 'admin@example.com' } });
    fireEvent.change(screen.getByLabelText(/^Password/), { target: { value: 'Admin@2026!' } });
    fireEvent.click(screen.getByRole('button', { name: /sign in/i }));
    expect(await screen.findByText('Admin home')).toBeInTheDocument();
  });

  it('shows the server error for invalid credentials', async () => {
    loginMock.mockRejectedValue(new ApiRequestError('Invalid email or password.', 401, 'INVALID_CREDENTIALS'));
    renderLogin();
    fireEvent.change(screen.getByLabelText(/Email address/), { target: { value: 'user@example.com' } });
    fireEvent.change(screen.getByLabelText(/^Password/), { target: { value: 'wrong-password' } });
    fireEvent.click(screen.getByRole('button', { name: /sign in/i }));
    expect(await screen.findByText('Sign-in failed')).toBeInTheDocument();
    expect(screen.getByText('Invalid email or password.')).toBeInTheDocument();
    await waitFor(() => expect(screen.getByRole('button', { name: /sign in/i })).toBeEnabled());
  });
});
