package uz.devlopers.ticket.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * A scanned QR code at the entrance of an event.
 *
 * @param eventId the event the scanner is checking people in for; a ticket of another event is refused
 */
public record ValidateTicketRequest(
        @NotBlank @Size(max = 64) String qrToken,
        @NotNull @Positive Long eventId
) {
}
