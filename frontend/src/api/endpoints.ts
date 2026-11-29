import { isBookingDto, isEventDto, isPaymentDto, isSeatSummaryDto, isTicketDto, isTokenDto, listOf, pageOf } from './guards';
import { REFRESH_MODE_HEADER, request, SLOW_TIMEOUT_MS } from './http';
import type {
  BookingDto,
  EventDto,
  EventFilters,
  Page,
  PaymentDto,
  SeatDto,
  SeatSummaryDto,
  TicketDto,
  TokenDto,
  UserDto,
} from './types';

/** The query string of GET /events (without the "?"); empty filters are left out. */
export function eventsQuery(filters: EventFilters): string {
  const params = new URLSearchParams();
  if (filters.status) params.set('status', filters.status);
  if (filters.categories && filters.categories.length > 0) params.set('category', filters.categories.join(','));
  if (filters.from) params.set('from', filters.from);
  if (filters.to) params.set('to', filters.to);
  if (filters.city?.trim()) params.set('city', filters.city.trim());
  if (filters.q?.trim()) params.set('q', filters.q.trim());
  if (filters.upcoming) params.set('upcoming', 'true');
  params.set('page', String(filters.page ?? 0));
  params.set('size', String(filters.size ?? 20));
  return params.toString();
}

/** The backend answers at most 100 events per summary call. */
export const SEAT_SUMMARY_MAX_EVENTS = 100;

/** Typed calls of the backend API, one function per endpoint. */
export const api = {
  /* ---------- identity ---------- */
  register: (email: string, password: string) =>
    request<UserDto>('/auth/register', { method: 'POST', body: { email, password }, auth: false }),
  login: (email: string, password: string) =>
    request<TokenDto>('/auth/login', {
      method: 'POST',
      body: { email, password },
      headers: REFRESH_MODE_HEADER,
      auth: false,
      guard: isTokenDto,
    }),
  logout: () => request<undefined>('/auth/logout', { method: 'POST', headers: REFRESH_MODE_HEADER, auth: false }),
  me: () => request<UserDto>('/users/me'),
  /**
   * Needs the current password. Every other session ends; this one gets new tokens (refresh token in the cookie).
   * Errors: INVALID_CURRENT_PASSWORD, PASSWORD_TOO_SHORT/LONG/COMMON (400), ACCOUNT_LOCKED (429).
   */
  changePassword: (currentPassword: string, newPassword: string) =>
    request<TokenDto>('/auth/change-password', {
      method: 'POST',
      body: { currentPassword, newPassword },
      headers: REFRESH_MODE_HEADER,
      guard: isTokenDto,
    }),

  /* ---------- catalogue (open without login) ---------- */
  /** The 100 nearest published events (the catalogue page shows one page). */
  events: (signal?: AbortSignal) =>
    request<Page<EventDto>>('/events?status=PUBLISHED&page=0&size=100', { auth: false, ...(signal ? { signal } : {}) }),
  /** One page of the catalogue with the poster filters (sorted by start, nearest first). */
  findEvents: (filters: EventFilters, signal?: AbortSignal) =>
    request<Page<EventDto>>(`/events?${eventsQuery(filters)}`, {
      auth: false,
      guard: pageOf(isEventDto),
      ...(signal ? { signal } : {}),
    }),
  event: (id: number) => request<EventDto>(`/events/${id}`, { auth: false }),
  seats: (eventId: number) => request<SeatDto[]>(`/seats?eventId=${eventId}`, { auth: false }),
  /**
   * Prices and free seats of the cards of one page, in one call (at most SEAT_SUMMARY_MAX_EVENTS ids; duplicates are
   * dropped). Hidden or unknown events are simply missing from the answer.
   */
  seatSummary: (eventIds: readonly number[], signal?: AbortSignal) => {
    const ids = [...new Set(eventIds)];
    if (ids.length === 0) return Promise.resolve<SeatSummaryDto[]>([]);
    if (ids.length > SEAT_SUMMARY_MAX_EVENTS) {
      return Promise.reject(new RangeError(`seatSummary: at most ${SEAT_SUMMARY_MAX_EVENTS} events per call`));
    }
    return request<SeatSummaryDto[]>(`/seats/summary?eventIds=${ids.join(',')}`, {
      auth: false,
      guard: listOf(isSeatSummaryDto),
      ...(signal ? { signal } : {}),
    });
  },

  /* ---------- booking (login needed) ---------- */
  createBooking: (seatId: number) =>
    request<BookingDto>('/bookings', { method: 'POST', body: { seatId }, guard: isBookingDto }),
  booking: (id: number) => request<BookingDto>(`/bookings/${id}`, { guard: isBookingDto }),
  cancelBooking: (id: number) =>
    request<BookingDto>(`/bookings/${id}/cancel`, { method: 'POST', guard: isBookingDto }),
  /** Full refund of a paid booking before the event starts: REFUNDED, or REFUNDING while the backend retries. */
  refundBooking: (id: number) =>
    request<BookingDto>(`/bookings/${id}/refund`, { method: 'POST', timeoutMs: SLOW_TIMEOUT_MS, guard: isBookingDto }),
  /** Own bookings, newest first (size at most 100). */
  myBookings: (page = 0, size = 20) =>
    request<Page<BookingDto>>(`/bookings?page=${page}&size=${size}`, { guard: pageOf(isBookingDto) }),

  /** The same Idempotency-Key always returns the same payment, so a retry never charges twice. */
  pay: (bookingId: number, cardToken: string, idempotencyKey: string) =>
    request<PaymentDto>('/payments', {
      method: 'POST',
      body: { bookingId, cardToken },
      headers: { 'Idempotency-Key': idempotencyKey },
      timeoutMs: SLOW_TIMEOUT_MS,
      guard: isPaymentDto,
    }),
  /** The current state of a payment (PENDING while the provider's answer is unknown). */
  payment: (id: number) => request<PaymentDto>(`/payments/${id}`, { guard: isPaymentDto }),

  /** Own payments, newest first (size at most 100). */
  myPayments: (page = 0, size = 20) =>
    request<Page<PaymentDto>>(`/payments?page=${page}&size=${size}`, { guard: pageOf(isPaymentDto) }),

  ticket: (id: string) => request<TicketDto>(`/tickets/${id}`, { guard: isTicketDto }),
  /** Own tickets, newest first (size at most 100). */
  myTickets: (page = 0, size = 20) =>
    request<Page<TicketDto>>(`/tickets?page=${page}&size=${size}`, { guard: pageOf(isTicketDto) }),
};
