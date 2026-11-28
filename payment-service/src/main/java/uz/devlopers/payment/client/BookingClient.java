package uz.devlopers.payment.client;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import uz.devlopers.common.exception.ApiException;
import uz.devlopers.common.exception.DownstreamErrors;
import uz.devlopers.common.exception.RemoteProblem;
import uz.devlopers.common.exception.ServiceUnavailableException;

/**
 * HTTP client for booking-service internal API (/internal/bookings/**). Errors: 404/409 keep booking-service's code,
 * 422 (booking-service refused for good, e.g. TICKET_ISSUE_REJECTED) becomes a 422 {@link ApiException},
 * anything else is 503.
 */
@Component
public class BookingClient {

    private static final String SERVICE = "booking-service";

    private final RestClient bookingServiceRestClient;

    public BookingClient(RestClient bookingServiceRestClient) {
        this.bookingServiceRestClient = bookingServiceRestClient;
    }

    public BookingInfo getBooking(Long bookingId) {
        try {
            BookingInfo booking = bookingServiceRestClient.get()
                    .uri("/internal/bookings/{id}", bookingId)
                    .retrieve()
                    .body(BookingInfo.class);
            if (booking == null) {
                throw new ServiceUnavailableException("BOOKING_SERVICE_UNAVAILABLE", "Empty response from booking-service");
            }
            return booking;
        } catch (RestClientException e) {
            throw translate(e);
        }
    }

    /** Before the charge: booking-service binds the payment and extends the booking and the seat hold. Idempotent. */
    public void startPayment(Long bookingId, Long paymentId) {
        post("/internal/bookings/{id}/start-payment", bookingId, paymentId);
    }

    /** The charge failed (no money taken): booking-service unbinds the payment. Idempotent. */
    public void releasePayment(Long bookingId, Long paymentId) {
        post("/internal/bookings/{id}/release-payment", bookingId, paymentId);
    }

    /** Idempotent on booking-service side for the same paymentId. */
    public void confirmBooking(Long bookingId, Long paymentId) {
        post("/internal/bookings/{id}/confirm", bookingId, paymentId);
    }

    private void post(String uri, Long bookingId, Long paymentId) {
        try {
            bookingServiceRestClient.post()
                    .uri(uri, bookingId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("paymentId", paymentId))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException e) {
            throw translate(e);
        }
    }

    private static ApiException translate(RestClientException e) {
        if (e instanceof HttpClientErrorException error
                && error.getStatusCode().value() == HttpStatus.UNPROCESSABLE_CONTENT.value()) {
            RemoteProblem problem = readProblem(error);
            String code = problem != null && problem.code() != null ? problem.code() : "BOOKING_REJECTED";
            String detail = problem != null && problem.detail() != null ? problem.detail() : error.getStatusText();
            return new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, code, detail);
        }
        return DownstreamErrors.translate(SERVICE, e);
    }

    private static RemoteProblem readProblem(HttpClientErrorException error) {
        try {
            return error.getResponseBodyAs(RemoteProblem.class);
        } catch (RuntimeException ignored) {
            return null;
        }
    }
}
