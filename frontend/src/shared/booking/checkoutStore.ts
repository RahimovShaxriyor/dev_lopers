import { readStorage, writeStorage } from '../storage';

/**
 * Bookings of the checkout in progress, kept in sessionStorage: after a page reload the visitor continues
 * paying the same bookings instead of creating new ones. The idempotency key of each payment is kept too,
 * so repeating a payment after a lost answer never charges twice.
 */
export interface StoredCheckout {
  bookingIds: number[];
  /** bookingId -> Idempotency-Key of its current payment attempt. */
  paymentKeys: Record<string, string>;
}

const key = (eventId: number) => `chipta.checkout.${eventId}`;

export function loadCheckout(eventId: number): StoredCheckout | null {
  const raw = readStorage(() => sessionStorage, key(eventId));
  if (!raw) {
    return null;
  }
  try {
    const value = JSON.parse(raw) as Partial<StoredCheckout>;
    if (Array.isArray(value.bookingIds) && value.bookingIds.every(Number.isInteger) && typeof value.paymentKeys === 'object') {
      return { bookingIds: value.bookingIds, paymentKeys: value.paymentKeys ?? {} };
    }
  } catch {
    // broken value: start again
  }
  return null;
}

export function saveCheckout(eventId: number, checkout: StoredCheckout | null): void {
  writeStorage(() => sessionStorage, key(eventId), checkout ? JSON.stringify(checkout) : null);
}
