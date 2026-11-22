package uz.devlopers.booking.client;

import java.util.Map;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import uz.devlopers.booking.entity.Booking;
import uz.devlopers.booking.exception.DownstreamErrors;
import uz.devlopers.booking.exception.ServiceUnavailableException;

/** HTTP client for ticket-service internal API. Issuing is idempotent per booking. */
@Component
public class TicketClient {

    private final RestClient restClient;

    public TicketClient(@Qualifier("ticketServiceRestClient") RestClient restClient) {
        this.restClient = restClient;
    }

    public TicketInfo issue(Booking booking) {
        try {
            TicketInfo ticket = restClient.post()
                    .uri("/internal/tickets")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of(
                            "bookingId", booking.getId(),
                            "userId", booking.getUserId(),
                            "eventId", booking.getEventId(),
                            "seatId", booking.getSeatId()))
                    .retrieve()
                    .body(TicketInfo.class);
            if (ticket == null || ticket.id() == null) {
                throw new ServiceUnavailableException("TICKET_SERVICE_UNAVAILABLE",
                        "Empty response from ticket-service");
            }
            return ticket;
        } catch (RestClientException e) {
            throw DownstreamErrors.translate("ticket-service", e);
        }
    }
}
