package uz.devlopers.seat.client;

import java.util.Collection;
import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import uz.devlopers.common.exception.DownstreamErrors;
import uz.devlopers.common.exception.NotFoundException;
import uz.devlopers.common.exception.ServiceUnavailableException;
import uz.devlopers.seat.dto.EventSummary;

/**
 * Calls event-service over HTTP. Seat-service never reads event-service's database directly.
 * Uses the internal endpoint (service token): it shows drafts too, so an organizer can add seats to a
 * DRAFT event, and tells who owns the event.
 */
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
            throw DownstreamErrors.unavailable("event-service", e);
        }
    }

    /** The events with these ids (at most 100) in one call; unknown ids are simply missing from the answer. */
    public List<EventSummary> getEvents(Collection<Long> eventIds) {
        try {
            EventSummary[] events = eventServiceRestClient.get()
                    .uri(uri -> uri.path("/internal/events").queryParam("ids", eventIds.toArray()).build())
                    .retrieve()
                    .body(EventSummary[].class);
            if (events == null) {
                throw new ServiceUnavailableException("EVENT_SERVICE_UNAVAILABLE", "Empty response from event-service");
            }
            return List.of(events);
        } catch (RestClientException e) {
            throw DownstreamErrors.unavailable("event-service", e);
        }
    }
}
