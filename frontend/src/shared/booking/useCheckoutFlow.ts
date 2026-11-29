import { useCallback, useEffect, useRef, useState } from 'react';
import { ApiError, isApiError } from '../../api/ApiError';
import { api } from '../../api/endpoints';
import { serverNow } from '../../api/http';
import type { BookingDto, PaymentDto, SeatDto, TicketDto } from '../../api/types';
import { useBooking } from './context';
import { loadCheckout, saveCheckout, type StoredCheckout } from './checkoutStore';
import { earliestPending, paidOutcome } from './outcome';

export type CheckoutStep =
  /** Restoring a checkout started before a page reload. */
  | { step: 'restoring' }
  /** The saved checkout could not be loaded (network, 5xx, 429): it is kept, the visitor can retry. */
  | { step: 'restoreError' }
  | { step: 'review' }
  | { step: 'reserving' }
  /** Seats are held (bookings PENDING) until expiresAt (server time). */
  | { step: 'payment'; bookings: BookingDto[]; expiresAt: string }
  /** {@code waitingForBank}: the provider has not answered yet (payment PENDING), its answer is being polled. */
  | { step: 'paying'; bookings: BookingDto[]; expiresAt: string; waitingForBank: boolean }
  /** The unpaid bookings are being cancelled: neither paying nor cancelling again is possible meanwhile. */
  | { step: 'cancelling'; bookings: BookingDto[]; expiresAt: string }
  /** Payment done, the backend is still confirming (it retries by itself). */
  | { step: 'confirming'; bookings: BookingDto[] }
  /** Paid, but the tickets could not be loaded yet: retry, never lose them. */
  | { step: 'ticketsError'; bookings: BookingDto[]; partial: boolean }
  /** {@code partial}: only some seats were paid, the others were released (expired, declined or cancelled). */
  | { step: 'done'; tickets: TicketDto[]; partial: boolean }
  /** The backend stopped retrying a charged payment (needsAttention): support finishes it, never pay again. */
  | { step: 'attention' }
  | { step: 'expired' };

export type CheckoutProblem = { error: unknown; seat?: SeatDto } | null;

const CONFIRM_POLL_MS = 3_000;
const CONFIRM_TIMEOUT_MS = 120_000;
/** A PENDING payment: the backend asks the provider again after a minute, so wait a bit longer than that. */
const PAYMENT_POLL_MS = 3_000;
const PAYMENT_TIMEOUT_MS = 90_000;

/** Answers after which this booking can no longer be paid: stop and look at what was actually paid. */
const TERMINAL_CODES = [
  'BOOKING_EXPIRED',
  'BOOKING_NOT_PAYABLE',
  'BOOKING_NOT_PENDING',
  'BOOKING_ALREADY_CONFIRMED',
  'PAYMENT_REFUNDED',
  'PAYMENT_REFUND_PENDING',
  'BOOKING_NOT_FOUND',
  'EVENT_NOT_BOOKABLE',
  'SEAT_HOLD_MISMATCH',
];

/**
 * Why a FAILED payment failed, as an error code with its own text. Nothing was charged in every case:
 * CARD_DECLINED and the "could not start" reasons can be retried (with a new key), the others end the checkout.
 */
const FAILURE_CODES: Record<string, string> = {
  CARD_DECLINED: 'CARD_DECLINED',
  BOOKING_EXPIRED: 'BOOKING_EXPIRED',
  BOOKING_NOT_PAYABLE: 'BOOKING_NOT_PAYABLE',
  BOOKING_NOT_PENDING: 'BOOKING_NOT_PENDING',
  BOOKING_NOT_FOUND: 'BOOKING_NOT_FOUND',
  EVENT_NOT_BOOKABLE: 'EVENT_NOT_BOOKABLE',
  SEAT_HOLD_MISMATCH: 'SEAT_HOLD_MISMATCH',
  BOOKING_SERVICE_UNAVAILABLE: 'BOOKING_SERVICE_UNAVAILABLE',
  PROVIDER_NO_ANSWER: 'PROVIDER_NO_ANSWER',
  PROVIDER_UNAVAILABLE: 'PROVIDER_NO_ANSWER',
};

