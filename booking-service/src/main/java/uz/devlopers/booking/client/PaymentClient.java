package uz.devlopers.booking.client;

import java.util.Map;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import uz.devlopers.common.exception.DownstreamErrors;
import uz.devlopers.common.exception.ServiceUnavailableException;

/** HTTP client for payment-service internal API (/internal/payments/**). */
@Component
public class PaymentClient {

    private final RestClient restClient;

    public PaymentClient(@Qualifier("paymentServiceRestClient") RestClient restClient) {
        this.restClient = restClient;
    }

    /**
     * Asks payment-service to give the money of the paid booking back. Idempotent: the answer is REFUND_PENDING
     * (payment-service retries the provider itself) or REFUNDED. 404/409 keep payment-service's code.
     */
    public PaymentInfo refund(Long paymentId, Long bookingId, String reason) {
        try {
            PaymentInfo payment = restClient.post()
                    .uri("/internal/payments/{id}/refund", paymentId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("bookingId", bookingId, "reason", reason))
                    .retrieve()
                    .body(PaymentInfo.class);
            if (payment == null) {
                throw new ServiceUnavailableException("PAYMENT_SERVICE_UNAVAILABLE", "Empty response from payment-service");
            }
            return payment;
        } catch (RestClientException e) {
            throw DownstreamErrors.translate("payment-service", e);
        }
    }
}
