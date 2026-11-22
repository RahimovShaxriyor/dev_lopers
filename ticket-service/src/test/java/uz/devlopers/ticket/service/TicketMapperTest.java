package uz.devlopers.ticket.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import uz.devlopers.ticket.dto.TicketValidationResponse;
import uz.devlopers.ticket.entity.Ticket;
import uz.devlopers.ticket.entity.TicketStatus;
import uz.devlopers.ticket.mapper.TicketMapper;

class TicketMapperTest {

    @Test
    void usedTicketIsNotValid() {
        Ticket ticket = new Ticket();
        ticket.setStatus(TicketStatus.USED);

        TicketValidationResponse result = new TicketMapper().toValidation(ticket);

        assertThat(result.valid()).isFalse();
        assertThat(result.reason()).isEqualTo("TICKET_USED");
    }
}
