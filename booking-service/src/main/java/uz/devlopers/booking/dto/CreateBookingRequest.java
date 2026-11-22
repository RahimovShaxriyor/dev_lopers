package uz.devlopers.booking.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record CreateBookingRequest(@NotNull @Positive Long seatId) {
}
