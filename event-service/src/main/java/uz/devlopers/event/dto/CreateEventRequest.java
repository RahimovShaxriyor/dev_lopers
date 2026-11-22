package uz.devlopers.event.dto;

import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import uz.devlopers.event.entity.EventStatus;

/**
 * @param startsAt ISO-8601 date-time with offset, e.g. {@code 2026-12-20T19:00:00+05:00}
 * @param status   optional, defaults to DRAFT
 */
public record CreateEventRequest(
        @NotBlank @Size(max = 200) String title,
        @Size(max = 4000) String description,
        @NotBlank @Size(max = 300) String venue,
        @NotNull @Future OffsetDateTime startsAt,
        EventStatus status
) {
}
