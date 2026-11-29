package uz.devlopers.event.mapper;

import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Component;
import uz.devlopers.event.dto.EventResponse;
import uz.devlopers.event.dto.InternalEventResponse;
import uz.devlopers.event.entity.Event;

@Component
public class EventMapper {

    public EventResponse toResponse(Event event) {
        return new EventResponse(
                event.getId(),
                event.getTitle(),
                event.getDescription(),
                event.getVenue(),
                event.getStartsAt(),
                event.getStatus(),
                event.getImageUrl(),
                event.getCategory(),
                names(event.getLineup()),
                event.getAgeLimit() == null ? null : event.getAgeLimit().intValue(),
                event.getCity(),
                names(event.getTags()),
                event.getCreatedAt(),
                event.getUpdatedAt());
    }

    /** Never {@code null} and without {@code null} items, whatever the row holds. */
    private static List<String> names(List<String> values) {
        return values == null ? List.of() : values.stream().filter(Objects::nonNull).toList();
    }

    public InternalEventResponse toInternal(Event event) {
        return new InternalEventResponse(event.getId(), event.getStatus(), event.getStartsAt(), event.getOrganizerId());
    }
}
