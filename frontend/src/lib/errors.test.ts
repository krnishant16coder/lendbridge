import { describe, expect, it } from 'vitest';
import { AxiosError, AxiosHeaders } from 'axios';
import { ApiRequestError, errorMessage, toApiError } from '@/lib/errors';

function axiosErrorWith(status: number | undefined, data?: unknown): AxiosError {
  const response =
    status === undefined
      ? undefined
      : {
          status,
          statusText: '',
          data,
          headers: {},
          config: { headers: new AxiosHeaders() },
        };
  return new AxiosError('Request failed', 'ERR_BAD_REQUEST', undefined, undefined, response);
}

describe('toApiError', () => {
  it('returns the same instance when already an ApiRequestError', () => {
    const original = new ApiRequestError('Nope', 422, 'RULE', [], 'req-1');
    expect(toApiError(original)).toBe(original);
  });

  it('maps an API error envelope from an Axios error', () => {
    const axiosError = axiosErrorWith(400, {
      status: 400,
      errorCode: 'VALIDATION_ERROR',
      message: 'Validation failed',
      fieldErrors: [{ field: 'amount', message: 'must be greater than zero' }],
      requestId: 'abc-123',
    });
    const result = toApiError(axiosError);
    expect(result).toBeInstanceOf(ApiRequestError);
    expect(result.status).toBe(400);
    expect(result.errorCode).toBe('VALIDATION_ERROR');
    expect(result.message).toBe('Validation failed');
    expect(result.fieldErrors).toEqual([{ field: 'amount', message: 'must be greater than zero' }]);
    expect(result.requestId).toBe('abc-123');
  });

  it('supports error envelopes without fieldErrors', () => {
    const result = toApiError(axiosErrorWith(401, { status: 401, errorCode: 'INVALID_CREDENTIALS', message: 'Invalid email or password.' }));
    expect(result.status).toBe(401);
    expect(result.errorCode).toBe('INVALID_CREDENTIALS');
    expect(result.fieldErrors).toEqual([]);
  });

  it('reports network failures when there is no response', () => {
    const result = toApiError(axiosErrorWith(undefined));
    expect(result.status).toBe(0);
    expect(result.errorCode).toBe('NETWORK_ERROR');
    expect(result.message).toContain('Unable to reach the LendBridge server');
  });

  it('falls back for non-envelope HTTP failures and plain errors', () => {
    const http = toApiError(axiosErrorWith(502, '<html>Bad Gateway</html>'));
    expect(http.status).toBe(502);
    expect(http.errorCode).toBe('REQUEST_FAILED');

    const plain = toApiError(new Error('boom'));
    expect(plain.status).toBe(0);
    expect(plain.errorCode).toBe('UNKNOWN_ERROR');
    expect(plain.message).toBe('boom');

    const unknown = toApiError('something odd');
    expect(unknown.errorCode).toBe('UNKNOWN_ERROR');
  });
});

describe('errorMessage', () => {
  it('prefers the API message and falls back for unknown errors', () => {
    expect(errorMessage(new ApiRequestError('Payment exceeds outstanding balance.', 422, 'PAYMENT_EXCEEDS_OUTSTANDING'))).toBe(
      'Payment exceeds outstanding balance.',
    );
    expect(errorMessage(new Error('hidden'), 'Custom fallback')).toBe('Custom fallback');
    expect(errorMessage(null, 'Custom fallback')).toBe('Custom fallback');
  });
});
