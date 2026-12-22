import axios from 'axios';
import type { ApiErrorBody } from '@/types/api';

export class ApiRequestError extends Error {
  readonly status: number;
  readonly errorCode: string;
  readonly fieldErrors: { field: string; message: string }[];
  readonly requestId?: string;

  constructor(message: string, status: number, errorCode: string, fieldErrors: { field: string; message: string }[] = [], requestId?: string) {
    super(message);
    this.name = 'ApiRequestError';
    this.status = status;
    this.errorCode = errorCode;
    this.fieldErrors = fieldErrors;
    this.requestId = requestId;
  }
}

function isApiErrorBody(value: unknown): value is ApiErrorBody {
  return typeof value === 'object' && value !== null && ('errorCode' in value || 'message' in value);
}

/** Normalises any thrown value (Axios error, ApiRequestError, Error) into an ApiRequestError. */
export function toApiError(error: unknown): ApiRequestError {
  if (error instanceof ApiRequestError) return error;
  if (axios.isAxiosError(error)) {
    const status = error.response?.status ?? 0;
    const data = error.response?.data;
    if (isApiErrorBody(data)) {
      return new ApiRequestError(
        data.message || 'The request could not be completed.',
        status || data.status || 0,
        data.errorCode || 'REQUEST_FAILED',
        data.fieldErrors ?? [],
        data.requestId,
      );
    }
    if (status === 0) {
      return new ApiRequestError('Unable to reach the LendBridge server. Check your connection and try again.', 0, 'NETWORK_ERROR');
    }
    return new ApiRequestError(error.message || 'The request could not be completed.', status, 'REQUEST_FAILED');
  }
  if (error instanceof Error) {
    return new ApiRequestError(error.message, 0, 'UNKNOWN_ERROR');
  }
  return new ApiRequestError('Something went wrong. Please try again.', 0, 'UNKNOWN_ERROR');
}

export function errorMessage(error: unknown, fallback = 'Something went wrong. Please try again.'): string {
  const apiError = toApiError(error);
  if (apiError.status === 0 && apiError.errorCode === 'UNKNOWN_ERROR') return fallback;
  return apiError.message || fallback;
}
