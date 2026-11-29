package uz.devlopers.event.dto;

import java.time.Instant;
import java.util.List;
import uz.devlopers.event.entity.EventCategory;
import uz.devlopers.event.entity.EventStatus;

/**
 * All timestamps are UTC (ISO-8601, e.g. {@code 2026-12-20T14:00:00Z}). {@code imageUrl} and {@code ageLimit} may be
 * {@code null}; {@code lineup} and {@code tags} are never {@code null} (empty lists).
 */
public record EventResponse(
        Long id,
        String title,
        String description,
        String venue,
        Instant startsAt,
        EventStatus status,
        String imageUrl,
        EventCategory category,
        List<String> lineup,
        Integer ageLimit,
        String city,
        List<String> tags,
        Instant createdAt,
        Instant updatedAt
) {
}
