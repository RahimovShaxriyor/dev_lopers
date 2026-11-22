package uz.devlopers.seat.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/** @param priceMinor price in minor units (tiyin): 150 000 UZS = 15000000 */
public record SeatItem(
        @NotBlank @Size(max = 20) String rowLabel,
        @NotNull @Positive Integer seatNumber,
        @NotNull @PositiveOrZero Long priceMinor
) {
}
