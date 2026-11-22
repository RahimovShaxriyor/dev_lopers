package uz.devlopers.ticket.dto;

import java.util.UUID;
import uz.devlopers.ticket.entity.TicketStatus;

/**
 * Result of a QR check. For an unknown token only {@code valid=false} and {@code reason} are set.
 *
 * @param reason null when valid; otherwise UNKNOWN_TOKEN, TICKET_USED or TICKET_CANCELLED
 */
public record TicketValidationResponse(
        boolean valid,
        String reason,
        UUID ticketId,
        TicketStatus status,
        Long eventId,
        Long seatId
) {
}
