package uz.devlopers.seat.service;

import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import uz.devlopers.seat.dto.EventSummary;
import uz.devlopers.seat.exception.NotFoundException;
import uz.devlopers.seat.exception.ServiceUnavailableException;

/** Calls event-service over HTTP. Seat-service never reads event-service's database directly. */
@Component
public class EventClient {

    private final RestClient eventServiceRestClient;

    public EventClient(RestClient eventServiceRestClient) {
        this.eventServiceRestClient = eventServiceRestClient;
    }

    public EventSummary getEvent(Long eventId) {
        try {
            EventSummary event = eventServiceRestClient.get()
                    .uri("/api/events/{id}", eventId)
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
