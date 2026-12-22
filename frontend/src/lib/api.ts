import axios, { AxiosError, AxiosHeaders, type InternalAxiosRequestConfig } from 'axios';

export const API_BASE_URL = (import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080/api/v1').replace(/\/+$/, '');

export const CSRF_COOKIE = 'lb_csrf';
export const CSRF_HEADER = 'X-CSRF-Token';
export const SESSION_EXPIRED_EVENT = 'lendbridge:session-expired';

const unsafeMethods = new Set(['post', 'put', 'patch', 'delete']);

const noRetryPaths = [
  '/auth/login',
  '/auth/refresh',
  '/auth/logout',
  '/auth/accept-invitation',
  '/auth/forgot-password',
  '/auth/reset-password',
  '/auth/invitation',
];

export function readCookie(name: string): string | null {
  if (typeof document === 'undefined') return null;
  const prefix = `${name}=`;
  for (const part of document.cookie.split(';')) {
    const trimmed = part.trim();
    if (trimmed.startsWith(prefix)) {
      try {
        return decodeURIComponent(trimmed.slice(prefix.length));
      } catch {
        return trimmed.slice(prefix.length);
      }
    }
  }
  return null;
}

export const api = axios.create({
  baseURL: API_BASE_URL,
  withCredentials: true,
  headers: { Accept: 'application/json', 'X-Client-Platform': 'web' },
});

api.interceptors.request.use((config) => {
  const headers = AxiosHeaders.from(config.headers);
  headers.set('X-Client-Platform', 'web');
  const method = (config.method ?? 'get').toLowerCase();
  if (unsafeMethods.has(method)) {
    const token = readCookie(CSRF_COOKIE);
    if (token) headers.set(CSRF_HEADER, token);
  }
  config.headers = headers;
  return config;
});

type RetriableConfig = InternalAxiosRequestConfig & { _retry?: boolean };

let refreshPromise: Promise<void> | null = null;

/** Single-flight refresh: concurrent 401 responses share one /auth/refresh request. */
export function refreshSession(): Promise<void> {
  if (!refreshPromise) {
    refreshPromise = axios
      .post(
        `${API_BASE_URL}/auth/refresh`,
        {},
        { withCredentials: true, headers: { 'X-Client-Platform': 'web' } },
      )
      .then(() => undefined)
      .finally(() => {
        refreshPromise = null;
      });
  }
  return refreshPromise;
}

async function parseBlobError(response: { data: unknown; headers?: unknown }): Promise<void> {
  const data = response.data;
  if (typeof Blob !== 'undefined' && data instanceof Blob) {
    try {
      const text = await data.text();
      const parsed: unknown = JSON.parse(text);
      response.data = parsed;
    } catch {
      // leave the blob as-is when it is not JSON
    }
  }
}

api.interceptors.response.use(
  (response) => response,
  async (error: AxiosError) => {
    const response = error.response;
    if (response) {
      await parseBlobError(response as { data: unknown; headers?: unknown });
    }
    const config = error.config as RetriableConfig | undefined;
    const url = config?.url ?? '';
    const isAuthCall = noRetryPaths.some((path) => url.includes(path));
    if (response?.status === 401 && config && !config._retry && !isAuthCall) {
      config._retry = true;
      try {
        await refreshSession();
        return api(config);
      } catch {
        if (typeof window !== 'undefined') {
          window.dispatchEvent(new Event(SESSION_EXPIRED_EVENT));
        }
        return Promise.reject(error);
      }
    }
    return Promise.reject(error);
  },
);

/** Raw POST /auth/refresh for explicit callers; returns the new user payload. */
export function extractFileName(disposition: string | undefined, fallback: string): string {
  if (!disposition) return fallback;
  const utf8 = /filename\*=UTF-8''([^;]+)/i.exec(disposition);
  if (utf8?.[1]) {
    try {
      return decodeURIComponent(utf8[1].replace(/"/g, ''));
    } catch {
      return utf8[1];
    }
  }
  const plain = /filename="?([^";]+)"?/i.exec(disposition);
  return plain?.[1] ?? fallback;
}
