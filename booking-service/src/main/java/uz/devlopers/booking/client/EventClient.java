package uz.devlopers.booking.client;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import uz.devlopers.common.exception.DownstreamErrors;
import uz.devlopers.common.exception.ServiceUnavailableException;

/** HTTP client for event-service internal API (/internal/events/**). */
@Component
public class EventClient {

    private static final String SERVICE = "event-service";

    private final RestClient restClient;

    public EventClient(@Qualifier("eventServiceRestClient") RestClient restClient) {
        this.restClient = restClient;
    }

    public EventInfo getEvent(Long eventId) {
        try {
            EventInfo event = restClient.get()
                    .uri("/internal/events/{id}", eventId)
                    .retrieve()
                    .body(EventInfo.class);
            if (event == null) {
                throw new ServiceUnavailableException("EVENT_SERVICE_UNAVAILABLE", "Empty response from event-service");
            }
            return event;
        } catch (RestClientException e) {
            throw DownstreamErrors.translate(SERVICE, e);
        }
    }

    /** Ids of events cancelled at or after {@code since}, newest first (at most 1000). */
    public List<Long> cancelledSince(Instant since) {
        try {
            Long[] ids = restClient.get()
                    .uri(uri -> uri.path("/internal/events/cancelled").queryParam("since", since.toString()).build())
                    .retrieve()
                    .body(Long[].class);
            return ids == null ? List.of() : Arrays.asList(ids);
        } catch (RestClientException e) {
            throw DownstreamErrors.translate(SERVICE, e);
        }
    }
}
