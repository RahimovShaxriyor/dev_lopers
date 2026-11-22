package uz.devlopers.booking.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.UUID;

/** The part of ticket-service's answer that booking-service needs. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record TicketInfo(UUID id) {
}
