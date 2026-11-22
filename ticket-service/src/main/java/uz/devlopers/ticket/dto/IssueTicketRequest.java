package uz.devlopers.ticket.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/** Internal request from booking-service after a booking is paid. */
public record IssueTicketRequest(
        @NotNull @Positive Long bookingId,
        @NotBlank @Size(max = 64) String userId,
        @NotNull @Positive Long eventId,
        @NotNull @Positive Long seatId
) {
}
