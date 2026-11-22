package uz.devlopers.event.dto;

import java.time.Instant;
import uz.devlopers.event.entity.EventStatus;

/** All timestamps are UTC (ISO-8601, e.g. {@code 2026-12-20T14:00:00Z}). */
public record EventResponse(
        Long id,
        String title,
        String description,
        String venue,
        Instant startsAt,
        EventStatus status,
        Instant createdAt,
        Instant updatedAt
) {
}
