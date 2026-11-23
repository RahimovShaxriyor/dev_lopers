import { describe, expect, it } from 'vitest';
import type { BookingDto } from '../../api/types';
import { earliestPending, paidOutcome } from './outcome';

const booking = (id: number, status: BookingDto['status'], expiresAt = '2027-01-01T10:00:00Z'): BookingDto => ({
  id,
  userId: 'u',
  eventId: 1,
  seatId: id,
  amountMinor: 100,
  currency: 'UZS',
  status,
  expiresAt,
  paymentId: null,
  ticketId: status === 'CONFIRMED' ? `t-${id}` : null,
});

describe('paidOutcome', () => {
  it('never loses a paid booking', () => {
    expect(paidOutcome([booking(1, 'CONFIRMED'), booking(2, 'EXPIRED')])).toEqual({
      confirmed: [booking(1, 'CONFIRMED')],
      partial: true,
    });
    expect(paidOutcome([booking(1, 'CONFIRMED'), booking(2, 'CANCELLED')])?.partial).toBe(true);
    expect(paidOutcome([booking(1, 'CONFIRMED'), booking(2, 'CONFIRMED')])?.partial).toBe(false);
  });

  it('is null when nothing was paid', () => {
    expect(paidOutcome([booking(1, 'EXPIRED'), booking(2, 'PENDING')])).toBeNull();
    expect(paidOutcome([])).toBeNull();
  });
});

describe('earliestPending', () => {
  it('uses only bookings that still wait for payment', () => {
    const bookings = [
      booking(1, 'CONFIRMED', '2027-01-01T09:00:00Z'),
      booking(2, 'PENDING', '2027-01-01T10:05:00Z'),
      booking(3, 'PENDING', '2027-01-01T10:02:00Z'),
    ];
    expect(earliestPending(bookings, 'x')).toBe('2027-01-01T10:02:00Z');
    expect(earliestPending([booking(1, 'CONFIRMED')], 'fallback')).toBe('fallback');
  });
});
