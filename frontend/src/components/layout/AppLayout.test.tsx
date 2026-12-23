import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { AppLayout } from '@/components/layout/AppLayout';
import { useAuth } from '@/auth/AuthContext';
import { api } from '@/lib/api';
import type { UserResponse } from '@/types/api';

vi.mock('@/auth/AuthContext', () => ({ useAuth: vi.fn() }));

const mockedUseAuth = vi.mocked(useAuth);
const originalAdapter = api.defaults.adapter;

const adminUser: UserResponse = {
  id: 1,
  fullName: 'Test Admin',
  email: 'admin@example.com',
  role: 'ADMIN',
  status: 'ACTIVE',
  kycStatus: 'NOT_SUBMITTED',
  createdAt: '2026-01-01T00:00:00',
};

let logoutMock: ReturnType<typeof vi.fn>;

beforeEach(() => {
  logoutMock = vi.fn().mockResolvedValue(undefined);
  mockedUseAuth.mockReturnValue({
    user: adminUser,
    loading: false,
    login: vi.fn(),
    logout: logoutMock,
    setUser: vi.fn(),
    reloadUser: vi.fn(),
  });
  api.defaults.adapter = async (config) =>
    Promise.resolve({ data: { count: 0 }, status: 200, statusText: 'OK', headers: {}, config });
});

afterEach(() => {
  api.defaults.adapter = originalAdapter;
});

function renderLayout() {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={queryClient}>
      <MemoryRouter initialEntries={['/admin']}>
        <Routes>
          <Route path="/admin" element={<AppLayout />}>
            <Route index element={<div>Admin dashboard content</div>} />
          </Route>
          <Route path="/login" element={<div>Login destination</div>} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

describe('AppLayout logout', () => {
  it('shows a visible Logout control in the sidebar and asks for confirmation before signing out', async () => {
    renderLayout();

    const sidebarLogout = screen.getByRole('button', { name: 'Logout' });
    expect(sidebarLogout).toBeVisible();
    expect(sidebarLogout).toHaveTextContent('Logout');

    fireEvent.click(sidebarLogout);
    expect(logoutMock).not.toHaveBeenCalled();

    const dialog = screen.getByRole('dialog', { name: 'Logout?' });
    expect(within(dialog).getByText('Test Admin')).toBeInTheDocument();
    expect(within(dialog).getByText(/admin@example\.com/)).toBeInTheDocument();

    fireEvent.click(within(dialog).getByRole('button', { name: 'Stay signed in' }));
    await waitFor(() => expect(screen.queryByRole('dialog', { name: 'Logout?' })).not.toBeInTheDocument());
    expect(logoutMock).not.toHaveBeenCalled();
    expect(screen.getByText('Admin dashboard content')).toBeInTheDocument();
  });

  it('signs out and redirects to login only after the confirmation is accepted', async () => {
    renderLayout();

    fireEvent.click(screen.getByRole('button', { name: 'Logout' }));
    const dialog = screen.getByRole('dialog', { name: 'Logout?' });
    fireEvent.click(within(dialog).getByRole('button', { name: 'Logout' }));

    await waitFor(() => expect(logoutMock).toHaveBeenCalledTimes(1));
    expect(await screen.findByText('Login destination')).toBeInTheDocument();
  });

  it('uses the same confirmation from the header account menu', async () => {
    renderLayout();

    fireEvent.click(screen.getByRole('button', { name: /Test Admin/ }));
    fireEvent.click(screen.getByRole('menuitem', { name: 'Logout' }));

    expect(logoutMock).not.toHaveBeenCalled();
    expect(screen.getByRole('dialog', { name: 'Logout?' })).toBeInTheDocument();
  });
});
