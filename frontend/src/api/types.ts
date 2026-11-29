/*
 * Shapes of the backend responses (see Swagger: /swagger-ui.html on the gateway).
 * Money is an integer in tiyin, times are ISO-8601 UTC strings.
 */

export interface Page<T> {
  items: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export type EventStatus = 'DRAFT' | 'PUBLISHED' | 'CANCELLED' | 'COMPLETED';

export type EventCategory = 'CLUB' | 'CONCERT' | 'OPEN_AIR' | 'PARTY' | 'FESTIVAL' | 'STANDUP' | 'JAZZ' | 'OTHER';

export const EVENT_CATEGORIES: readonly EventCategory[] = [
  'CLUB',
  'CONCERT',
  'OPEN_AIR',
  'PARTY',
  'FESTIVAL',
  'STANDUP',
  'JAZZ',
  'OTHER',
];

/** The poster fields (imageUrl ... tags) are optional: older backends do not send them. */
export interface EventDto {
  id: number;
  title: string;
  description: string | null;
  venue: string;
  startsAt: string;
  status: EventStatus;
  /** A path on this site ("/images/events/x.webp") or an https URL; null = no image. */
  imageUrl?: string | null;
  /** One of EVENT_CATEGORIES; a newer backend may send a genre this site does not know yet (show it as OTHER). */
  category?: EventCategory | (string & {});
  /** Artist names in poster order. */
  lineup?: string[];
  /** Minimum visitor age (0-21); null = not stated. */
  ageLimit?: number | null;
  city?: string | null;
  tags?: string[];
}

/** Filters of GET /events; all optional and combined with AND. from/to are ISO-8601 moments (to is exclusive). */
export interface EventFilters {
  status?: EventStatus;
  categories?: readonly EventCategory[];
  from?: string;
  to?: string;
  city?: string;
  /** Part of the title, the venue or an artist name (at most 100 characters). */
  q?: string;
  /** Only PUBLISHED events that have not started yet. */
  upcoming?: boolean;
  page?: number;
  /** At most 100. */
  size?: number;
}

/**
 * Prices and free seats of one event (GET /seats/summary). Prices are null when the event has no seats yet or mixes
 * currencies; minAvailablePriceMinor is null when nothing is free (sold out).
 */
export interface SeatSummaryDto {
  eventId: number;
  minPriceMinor: number | null;
  maxPriceMinor: number | null;
  minAvailablePriceMinor: number | null;
  currency: string | null;
  totalSeats: number;
  availableSeats: number;
}

/** status is the effective one: an expired hold is already shown as AVAILABLE. */
export interface SeatDto {
  id: number;
  eventId: number;
  rowLabel: string;
  seatNumber: number;
  priceMinor: number;
  currency: string;
  status: 'AVAILABLE' | 'HELD' | 'SOLD';
  heldUntil: string | null;
}

/** REFUNDING: a paid booking is being refunded (steps retried by the backend); REFUNDED is final. */
export type BookingStatus = 'PENDING' | 'CONFIRMED' | 'CANCELLED' | 'EXPIRED' | 'REFUNDING' | 'REFUNDED';

/** Why a paid booking is refunded: the owner asked for it, or the event was cancelled. */
export type RefundReason = 'USER_REQUEST' | 'EVENT_CANCELLED';

export interface BookingDto {
  id: number;
  userId: string;
  eventId: number;
  seatId: number;
  amountMinor: number;
  currency: string;
  status: BookingStatus;
  expiresAt: string;
  paymentId: number | null;
  ticketId: string | null;
  /** Set for REFUNDING / REFUNDED bookings (optional: older backends do not send it). */
  refundReason?: RefundReason | null;
  createdAt?: string;
}

/** PENDING: the provider's answer is not known yet (the backend asks it again by itself). */
export type PaymentStatus = 'PENDING' | 'SUCCESS' | 'FAILED' | 'REFUND_PENDING' | 'REFUNDED';

export interface PaymentDto {
  id: number;
  bookingId: number;
  amountMinor: number;
  /** Optional: older backends do not send it. */
  currency?: string;
  /** REFUND_PENDING: the seat could not be kept, the refund is being retried by the backend. */
  status: PaymentStatus;
  /**
   * Why a payment FAILED (or was refunded): CARD_DECLINED from the provider; BOOKING_EXPIRED, BOOKING_NOT_PAYABLE,
   * EVENT_NOT_BOOKABLE, BOOKING_SERVICE_UNAVAILABLE... when booking-service refused or could not be asked before the
   * charge (nothing was charged); PROVIDER_NO_ANSWER when the provider never got the charge; LATE_CHARGE.
   */
  failureReason: string | null;
  bookingConfirmed: boolean;
  /** The backend stopped retrying this payment; support has to look at it. */
  needsAttention?: boolean;
}

export interface TicketDto {
  id: string;
  bookingId: number;
  eventId: number;
  seatId: number;
  qrToken: string;
  status: 'VALID' | 'USED' | 'CANCELLED';
  issuedAt: string;
}

export interface TokenDto {
  accessToken: string;
  expiresIn: number;
  /** True for the first administrator until the password from .env is changed (other calls: 403 PASSWORD_CHANGE_REQUIRED). */
  mustChangePassword?: boolean;
}

/** BLOCKED: login and refresh are refused (ACCOUNT_BLOCKED). */
export type UserStatus = 'ACTIVE' | 'BLOCKED';

export interface UserDto {
  id: string;
  email: string;
  roles: string[];
  /** Optional: older backends do not send it. */
  status?: UserStatus;
  /** Optional: see TokenDto.mustChangePassword. */
  mustChangePassword?: boolean;
}
