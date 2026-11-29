import { describe, expect, it } from 'vitest';
import { interpolate } from './interpolate';
import { en } from './messages.en';
import { ru } from './messages.ru';
import { uz } from './messages.uz';

describe('dictionaries', () => {
  it('have the same keys and no empty texts', () => {
    const keys = Object.keys(ru).sort();
    for (const dictionary of [uz, en]) {
      expect(Object.keys(dictionary).sort()).toEqual(keys);
      expect(Object.values(dictionary).every((text) => text.trim().length > 0)).toBe(true);
    }
  });

  it('use the same {placeholders} in every language', () => {
    const placeholders = (text: string) => (text.match(/\{\w+\}/g) ?? []).sort().join();
    for (const key of Object.keys(ru) as (keyof typeof ru)[]) {
      expect(placeholders(uz[key]), key).toBe(placeholders(ru[key]));
      expect(placeholders(en[key]), key).toBe(placeholders(ru[key]));
    }
  });

  it('interpolates parameters', () => {
    expect(interpolate('Found: {count}', { count: 3 })).toBe('Found: 3');
    expect(interpolate('{a} and {b}', { a: 1 })).toBe('1 and {b}');
  });
});

describe('errorMessage', () => {
  const t = (key: keyof typeof ru, params?: Record<string, string | number>) => interpolate(ru[key], params);

  it('translates known codes, falls back for unknown ones and never shows the raw detail', async () => {
    const { ApiError } = await import('../../api/ApiError');
    const { errorMessage } = await import('./errorMessage');
    expect(errorMessage(new ApiError(409, 'SEAT_NOT_AVAILABLE', 'raw'), t, { seat: 'A5' })).toBe(
      'Место A5 только что заняли. Выберите другое.',
    );
    expect(errorMessage(new ApiError(502, 'SOMETHING_NEW', 'raw'), t)).toBe(ru['error.SERVICE_UNAVAILABLE']);
    expect(errorMessage(new ApiError(418, 'SOMETHING_NEW', 'raw'), t)).toBe(ru['error.UNEXPECTED_ERROR']);
    expect(errorMessage(new Error('boom'), t)).toBe(ru['error.UNEXPECTED_ERROR']);
  });

  it('has texts for the account protection codes of identity-service', async () => {
    const { ApiError } = await import('../../api/ApiError');
    const { errorMessage } = await import('./errorMessage');
    for (const [status, code] of [
      [403, 'ACCOUNT_BLOCKED'],
      [429, 'ACCOUNT_LOCKED'],
      [400, 'PASSWORD_TOO_COMMON'],
      [400, 'INVALID_CURRENT_PASSWORD'],
      [400, 'PASSWORD_UNCHANGED'],
      [403, 'PASSWORD_CHANGE_REQUIRED'],
    ] as const) {
      expect(errorMessage(new ApiError(status, code, 'raw'), t)).toBe(ru[`error.${code}`]);
    }
  });
  /**
   * Every code the backend sends to the browser (grep of the quoted upper-case codes in the services, 2026-11-29) has its own text.
   * Left out on purpose: codes only services see from each other (INVALID_CLIENT, *_MISMATCH, INVALID_HOLD_TIME) and the
   * entrance scanner answers (WRONG_EVENT, UNKNOWN_TOKEN).
   */
  it('has a text for every code the backend sends to visitors', async () => {
    const { ApiError } = await import('../../api/ApiError');
    const { errorMessage } = await import('./errorMessage');
    const codes = [
      'ACCOUNT_BLOCKED', 'ACCOUNT_LOCKED', 'BAD_REQUEST', 'BOOKING_ALREADY_CONFIRMED', 'BOOKING_CONFIRMATION_CONFLICT',
      'BOOKING_CONFIRMATION_PENDING', 'BOOKING_EXPIRED', 'BOOKING_LIMIT_REACHED', 'BOOKING_NOT_CANCELLABLE', 'BOOKING_NOT_FOUND',
      'BOOKING_NOT_PAYABLE', 'BOOKING_NOT_PENDING', 'BOOKING_NOT_REFUNDABLE', 'BOOKING_REJECTED', 'BOOKING_SERVICE_UNAVAILABLE',
      'CANNOT_BLOCK_SELF', 'CANNOT_REMOVE_OWN_ADMIN', 'CARD_DECLINED', 'CONCURRENT_MODIFICATION', 'DUPLICATE_SEAT_IN_REQUEST',
      'EMAIL_ALREADY_REGISTERED', 'EVENT_ALREADY_STARTED', 'EVENT_NOT_BOOKABLE', 'EVENT_NOT_FOUND', 'EVENT_NOT_OPEN',
      'EVENT_NOT_STARTED', 'EVENT_SERVICE_UNAVAILABLE', 'EVENT_START_IN_PAST', 'EVENT_STATUS_FINAL',
      'EVENT_STATUS_TRANSITION_INVALID', 'FORBIDDEN', 'GATEWAY_TIMEOUT', 'IDEMPOTENCY_KEY_REUSED', 'INTERNAL_ERROR',
      'INVALID_CREDENTIALS', 'INVALID_CURRENT_PASSWORD', 'INVALID_REFRESH_TOKEN', 'INVALID_TOKEN', 'LAST_ADMIN',
      'METHOD_NOT_ALLOWED', 'NOT_FOUND', 'PASSWORD_CHANGE_REQUIRED', 'PASSWORD_TOO_COMMON', 'PASSWORD_TOO_LONG',
      'PASSWORD_TOO_SHORT', 'PASSWORD_UNCHANGED', 'PAYMENT_ALREADY_EXISTS', 'PAYMENT_NOT_FOUND', 'PAYMENT_NOT_REFUNDABLE',
      'PAYMENT_PENDING', 'PAYMENT_SERVICE_UNAVAILABLE', 'PROVIDER_NO_ANSWER', 'PROVIDER_UNAVAILABLE', 'RATE_LIMITED',
      'REFUND_FAILED', 'SEAT_ALREADY_BOOKED', 'SEAT_ALREADY_EXISTS', 'SEAT_HOLD_MISMATCH', 'SEAT_LIMIT_REACHED',
      'SEAT_NOT_AVAILABLE', 'SEAT_NOT_FOUND', 'SEAT_SERVICE_UNAVAILABLE', 'SERVICE_UNAVAILABLE', 'TICKET_ALREADY_USED',
      'TICKET_CANCELLED', 'TICKET_ISSUE_FAILED', 'TICKET_ISSUE_REJECTED', 'TICKET_NOT_FOUND', 'TICKET_SERVICE_UNAVAILABLE',
      'UNAUTHORIZED', 'USER_NOT_FOUND', 'VALIDATION_FAILED',
      // made by the site itself from payment answers
      'PAYMENT_FAILED', 'PAYMENT_REFUNDED', 'PAYMENT_REFUND_PENDING', 'PAYMENT_NEEDS_ATTENTION', 'UNEXPECTED_RESPONSE',
    ];
    const missing = codes.filter((code) => !(`error.${code}` in ru));
    expect(missing).toEqual([]);
    for (const code of codes) {
      expect(errorMessage(new ApiError(409, code, 'raw detail'), t, { seat: 'A5' })).not.toContain('raw detail');
    }
  });

  it('falls back by status: 401 asks to log in again, 403 says there is no permission', async () => {
    const { ApiError } = await import('../../api/ApiError');
    const { errorMessage } = await import('./errorMessage');
    expect(errorMessage(new ApiError(401, 'SOMETHING_NEW', 'raw'), t)).toBe(ru['error.UNAUTHORIZED']);
    expect(errorMessage(new ApiError(403, 'SOMETHING_NEW', 'raw'), t)).toBe(ru['error.FORBIDDEN']);
    expect(errorMessage(new ApiError(0, 'SOMETHING_NEW', 'raw'), t)).toBe(ru['error.NETWORK_ERROR']);
  });
});
