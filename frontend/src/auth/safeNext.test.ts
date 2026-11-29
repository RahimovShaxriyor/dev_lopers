import { describe, expect, it } from 'vitest';
import { safeNext } from './safeNext';

const ORIGIN = 'https://chipta.uz';

describe('safeNext', () => {
  it('keeps addresses of this site with their query and hash', () => {
    expect(safeNext('/events/5/checkout', ORIGIN)).toBe('/events/5/checkout');
    expect(safeNext('/account?tab=tickets#list', ORIGIN)).toBe('/account?tab=tickets#list');
  });

  it.each([
    null,
    '',
    'https://evil.example/',
    '//evil.example',
    '/\\evil.example',
    '/\t/evil.example',
    'javascript:alert(1)',
    'events/5',
  ])('sends %j to the home page', (value) => {
    expect(safeNext(value, ORIGIN)).toBe('/');
  });
});
