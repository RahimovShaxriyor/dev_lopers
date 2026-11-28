package uz.devlopers.payment.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * The part of booking-service's BookingResponse that payment-service needs. The deadline is not here on purpose:
 * only booking-service decides (by its own clock) whether a booking can still be paid - see start-payment.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record BookingInfo(Long id, String userId, long amountMinor, String currency, String status) {

    private static final String PENDING = "PENDING";

    public boolean isPending() {
        return PENDING.equals(status);
    }
}
