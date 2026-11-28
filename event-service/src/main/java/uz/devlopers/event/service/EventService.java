package uz.devlopers.event.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uz.devlopers.common.exception.ApiException;
import uz.devlopers.common.exception.ConflictException;
import uz.devlopers.common.exception.NotFoundException;
import uz.devlopers.common.security.CurrentUser;
import uz.devlopers.event.dto.CreateEventRequest;
import uz.devlopers.event.dto.EventResponse;
import uz.devlopers.event.dto.InternalEventResponse;
import uz.devlopers.event.dto.PageResponse;
import uz.devlopers.event.dto.UpdateEventRequest;
import uz.devlopers.event.entity.Event;
import uz.devlopers.event.entity.EventStatus;
import uz.devlopers.event.mapper.EventMapper;
import uz.devlopers.event.repository.EventRepository;

/**
 * Events and their life cycle (see {@link EventStatus}). Access rules:
 * <ul>
 *   <li>a DRAFT is seen only by its organizer and ADMINs; everybody sees the other statuses;</li>
 *   <li>only the organizer who created the event and ADMINs may change it. For anybody else the event
 *       answers 404, as if it did not exist (same rule as other people's bookings and tickets).</li>
 * </ul>
 * Read methods take {@code viewer = null} for an anonymous visitor.
 */
@Service
public class EventService {

    private final EventRepository eventRepository;
    private final EventMapper eventMapper;
    private final Clock clock;
    private final Duration completeAfterStart;

    public EventService(EventRepository eventRepository, EventMapper eventMapper, Clock clock,
                        @Value("${event.completion.after-start:PT12H}") Duration completeAfterStart) {
        this.eventRepository = eventRepository;
        this.eventMapper = eventMapper;
        this.clock = clock;
        this.completeAfterStart = completeAfterStart;
    }

    /** The creator becomes the owner. {@code startsAt} in the future is checked by {@code @Future}. */
    @Transactional
    public EventResponse create(CreateEventRequest request, CurrentUser creator) {
        EventStatus status = request.status() != null ? request.status() : EventStatus.DRAFT;
        if (!status.isInitial()) {
            throw new ConflictException("EVENT_STATUS_TRANSITION_INVALID",
                    "A new event can only be DRAFT or PUBLISHED, not " + status);
        }
        Instant now = clock.instant();
        Event event = new Event();
        event.setTitle(request.title().trim());
        event.setDescription(request.description());
        event.setVenue(request.venue().trim());
        event.setStartsAt(request.startsAt().toInstant());
        event.setStatus(status);
        event.setOrganizerId(creator.id());
        event.setCreatedAt(now);
        event.setUpdatedAt(now);
        return eventMapper.toResponse(eventRepository.save(event));
    }

    @Transactional(readOnly = true)
    public PageResponse<EventResponse> list(EventStatus status, int page, int size, CurrentUser viewer) {
        PageRequest pageRequest = PageRequest.of(page, size, Sort.by("startsAt").ascending().and(Sort.by("id")));
        return PageResponse.of(findVisible(status, pageRequest, viewer), eventMapper::toResponse);
    }

    private Page<Event> findVisible(EventStatus status, PageRequest pageRequest, CurrentUser viewer) {
        if (viewer != null && viewer.isAdmin()) {
            return status == null
                    ? eventRepository.findAll(pageRequest)
                    : eventRepository.findByStatus(status, pageRequest);
        }
        if (status == EventStatus.DRAFT) {
            return viewer == null
                    ? Page.empty(pageRequest)
                    : eventRepository.findByStatusAndOrganizerId(EventStatus.DRAFT, viewer.id(), pageRequest);
        }
        if (status != null) {
            return eventRepository.findByStatus(status, pageRequest);
        }
        return viewer == null
                ? eventRepository.findByStatusNot(EventStatus.DRAFT, pageRequest)
                : eventRepository.findVisibleTo(viewer.id(), pageRequest);
    }

