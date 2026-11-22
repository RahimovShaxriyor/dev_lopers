package uz.devlopers.event.entity;

public enum EventStatus {
    /** Created but not visible for booking yet. */
    DRAFT,
    /** Open for booking. */
    PUBLISHED,
    /** Cancelled by organizer. Final status. */
    CANCELLED,
    /** Already took place. Final status. */
    COMPLETED;

    public boolean isFinal() {
        return this == CANCELLED || this == COMPLETED;
    }
}
