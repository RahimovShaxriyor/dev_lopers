import { useCallback, useEffect, useRef, useState } from 'react';
import { ApiError, isApiError } from '../../api/ApiError';
import { api } from '../../api/endpoints';
import type { BookingDto, SeatDto, TicketDto } from '../../api/types';
import { useBooking } from './context';
import { loadCheckout, saveCheckout, type StoredCheckout } from './checkoutStore';

export type CheckoutStep =
  /** Restoring a checkout started before a page reload. */
  | { step: 'restoring' }
  | { step: 'review' }
  | { step: 'reserving' }
  /** Seats are held (bookings PENDING) until expiresAt. */
  | { step: 'payment'; bookings: BookingDto[]; expiresAt: string }
  | { step: 'paying'; bookings: BookingDto[]; expiresAt: string }
  /** Payment done, the backend is still confirming (it retries by itself). */
  | { step: 'confirming'; bookings: BookingDto[] }
  | { step: 'done'; tickets: TicketDto[] }
  | { step: 'expired' };

export type CheckoutProblem = { error: unknown; seat?: SeatDto } | null;

const CONFIRM_POLL_MS = 3_000;
const CONFIRM_TIMEOUT_MS = 120_000;

/**
 * The whole purchase: reserve the chosen seats (one booking per seat, as the backend books one seat at a
 * time), pay each booking, wait for confirmation and load the tickets. If one seat cannot be reserved,
 * the bookings already made are cancelled, so the visitor never keeps half an order.
 */
