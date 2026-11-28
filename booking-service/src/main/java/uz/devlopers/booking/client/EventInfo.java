package uz.devlopers.booking.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Instant;

/** The part of event-service's internal event response that booking-service needs (refund window). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record EventInfo(Long id, String status, Instant startsAt) {

    private static final String PUBLISHED = "PUBLISHED";
    private static final String CANCELLED = "CANCELLED";

    public boolean isCancelled() {
        return CANCELLED.equals(status);
    }

    /** A paid booking can be refunded on request only while the event is open and has not started (decision D5). */
    public boolean acceptsRefundAt(Instant now) {
        return PUBLISHED.equals(status) && startsAt != null && startsAt.isAfter(now);
    }
}
