package uz.devlopers.seat.dto;

import java.time.Instant;
import uz.devlopers.seat.entity.SeatStatus;

/** {@code status} is the effective status: an expired hold is shown as AVAILABLE. */
public record SeatResponse(
        Long id,
        Long eventId,
        String rowLabel,
        int seatNumber,
        long priceMinor,
        String currency,
        SeatStatus status,
        Instant heldUntil
) {
}
