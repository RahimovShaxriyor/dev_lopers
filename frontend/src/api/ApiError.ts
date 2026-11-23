/**
 * An error answer of the API (RFC 9457 Problem Details). {@code code} is the stable machine-readable
 * code (EVENT_NOT_FOUND, SEAT_NOT_AVAILABLE, ...): the UI translates it, never shows {@code detail}.
 */
export class ApiError extends Error {
  readonly status: number;
  readonly code: string;
  readonly fieldErrors: Record<string, string>;

  constructor(status: number, code: string, detail: string, fieldErrors: Record<string, string> = {}) {
    super(detail);
    this.name = 'ApiError';
    this.status = status;
    this.code = code;
    this.fieldErrors = fieldErrors;
  }

  /** No answer at all (offline, server down, CORS). */
  static network(): ApiError {
    return new ApiError(0, 'NETWORK_ERROR', 'Network request failed');
  }
}

export function isApiError(error: unknown, code?: string): error is ApiError {
  return error instanceof ApiError && (code === undefined || error.code === code);
}
