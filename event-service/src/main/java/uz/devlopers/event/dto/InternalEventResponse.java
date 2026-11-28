package uz.devlopers.event.dto;

import java.time.Instant;
import uz.devlopers.event.entity.EventStatus;

/**
 * What other services need to know about an event ({@code GET /internal/events/{id}}), in any status,
 * drafts included.
 *
 * @param organizerId user id of the owner; {@code null} = owned by the administrators
 */
public record InternalEventResponse(Long id, EventStatus status, Instant startsAt, String organizerId) {
}
