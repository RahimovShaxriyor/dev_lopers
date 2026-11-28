package uz.devlopers.ticket.client;

import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import uz.devlopers.common.exception.NotFoundException;
import uz.devlopers.common.exception.ServiceUnavailableException;
import uz.devlopers.ticket.dto.EventSummary;

/** Calls event-service's internal API (service token) to learn who owns an event. */
@Component
public class EventClient {

    private final RestClient eventServiceRestClient;

    public EventClient(RestClient eventServiceRestClient) {
        this.eventServiceRestClient = eventServiceRestClient;
    }

    public EventSummary getEvent(Long eventId) {
        try {
            EventSummary event = eventServiceRestClient.get()
                    .uri("/internal/events/{id}", eventId)
                    .retrieve()
                    .body(EventSummary.class);
            if (event == null) {
                throw new ServiceUnavailableException("EVENT_SERVICE_UNAVAILABLE", "Empty response from event-service");
            }
            return event;
        } catch (HttpClientErrorException.NotFound e) {
            throw new NotFoundException("EVENT_NOT_FOUND", "Event " + eventId + " not found");
        } catch (RestClientException e) {
            throw new ServiceUnavailableException("EVENT_SERVICE_UNAVAILABLE",
                    "event-service is not available: " + e.getMessage());
        }
    }
}
