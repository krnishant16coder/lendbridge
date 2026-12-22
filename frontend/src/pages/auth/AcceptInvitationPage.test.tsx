import { afterEach, describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import axios, { type InternalAxiosRequestConfig } from 'axios';
import { AcceptInvitationPage } from '@/pages/auth/AcceptInvitationPage';
import { api } from '@/lib/api';

const originalAdapter = api.defaults.adapter;

const preview = {
  name: 'Prakash Provider',
  email: 'pr***@example.com',
  role: 'FUNDS_PROVIDER',
  expiresAt: '2026-12-25T10:30:00Z',
  status: 'PENDING',
};

type AdapterConfig = InternalAxiosRequestConfig;

function ok(config: AdapterConfig, data: unknown) {
  return Promise.resolve({ data, status: 200, statusText: 'OK', headers: {}, config });
}

function fail(config: AdapterConfig, status: number, body: unknown) {
  return Promise.reject(
    Object.assign(new Error('Request failed'), {
      isAxiosError: true,
      config,
      response: { status, data: body, headers: {}, config },
    }),
  );
}

function renderPage(entry: string) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={queryClient}>
      <MemoryRouter initialEntries={[entry]}>
        <Routes>
          <Route path="/accept-invitation" element={<AcceptInvitationPage />} />
          <Route path="/login" element={<div>Login page</div>} />
        </Routes>
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

afterEach(() => {
  api.defaults.adapter = originalAdapter;
});

describe('AcceptInvitationPage', () => {
  it('asks for a complete link when the token is missing', () => {
    let called = false;
    api.defaults.adapter = async (config) => {
      called = true;
      return ok(config, preview);
    };
    renderPage('/accept-invitation');
    expect(screen.getByText('Invitation link required')).toBeInTheDocument();
    expect(screen.getByText('No invitation token found')).toBeInTheDocument();
    expect(called).toBe(false);
  });

  it('previews the invitation and rejects weak or mismatched passwords', async () => {
    const requests: string[] = [];
    api.defaults.adapter = async (config) => {
      requests.push(`${config.method?.toUpperCase()} ${config.url}?${JSON.stringify(config.params ?? {})}`);
      return ok(config, preview);
    };

    renderPage('/accept-invitation?token=raw-token-123');
    expect(await screen.findByText('Prakash Provider')).toBeInTheDocument();
    expect(screen.getByText('Funds Provider')).toBeInTheDocument();
    expect(screen.getByText('pr***@example.com')).toBeInTheDocument();
    expect(requests[0]).toBe('GET /auth/invitation?{"token":"raw-token-123"}');

    const password = screen.getByLabelText(/Create password/) as HTMLInputElement;
    const confirm = screen.getByLabelText(/Confirm password/) as HTMLInputElement;
    fireEvent.change(password, { target: { value: 'weak' } });
    fireEvent.change(confirm, { target: { value: 'weak' } });
    fireEvent.click(screen.getByRole('button', { name: /create account/i }));
    expect(await screen.findByText('Password does not meet all the password policy requirements.')).toBeInTheDocument();

    fireEvent.change(password, { target: { value: 'Member@2026!' } });
    fireEvent.change(confirm, { target: { value: 'Member@2026?' } });
    fireEvent.click(screen.getByRole('button', { name: /create account/i }));
    expect(await screen.findByText('Passwords do not match.')).toBeInTheDocument();
  });

  it('accepts a valid invitation and shows the sign-in confirmation', async () => {
    const posted: { url?: string; body?: unknown }[] = [];
    api.defaults.adapter = async (config) => {
      if (config.method?.toUpperCase() === 'POST') {
        posted.push({ url: config.url, body: typeof config.data === 'string' ? JSON.parse(config.data) : config.data });
        return Promise.resolve({ data: { id: 4, email: 'prakash@example.com' }, status: 201, statusText: 'Created', headers: {}, config });
      }
      return ok(config, preview);
    };

    renderPage('/accept-invitation?token=raw-token-123');
    await screen.findByText('Prakash Provider');
    fireEvent.change(screen.getByLabelText(/Create password/), { target: { value: 'Member@2026!' } });
    fireEvent.change(screen.getByLabelText(/Confirm password/), { target: { value: 'Member@2026!' } });
    fireEvent.click(screen.getByRole('button', { name: /create account/i }));

    expect(await screen.findByText('Your account is ready')).toBeInTheDocument();
    expect(screen.getByText('Welcome to LendBridge')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: /sign in to your account/i })).toHaveAttribute('href', '/login');
    expect(posted).toEqual([{ url: '/auth/accept-invitation', body: { token: 'raw-token-123', password: 'Member@2026!' } }]);
  });

  it('shows the expired / already-used state for a 410 invitation', async () => {
    api.defaults.adapter = async (config) =>
      fail(config, 410, {
        status: 410,
        errorCode: 'INVITATION_NOT_VALID',
        message: 'This invitation has expired.',
      });

    renderPage('/accept-invitation?token=stale-token');
    expect(await screen.findByText('Invitation expired or already used')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: /go to sign in/i })).toHaveAttribute('href', '/login');
  });

  it('shows the not-found state for an unknown invitation', async () => {
    api.defaults.adapter = async (config) =>
      fail(config, 404, { status: 404, errorCode: 'INVITATION_NOT_FOUND', message: 'Invitation not found.' });

    renderPage('/accept-invitation?token=unknown-token');
    expect(await screen.findByText('Invitation not found')).toBeInTheDocument();
  });

  it('surfaces server-side acceptance failures without leaving the form', async () => {
    api.defaults.adapter = async (config) => {
      if (config.method?.toUpperCase() === 'POST') {
        return fail(config, 410, {
          status: 410,
          errorCode: 'INVITATION_NOT_VALID',
          message: 'This invitation has expired. Please ask an administrator for a new invitation.',
        });
      }
      return ok(config, preview);
    };
    const refreshSpy = vi.spyOn(axios, 'post');

    renderPage('/accept-invitation?token=raw-token-123');
    await screen.findByText('Prakash Provider');
    fireEvent.change(screen.getByLabelText(/Create password/), { target: { value: 'Member@2026!' } });
    fireEvent.change(screen.getByLabelText(/Confirm password/), { target: { value: 'Member@2026!' } });
    fireEvent.click(screen.getByRole('button', { name: /create account/i }));

    expect(await screen.findByText('Could not accept invitation')).toBeInTheDocument();
    expect(screen.getByText('This invitation has expired. Please ask an administrator for a new invitation.')).toBeInTheDocument();
    await waitFor(() => expect(screen.getByRole('button', { name: /create account/i })).toBeEnabled());
    // Auth endpoints never trigger the silent refresh-and-retry flow.
    expect(refreshSpy).not.toHaveBeenCalled();
  });
});
