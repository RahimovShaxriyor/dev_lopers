package uz.devlopers.booking.entity;

public enum BookingStatus {
    /** Seat is held, waiting for payment until {@code expiresAt}. */
    PENDING,
    /** Paid; seat is sold and a ticket was issued. */
    CONFIRMED,
    /** Cancelled by the user before payment. */
    CANCELLED,
    /** Not paid in time; the seat was released. */
    EXPIRED
}
