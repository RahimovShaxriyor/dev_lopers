package uz.devlopers.seat.dto;

import java.time.Instant;
import java.util.UUID;

public record SeatHoldResponse(
        Long seatId,
        Long eventId,
        String rowLabel,
        int seatNumber,
        long priceMinor,
        String currency,
        UUID holdToken,
        Instant heldUntil
) {
}
