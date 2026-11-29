package uz.devlopers.event.dto;

import static uz.devlopers.event.dto.EventFields.AGE_LIMIT_MAX;
import static uz.devlopers.event.dto.EventFields.ARTIST_MAX;
import static uz.devlopers.event.dto.EventFields.CITY_MAX;
import static uz.devlopers.event.dto.EventFields.IMAGE_URL_MAX;
import static uz.devlopers.event.dto.EventFields.IMAGE_URL_OR_EMPTY_PATTERN;
import static uz.devlopers.event.dto.EventFields.LINEUP_MAX_ITEMS;
import static uz.devlopers.event.dto.EventFields.TAGS_MAX_ITEMS;
import static uz.devlopers.event.dto.EventFields.TAG_MAX;

import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.List;
import uz.devlopers.event.entity.EventCategory;
import uz.devlopers.event.entity.EventStatus;

/**
 * @param startsAt ISO-8601 date-time with offset, e.g. {@code 2026-12-20T19:00:00+05:00}
 * @param status   optional, defaults to DRAFT
 * @param imageUrl optional cover: {@code /images/events/x.webp} or an https URL (see {@link EventFields}); {@code ""}
 *                 = no image
 * @param category optional, defaults to OTHER
 * @param lineup   optional artist names (at most 20)
 * @param ageLimit optional minimum age, 0-21
 * @param city     optional, defaults to Tashkent
 * @param tags     optional labels (at most 10)
 */
public record CreateEventRequest(
        @NotBlank @Size(max = 200) String title,
        @Size(max = 4000) String description,
        @NotBlank @Size(max = 300) String venue,
        @NotNull @Future OffsetDateTime startsAt,
        EventStatus status,
        @Size(max = IMAGE_URL_MAX) @Pattern(regexp = IMAGE_URL_OR_EMPTY_PATTERN) String imageUrl,
        EventCategory category,
        @Size(max = LINEUP_MAX_ITEMS) List<@NotBlank @Size(max = ARTIST_MAX) String> lineup,
        @Min(0) @Max(AGE_LIMIT_MAX) Integer ageLimit,
        @Size(min = 1, max = CITY_MAX) @Pattern(regexp = ".*\\S.*") String city,
        @Size(max = TAGS_MAX_ITEMS) List<@NotBlank @Size(max = TAG_MAX) String> tags
) {
}
