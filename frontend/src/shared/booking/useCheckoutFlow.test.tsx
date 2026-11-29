// @vitest-environment jsdom
import { act, cleanup, renderHook } from '@testing-library/react';
import type { ReactNode } from 'react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiError } from '../../api/ApiError';
import type { BookingDto, PaymentDto, SeatDto } from '../../api/types';
import { BookingContext, type Booking } from './context';
import { useCheckoutFlow } from './useCheckoutFlow';

const api = vi.hoisted(() => ({
  booking: vi.fn(),
  createBooking: vi.fn(),
  cancelBooking: vi.fn(),
  pay: vi.fn(),
  payment: vi.fn(),
  ticket: vi.fn(),
}));
vi.mock('../../api/endpoints', () => ({ api }));

const EVENT = 1;
const STORAGE = `chipta.checkout.${EVENT}`;

const booking = (id: number, status: BookingDto['status'] = 'PENDING'): BookingDto => ({
  id,
  userId: 'u',
  eventId: EVENT,
  seatId: id * 10,
  amountMinor: 100,
  currency: 'UZS',
  status,
  expiresAt: '2099-01-01T10:00:00Z',
  paymentId: null,
  ticketId: status === 'CONFIRMED' ? `t-${id}` : null,
});

const payment = (status: PaymentDto['status'], extra: Partial<PaymentDto> = {}): PaymentDto => ({
  id: 70,
  bookingId: 5,
  amountMinor: 100,
  status,
  failureReason: null,
  bookingConfirmed: status === 'SUCCESS',
  needsAttention: false,
  ...extra,
});

const seat = (id: number) => ({ id, eventId: EVENT, rowLabel: 'A', seatNumber: id, priceMinor: 100, currency: 'UZS', status: 'AVAILABLE', heldUntil: null }) as SeatDto;

const selection: Booking = { seatIdsFor: () => [], setSeatIds: vi.fn(), clear: vi.fn() };
const wrapper = ({ children }: { children: ReactNode }) => (
  <BookingContext.Provider value={selection}>{children}</BookingContext.Provider>
);

const stored = () => JSON.parse(sessionStorage.getItem(STORAGE) ?? 'null') as Record<string, unknown> | null;

/** Lets the pending promises (mocked API answers) run. */
const flush = () => act(async () => {
  await vi.advanceTimersByTimeAsync(0);
});

async function openCheckout() {
  const hook = renderHook(() => useCheckoutFlow(EVENT), { wrapper });
  await flush();
  return hook;
}

