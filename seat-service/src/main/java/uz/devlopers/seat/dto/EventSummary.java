package uz.devlopers.seat.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Instant;

/** The part of event-service's EventResponse that seat-service needs. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record EventSummary(Long id, String status, Instant startsAt) {

    private static final String PUBLISHED = "PUBLISHED";
    private static final String CANCELLED = "CANCELLED";
    private static final String COMPLETED = "COMPLETED";

    public boolean isFinal() {
        return CANCELLED.equals(status) || COMPLETED.equals(status);
    }

    public boolean isBookableAt(Instant now) {
        return PUBLISHED.equals(status) && startsAt != null && startsAt.isAfter(now);
    }
}
