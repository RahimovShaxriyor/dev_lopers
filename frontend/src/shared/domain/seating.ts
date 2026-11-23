import type { SeatDto } from '../../api/types';
import type { PriceTier } from '../types';

/** One order may contain at most this many seats (each seat is a separate booking in the backend). */
export const MAX_SEATS_PER_ORDER = 6;

/** Distinct prices, most expensive first. */
export function priceTiers(seats: readonly SeatDto[]): PriceTier[] {
  const prices = [...new Set(seats.map((seat) => seat.priceMinor))].sort((a, b) => b - a);
  return prices.map((priceMinor, rank) => ({ priceMinor, rank }));
}

export function tierRank(tiers: readonly PriceTier[], seat: SeatDto): number {
  return tiers.find((tier) => tier.priceMinor === seat.priceMinor)?.rank ?? 0;
}

/** Rows in natural order (A, B, ... AA) with seats sorted by number. */
export function groupByRow(seats: readonly SeatDto[]): [string, SeatDto[]][] {
  const rows = new Map<string, SeatDto[]>();
  for (const seat of seats) {
    const row = rows.get(seat.rowLabel) ?? [];
    row.push(seat);
    rows.set(seat.rowLabel, row);
  }
  return [...rows.entries()]
    .sort(([a], [b]) => a.localeCompare(b, 'en', { numeric: true }))
    .map(([label, row]) => [label, row.sort((x, y) => x.seatNumber - y.seatNumber)]);
}

export type ToggleResult = { ok: true; selected: number[] } | { ok: false; reason: 'UNAVAILABLE' | 'LIMIT' };

/** Adds or removes a seat from the selection, following the booking rules. */
export function toggleSeat(selected: readonly number[], seat: SeatDto): ToggleResult {
  if (selected.includes(seat.id)) {
    return { ok: true, selected: selected.filter((id) => id !== seat.id) };
  }
  if (seat.status !== 'AVAILABLE') {
    return { ok: false, reason: 'UNAVAILABLE' };
  }
  if (selected.length >= MAX_SEATS_PER_ORDER) {
    return { ok: false, reason: 'LIMIT' };
  }
  return { ok: true, selected: [...selected, seat.id] };
}

/** Sum in tiyin (integers only: no rounding errors). */
export function totalPrice(items: readonly { priceMinor: number }[]): number {
  return items.reduce((sum, item) => sum + item.priceMinor, 0);
}

export function seatLabel(seat: Pick<SeatDto, 'rowLabel' | 'seatNumber'>): string {
  return `${seat.rowLabel}${seat.seatNumber}`;
}
