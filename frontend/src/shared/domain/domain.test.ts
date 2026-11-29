import { describe, expect, it } from 'vitest';
import type { EventDto, SeatDto } from '../../api/types';
import { safeNext } from '../../auth/safeNext';
import { formatDate, formatMoney, formatTime } from './format';
import { paletteFor } from './palette';
import { filterEvents, upcomingEvents } from './search';
import { groupByRow, MAX_SEATS_PER_ORDER, priceTiers, tierRank, toggleSeat, totalPrice } from './seating';

const seat = (id: number, row: string, number: number, priceMinor: number, status: SeatDto['status'] = 'AVAILABLE'): SeatDto => ({
  id,
  eventId: 1,
  rowLabel: row,
  seatNumber: number,
  priceMinor,
  currency: 'UZS',
  status,
  heldUntil: null,
});

const event = (id: number, title: string, venue: string, startsAt: string): EventDto => ({
  id,
  title,
  description: null,
  venue,
  startsAt,
  status: 'PUBLISHED',
});

describe('seating', () => {
  const seats = [seat(3, 'B', 2, 100), seat(1, 'A', 2, 300), seat(2, 'A', 1, 300), seat(4, 'AA', 1, 100, 'SOLD'), seat(5, 'B', 1, 200)];

  it('groups rows in natural order and seats by number', () => {
    expect(groupByRow(seats).map(([row, items]) => [row, items.map((item) => item.seatNumber)])).toEqual([
      ['A', [1, 2]],
      ['AA', [1]],
      ['B', [1, 2]],
    ]);
  });

  it('makes price tiers, most expensive first', () => {
    const tiers = priceTiers(seats);
    expect(tiers.map((tier) => tier.priceMinor)).toEqual([300, 200, 100]);
    expect(tierRank(tiers, seats[0] as SeatDto)).toBe(2);
  });

  it('follows the selection rules', () => {
    expect(toggleSeat([], seats[0] as SeatDto)).toEqual({ ok: true, selected: [3] });
    expect(toggleSeat([3], seats[0] as SeatDto)).toEqual({ ok: true, selected: [] });
    expect(toggleSeat([], seats[3] as SeatDto)).toEqual({ ok: false, reason: 'UNAVAILABLE' });
    const full = Array.from({ length: MAX_SEATS_PER_ORDER }, (_, index) => 100 + index);
    expect(toggleSeat(full, seats[0] as SeatDto)).toEqual({ ok: false, reason: 'LIMIT' });
    expect(totalPrice(seats.slice(0, 2))).toBe(400);
  });
});

describe('search and palette', () => {
  const events = [
    event(2, 'Jazz Night', 'Sky Terrace', '2027-06-05T15:30:00Z'),
    event(1, 'Rock Fest', 'Grand Hall', '2027-03-14T14:00:00Z'),
  ];

  it('filters by title or venue, nearest first', () => {
    expect(filterEvents(events, '').map((item) => item.id)).toEqual([1, 2]);
    expect(filterEvents(events, ' jazz ').map((item) => item.id)).toEqual([2]);
    expect(filterEvents(events, 'grand').map((item) => item.id)).toEqual([1]);
    expect(filterEvents(events, 'nothing')).toEqual([]);
  });

  it('offers only published events that have not started yet', () => {
    const now = Date.parse('2027-04-01T00:00:00Z');
    const list = [
      ...events,
      event(3, 'Started', 'Hall', '2027-03-31T23:00:00Z'),
      { ...event(4, 'Cancelled', 'Hall', '2027-05-01T00:00:00Z'), status: 'CANCELLED' as const },
    ];
    expect(upcomingEvents(list, now).map((item) => item.id)).toEqual([2]);
  });

  it('gives every event a stable palette', () => {
    expect(paletteFor(7)).toEqual(paletteFor(7));
    expect(paletteFor(-3)).toBeDefined();
  });
});

describe('formatting', () => {
  it('formats tiyin as whole so\'m in each language', () => {
    expect(formatMoney(15_000_000, 'ru').replace(/\s/g, ' ')).toBe('150 000 сум');
    expect(formatMoney(15_000_000, 'en')).toBe('UZS 150,000');
    expect(formatMoney(15_000_000, 'uz').replace(/\s/g, ' ')).toBe('150 000 soʻm');
  });

  it('shows another currency from the API with its own symbol and minor units', () => {
    expect(formatMoney(12_345, 'en', 'USD')).toBe('US$123.45');
    expect(formatMoney(15_000_000, 'en', 'UZS')).toBe('UZS 150,000');
    expect(formatMoney(500, 'en', 'not-a-code')).toBe('UZS 5');
  });

  it('shows Tashkent time whatever the computer time zone is', () => {
    expect(formatTime('2027-03-14T14:00:00Z', 'en')).toBe('19:00');
    expect(formatDate('2027-03-14T20:30:00Z', 'en')).toContain('15');
  });
});

describe('safeNext', () => {
  const origin = 'https://chipta.example';

  it('only allows local paths', () => {
    expect(safeNext('/events/1/checkout?x=1', origin)).toBe('/events/1/checkout?x=1');
    expect(safeNext('//evil.example', origin)).toBe('/');
    expect(safeNext('/\\evil.example', origin)).toBe('/');
    expect(safeNext('/\t/evil.example', origin)).toBe('/');
    expect(safeNext('https://evil.example', origin)).toBe('/');
    expect(safeNext(null, origin)).toBe('/');
  });
});
