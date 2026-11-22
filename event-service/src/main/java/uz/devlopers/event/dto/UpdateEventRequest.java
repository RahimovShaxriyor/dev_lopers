package uz.devlopers.event.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import uz.devlopers.event.entity.EventStatus;

/** Full update (PUT): all required fields must be sent. */
public record UpdateEventRequest(
        @NotBlank @Size(max = 200) String title,
        @Size(max = 4000) String description,
        @NotBlank @Size(max = 300) String venue,
        @NotNull OffsetDateTime startsAt,
        @NotNull EventStatus status
) {
}
