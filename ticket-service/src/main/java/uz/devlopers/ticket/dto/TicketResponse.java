package uz.devlopers.ticket.dto;

import java.time.Instant;
import java.util.UUID;
import uz.devlopers.ticket.entity.TicketStatus;

public record TicketResponse(
        UUID id,
        Long bookingId,
        String userId,
        Long eventId,
        Long seatId,
        String qrToken,
        TicketStatus status,
        Instant issuedAt
) {
}
