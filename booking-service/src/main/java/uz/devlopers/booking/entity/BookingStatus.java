package uz.devlopers.booking.entity;

/**
 * Life cycle of a booking:
 * <pre>
 *   PENDING ──> CONFIRMED ──> REFUNDING ──> REFUNDED
 *     │
 *     ├──> CANCELLED (by the user, or because the event was cancelled)
 *     └──> EXPIRED   (not paid in time)
 * </pre>
 */
public enum BookingStatus {
    /** Seat is held, waiting for payment until {@code expiresAt}. */
    PENDING,
    /** Paid; seat is sold and a ticket was issued. */
    CONFIRMED,
    /** Cancelled before payment: by the user, or because the event was cancelled. */
    CANCELLED,
    /** Not paid in time; the seat was released. */
    EXPIRED,
    /**
     * A paid booking is being refunded (see {@link RefundReason}): the ticket is cancelled, the money refunded and the
     * seat returned; steps that failed are retried in the background.
     */
    REFUNDING,
    /** Refunded: ticket cancelled, refund handed to payment-service, seat back on sale. Final. */
    REFUNDED
}
