package uz.devlopers.payment.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Instant;

/** The part of booking-service's BookingResponse that payment-service needs. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record BookingInfo(Long id, String userId, long amountMinor, String currency, String status,
                          Instant expiresAt) {

    private static final String PENDING = "PENDING";

    public boolean isPending() {
        return PENDING.equals(status);
    }
}
