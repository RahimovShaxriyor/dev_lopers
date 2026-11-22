package uz.devlopers.event.service;

import java.time.Clock;
import java.time.Instant;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uz.devlopers.common.exception.ConflictException;
import uz.devlopers.common.exception.NotFoundException;
import uz.devlopers.event.dto.CreateEventRequest;
import uz.devlopers.event.dto.EventResponse;
import uz.devlopers.event.dto.PageResponse;
import uz.devlopers.event.dto.UpdateEventRequest;
import uz.devlopers.event.entity.Event;
import uz.devlopers.event.entity.EventStatus;
import uz.devlopers.event.mapper.EventMapper;
import uz.devlopers.event.repository.EventRepository;

@Service
public class EventService {

    private final EventRepository eventRepository;
    private final EventMapper eventMapper;
    private final Clock clock;

    public EventService(EventRepository eventRepository, EventMapper eventMapper, Clock clock) {
        this.eventRepository = eventRepository;
        this.eventMapper = eventMapper;
        this.clock = clock;
    }

    @Transactional
    public EventResponse create(CreateEventRequest request) {
        Instant now = clock.instant();
        Event event = new Event();
        event.setTitle(request.title().trim());
        event.setDescription(request.description());
        event.setVenue(request.venue().trim());
        event.setStartsAt(request.startsAt().toInstant());
        event.setStatus(request.status() != null ? request.status() : EventStatus.DRAFT);
        event.setCreatedAt(now);
        event.setUpdatedAt(now);
        return eventMapper.toResponse(eventRepository.save(event));
    }

    @Transactional(readOnly = true)
    public PageResponse<EventResponse> list(EventStatus status, int page, int size) {
        PageRequest pageRequest = PageRequest.of(page, size, Sort.by("startsAt").ascending().and(Sort.by("id")));
        Page<Event> events = status == null
                ? eventRepository.findAll(pageRequest)
                : eventRepository.findByStatus(status, pageRequest);
        return PageResponse.of(events, eventMapper::toResponse);
    }

    @Transactional(readOnly = true)
    public EventResponse get(Long id) {
        return eventMapper.toResponse(findEvent(id));
    }

    @Transactional
    public EventResponse update(Long id, UpdateEventRequest request) {
        Event event = findEvent(id);
        if (event.getStatus().isFinal() && event.getStatus() != request.status()) {
            throw new ConflictException("EVENT_STATUS_FINAL",
                    "Event status " + event.getStatus() + " is final and cannot be changed");
        }
        event.setTitle(request.title().trim());
        event.setDescription(request.description());
        event.setVenue(request.venue().trim());
        event.setStartsAt(request.startsAt().toInstant());
        event.setStatus(request.status());
        event.setUpdatedAt(clock.instant());
        return eventMapper.toResponse(eventRepository.saveAndFlush(event));
    }

    private Event findEvent(Long id) {
        return eventRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("EVENT_NOT_FOUND", "Event " + id + " not found"));
    }
}
