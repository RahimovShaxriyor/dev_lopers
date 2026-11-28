import { useCallback, useEffect, useRef, useState } from 'react';
import { ApiError, isApiError } from '../../api/ApiError';
import { api } from '../../api/endpoints';
import { serverNow } from '../../api/http';
import type { BookingDto, SeatDto, TicketDto } from '../../api/types';
import { useBooking } from './context';
import { loadCheckout, saveCheckout, type StoredCheckout } from './checkoutStore';
import { earliestPending, paidOutcome } from './outcome';

export type CheckoutStep =
  /** Restoring a checkout started before a page reload. */
  | { step: 'restoring' }
  | { step: 'review' }
  | { step: 'reserving' }
  /** Seats are held (bookings PENDING) until expiresAt (server time). */
  | { step: 'payment'; bookings: BookingDto[]; expiresAt: string }
  | { step: 'paying'; bookings: BookingDto[]; expiresAt: string }
  /** Payment done, the backend is still confirming (it retries by itself). */
  | { step: 'confirming'; bookings: BookingDto[] }
  /** Paid, but the tickets could not be loaded yet: retry, never lose them. */
  | { step: 'ticketsError'; bookings: BookingDto[]; partial: boolean }
  /** {@code partial}: only some seats were paid, the others were released (expired, declined or cancelled). */
  | { step: 'done'; tickets: TicketDto[]; partial: boolean }
  | { step: 'expired' };

export type CheckoutProblem = { error: unknown; seat?: SeatDto } | null;

const CONFIRM_POLL_MS = 3_000;
const CONFIRM_TIMEOUT_MS = 120_000;

/** Answers after which this booking can no longer be paid: stop and look at what was actually paid. */
const TERMINAL_CODES = [
  'BOOKING_EXPIRED',
  'BOOKING_NOT_PAYABLE',
  'BOOKING_NOT_PENDING',
  'BOOKING_ALREADY_CONFIRMED',
  'PAYMENT_REFUNDED',
  'BOOKING_NOT_FOUND',
];

/**
 * The whole purchase:
 * <ol>
 *   <li>reserve the chosen seats: one booking per seat (the backend books one seat at a time). If one seat
 *       fails, the bookings already made are cancelled - reserving is all or nothing;</li>
 *   <li>pay each booking with its own idempotency key (kept across reloads: no double charge);</li>
 *   <li>wait for the confirmation and load the tickets.</li>
 * </ol>
 * Paid bookings are never forgotten: whatever goes wrong later (decline, expiry, cancel), every booking that
 * is CONFIRMED ends up on the ticket screen.
 */
