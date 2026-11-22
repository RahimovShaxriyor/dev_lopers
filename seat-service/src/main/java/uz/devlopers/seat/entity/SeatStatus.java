package uz.devlopers.seat.entity;

public enum SeatStatus {
    /** Free for booking. */
    AVAILABLE,
    /** Temporarily held for a pending booking until {@code heldUntil}. */
    HELD,
    /** Paid and sold. Final status. */
    SOLD
}
