package uz.devlopers.event.entity;

import java.util.Set;

/**
 * Life cycle of an event:
 * <pre>
 *   DRAFT ──> PUBLISHED ──> COMPLETED (only after the start; also done by EventCompletionJob)
 *     │           │
 *     └───────────┴──> CANCELLED
 * </pre>
 * A new event starts as DRAFT or PUBLISHED. CANCELLED and COMPLETED are final.
 */
public enum EventStatus {
    /** Created but not visible for booking yet; only its organizer and admins see it. */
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

    /** A status a new event may be created with. */
    public boolean isInitial() {
        return this == DRAFT || this == PUBLISHED;
    }

    /** Keeping the same status is always allowed for a status that is not final. */
    public boolean canMoveTo(EventStatus target) {
        return switch (this) {
            case DRAFT -> Set.of(DRAFT, PUBLISHED, CANCELLED).contains(target);
            case PUBLISHED -> Set.of(PUBLISHED, CANCELLED, COMPLETED).contains(target);
            case CANCELLED, COMPLETED -> false;
        };
    }
}
