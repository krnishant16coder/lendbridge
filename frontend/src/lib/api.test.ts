import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import axios, { AxiosError, AxiosHeaders, type AxiosResponse, type InternalAxiosRequestConfig } from 'axios';
import { API_BASE_URL, api, extractFileName, readCookie, SESSION_EXPIRED_EVENT } from '@/lib/api';

const originalAdapter = api.defaults.adapter;

function clearCookies() {
  for (const part of document.cookie.split(';')) {
    const name = part.split('=')[0]?.trim();
    if (name) {
      document.cookie = `${name}=; expires=Thu, 01 Jan 1970 00:00:00 GMT; path=/`;
    }
  }
}

function ok(config: InternalAxiosRequestConfig, data: unknown): AxiosResponse {
  return { data, status: 200, statusText: 'OK', headers: {}, config };
}

function reject401(config: InternalAxiosRequestConfig): Promise<never> {
  const response: AxiosResponse = {
    data: { status: 401, errorCode: 'UNAUTHENTICATED', message: 'Authentication required.' },
    status: 401,
    statusText: 'Unauthorized',
    headers: {},
    config,
  };
  return Promise.reject(new AxiosError('Unauthorized', 'ERR_BAD_REQUEST', config, undefined, response));
}

beforeEach(() => {
  clearCookies();
});

afterEach(() => {
  api.defaults.adapter = originalAdapter;
  clearCookies();
});

describe('cookie and header helpers', () => {
  it('reads and URL-decodes a named cookie', () => {
    document.cookie = 'lb_csrf=abc%2B123%3D';
    document.cookie = 'other=1';
    expect(readCookie('lb_csrf')).toBe('abc+123=');
    expect(readCookie('missing')).toBeNull();
  });

  it('extracts file names from Content-Disposition headers', () => {
    expect(extractFileName("attachment; filename*=UTF-8''statement%20March.pdf", 'fallback.pdf')).toBe('statement March.pdf');
    expect(extractFileName('attachment; filename="report-2026.csv"', 'fallback.csv')).toBe('report-2026.csv');
    expect(extractFileName('attachment; filename=plain.csv', 'fallback.csv')).toBe('plain.csv');
    expect(extractFileName(undefined, 'fallback.pdf')).toBe('fallback.pdf');
  });
});

describe('request interceptor', () => {
  it('sends the double-submit CSRF header on unsafe methods only', async () => {
    document.cookie = 'lb_csrf=csrf%2Btoken';
    const captured: InternalAxiosRequestConfig[] = [];
    api.defaults.adapter = async (config) => {
      captured.push(config);
      return ok(config, {});
    };

    await api.post('/admin/settings', { a: 1 });
    await api.get('/admin/settings');

    expect(captured).toHaveLength(2);
    expect(AxiosHeaders.from(captured[0].headers).get('X-CSRF-Token')).toBe('csrf+token');
    expect(AxiosHeaders.from(captured[0].headers).get('X-Client-Platform')).toBe('web');
    expect(AxiosHeaders.from(captured[1].headers).get('X-CSRF-Token')).toBeUndefined();
  });

  it('omits the CSRF header when the cookie is absent', async () => {
    let headerValue: unknown = 'unset';
    api.defaults.adapter = async (config) => {
      headerValue = AxiosHeaders.from(config.headers).get('X-CSRF-Token');
      return ok(config, {});
    };
    await api.patch('/notifications/1/read');
    expect(headerValue).toBeUndefined();
  });
});

describe('401 refresh handling', () => {
  it('refreshes once for concurrent failed requests and retries them', async () => {
    let refreshResolve!: () => void;
    const refreshGate = new Promise<void>((resolve) => {
      refreshResolve = resolve;
    });
    const refreshSpy = vi.spyOn(axios, 'post').mockReturnValue(refreshGate as never);

    const protectedCalls: string[] = [];
    api.defaults.adapter = async (config) => {
      const retried = (config as InternalAxiosRequestConfig & { _retry?: boolean })._retry;
      const url = config.url ?? '';
      protectedCalls.push(`${url}:${retried ? 'retry' : 'first'}`);
      if (!retried) return reject401(config);
      return ok(config, { id: 1, email: 'user@example.com', url });
    };

    const first = api.get('/users/me');
    const second = api.get('/notifications/unread-count');

    // Both requests fail with 401 and wait on the shared refresh request.
    await vi.waitFor(() => expect(refreshSpy).toHaveBeenCalledTimes(1));
    refreshResolve();

    const [me, unread] = await Promise.all([first, second]);
    expect(refreshSpy).toHaveBeenCalledTimes(1);
    expect(refreshSpy).toHaveBeenCalledWith(
      `${API_BASE_URL}/auth/refresh`,
      {},
      expect.objectContaining({ withCredentials: true }),
    );
    expect(me.data).toMatchObject({ email: 'user@example.com', url: '/users/me' });
    expect(unread.data).toMatchObject({ url: '/notifications/unread-count' });
    expect(protectedCalls.filter((entry) => entry.endsWith(':first'))).toHaveLength(2);
    expect(protectedCalls.filter((entry) => entry.endsWith(':retry'))).toHaveLength(2);
  });

  it('emits the session-expired event when the refresh fails', async () => {
    const refreshSpy = vi.spyOn(axios, 'post').mockRejectedValue(new Error('refresh failed'));
    api.defaults.adapter = async (config) => reject401(config);
    const expired = vi.fn();
    window.addEventListener(SESSION_EXPIRED_EVENT, expired);

    try {
      await expect(api.get('/users/me')).rejects.toMatchObject({ response: { status: 401 } });
      expect(refreshSpy).toHaveBeenCalledTimes(1);
      expect(expired).toHaveBeenCalledTimes(1);
    } finally {
      window.removeEventListener(SESSION_EXPIRED_EVENT, expired);
    }
  });

  it('does not attempt a refresh for failed auth endpoints themselves', async () => {
    const refreshSpy = vi.spyOn(axios, 'post');
    api.defaults.adapter = async (config) => reject401(config);

    await expect(api.post('/auth/login', { email: 'a@b.c', password: 'wrong' })).rejects.toBeInstanceOf(AxiosError);
    expect(refreshSpy).not.toHaveBeenCalled();
  });

  it('retries a failed request at most once', async () => {
    const refreshSpy = vi.spyOn(axios, 'post').mockResolvedValue({ data: {} } as never);
    let calls = 0;
    api.defaults.adapter = async (config) => {
      calls += 1;
      return reject401(config);
    };

    await expect(api.get('/users/me')).rejects.toMatchObject({ response: { status: 401 } });
    expect(refreshSpy).toHaveBeenCalledTimes(1);
    expect(calls).toBe(2);
  });
});
