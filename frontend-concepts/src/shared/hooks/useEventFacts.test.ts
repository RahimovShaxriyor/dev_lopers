import { describe, expect, it } from 'vitest';
import { interpolate } from '../i18n/interpolate';
import { ru } from '../i18n/messages.ru';
import { formatDuration } from './useEventFacts';

const t = (key: keyof typeof ru, params?: Record<string, string | number>) => interpolate(ru[key], params);

describe('formatDuration', () => {
  it('drops the zero part', () => {
    expect(formatDuration(120, t)).toBe('2 ч');
    expect(formatDuration(45, t)).toBe('45 мин');
    expect(formatDuration(150, t)).toBe('2 ч 30 мин');
  });
});
