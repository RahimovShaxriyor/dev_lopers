package uz.devlopers.payment.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * The amount is NOT sent by the client: it is taken from the booking.
 *
 * @param cardToken mock provider test token: {@code tok_success} (or any other) is approved,
 *                  {@code tok_fail} is declined
 */
public record CreatePaymentRequest(
        @NotNull @Positive Long bookingId,
        @NotBlank @Size(max = 64) String cardToken
) {
}
