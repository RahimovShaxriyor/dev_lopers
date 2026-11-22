package uz.devlopers.booking.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Instant;
import java.util.UUID;

/** Answer of seat-service POST /internal/seats/{id}/hold. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record SeatHold(Long seatId, Long eventId, long priceMinor, String currency, UUID holdToken,
                       Instant heldUntil) {
}
