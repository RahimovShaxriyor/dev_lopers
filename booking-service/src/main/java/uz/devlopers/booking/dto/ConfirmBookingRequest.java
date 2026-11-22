package uz.devlopers.booking.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** Internal request from payment-service after a successful payment. */
public record ConfirmBookingRequest(@NotNull @Positive Long paymentId) {
}
