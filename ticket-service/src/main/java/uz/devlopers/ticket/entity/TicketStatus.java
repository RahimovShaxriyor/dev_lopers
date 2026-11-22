package uz.devlopers.ticket.entity;

public enum TicketStatus {
    /** Can be used to enter the event. */
    VALID,
    /** Already scanned at the entrance. */
    USED,
    /** Cancelled (e.g. refund). */
    CANCELLED
}
