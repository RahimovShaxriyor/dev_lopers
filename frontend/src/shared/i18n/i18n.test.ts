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
});
