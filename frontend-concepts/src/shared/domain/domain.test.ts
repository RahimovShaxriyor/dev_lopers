import { describe, expect, it } from 'vitest';
import { DEMO_EVENTS } from '../data/events';
import type { DemoEvent, Seat } from '../types';
import { formatDate, formatMoney, formatTime, splitDuration } from './format';
import { EMPTY_QUERY, filterEvents } from './search';
import { buildSeatMap, MAX_SEATS_PER_ORDER, toggleSeat, totalPrice, zoneOfRow } from './seating';

const event = DEMO_EVENTS[0] as DemoEvent;

describe('demo data', () => {
  it('has unique ids and a "from" price equal to the cheapest zone', () => {
    expect(new Set(DEMO_EVENTS.map((item) => item.id)).size).toBe(DEMO_EVENTS.length);
    for (const item of DEMO_EVENTS) {
      expect(item.minPriceMinor).toBe(Math.min(...item.hall.zones.map((zone) => zone.priceMinor)));
      expect(item.hall.zones.reduce((rows, zone) => rows + zone.rows, 0)).toBe(item.hall.rows);
      expect(Number.isInteger(item.minPriceMinor)).toBe(true);
    }
  });
});

describe('seat map', () => {
  it('is deterministic and covers the whole hall', () => {
    const first = buildSeatMap(event);
    expect(first).toEqual(buildSeatMap(event));
    expect(first).toHaveLength(event.hall.rows * event.hall.seatsPerRow);
    expect(new Set(first.map((seat) => seat.id)).size).toBe(first.length);
    expect(first.some((seat) => seat.status === 'SOLD')).toBe(true);
    expect(first.some((seat) => seat.status === 'AVAILABLE')).toBe(true);
  });

  it('puts the front rows into the first zone', () => {
    expect(zoneOfRow(event.hall.zones, 0).id).toBe('vip');
    expect(zoneOfRow(event.hall.zones, event.hall.rows - 1).id).toBe('balcony');
    expect(() => zoneOfRow(event.hall.zones, event.hall.rows)).toThrow();
  });
});

describe('seat selection rules', () => {
  const seats = buildSeatMap(event);
  const free = seats.filter((seat) => seat.status === 'AVAILABLE');
  const taken = seats.find((seat) => seat.status !== 'AVAILABLE') as Seat;

  it('selects and unselects a free seat', () => {
    const seat = free[0] as Seat;
    const selected = toggleSeat([], seat);
    expect(selected).toEqual({ ok: true, selected: [seat.id] });
    expect(toggleSeat([seat.id], seat)).toEqual({ ok: true, selected: [] });
  });

  it('rejects taken seats and more than the limit', () => {
    expect(toggleSeat([], taken)).toEqual({ ok: false, reason: 'UNAVAILABLE' });
    const full = free.slice(0, MAX_SEATS_PER_ORDER).map((seat) => seat.id);
    expect(toggleSeat(full, free[MAX_SEATS_PER_ORDER] as Seat)).toEqual({ ok: false, reason: 'LIMIT' });
  });

  it('sums prices in whole tiyin', () => {
    expect(totalPrice(free.slice(0, 3))).toBe(free.slice(0, 3).reduce((sum, seat) => sum + seat.priceMinor, 0));
    expect(totalPrice([])).toBe(0);
  });
});

describe('formatting', () => {
  it('formats tiyin as whole so\'m in each language', () => {
    expect(formatMoney(15_000_000, 'ru').replace(/\s/g, ' ')).toBe('150 000 сум');
    expect(formatMoney(15_000_000, 'en')).toBe('UZS 150,000');
    expect(formatMoney(15_000_000, 'uz').replace(/\s/g, ' ')).toMatch(/^150 000 soʻm$/);
  });

  it('shows Tashkent time whatever the computer time zone is', () => {
    // 14:00 UTC = 19:00 in Tashkent (UTC+5)
    expect(formatTime('2027-03-14T14:00:00Z', 'en')).toBe('19:00');
    expect(formatDate('2027-03-14T20:30:00Z', 'en')).toContain('15'); // already the next day in Tashkent
  });

  it('splits a duration', () => {
    expect(splitDuration(150)).toEqual({ hours: 2, minutes: 30 });
  });
});

describe('search', () => {
  it('filters by category and text, sorted by date', () => {
    const concerts = filterEvents(DEMO_EVENTS, { ...EMPTY_QUERY, category: 'concert' }, 'ru');
    expect(concerts.every((item) => item.category === 'concert')).toBe(true);
    const sorted = filterEvents(DEMO_EVENTS, EMPTY_QUERY, 'ru').map((item) => item.startsAt);
    expect(sorted).toEqual([...sorted].sort());
    expect(filterEvents(DEMO_EVENTS, { text: 'самарканд', category: 'all' }, 'ru').map((item) => item.id)).toEqual([4]);
    expect(filterEvents(DEMO_EVENTS, { text: '  JAZZ ', category: 'all' }, 'en').map((item) => item.id)).toEqual([5]);
    expect(filterEvents(DEMO_EVENTS, { text: 'nothing like this', category: 'all' }, 'en')).toEqual([]);
  });
});
