package uz.devlopers.ticket.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * The part of event-service's internal event response that ticket-service needs.
 *
 * @param organizerId user id of the owner; {@code null} = owned by the administrators
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record EventSummary(Long id, String organizerId) {
}
