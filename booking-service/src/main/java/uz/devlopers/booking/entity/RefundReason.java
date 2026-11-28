package uz.devlopers.booking.entity;

/** Why a paid booking is refunded. */
public enum RefundReason {
    /** The owner asked for it before the event started (100 %, decision D5). */
    USER_REQUEST,
    /** The event was cancelled: every paid booking is refunded in full. */
    EVENT_CANCELLED
}
