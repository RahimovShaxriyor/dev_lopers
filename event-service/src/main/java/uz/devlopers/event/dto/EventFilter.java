package uz.devlopers.event.dto;

import java.time.Instant;
import java.util.List;
import uz.devlopers.event.entity.EventCategory;
import uz.devlopers.event.entity.EventStatus;

/**
 * Filters of {@code GET /api/events}; every one is optional ({@code null} / empty = no filter) and they are combined
 * with AND. The visibility rules (drafts only for their owner and ADMINs) apply on top of them.
 *
 * @param status     exact status
 * @param categories any of these genres
 * @param from       starts at or after this moment
 * @param to         starts before this moment
 * @param city       exact city, case-insensitive
 * @param q          part of the title, the venue or an artist name, case-insensitive
 * @param upcoming   {@code true} = only PUBLISHED events that have not started yet
 */
public record EventFilter(
        EventStatus status,
        List<EventCategory> categories,
        Instant from,
        Instant to,
        String city,
        String q,
        boolean upcoming
) {
}
