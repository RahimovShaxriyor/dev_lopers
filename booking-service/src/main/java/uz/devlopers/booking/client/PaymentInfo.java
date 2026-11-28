package uz.devlopers.booking.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** The part of payment-service's answer that booking-service needs. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PaymentInfo(Long id, String status) {
}
