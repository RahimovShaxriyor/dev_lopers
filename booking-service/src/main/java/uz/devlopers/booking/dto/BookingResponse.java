package uz.devlopers.booking.dto;

import java.time.Instant;
import java.util.UUID;
import uz.devlopers.booking.entity.BookingStatus;

/**
 * @param amountMinor amount to pay in minor units (tiyin)
 * @param expiresAt   until when a PENDING booking must be paid (UTC)
 * @param ticketId    set when CONFIRMED
 */
public record BookingResponse(
        Long id,
        String userId,
        Long eventId,
        Long seatId,
        long amountMinor,
        String currency,
        BookingStatus status,
        Instant expiresAt,
        Long paymentId,
        UUID ticketId,
        Instant createdAt,
        Instant updatedAt
) {
}
