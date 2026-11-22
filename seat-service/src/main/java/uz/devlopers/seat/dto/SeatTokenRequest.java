package uz.devlopers.seat.dto;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record SeatTokenRequest(@NotNull UUID holdToken) {
}
