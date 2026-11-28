package uz.devlopers.ticket.dto;

import java.time.Instant;
import java.util.UUID;
import uz.devlopers.ticket.entity.TicketStatus;

/**
 * Result of a QR check. A successful check uses the ticket up: {@code valid=true}, {@code status=USED}.
 * For an unknown token only {@code valid=false} and {@code reason} are set.
 *
 * @param reason null when valid; otherwise UNKNOWN_TOKEN, WRONG_EVENT, TICKET_ALREADY_USED or TICKET_CANCELLED
 * @param usedAt when the ticket was scanned: now for a valid check, the first scan for TICKET_ALREADY_USED
 */
public record TicketValidationResponse(
        boolean valid,
        String reason,
        UUID ticketId,
        TicketStatus status,
        Long eventId,
        Long seatId,
        Instant usedAt
) {
}
