import { REFRESH_MODE_HEADER, request } from './http';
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

  /* ---------- catalogue (open without login) ---------- */
  /** The 100 nearest published events (the list is small; paging comes with stage 4). */
  events: (signal?: AbortSignal) =>
    request<Page<EventDto>>('/events?status=PUBLISHED&page=0&size=100', { auth: false, ...(signal ? { signal } : {}) }),
  event: (id: number) => request<EventDto>(`/events/${id}`, { auth: false }),
  seats: (eventId: number) => request<SeatDto[]>(`/seats?eventId=${eventId}`, { auth: false }),

  /* ---------- booking (login needed) ---------- */
  createBooking: (seatId: number) => request<BookingDto>('/bookings', { method: 'POST', body: { seatId } }),
  booking: (id: number) => request<BookingDto>(`/bookings/${id}`),
  cancelBooking: (id: number) => request<BookingDto>(`/bookings/${id}/cancel`, { method: 'POST' }),

  /** The same Idempotency-Key always returns the same payment, so a retry never charges twice. */
  pay: (bookingId: number, cardToken: string, idempotencyKey: string) =>
    request<PaymentDto>('/payments', {
      method: 'POST',
      body: { bookingId, cardToken },
      headers: { 'Idempotency-Key': idempotencyKey },
    }),

  ticket: (id: string) => request<TicketDto>(`/tickets/${id}`),
};
