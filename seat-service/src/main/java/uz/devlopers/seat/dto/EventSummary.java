package uz.devlopers.seat.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Instant;

/**
 * The part of event-service's internal event response that seat-service needs.
 *
 * @param organizerId user id of the owner; {@code null} = owned by the administrators
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record EventSummary(Long id, String status, Instant startsAt, String organizerId) {

    private static final String DRAFT = "DRAFT";
    private static final String PUBLISHED = "PUBLISHED";
    private static final String CANCELLED = "CANCELLED";
    private static final String COMPLETED = "COMPLETED";

    public boolean isFinal() {
        return CANCELLED.equals(status) || COMPLETED.equals(status);
    }

    /** Only the owner and ADMINs may add seats; an event without an owner belongs to the ADMINs. */
    public boolean isManagedBy(String userId, boolean admin) {
        return admin || (organizerId != null && organizerId.equals(userId));
    }

    /** A DRAFT (and its seats with prices) is seen only by its organizer and ADMINs; {@code viewer} may be null. */
    public boolean isVisibleTo(String viewerId, boolean admin) {
        return !DRAFT.equals(status) || isManagedBy(viewerId, admin);
    }

    public boolean isBookableAt(Instant now) {
        return PUBLISHED.equals(status) && startsAt != null && startsAt.isAfter(now);
    }
}
