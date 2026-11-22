package uz.devlopers.payment.client;

import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import uz.devlopers.payment.exception.DownstreamErrors;
import uz.devlopers.payment.exception.ServiceUnavailableException;

/** HTTP client for booking-service internal API (/internal/bookings/**). */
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
            throw DownstreamErrors.translate(SERVICE, e);
        }
    }

    /** Idempotent on booking-service side for the same paymentId. */
    public void confirmBooking(Long bookingId, Long paymentId) {
        try {
            bookingServiceRestClient.post()
                    .uri("/internal/bookings/{id}/confirm", bookingId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("paymentId", paymentId))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException e) {
            throw DownstreamErrors.translate(SERVICE, e);
        }
    }
}