/** Refusals of POST /payments after which the payment is already FAILED on the server (nothing was charged). */
const START_REFUSED_CODES = ['BOOKING_SERVICE_UNAVAILABLE', 'BOOKING_REJECTED'];

/** A booking that cannot be cancelled any more (already paid, expired, gone) does not need another attempt. */
const isFinalAnswer = (error: unknown) => isApiError(error) && (error.status === 404 || error.status === 409);

/** Cancels the bookings; returns the ids whose cancel did not reach the server (to try again later). */
async function cancelBookings(ids: readonly number[]): Promise<number[]> {
  const results = await Promise.allSettled(ids.map((id) => api.cancelBooking(id)));
  return ids.filter((_, index) => {
    const result = results[index];
    return result?.status === 'rejected' && !isFinalAnswer(result.reason);
  });
}

/**
 * The whole purchase:
 * <ol>
 *   <li>reserve the chosen seats: one booking per seat (the backend books one seat at a time). Each booking is
 *       saved as soon as it exists. If one seat fails, the bookings already made are cancelled - reserving is all
 *       or nothing; a cancel that did not reach the server is repeated the next time the checkout opens;</li>
 *   <li>pay each booking with its own idempotency key (kept across reloads: no double charge). A PENDING payment
 *       (the provider did not answer) is polled; a FAILED one is explained by its failureReason;</li>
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
  /**
   * The current step, changed synchronously by pay/cancel/expire before their first await: whichever starts
   * first owns the checkout, the others see a different step and do nothing (double clicks, timer vs. click).
   */
  const currentStep = useRef<CheckoutStep['step']>('restoring');

  useEffect(() => {
    alive.current = true;
    return () => {
      alive.current = false;
    };
  }, []);

  const show = useCallback((next: CheckoutStep) => {
    currentStep.current = next.step;
    if (alive.current) {
      setState(next);
    }
  }, []);

  /** Saves the checkout; bookings whose cancel failed earlier are kept unless {@code orphanIds} is given. */
  const store = useCallback(
    (next: Omit<StoredCheckout, 'orphanIds'> | null, orphanIds: number[] = stored.current?.orphanIds ?? []) => {
      const empty = !next || (next.bookingIds.length === 0 && Object.keys(next.paymentKeys).length === 0);
      const value: StoredCheckout | null =
        !empty || orphanIds.length > 0
          ? { bookingIds: next?.bookingIds ?? [], paymentKeys: next?.paymentKeys ?? {}, ...(orphanIds.length > 0 ? { orphanIds } : {}) }
          : null;
      stored.current = value;
      saveCheckout(eventId, value);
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
      const notCancelled = await cancelBookings(bookings.filter((item) => item.status === 'PENDING').map((item) => item.id));
      const orphans = [...new Set([...(stored.current?.orphanIds ?? []), ...notCancelled])];
      const paid = paidOutcome(bookings);
      if (paid) {
        store({ bookingIds: paid.confirmed.map((item) => item.id), paymentKeys: {} }, orphans);
        await finish(paid.confirmed, paid.partial);
        return;
      }
      store(null, orphans);
      show(otherwise);
    },
    [finish, show, store],
  );

  /** Continues a checkout that was started before a reload, and cancels bookings left over from a failed rollback. */
  const restore = useCallback(async () => {
    const saved = stored.current;
    if (saved?.orphanIds?.length) {
      store({ bookingIds: saved.bookingIds, paymentKeys: saved.paymentKeys }, await cancelBookings(saved.orphanIds));
    }
    if (!saved || saved.bookingIds.length === 0) {
      show({ step: 'review' });
      return;
    }
    let bookings: BookingDto[];
    try {
      bookings = await Promise.all(saved.bookingIds.map((id) => api.booking(id)));
    } catch (error) {
      if (isApiError(error) && error.status === 404) {
        store(null); // not this visitor's bookings (booking-service answers 404 for another account's): start again
        show({ step: 'review' });
      } else {
        setProblem({ error }); // temporary (network, 5xx, 429) or 403 (blocked, password change): keep it, retry later
        show({ step: 'restoreError' });
      }
      return;
    }
    if (bookings.every((item) => item.status === 'CONFIRMED')) {
      await finish(bookings, false);
    } else if (bookings.every((item) => item.status === 'PENDING' || item.status === 'CONFIRMED')) {
      show({ step: 'payment', bookings, expiresAt: earliestPending(bookings, new Date(serverNow()).toISOString()) });
    } else {
      await settle(bookings, { step: 'expired' });
    }
  }, [finish, settle, show, store]);

  // only once, when the page opens (finish/store change identity when the selection is cleared;
  // that must not restart the checkout)
  const restored = useRef(false);
  useEffect(() => {
    if (!restored.current) {
      restored.current = true;
      void restore();
    }
  }, [restore]);

  const retryRestore = () => {
    if (currentStep.current === 'restoreError') {
      setProblem(null);
      show({ step: 'restoring' });
      void restore();
    }
  };

  const reserve = async (selected: readonly SeatDto[]) => {
    if (currentStep.current !== 'review' && currentStep.current !== 'expired') {
      return;
    }
    setProblem(null);
    show({ step: 'reserving' });
    const created: BookingDto[] = [];
    for (const seat of selected) {
      try {
        created.push(await api.createBooking(seat.id));
        // saved at once: a reload (or a lost rollback) never forgets a booking that holds a seat
        store({ bookingIds: created.map((item) => item.id), paymentKeys: {} });
      } catch (error) {
        // all or nothing: release what was already reserved; failed cancels are repeated on the next visit
        const notCancelled = await cancelBookings(created.map((item) => item.id));
        store(null, [...new Set([...(stored.current?.orphanIds ?? []), ...notCancelled])]);
        setProblem({ error, seat });
        show({ step: 'review' });
        return;
      }
    }
    show({ step: 'payment', bookings: created, expiresAt: earliestPending(created, new Date(serverNow()).toISOString()) });
  };

  const pay = async (cardToken: string) => {
    if (state.step !== 'payment' || currentStep.current !== 'payment') {
      return;
    }
    const order = state;
    const bookingIds = order.bookings.map((item) => item.id);
    let keys: Record<string, string> = { ...(stored.current?.paymentKeys ?? {}) };
    let attentionId: number | null = null;
    const dropKey = (keyName: string) => {
      keys = Object.fromEntries(Object.entries(keys).filter(([name]) => name !== keyName)); // a new attempt needs a new key
      store({ bookingIds, paymentKeys: keys });
    };
    setProblem(null);
    show({ ...order, step: 'paying', waitingForBank: false });
    try {
      for (const item of order.bookings) {
        if (item.status === 'CONFIRMED') {
          continue;
        }
        const keyName = String(item.id);
        const idempotencyKey = keys[keyName] ?? crypto.randomUUID();
        keys = { ...keys, [keyName]: idempotencyKey };
        store({ bookingIds, paymentKeys: keys }); // saved before the call: a retry after a lost answer reuses it
        attentionId = item.id;
        try {
          let payment = await api.pay(item.id, cardToken, idempotencyKey);
          if (payment.status === 'PENDING') {
            show({ ...order, step: 'paying', waitingForBank: true });
            payment = await waitForPayment(payment, () => alive.current);
            show({ ...order, step: 'paying', waitingForBank: false });
          }
          if (payment.status === 'FAILED') {
            dropKey(keyName);
          }
          checkPayment(payment);
        } catch (error) {
          // the backend refused to start the payment and marked it FAILED: replaying this key would only repeat that
          if (isApiError(error) && (TERMINAL_CODES.includes(error.code) || START_REFUSED_CODES.includes(error.code))) {
            dropKey(keyName);
          }
          // paid; the backend confirms the booking by itself - checked below
          if (!isApiError(error, 'BOOKING_CONFIRMATION_PENDING')) {
            throw error;
          }
        }
      }
      let bookings = await Promise.all(order.bookings.map((item) => api.booking(item.id)));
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
      if (isApiError(error, 'PAYMENT_NEEDS_ATTENTION')) {
        // money was taken but the backend gave up: support decides; paying again must not be possible.
        // The other unpaid seats of the order are released; paid ones are in the account (link on the screen).
        const others = order.bookings.filter((item) => item.id !== attentionId && item.status === 'PENDING');
        const notCancelled = await cancelBookings(others.map((item) => item.id));
        store(null, [...new Set([...(stored.current?.orphanIds ?? []), ...notCancelled])]);
        booking.clear();
        show({ step: 'attention' });
        return;
      }
      // look at what is really paid before deciding what to show
      const bookings = await Promise.all(order.bookings.map((item) => api.booking(item.id))).catch(() => null);
      if (!bookings) {
        show({ ...order, step: 'payment' }); // nothing is known: let the visitor retry with the same keys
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

  /** Releases the seats that are not paid yet; paid ones are kept and shown as tickets. Safe to click twice. */
  const cancel = async () => {
    if (state.step !== 'payment' || currentStep.current !== 'payment') {
      return;
    }
    const order = state;
    setProblem(null);
    show({ ...order, step: 'cancelling' });
    let bookings: BookingDto[];
    try {
      bookings = await Promise.all(order.bookings.map((item) => api.booking(item.id)));
    } catch (error) {
      // never decide on old statuses: a booking may have been paid meanwhile
      setProblem({ error });
      show(order);
      return;
    }
    await settle(bookings, { step: 'review' }); // settle cancels the unpaid ones
  };

  /**
   * The hold time of the order is over (the timer runs only while waiting for the visitor). The order cannot be
   * completed any more: unpaid seats are released, paid ones are shown as tickets.
   */
  const expire = useCallback(async () => {
    if (state.step !== 'payment' || currentStep.current !== 'payment') {
      return;
    }
    show({ ...state, step: 'cancelling' }); // from now on pay and cancel are refused
    let bookings: BookingDto[];
    try {
      bookings = await Promise.all(state.bookings.map((item) => api.booking(item.id)));
    } catch (error) {
      // never decide on old statuses (a booking may have been paid); the checkout stays saved, retry restores it
      setProblem({ error });
      show({ step: 'restoreError' });
      return;
    }
    await settle(bookings, { step: 'expired' });
  }, [settle, show, state]);

  const retryTickets = () => {
    if (state.step === 'ticketsError') {
      setProblem(null);
      void finish(state.bookings, state.partial);
    }
  };

  return { state, problem, reserve, pay, cancel, expire, retryTickets, retryRestore };
}

/** Turns a final payment answer that is not a success into the error the checkout shows. */
function checkPayment(payment: PaymentDto) {
  if (payment.needsAttention && !payment.bookingConfirmed && payment.status !== 'FAILED' && payment.status !== 'REFUNDED') {
    throw new ApiError(409, 'PAYMENT_NEEDS_ATTENTION', 'The payment needs a look from support');
  }
  if (payment.status === 'FAILED') {
    const code = FAILURE_CODES[payment.failureReason ?? ''] ?? 'PAYMENT_FAILED';
    throw new ApiError(code === 'CARD_DECLINED' ? 402 : 409, code, payment.failureReason ?? 'Payment failed');
  }
  if (payment.status === 'REFUND_PENDING') {
    throw new ApiError(409, 'PAYMENT_REFUND_PENDING', payment.failureReason ?? 'Refund in progress');
  }
  if (payment.status === 'REFUNDED') {
    throw new ApiError(409, 'PAYMENT_REFUNDED', payment.failureReason ?? 'Refunded');
  }
}

const sleep = (ms: number) => new Promise((resolve) => setTimeout(resolve, ms));

/**
 * The provider did not answer (PENDING): polls the payment until it has a final status. Gives up after
 * PAYMENT_TIMEOUT_MS with PAYMENT_PENDING - the key is kept, so paying again only asks for the same payment.
 */
async function waitForPayment(payment: PaymentDto, stillWaiting: () => boolean): Promise<PaymentDto> {
  const started = Date.now();
  let current = payment;
  while (current.status === 'PENDING') {
    if (!stillWaiting() || Date.now() - started > PAYMENT_TIMEOUT_MS) {
      throw new ApiError(202, 'PAYMENT_PENDING', 'The bank has not answered yet');
    }
    await sleep(PAYMENT_POLL_MS);
    try {
      current = await api.payment(current.id);
    } catch (error) {
      if (isApiError(error) && error.status > 0 && error.status < 500 && error.status !== 429) {
        throw error;
      }
      // a short outage while waiting: keep polling
    }
  }
  return current;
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
    await sleep(CONFIRM_POLL_MS);
    current = await Promise.all(current.map((item) => api.booking(item.id)));
  }
  return current;
}
