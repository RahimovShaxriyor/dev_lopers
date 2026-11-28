package uz.devlopers.ticket.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import uz.devlopers.ticket.dto.TicketValidationResponse;
import uz.devlopers.ticket.entity.Ticket;
import uz.devlopers.ticket.entity.TicketStatus;
import uz.devlopers.ticket.mapper.TicketMapper;

class TicketMapperTest {

    private final TicketMapper mapper = new TicketMapper(new QrTokens("test-qr-secret-0123456789abcdef0123456789"));

    @Test
    void usedTicketIsRefusedAsAlreadyUsed() {
        TicketValidationResponse result = mapper.refused(ticket(TicketStatus.USED, 1L), 1L);

        assertThat(result.valid()).isFalse();
        assertThat(result.reason()).isEqualTo(TicketMapper.TICKET_ALREADY_USED);
    }

    @Test
    void cancelledTicketIsRefused() {
        assertThat(mapper.refused(ticket(TicketStatus.CANCELLED, 1L), 1L).reason())
                .isEqualTo(TicketMapper.TICKET_CANCELLED);
    }

    @Test
    void ticketOfAnotherEventIsRefusedWithoutDetails() {
        TicketValidationResponse result = mapper.refused(ticket(TicketStatus.USED, 2L), 1L);

        assertThat(result.reason()).isEqualTo(TicketMapper.WRONG_EVENT);
        assertThat(result.ticketId()).isNull();
        assertThat(result.eventId()).isNull();
        assertThat(result.status()).isNull();
        assertThat(result.seatId()).isNull();
    }

    @Test
    void ownerGetsTheDerivedToken() {
        Ticket ticket = ticket(TicketStatus.VALID, 1L);
        assertThat(mapper.toResponse(ticket).qrToken()).hasSize(43);
        assertThat(mapper.toResponse(ticket).qrToken()).isEqualTo(mapper.toResponse(ticket).qrToken());
    }

    private static Ticket ticket(TicketStatus status, Long eventId) {
        Ticket ticket = new Ticket();
        ticket.setId(UUID.randomUUID());
        ticket.setEventId(eventId);
        ticket.setSeatId(10L);
        ticket.setStatus(status);
        return ticket;
    }
}
