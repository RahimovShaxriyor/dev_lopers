import { REFRESH_MODE_HEADER, request, SLOW_TIMEOUT_MS } from './http';
import type { BookingDto, EventDto, Page, PaymentDto, SeatDto, TicketDto, TokenDto, UserDto } from './types';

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
    }),

  /* ---------- catalogue (open without login) ---------- */
  /** The 100 nearest published events (the catalogue page shows one page). */
  events: (signal?: AbortSignal) =>
    request<Page<EventDto>>('/events?status=PUBLISHED&page=0&size=100', { auth: false, ...(signal ? { signal } : {}) }),
  event: (id: number) => request<EventDto>(`/events/${id}`, { auth: false }),
  seats: (eventId: number) => request<SeatDto[]>(`/seats?eventId=${eventId}`, { auth: false }),

  /* ---------- booking (login needed) ---------- */
  createBooking: (seatId: number) => request<BookingDto>('/bookings', { method: 'POST', body: { seatId } }),
  booking: (id: number) => request<BookingDto>(`/bookings/${id}`),
  cancelBooking: (id: number) => request<BookingDto>(`/bookings/${id}/cancel`, { method: 'POST' }),
  /** Full refund of a paid booking before the event starts: REFUNDED, or REFUNDING while the backend retries. */
  refundBooking: (id: number) =>
    request<BookingDto>(`/bookings/${id}/refund`, { method: 'POST', timeoutMs: SLOW_TIMEOUT_MS }),
  /** Own bookings, newest first (size at most 100). */
  myBookings: (page = 0, size = 20) => request<Page<BookingDto>>(`/bookings?page=${page}&size=${size}`),

  /** The same Idempotency-Key always returns the same payment, so a retry never charges twice. */
  pay: (bookingId: number, cardToken: string, idempotencyKey: string) =>
    request<PaymentDto>('/payments', {
      method: 'POST',
      body: { bookingId, cardToken },
      headers: { 'Idempotency-Key': idempotencyKey },
      timeoutMs: SLOW_TIMEOUT_MS,
    }),

  /** Own payments, newest first (size at most 100). */
  myPayments: (page = 0, size = 20) => request<Page<PaymentDto>>(`/payments?page=${page}&size=${size}`),

  ticket: (id: string) => request<TicketDto>(`/tickets/${id}`),
  /** Own tickets, newest first (size at most 100). */
  myTickets: (page = 0, size = 20) => request<Page<TicketDto>>(`/tickets?page=${page}&size=${size}`),
};
