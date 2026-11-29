package uz.devlopers.event.dto;

import static uz.devlopers.event.dto.EventFields.AGE_LIMIT_MAX;
import static uz.devlopers.event.dto.EventFields.ARTIST_MAX;
import static uz.devlopers.event.dto.EventFields.CITY_MAX;
import static uz.devlopers.event.dto.EventFields.IMAGE_URL_MAX;
import static uz.devlopers.event.dto.EventFields.IMAGE_URL_OR_EMPTY_PATTERN;
import static uz.devlopers.event.dto.EventFields.LINEUP_MAX_ITEMS;
import static uz.devlopers.event.dto.EventFields.TAGS_MAX_ITEMS;
import static uz.devlopers.event.dto.EventFields.TAG_MAX;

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
 * Full update (PUT): title, venue, startsAt and status must be sent. The poster fields (imageUrl ... tags) are
 * optional: a missing or {@code null} one keeps its current value, so an old client that only cancels an event does
 * not wipe them. {@code imageUrl: ""} removes the image, {@code []} empties lineup or tags; a stated age limit is
 * not removed, only changed ({@code 0} = for everybody).
 */
public record UpdateEventRequest(
        @NotBlank @Size(max = 200) String title,
        @Size(max = 4000) String description,
        @NotBlank @Size(max = 300) String venue,
        @NotNull OffsetDateTime startsAt,
        @NotNull EventStatus status,
        @Size(max = IMAGE_URL_MAX) @Pattern(regexp = IMAGE_URL_OR_EMPTY_PATTERN) String imageUrl,
        EventCategory category,
        @Size(max = LINEUP_MAX_ITEMS) List<@NotBlank @Size(max = ARTIST_MAX) String> lineup,
        @Min(0) @Max(AGE_LIMIT_MAX) Integer ageLimit,
        @Size(min = 1, max = CITY_MAX) @Pattern(regexp = ".*\\S.*") String city,
        @Size(max = TAGS_MAX_ITEMS) List<@NotBlank @Size(max = TAG_MAX) String> tags
) {
}