export function useCheckoutFlow(eventId: number, seats: readonly SeatDto[]) {
  const booking = useBooking();
  const [state, setState] = useState<CheckoutStep>({ step: 'restoring' });
  const [problem, setProblem] = useState<CheckoutProblem>(null);
  const stored = useRef<StoredCheckout | null>(loadCheckout(eventId));
  const alive = useRef(true);

  useEffect(() => {
    alive.current = true;
    return () => {
      alive.current = false;
    };
  }, []);

  const store = useCallback(
    (next: StoredCheckout | null) => {
      stored.current = next;
      saveCheckout(eventId, next);
    },
    [eventId],
  );

  const finish = useCallback(
    async (bookings: BookingDto[]) => {
      const tickets = await Promise.all(
        bookings.filter((item) => item.ticketId).map((item) => api.ticket(item.ticketId as string)),
      );
      store(null);
      booking.clear();
      if (alive.current) {
        setState({ step: 'done', tickets });
      }
    },
    [booking, store],
  );

  // continue a checkout that was started before a reload - only once, when the page opens
  // (finish/store change identity when the selection is cleared; that must not restart the checkout)
  const restored = useRef(false);
  useEffect(() => {
    if (restored.current) {
      return;
    }
    restored.current = true;
    const saved = stored.current;
    if (!saved || saved.bookingIds.length === 0) {
      setState({ step: 'review' });
      return;
    }
    Promise.all(saved.bookingIds.map((id) => api.booking(id))).then(
      (bookings) => {
        if (!alive.current) {
          return;
        }
        if (bookings.every((item) => item.status === 'CONFIRMED')) {
          void finish(bookings);
        } else if (bookings.every((item) => item.status === 'PENDING' || item.status === 'CONFIRMED')) {
          setState({ step: 'payment', bookings, expiresAt: earliest(bookings) });
        } else {
          store(null);
          setState({ step: 'review' });
        }
      },
      () => {
        store(null);
        if (alive.current) {
          setState({ step: 'review' });
        }
      },
    );
  }, [finish, store]);

  const reserve = async (selected: readonly SeatDto[]) => {
    setProblem(null);
    setState({ step: 'reserving' });
    const created: BookingDto[] = [];
    for (const seat of selected) {
      try {
        created.push(await api.createBooking(seat.id));
      } catch (error) {
        // all or nothing: release what was already reserved
        await Promise.allSettled(created.map((item) => api.cancelBooking(item.id)));
        if (alive.current) {
          setProblem({ error, seat });
          setState({ step: 'review' });
        }
        return;
      }
    }
    store({ bookingIds: created.map((item) => item.id), paymentKeys: {} });
    if (alive.current) {
      setState({ step: 'payment', bookings: created, expiresAt: earliest(created) });
    }
  };

  const pay = async (cardToken: string) => {
    if (state.step !== 'payment') {
      return;
    }
    const bookingIds = state.bookings.map((item) => item.id);
    let keys: Record<string, string> = { ...(stored.current?.paymentKeys ?? {}) };
    setProblem(null);
    setState({ ...state, step: 'paying' });
    let waitForConfirmation = false;
    try {
      for (const item of state.bookings) {
        if (item.status === 'CONFIRMED') {
          continue;
        }
        const keyName = String(item.id);
        const idempotencyKey = keys[keyName] ?? crypto.randomUUID();
        keys = { ...keys, [keyName]: idempotencyKey };
        store({ bookingIds, paymentKeys: keys }); // saved before the call: a retry after a lost answer reuses it
        try {
          const payment = await api.pay(item.id, cardToken, idempotencyKey);
          if (payment.status === 'FAILED') {
            keys = Object.fromEntries(Object.entries(keys).filter(([name]) => name !== keyName)); // a new attempt needs a new key
            store({ bookingIds, paymentKeys: keys });
            throw new ApiError(402, 'CARD_DECLINED', payment.failureReason ?? 'Declined');
          }
          if (payment.status === 'REFUNDED') {
            throw new ApiError(409, 'PAYMENT_REFUNDED', payment.failureReason ?? 'Refunded');
          }
          if (!payment.bookingConfirmed) {
            waitForConfirmation = true;
          }
        } catch (error) {
          if (isApiError(error, 'BOOKING_CONFIRMATION_PENDING')) {
            waitForConfirmation = true; // paid; the backend will confirm the booking by itself
          } else {
            throw error;
          }
        }
      }
      const bookings = await Promise.all(state.bookings.map((item) => api.booking(item.id)));
      if (waitForConfirmation || bookings.some((item) => item.status !== 'CONFIRMED')) {
        if (alive.current) {
          setState({ step: 'confirming', bookings });
        }
        await finish(await waitUntilConfirmed(bookings, () => alive.current));
      } else {
        await finish(bookings);
      }
    } catch (error) {
      if (!alive.current) {
        return;
      }
      setProblem({ error });
      if (isApiError(error, 'BOOKING_EXPIRED') || isApiError(error, 'PAYMENT_REFUNDED')) {
        store(null);
        setState({ step: 'expired' });
      } else {
        const bookings = await Promise.all(state.bookings.map((item) => api.booking(item.id))).catch(
          () => state.bookings,
        );
        setState({ step: 'payment', bookings, expiresAt: earliest(bookings) });
      }
    }
  };

  /** Releases the held seats and goes back to the seat map. */
  const cancel = async () => {
    if (state.step === 'payment') {
      await Promise.allSettled(
        state.bookings.filter((item) => item.status === 'PENDING').map((item) => api.cancelBooking(item.id)),
      );
    }
    store(null);
    setProblem(null);
    setState({ step: 'review' });
  };

  const expire = useCallback(() => {
    store(null);
    setState({ step: 'expired' });
  }, [store]);

  return { state, problem, reserve, pay, cancel, expire, seats };
}

function earliest(bookings: readonly BookingDto[]): string {
  return bookings.map((item) => item.expiresAt).sort()[0] ?? new Date().toISOString();
}

/** Polls the bookings until the backend has confirmed all of them (it retries confirmation by itself). */
async function waitUntilConfirmed(bookings: BookingDto[], stillWaiting: () => boolean): Promise<BookingDto[]> {
  const started = Date.now();
  let current = bookings;
  while (current.some((item) => item.status !== 'CONFIRMED')) {
    if (!stillWaiting() || Date.now() - started > CONFIRM_TIMEOUT_MS) {
      throw new ApiError(503, 'SERVICE_UNAVAILABLE', 'Booking confirmation takes too long');
    }
    await new Promise((resolve) => setTimeout(resolve, CONFIRM_POLL_MS));
    current = await Promise.all(current.map((item) => api.booking(item.id)));
  }
  return current;
}
