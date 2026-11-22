package uz.devlopers.seat.dto;

import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.UUID;

/**
 * Internal request from booking-service.
 *
 * @param holdToken unique token of the booking; the same token must be used to sell or release the seat
 * @param heldUntil when the hold expires (UTC)
 */
public record HoldSeatRequest(@NotNull UUID holdToken, @NotNull Instant heldUntil) {
}
