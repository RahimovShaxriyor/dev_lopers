package uz.devlopers.ticket.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** Internal request from booking-service: the booking {@code bookingId} was refunded, its ticket is cancelled. */
public record CancelTicketRequest(@NotNull @Positive Long bookingId) {
}
