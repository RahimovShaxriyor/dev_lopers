import type { DemoEvent, Seat, SeatStatus, SeatZone } from '../types';
import { seededRandom } from './random';

/** A demo order may contain at most this many seats. */
export const MAX_SEATS_PER_ORDER = 6;

const ROW_LABELS = 'ABCDEFGHIJKLMNOP';

/** Share of seats that are already sold or held in the demo, so the map looks realistic. */
const SOLD_SHARE = 0.28;
const HELD_SHARE = 0.05;

/**
 * Builds the demo seat map of an event. Row A is closest to the stage. The result is deterministic
 * (seeded by the event id), so the same seats are taken on every visit.
 */
export function buildSeatMap(event: DemoEvent): Seat[] {
  const random = seededRandom(event.id * 7919);
  const seats: Seat[] = [];
  for (let row = 0; row < event.hall.rows; row++) {
    const zone = zoneOfRow(event.hall.zones, row);
    for (let number = 1; number <= event.hall.seatsPerRow; number++) {
      seats.push({
        id: event.id * 10_000 + row * 100 + number,
        eventId: event.id,
        rowLabel: ROW_LABELS.charAt(row),
        seatNumber: number,
        priceMinor: zone.priceMinor,
        currency: 'UZS',
        status: randomStatus(random()),
        zone: zone.id,
      });
    }
  }
  return seats;
}

export function zoneOfRow(zones: readonly SeatZone[], row: number): SeatZone {
  let firstRowOfZone = 0;
  for (const zone of zones) {
    if (row < firstRowOfZone + zone.rows) {
      return zone;
    }
    firstRowOfZone += zone.rows;
  }
  throw new Error(`Row ${row} is outside of the hall`);
}

function randomStatus(value: number): SeatStatus {
  if (value < SOLD_SHARE) {
    return 'SOLD';
  }
  return value < SOLD_SHARE + HELD_SHARE ? 'HELD' : 'AVAILABLE';
}

export function groupByRow(seats: readonly Seat[]): Map<string, Seat[]> {
  const rows = new Map<string, Seat[]>();
  for (const seat of seats) {
    const row = rows.get(seat.rowLabel) ?? [];
    row.push(seat);
    rows.set(seat.rowLabel, row);
  }
  return rows;
}

export type ToggleResult = { ok: true; selected: number[] } | { ok: false; reason: 'UNAVAILABLE' | 'LIMIT' };

/** Adds or removes a seat from the selection, following the demo booking rules. */
export function toggleSeat(selected: readonly number[], seat: Seat): ToggleResult {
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
export function totalPrice(seats: readonly Seat[]): number {
  return seats.reduce((sum, seat) => sum + seat.priceMinor, 0);
}

export function seatLabel(seat: Seat): string {
  return `${seat.rowLabel}${seat.seatNumber}`;
}
