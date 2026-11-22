package uz.devlopers.seat.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * Adds many seats to one event at once.
 *
 * @param currency ISO-4217 code, optional, defaults to UZS
 */
public record CreateSeatsRequest(
        @NotNull @Positive Long eventId,
        @Pattern(regexp = "[A-Z]{3}") String currency,
        @NotEmpty @Size(max = 500) List<@Valid @NotNull SeatItem> seats
) {
}
