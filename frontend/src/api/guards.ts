import type { BookingDto, Page, PaymentDto, TicketDto, TokenDto } from './types';

/*
 * Small hand-written checks of the answers the purchase depends on. They check only what the screens use
 * (ids, statuses, money, links), so an extra field from a newer backend is fine, a missing or wrong one is not.
 */

type Fields = Record<string, unknown>;

const isObject = (value: unknown): value is Fields => typeof value === 'object' && value !== null && !Array.isArray(value);
const isInt = (value: unknown): value is number => Number.isInteger(value);
const isText = (value: unknown): value is string => typeof value === 'string' && value.length > 0;
const isOptional = (value: unknown, check: (value: unknown) => boolean) => value === undefined || value === null || check(value);
const oneOf =
  <T extends string>(...values: readonly T[]) =>
  (value: unknown): value is T =>
    typeof value === 'string' && (values as readonly string[]).includes(value);

const BOOKING_STATUSES = oneOf('PENDING', 'CONFIRMED', 'CANCELLED', 'EXPIRED', 'REFUNDING', 'REFUNDED');
const PAYMENT_STATUSES = oneOf('PENDING', 'SUCCESS', 'FAILED', 'REFUND_PENDING', 'REFUNDED');
const TICKET_STATUSES = oneOf('VALID', 'USED', 'CANCELLED');

export function isTokenDto(value: unknown): value is TokenDto {
  return isObject(value) && isText(value.accessToken) && isOptional(value.mustChangePassword, (flag) => typeof flag === 'boolean');
}

export function isBookingDto(value: unknown): value is BookingDto {
  return (
    isObject(value) &&
    isInt(value.id) &&
    isInt(value.eventId) &&
    isInt(value.seatId) &&
    isInt(value.amountMinor) &&
    isText(value.currency) &&
    BOOKING_STATUSES(value.status) &&
    isText(value.expiresAt) &&
    isOptional(value.paymentId, isInt) &&
    isOptional(value.ticketId, isText)
  );
}

export function isPaymentDto(value: unknown): value is PaymentDto {
  return (
    isObject(value) &&
    isInt(value.id) &&
    isInt(value.bookingId) &&
    isInt(value.amountMinor) &&
    PAYMENT_STATUSES(value.status) &&
    isOptional(value.failureReason, isText) &&
    typeof value.bookingConfirmed === 'boolean' &&
    isOptional(value.needsAttention, (flag) => typeof flag === 'boolean')
  );
}

export function isTicketDto(value: unknown): value is TicketDto {
  return (
    isObject(value) &&
    isText(value.id) &&
    isInt(value.bookingId) &&
    isInt(value.eventId) &&
    isInt(value.seatId) &&
    isText(value.qrToken) &&
    TICKET_STATUSES(value.status)
  );
}

/** A page of the list answers (GET /bookings, /tickets, /payments) whose items all pass {@code item}. */
export function pageOf<T>(item: (value: unknown) => value is T) {
  return (value: unknown): value is Page<T> =>
    isObject(value) &&
    Array.isArray(value.items) &&
    value.items.every(item) &&
    isInt(value.page) &&
    isInt(value.totalPages) &&
    isInt(value.totalElements);
}