export function useCheckoutFlow(eventId: number) {
  const booking = useBooking();
  const [state, setState] = useState<CheckoutStep>({ step: 'restoring' });
  const [problem, setProblem] = useState<CheckoutProblem>(null);
  const stored = useRef<StoredCheckout | null>(loadCheckout(eventId));
  const alive = useRef(true);
  /** The current step, for async work that started in an earlier render (expiry vs. payment). */
  const currentStep = useRef<CheckoutStep['step']>('restoring');

  useEffect(() => {
    currentStep.current = state.step;
  }, [state.step]);

  useEffect(() => {
    alive.current = true;
    return () => {
      alive.current = false;
    };
  }, []);

  const show = useCallback((next: CheckoutStep) => {
    if (alive.current) {
      setState(next);
    }
  }, []);

  const store = useCallback(
    (next: StoredCheckout | null) => {
      stored.current = next;
      saveCheckout(eventId, next);
    },
    [eventId],
  );

  /** Shows the tickets of the confirmed bookings. The checkout is forgotten only after that worked. */
  const finish = useCallback(
    async (confirmed: BookingDto[], partial: boolean) => {
      try {
        const tickets = await Promise.all(
          confirmed.filter((item) => item.ticketId).map((item) => api.ticket(item.ticketId as string)),
        );
        store(null);
        booking.clear();
        show({ step: 'done', tickets, partial });
      } catch (error) {
        setProblem({ error });
        show({ step: 'ticketsError', bookings: confirmed, partial });
      }
    },
    [booking, show, store],
  );

  /**
   * Ends the checkout from the real state of the bookings (after an error, an expiry or a cancel):
   * unpaid bookings are cancelled, so their seats are free again right away; confirmed ones become tickets;
   * nothing paid -> {@code otherwise}.
   */
  const settle = useCallback(
    async (bookings: BookingDto[], otherwise: CheckoutStep) => {
      await Promise.allSettled(
        bookings.filter((item) => item.status === 'PENDING').map((item) => api.cancelBooking(item.id)),
      );
      const paid = paidOutcome(bookings);
      if (paid) {
        await finish(paid.confirmed, paid.partial);
        return;
      }
      store(null);
      show(otherwise);
    },
    [finish, show, store],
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
      show({ step: 'review' });
      return;
    }
    Promise.all(saved.bookingIds.map((id) => api.booking(id))).then(
      (bookings) => {
        if (bookings.every((item) => item.status === 'CONFIRMED')) {
          void finish(bookings, false);
        } else if (bookings.every((item) => item.status === 'PENDING' || item.status === 'CONFIRMED')) {
          show({ step: 'payment', bookings, expiresAt: earliestPending(bookings, new Date(serverNow()).toISOString()) });
        } else {
          void settle(bookings, { step: 'expired' });
        }
      },
      () => {
        store(null);
        show({ step: 'review' });
      },
    );
  }, [finish, settle, show, store]);

  const reserve = async (selected: readonly SeatDto[]) => {
    setProblem(null);
    show({ step: 'reserving' });
    const created: BookingDto[] = [];
    for (const seat of selected) {
      try {
        created.push(await api.createBooking(seat.id));
      } catch (error) {
        // all or nothing: release what was already reserved
        await Promise.allSettled(created.map((item) => api.cancelBooking(item.id)));
        setProblem({ error, seat });
        show({ step: 'review' });
        return;
      }
    }
    store({ bookingIds: created.map((item) => item.id), paymentKeys: {} });
    show({ step: 'payment', bookings: created, expiresAt: earliestPending(created, new Date(serverNow()).toISOString()) });
  };

  const pay = async (cardToken: string) => {
    if (state.step !== 'payment' || currentStep.current !== 'payment') {
      return;
    }
    currentStep.current = 'paying'; // an expiry that is already running must not end this checkout
    const bookingIds = state.bookings.map((item) => item.id);
    let keys: Record<string, string> = { ...(stored.current?.paymentKeys ?? {}) };
    setProblem(null);
    show({ ...state, step: 'paying' });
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
          if (payment.status === 'REFUNDED' || payment.status === 'REFUND_PENDING') {
            throw new ApiError(409, 'PAYMENT_REFUNDED', payment.failureReason ?? 'Refunded');
          }
        } catch (error) {
          // paid; the backend confirms the booking by itself - checked below
          if (!isApiError(error, 'BOOKING_CONFIRMATION_PENDING')) {
            throw error;
          }
        }
      }
      let bookings = await Promise.all(state.bookings.map((item) => api.booking(item.id)));
      if (bookings.some((item) => item.status === 'PENDING')) {
        show({ step: 'confirming', bookings });
        bookings = await waitUntilSettled(bookings, () => alive.current);
      }
      await settle(bookings, { step: 'expired' });
    } catch (error) {
      if (!alive.current) {
        return;
      }
      setProblem({ error });
      // look at what is really paid before deciding what to show
      const bookings = await Promise.all(state.bookings.map((item) => api.booking(item.id))).catch(() => null);
      if (!bookings) {
        show({ ...state, step: 'payment' }); // nothing is known: let the visitor retry with the same keys
      } else if (isApiError(error) && TERMINAL_CODES.includes(error.code)) {
        await settle(bookings, { step: 'expired' });
      } else if (bookings.every((item) => item.status === 'PENDING' || item.status === 'CONFIRMED')) {
        if (bookings.every((item) => item.status === 'CONFIRMED')) {
          await finish(bookings, false);
        } else {
          show({ step: 'payment', bookings, expiresAt: earliestPending(bookings, new Date(serverNow()).toISOString()) });
        }
      } else {
        await settle(bookings, { step: 'expired' });
      }
    }
  };

  /** Releases the seats that are not paid yet; paid ones are kept and shown as tickets. */
  const cancel = async () => {
    if (state.step !== 'payment') {
      return;
    }
    setProblem(null);
    const bookings = await Promise.all(state.bookings.map((item) => api.booking(item.id))).catch(() => state.bookings);
    await settle(bookings, { step: 'review' }); // settle cancels the unpaid ones
  };

  /**
   * The hold time of the order is over (the timer runs only while waiting for the visitor). The order cannot be
   * completed any more: unpaid seats are released, paid ones are shown as tickets.
   */
  const expire = useCallback(async () => {
    if (state.step !== 'payment') {
      return;
    }
    const bookings = await Promise.all(state.bookings.map((item) => api.booking(item.id))).catch(() => state.bookings);
    if (currentStep.current !== 'payment') {
      return; // the visitor started paying meanwhile: the payment decides
    }
    await settle(bookings, { step: 'expired' });
  }, [settle, state]);

  const retryTickets = () => {
    if (state.step === 'ticketsError') {
      setProblem(null);
      void finish(state.bookings, state.partial);
    }
  };

  return { state, problem, reserve, pay, cancel, expire, retryTickets };
}

/**
 * Polls the bookings until none is PENDING: CONFIRMED (the backend confirmed it) or EXPIRED/CANCELLED
 * (confirmation failed and the money was refunded). Gives up after two minutes.
 */
async function waitUntilSettled(bookings: BookingDto[], stillWaiting: () => boolean): Promise<BookingDto[]> {
  const started = Date.now();
  let current = bookings;
  while (current.some((item) => item.status === 'PENDING')) {
    if (!stillWaiting() || Date.now() - started > CONFIRM_TIMEOUT_MS) {
      throw new ApiError(503, 'SERVICE_UNAVAILABLE', 'Booking confirmation takes too long');
    }
    await new Promise((resolve) => setTimeout(resolve, CONFIRM_POLL_MS));
    current = await Promise.all(current.map((item) => api.booking(item.id)));
  }
  return current;
}
