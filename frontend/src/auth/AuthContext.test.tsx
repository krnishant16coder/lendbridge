import { afterEach, describe, expect, it, vi } from 'vitest';
import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import axios, { type InternalAxiosRequestConfig } from 'axios';
import { AuthProvider, useAuth } from '@/auth/AuthContext';
import { api, SESSION_EXPIRED_EVENT } from '@/lib/api';
import type { UserResponse } from '@/types/api';

const originalAdapter = api.defaults.adapter;

const adminUser: UserResponse = {
  id: 1,
  fullName: 'Asha Admin',
  email: 'asha.admin@example.com',
  role: 'ADMIN',
  status: 'ACTIVE',
  kycStatus: 'APPROVED',
  createdAt: '2026-01-01T00:00:00',
};

const providerUser: UserResponse = {
  id: 2,
  fullName: 'Prakash Provider',
  email: 'prakash.provider@example.com',
  role: 'FUNDS_PROVIDER',
  status: 'ACTIVE',
  kycStatus: 'NOT_SUBMITTED',
  createdAt: '2026-01-02T00:00:00',
};

type AdapterConfig = InternalAxiosRequestConfig;

function respond(config: AdapterConfig, status: number, data: unknown) {
  return Promise.resolve({ data, status, statusText: String(status), headers: {}, config });
}

function Probe() {
  const { user, loading, login, logout, reloadUser } = useAuth();
  return (
    <div>
      <span data-testid="state">{loading ? 'loading' : user ? `${user.fullName}|${user.role}` : 'signed-out'}</span>
      <button onClick={() => void login({ email: providerUser.email, password: 'Member@2026!' }).catch(() => undefined)}>do-login</button>
      <button onClick={() => void logout()}>do-logout</button>
      <button onClick={() => void reloadUser()}>do-reload</button>
    </div>
  );
}

function renderProvider() {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={queryClient}>
      <AuthProvider>
        <Probe />
      </AuthProvider>
    </QueryClientProvider>,
  );
}

afterEach(() => {
  api.defaults.adapter = originalAdapter;
});

describe('AuthProvider', () => {
  it('restores the session from GET /users/me on mount', async () => {
    const requested: string[] = [];
    api.defaults.adapter = async (config) => {
      requested.push(`${config.method?.toUpperCase()} ${config.url}`);
      return respond(config, 200, adminUser);
    };

    renderProvider();
    expect(screen.getByTestId('state')).toHaveTextContent('loading');
    await waitFor(() => expect(screen.getByTestId('state')).toHaveTextContent('Asha Admin|ADMIN'));
    expect(requested).toEqual(['GET /users/me']);
  });

  it('treats a failed session restore as signed out', async () => {
    api.defaults.adapter = async (config) => {
      if (config.url === '/users/me') {
        return Promise.reject(
          Object.assign(new Error('Unauthorized'), {
            isAxiosError: true,
            config,
            response: { status: 401, data: { status: 401, errorCode: 'UNAUTHENTICATED', message: 'Authentication required.' }, headers: {}, config },
          }),
        );
      }
      return respond(config, 200, {});
    };
    const refreshSpy = vi.spyOn(axios, 'post').mockRejectedValue(new Error('no refresh token'));

    renderProvider();
    await waitFor(() => expect(screen.getByTestId('state')).toHaveTextContent('signed-out'));
    expect(refreshSpy).toHaveBeenCalled();
  });

  it('logs in, reloads the profile, logs out and reacts to session expiry events', async () => {
    const calls: string[] = [];
    api.defaults.adapter = async (config) => {
      const method = config.method?.toUpperCase();
      calls.push(`${method} ${config.url}`);
      if (config.url === '/users/me') return respond(config, 200, adminUser);
      if (config.url === '/auth/login') {
        return respond(config, 200, { user: providerUser, tokenType: 'Bearer' });
      }
      if (config.url === '/auth/logout') return respond(config, 200, {});
      return respond(config, 404, { status: 404, errorCode: 'NOT_FOUND', message: 'Not found' });
    };

    renderProvider();
    await waitFor(() => expect(screen.getByTestId('state')).toHaveTextContent('Asha Admin|ADMIN'));

    fireEvent.click(screen.getByText('do-login'));
    await waitFor(() => expect(screen.getByTestId('state')).toHaveTextContent('Prakash Provider|FUNDS_PROVIDER'));
    expect(calls).toContain('POST /auth/login');

    fireEvent.click(screen.getByText('do-logout'));
    await waitFor(() => expect(screen.getByTestId('state')).toHaveTextContent('signed-out'));
    expect(calls).toContain('POST /auth/logout');

    // A SESSION_EXPIRED_EVENT clears the local session without calling the server.
    fireEvent.click(screen.getByText('do-login'));
    await waitFor(() => expect(screen.getByTestId('state')).toHaveTextContent('Prakash Provider|FUNDS_PROVIDER'));
    act(() => {
      window.dispatchEvent(new Event(SESSION_EXPIRED_EVENT));
    });
    expect(screen.getByTestId('state')).toHaveTextContent('signed-out');

    fireEvent.click(screen.getByText('do-reload'));
    await waitFor(() => expect(screen.getByTestId('state')).toHaveTextContent('Asha Admin|ADMIN'));
  });

  it('still clears the local session when logout cannot reach the server', async () => {
    const requests: string[] = [];
    api.defaults.adapter = async (config) => {
      requests.push(`${config.method?.toUpperCase()} ${config.url}`);
      if (config.url === '/auth/logout') {
        return Promise.reject(
          Object.assign(new Error('Network Error'), {
            isAxiosError: true,
            config,
            response: { status: 401, data: { status: 401, errorCode: 'UNAUTHENTICATED', message: 'x' }, headers: {}, config },
          }),
        );
      }
      return respond(config, 200, adminUser);
    };
    const refreshSpy = vi.spyOn(axios, 'post').mockRejectedValue(new Error('nope'));

    renderProvider();
    await waitFor(() => expect(screen.getByTestId('state')).toHaveTextContent('Asha Admin|ADMIN'));
    fireEvent.click(screen.getByText('do-logout'));
    await waitFor(() => expect(screen.getByTestId('state')).toHaveTextContent('signed-out'));
    // /auth/logout is exempt from refresh retries.
    expect(refreshSpy).not.toHaveBeenCalled();
  });

  it('exposes login failures to the caller', async () => {
    api.defaults.adapter = async (config) => {
      if (config.url === '/users/me') return respond(config, 200, adminUser);
      if (config.url === '/auth/login') {
        return Promise.reject(
          Object.assign(new Error('Unauthorized'), {
            isAxiosError: true,
            config,
            response: { status: 401, data: { status: 401, errorCode: 'INVALID_CREDENTIALS', message: 'Invalid email or password.' }, headers: {}, config },
          }),
        );
      }
      return respond(config, 200, {});
    };

    let capturedError: unknown;
    function LoginProbe() {
      const { login } = useAuth();
      return (
        <button
          onClick={() => {
            void login({ email: 'x@y.z', password: 'bad' }).catch((error) => {
              capturedError = error;
            });
          }}
        >
          try-login
        </button>
      );
    }
    const queryClient = new QueryClient();
    render(
      <QueryClientProvider client={queryClient}>
        <AuthProvider>
          <LoginProbe />
        </AuthProvider>
      </QueryClientProvider>,
    );
    await waitFor(() => expect(screen.getByText('try-login')).toBeInTheDocument());
    fireEvent.click(screen.getByText('try-login'));
    await waitFor(() => expect(capturedError).toBeDefined());
    expect((capturedError as { response?: { status?: number } }).response?.status).toBe(401);
  });
});
