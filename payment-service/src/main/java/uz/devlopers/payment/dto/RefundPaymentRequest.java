package uz.devlopers.payment.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * Internal request from booking-service: give the money of a paid booking back.
 *
 * @param bookingId must be the booking of the payment (a guard against a wrong id)
 * @param reason    stored as the payment's failure reason, e.g. USER_REQUEST or EVENT_CANCELLED
 */
public record RefundPaymentRequest(
        @NotNull @Positive Long bookingId,
        @NotBlank @Size(max = 50) String reason
) {
}
