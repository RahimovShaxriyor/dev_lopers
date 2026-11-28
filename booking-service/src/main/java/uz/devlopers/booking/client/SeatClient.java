package uz.devlopers.booking.client;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import uz.devlopers.common.exception.DownstreamErrors;
import uz.devlopers.common.exception.ServiceUnavailableException;

/** HTTP client for seat-service internal API (/internal/seats/**). */
@Component
public class SeatClient {

    private static final Logger log = LoggerFactory.getLogger(SeatClient.class);
    private static final String SERVICE = "seat-service";

    private final RestClient restClient;

    public SeatClient(@Qualifier("seatServiceRestClient") RestClient restClient) {
        this.restClient = restClient;
    }

    public SeatHold hold(Long seatId, UUID holdToken, Instant heldUntil) {
        try {
            SeatHold hold = restClient.post()
                    .uri("/internal/seats/{id}/hold", seatId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("holdToken", holdToken, "heldUntil", heldUntil))
                    .retrieve()
                    .body(SeatHold.class);
            if (hold == null) {
                throw new ServiceUnavailableException("SEAT_SERVICE_UNAVAILABLE", "Empty response from seat-service");
            }
            return hold;
        } catch (RestClientException e) {
            throw DownstreamErrors.translate(SERVICE, e);
        }
    }

    /** Moves the deadline of our own hold (same token). 409 if the hold was lost. */
    public void extendHold(Long seatId, UUID holdToken, Instant heldUntil) {
        try {
            restClient.post()
                    .uri("/internal/seats/{id}/extend", seatId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("holdToken", holdToken, "heldUntil", heldUntil))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException e) {
            throw DownstreamErrors.translate(SERVICE, e);
        }
    }

    public void sell(Long seatId, UUID holdToken) {
        try {
            restClient.post()
                    .uri("/internal/seats/{id}/sell", seatId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("holdToken", holdToken))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException e) {
            throw DownstreamErrors.translate(SERVICE, e);
        }
    }

    /** A refunded booking gives its sold seat back (same token). Idempotent. */
    public void returnSold(Long seatId, UUID holdToken) {
        try {
            restClient.post()
                    .uri("/internal/seats/{id}/return", seatId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("holdToken", holdToken))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException e) {
            throw DownstreamErrors.translate(SERVICE, e);
        }
    }

    /**
     * Best effort: if seat-service is down the hold simply expires there by time,
     * so a failure here must not break the caller.
     */
    public void releaseQuietly(Long seatId, UUID holdToken) {
        try {
            restClient.post()
                    .uri("/internal/seats/{id}/release", seatId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("holdToken", holdToken))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException e) {
            log.warn("Could not release seat {}; the hold will expire by time: {}", seatId, e.getMessage());
        }
    }
}
