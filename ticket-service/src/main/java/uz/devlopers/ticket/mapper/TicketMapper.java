package uz.devlopers.ticket.mapper;

import org.springframework.stereotype.Component;
import uz.devlopers.ticket.dto.TicketResponse;
import uz.devlopers.ticket.dto.TicketValidationResponse;
import uz.devlopers.ticket.entity.Ticket;
import uz.devlopers.ticket.entity.TicketStatus;

@Component
public class TicketMapper {

    public TicketResponse toResponse(Ticket ticket) {
        return new TicketResponse(
                ticket.getId(),
                ticket.getBookingId(),
                ticket.getUserId(),
                ticket.getEventId(),
                ticket.getSeatId(),
                ticket.getQrToken(),
                ticket.getStatus(),
                ticket.getIssuedAt());
    }

    public TicketValidationResponse toValidation(Ticket ticket) {
        boolean valid = ticket.getStatus() == TicketStatus.VALID;
        return new TicketValidationResponse(
                valid,
                valid ? null : "TICKET_" + ticket.getStatus().name(),
                ticket.getId(),
                ticket.getStatus(),
                ticket.getEventId(),
                ticket.getSeatId());
    }
}
