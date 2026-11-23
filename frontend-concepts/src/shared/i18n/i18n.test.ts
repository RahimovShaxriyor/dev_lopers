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
