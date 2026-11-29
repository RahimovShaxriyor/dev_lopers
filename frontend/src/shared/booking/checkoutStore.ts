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
  /** Bookings whose rollback (cancel) failed: cancelled again when the checkout is opened next time. */
  orphanIds?: number[];
}

const CHECKOUT_PREFIX = 'chipta.checkout.';
/** The seats chosen on the seat map (BookingProvider). */
export const SELECTION_KEY = 'chipta.selection';
/** The name of SELECTION_KEY in older versions: removed on logout too. */
const OLD_SELECTION_KEY = 'chipta.demo.booking';

const key = (eventId: number) => `${CHECKOUT_PREFIX}${eventId}`;
const isIdList = (value: unknown): value is number[] => Array.isArray(value) && value.every(Number.isInteger);

export function loadCheckout(eventId: number): StoredCheckout | null {
  const raw = readStorage(() => sessionStorage, key(eventId));
  if (!raw) {
    return null;
  }
  try {
    const value = JSON.parse(raw) as Partial<StoredCheckout>;
    if (isIdList(value.bookingIds) && typeof value.paymentKeys === 'object' && value.paymentKeys !== null) {
      return {
        bookingIds: value.bookingIds,
        paymentKeys: value.paymentKeys,
        ...(isIdList(value.orphanIds) && value.orphanIds.length > 0 ? { orphanIds: value.orphanIds } : {}),
      };
    }
  } catch {
    // broken value: start again
  }
  return null;
}

export function saveCheckout(eventId: number, checkout: StoredCheckout | null): void {
  writeStorage(() => sessionStorage, key(eventId), checkout ? JSON.stringify(checkout) : null);
}

/** Logout: nothing of the purchase stays on a shared device (selection, bookings, payment keys). */
export function clearCheckoutStorage(): void {
  try {
    const keys = Array.from({ length: sessionStorage.length }, (_, index) => sessionStorage.key(index));
    for (const name of keys) {
      if (name?.startsWith(CHECKOUT_PREFIX)) {
        sessionStorage.removeItem(name);
      }
    }
  } catch {
    // storage blocked: nothing was saved there either
  }
  writeStorage(() => sessionStorage, SELECTION_KEY, null);
  writeStorage(() => sessionStorage, OLD_SELECTION_KEY, null);
}
