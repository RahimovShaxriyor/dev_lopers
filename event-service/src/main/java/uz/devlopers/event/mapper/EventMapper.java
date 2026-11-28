package uz.devlopers.event.mapper;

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
                event.getCreatedAt(),
                event.getUpdatedAt());
    }

    public InternalEventResponse toInternal(Event event) {
        return new InternalEventResponse(event.getId(), event.getStatus(), event.getStartsAt(), event.getOrganizerId());
    }
}
