import type { BookingDto } from '../../api/types';

/**
 * What a checkout ends with, from the real state of its bookings: the paid (CONFIRMED) ones always become
 * tickets; {@code partial} when some seats were not paid. {@code null} when nothing was paid.
 */
export function paidOutcome(bookings: readonly BookingDto[]): { confirmed: BookingDto[]; partial: boolean } | null {
  const confirmed = bookings.filter((item) => item.status === 'CONFIRMED');
  return confirmed.length === 0 ? null : { confirmed, partial: confirmed.length < bookings.length };
}

/** The deadline of the order: the earliest expiry among the bookings that still wait for payment. */
export function earliestPending(bookings: readonly BookingDto[], fallback: string): string {
  return (
    bookings
      .filter((item) => item.status === 'PENDING')
      .map((item) => item.expiresAt)
      .sort()[0] ?? fallback
  );
}
