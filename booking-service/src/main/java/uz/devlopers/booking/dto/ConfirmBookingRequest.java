package uz.devlopers.booking.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** Internal request from payment-service: start, release or confirm the payment {@code paymentId}. */
public record ConfirmBookingRequest(@NotNull @Positive Long paymentId) {
}
