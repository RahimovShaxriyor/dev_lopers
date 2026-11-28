package uz.devlopers.ticket.mapper;

import org.springframework.stereotype.Component;
import uz.devlopers.ticket.dto.TicketResponse;
import uz.devlopers.ticket.dto.TicketValidationResponse;
import uz.devlopers.ticket.entity.Ticket;
import uz.devlopers.ticket.entity.TicketStatus;
import uz.devlopers.ticket.service.QrTokens;

@Component
public class TicketMapper {

    public static final String UNKNOWN_TOKEN = "UNKNOWN_TOKEN";
    public static final String WRONG_EVENT = "WRONG_EVENT";
    public static final String TICKET_ALREADY_USED = "TICKET_ALREADY_USED";
    public static final String TICKET_CANCELLED = "TICKET_CANCELLED";

    private final QrTokens qrTokens;

    public TicketMapper(QrTokens qrTokens) {
        this.qrTokens = qrTokens;
    }

    public TicketResponse toResponse(Ticket ticket) {
        return new TicketResponse(
                ticket.getId(),
                ticket.getBookingId(),
                ticket.getUserId(),
                ticket.getEventId(),
                ticket.getSeatId(),
                qrTokens.tokenFor(ticket.getId()),
                ticket.getStatus(),
                ticket.getIssuedAt());
    }

    /** The ticket was just marked USED by this check. */
    public TicketValidationResponse admitted(Ticket ticket) {
        return validation(ticket, true, null);
    }

    /**
     * Why a known ticket was refused for {@code eventId}. Returns null if the ticket is still VALID for
     * that event (only when it was created between the conditional update and the re-read).
     */
    public TicketValidationResponse refused(Ticket ticket, Long eventId) {
        if (!ticket.getEventId().equals(eventId)) {
            // no ticket details for staff of another event. This is not a defence against someone who holds
            // the QR (a bearer secret: they could enter with it anyway); scanning is limited per event in
            // EventAccess once events have an owner.
            return new TicketValidationResponse(false, WRONG_EVENT, null, null, null, null, null);
        }
        return switch (ticket.getStatus()) {
            case USED -> validation(ticket, false, TICKET_ALREADY_USED);
            case CANCELLED -> validation(ticket, false, TICKET_CANCELLED);
            case VALID -> null;
        };
    }

    public TicketValidationResponse unknownToken() {
        return new TicketValidationResponse(false, UNKNOWN_TOKEN, null, null, null, null, null);
    }

    private static TicketValidationResponse validation(Ticket ticket, boolean valid, String reason) {
        return new TicketValidationResponse(
                valid,
                reason,
                ticket.getId(),
                ticket.getStatus(),
                ticket.getEventId(),
                ticket.getSeatId(),
                ticket.getStatus() == TicketStatus.USED ? ticket.getUsedAt() : null);
    }
}