describe('useCheckoutFlow', () => {
  beforeEach(() => {
    vi.useFakeTimers();
    sessionStorage.clear();
    Object.values(api).forEach((mock) => mock.mockReset());
  });
  afterEach(() => {
    cleanup();
    vi.useRealTimers();
  });

  describe('restore after a reload', () => {
    it('keeps the saved checkout when the bookings cannot be loaded (network), and retries', async () => {
      sessionStorage.setItem(STORAGE, JSON.stringify({ bookingIds: [5], paymentKeys: { 5: 'key-5' } }));
      api.booking.mockRejectedValueOnce(ApiError.network());
      const { result } = await openCheckout();
      expect(result.current.state.step).toBe('restoreError');
      expect(stored()).toEqual({ bookingIds: [5], paymentKeys: { 5: 'key-5' } });

      api.booking.mockResolvedValueOnce(booking(5));
      act(() => result.current.retryRestore());
      await flush();
      expect(result.current.state.step).toBe('payment');
      expect(stored()).toEqual({ bookingIds: [5], paymentKeys: { 5: 'key-5' } });
    });

    it.each([503, 429, 403])('keeps the saved checkout on %i', async (status) => {
      sessionStorage.setItem(STORAGE, JSON.stringify({ bookingIds: [5], paymentKeys: {} }));
      api.booking.mockRejectedValueOnce(new ApiError(status, 'SERVICE_UNAVAILABLE', 'down'));
      const { result } = await openCheckout();
      expect(result.current.state.step).toBe('restoreError');
      expect(stored()).not.toBeNull();
    });

    it('forgets the saved checkout on 404 (not this visitor\'s bookings)', async () => {
      sessionStorage.setItem(STORAGE, JSON.stringify({ bookingIds: [5], paymentKeys: {} }));
      api.booking.mockRejectedValueOnce(new ApiError(404, 'BOOKING_NOT_FOUND', 'gone'));
      const { result } = await openCheckout();
      expect(result.current.state.step).toBe('review');
      expect(stored()).toBeNull();
    });

    it('cancels bookings left over from a failed rollback', async () => {
      sessionStorage.setItem(STORAGE, JSON.stringify({ bookingIds: [], paymentKeys: {}, orphanIds: [7, 8] }));
      api.cancelBooking.mockResolvedValueOnce(booking(7, 'CANCELLED')).mockRejectedValueOnce(ApiError.network());
      const { result } = await openCheckout();
      expect(api.cancelBooking.mock.calls).toEqual([[7], [8]]);
      expect(result.current.state.step).toBe('review');
      expect(stored()).toEqual({ bookingIds: [], paymentKeys: {}, orphanIds: [8] }); // 8 is tried again next time
    });

    it('leaves nothing in storage once every leftover booking is cancelled', async () => {
      sessionStorage.setItem(STORAGE, JSON.stringify({ bookingIds: [], paymentKeys: {}, orphanIds: [7] }));
      api.cancelBooking.mockResolvedValueOnce(booking(7, 'CANCELLED'));
      await openCheckout();
      expect(sessionStorage.getItem(STORAGE)).toBeNull();
    });
  });

  describe('reserve', () => {
    it('saves every booking at once and keeps the ones whose rollback failed', async () => {
      const { result } = await openCheckout();
      api.cancelBooking.mockRejectedValueOnce(ApiError.network());
      const savedAfterFirst: unknown[] = [];
      api.createBooking
        .mockImplementationOnce(async () => booking(5))
        .mockImplementationOnce(async () => {
          savedAfterFirst.push(stored());
          throw new ApiError(409, 'SEAT_NOT_AVAILABLE', 'taken');
        });
      await act(async () => {
        await result.current.reserve([seat(50), seat(60)]);
      });
      expect(savedAfterFirst).toEqual([{ bookingIds: [5], paymentKeys: {} }]);
      expect(result.current.state.step).toBe('review');
      expect(stored()).toEqual({ bookingIds: [], paymentKeys: {}, orphanIds: [5] });
    });
  });

  describe('cancel and pay', () => {
    async function inPayment() {
      sessionStorage.setItem(STORAGE, JSON.stringify({ bookingIds: [5], paymentKeys: {} }));
      api.booking.mockResolvedValue(booking(5));
      const hook = await openCheckout();
      expect(hook.result.current.state.step).toBe('payment');
      return hook;
    }

    it('does not pay once cancelling started, and a double click cancels once', async () => {
      const { result } = await inPayment();
      api.cancelBooking.mockResolvedValue(booking(5, 'CANCELLED'));
      const flow = result.current;
      await act(async () => {
        void flow.cancel();
        void flow.cancel();
        void flow.pay('tok_success');
        await vi.advanceTimersByTimeAsync(0);
      });
      expect(api.pay).not.toHaveBeenCalled();
      expect(api.cancelBooking).toHaveBeenCalledTimes(1);
      expect(result.current.state.step).toBe('review');
      expect(stored()).toBeNull();
    });

    it('shows the cancelling step while the cancel runs', async () => {
      const { result } = await inPayment();
      let release: (value: BookingDto) => void = () => undefined;
      api.cancelBooking.mockImplementation(() => new Promise<BookingDto>((resolve) => (release = resolve)));
      await act(async () => {
        void result.current.cancel();
        await vi.advanceTimersByTimeAsync(0);
      });
      expect(result.current.state.step).toBe('cancelling');
      await act(async () => {
        release(booking(5, 'CANCELLED'));
        await vi.advanceTimersByTimeAsync(0);
      });
      expect(result.current.state.step).toBe('review');
    });

    it('never settles on old statuses: a cancel whose re-read fails stays on the payment step', async () => {
      const { result } = await inPayment();
      api.booking.mockRejectedValue(ApiError.network());
      await act(async () => {
        await result.current.cancel();
      });
      expect(api.cancelBooking).not.toHaveBeenCalled();
      expect(result.current.state.step).toBe('payment');
      expect(stored()).toEqual({ bookingIds: [5], paymentKeys: {} });
    });

    it('refuses pay and cancel once the hold expiry started', async () => {
      const { result } = await inPayment();
      api.booking.mockResolvedValue(booking(5, 'EXPIRED'));
      const flow = result.current;
      await act(async () => {
        void flow.expire();
        void flow.pay('tok_success');
        void flow.cancel();
        await vi.advanceTimersByTimeAsync(0);
      });
      expect(api.pay).not.toHaveBeenCalled();
      expect(result.current.state.step).toBe('expired');
    });

    it('drops the key when the backend refused to start the payment (already FAILED there)', async () => {
      const { result } = await inPayment();
      api.pay.mockRejectedValue(new ApiError(503, 'BOOKING_SERVICE_UNAVAILABLE', 'down'));
      await act(async () => {
        await result.current.pay('tok_success');
      });
      expect(result.current.state.step).toBe('payment');
      expect(stored()?.paymentKeys).toEqual({});
    });

    it('does not cancel once paying started', async () => {
      const { result } = await inPayment();
      api.pay.mockResolvedValue(payment('SUCCESS'));
      api.booking.mockResolvedValue(booking(5, 'CONFIRMED'));
      api.ticket.mockResolvedValue({ id: 't-5' });
      const flow = result.current;
      await act(async () => {
        void flow.pay('tok_success');
        void flow.cancel();
        void flow.expire();
        await vi.advanceTimersByTimeAsync(0);
      });
      expect(api.cancelBooking).not.toHaveBeenCalled();
      expect(result.current.state.step).toBe('done');
    });

    it('polls a PENDING payment until the provider answers', async () => {
      const { result } = await inPayment();
      api.pay.mockResolvedValue(payment('PENDING'));
      api.payment.mockResolvedValueOnce(payment('PENDING')).mockResolvedValueOnce(payment('SUCCESS'));
      await act(async () => {
        void result.current.pay('tok_success');
        await vi.advanceTimersByTimeAsync(0);
      });
      expect(result.current.state).toMatchObject({ step: 'paying', waitingForBank: true });
      api.booking.mockResolvedValue(booking(5, 'CONFIRMED'));
      api.ticket.mockResolvedValue({ id: 't-5' });
      await act(async () => {
        await vi.advanceTimersByTimeAsync(6_000);
      });
      expect(api.payment).toHaveBeenCalledTimes(2);
      expect(result.current.state.step).toBe('done');
    });

    it('gives up polling after a bounded time and keeps the key for a safe retry', async () => {
      const { result } = await inPayment();
      api.pay.mockResolvedValue(payment('PENDING'));
      api.payment.mockResolvedValue(payment('PENDING'));
      await act(async () => {
        void result.current.pay('tok_success');
        await vi.advanceTimersByTimeAsync(100_000);
      });
      expect(result.current.state.step).toBe('payment');
      expect(result.current.problem?.error).toMatchObject({ code: 'PAYMENT_PENDING' });
      const keys = stored()?.paymentKeys as Record<string, string>;
      expect(keys['5']).toBe(api.pay.mock.calls[0]?.[2]);
    });

    it('explains a FAILED payment by its failureReason and drops the key', async () => {
      const { result } = await inPayment();
      api.pay.mockResolvedValue(payment('FAILED', { failureReason: 'BOOKING_SERVICE_UNAVAILABLE' }));
      await act(async () => {
        await result.current.pay('tok_success');
      });
      expect(result.current.problem?.error).toMatchObject({ code: 'BOOKING_SERVICE_UNAVAILABLE' });
      expect(result.current.state.step).toBe('payment');
      expect(stored()?.paymentKeys).toEqual({});
    });

    it('ends the checkout when the booking expired before the charge', async () => {
      const { result } = await inPayment();
      api.pay.mockResolvedValue(payment('FAILED', { failureReason: 'BOOKING_EXPIRED' }));
      api.booking.mockResolvedValue(booking(5, 'EXPIRED'));
      await act(async () => {
        await result.current.pay('tok_success');
      });
      expect(result.current.problem?.error).toMatchObject({ code: 'BOOKING_EXPIRED' });
      expect(result.current.state.step).toBe('expired');
    });

    it('releases the other unpaid seats when one payment needs attention', async () => {
      sessionStorage.setItem(STORAGE, JSON.stringify({ bookingIds: [5, 6], paymentKeys: {} }));
      api.booking.mockImplementation(async (id: number) => booking(id));
      const { result } = await openCheckout();
      api.pay.mockResolvedValue(payment('SUCCESS', { bookingConfirmed: false, needsAttention: true }));
      api.cancelBooking.mockResolvedValue(booking(6, 'CANCELLED'));
      await act(async () => {
        await result.current.pay('tok_success');
      });
      expect(result.current.state.step).toBe('attention');
      expect(api.cancelBooking.mock.calls).toEqual([[6]]);
      expect(stored()).toBeNull();
    });

    it('never offers to pay again when the payment needs attention', async () => {
      const { result } = await inPayment();
      api.pay.mockResolvedValue(payment('SUCCESS', { bookingConfirmed: false, needsAttention: true }));
      await act(async () => {
        await result.current.pay('tok_success');
      });
      expect(result.current.state.step).toBe('attention');
      expect(stored()).toBeNull();
    });
  });
});