    @Transactional(readOnly = true)
    public EventResponse get(Long id, CurrentUser viewer) {
        Event event = findEvent(id);
        if (event.getStatus() == EventStatus.DRAFT && !canManage(event, viewer)) {
            throw notFound(id);
        }
        return eventMapper.toResponse(event);
    }

    /** For other services (service token): any status, with the owner. */
    @Transactional(readOnly = true)
    public InternalEventResponse getInternal(Long id) {
        return eventMapper.toInternal(findEvent(id));
    }

    /**
     * For booking-service (service token): ids of events cancelled since {@code since}, newest first, at most
     * {@code limit}. booking-service cancels and refunds the bookings of these events (ADR 0011).
     */
    @Transactional(readOnly = true)
    public List<Long> cancelledSince(Instant since, int limit) {
        return eventRepository.findCancelledIdsSince(since, Limit.of(limit));
    }

    /**
     * Full update by the owner or an ADMIN. Rules, in this order:
     * <ol>
     *   <li>a CANCELLED or COMPLETED event cannot be changed at all - 409 {@code EVENT_STATUS_FINAL};</li>
     *   <li>the status may only move along {@link EventStatus#canMoveTo} - 409 {@code EVENT_STATUS_TRANSITION_INVALID};</li>
     *   <li>a new {@code startsAt}, and the start of an event being published, must be in the future -
     *       400 {@code EVENT_START_IN_PAST};</li>
     *   <li>COMPLETED only after the start - 409 {@code EVENT_NOT_STARTED}.</li>
     * </ol>
     * Side effects of a cancellation (bookings cancelled, tickets cancelled, money refunded) are done by
     * booking-service, which asks for cancelled events ({@link #cancelledSince}, ADR 0011).
     */
    @Transactional
    public EventResponse update(Long id, UpdateEventRequest request, CurrentUser editor) {
        Event event = findEvent(id);
        if (!canManage(event, editor)) {
            throw notFound(id);
        }
        EventStatus current = event.getStatus();
        EventStatus target = request.status();
        if (current.isFinal()) {
            throw new ConflictException("EVENT_STATUS_FINAL",
                    "Event status " + current + " is final and the event cannot be changed");
        }
        if (!current.canMoveTo(target)) {
            throw new ConflictException("EVENT_STATUS_TRANSITION_INVALID",
                    "Event status cannot change from " + current + " to " + target);
        }
        Instant now = clock.instant();
        Instant startsAt = request.startsAt().toInstant();
        boolean startChanged = !startsAt.equals(event.getStartsAt());
        boolean publishing = current == EventStatus.DRAFT && target == EventStatus.PUBLISHED;
        if ((startChanged || publishing) && !startsAt.isAfter(now)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "EVENT_START_IN_PAST",
                    "startsAt must be in the future");
        }
        if (target == EventStatus.COMPLETED && startsAt.isAfter(now)) {
            throw new ConflictException("EVENT_NOT_STARTED",
                    "Event " + id + " has not started yet and cannot be COMPLETED");
        }
        event.setTitle(request.title().trim());
        event.setDescription(request.description());
        event.setVenue(request.venue().trim());
        event.setStartsAt(startsAt);
        event.setStatus(target);
        event.setUpdatedAt(now);
        return eventMapper.toResponse(eventRepository.saveAndFlush(event));
    }

    /** Background job: PUBLISHED events that started {@code completeAfterStart} ago become COMPLETED. */
    public int completeStartedEvents() {
        Instant now = clock.instant();
        return eventRepository.completeStartedBefore(now.minus(completeAfterStart), now);
    }

    private static boolean canManage(Event event, CurrentUser user) {
        return user != null && event.isManagedBy(user.id(), user.isAdmin());
    }

    private Event findEvent(Long id) {
        return eventRepository.findById(id).orElseThrow(() -> notFound(id));
    }

    private static NotFoundException notFound(Long id) {
        return new NotFoundException("EVENT_NOT_FOUND", "Event " + id + " not found");
    }
}
