package uz.devlopers.ticket.service;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import uz.devlopers.common.exception.ApiException;
import uz.devlopers.common.exception.NotFoundException;
import uz.devlopers.common.security.CurrentUser;
import uz.devlopers.common.security.Roles;
import uz.devlopers.ticket.client.EventClient;

/**
 * Who may check tickets in at the entrance of an event: an ADMIN for every event, an ORGANIZER only for
 * the events they own (event-service {@code organizer_id}). Events without an owner belong to the ADMINs.
 *
 * <p>The owner of an event never changes, so it is asked from event-service once per event and kept in
 * memory: a busy entrance does not call event-service for every scan. ADMIN scans never call it.
 * Unknown events are not remembered (they may be created later). If event-service is down, organizers
 * of events not seen yet get 503 EVENT_SERVICE_UNAVAILABLE.
 */
@Component
public class EventAccess {

    /** More events than this at once means the cache is simply started over. */
    private static final int MAX_CACHED_EVENTS = 10_000;

    private final EventClient eventClient;
    private final Map<Long, Optional<String>> ownerByEvent = new ConcurrentHashMap<>();

    public EventAccess(EventClient eventClient) {
        this.eventClient = eventClient;
    }

    public void checkCanScan(CurrentUser user, Long eventId) {
        if (user.isAdmin()) {
            return;
        }
        if (user.hasRole(Roles.ORGANIZER) && ownerOf(eventId).filter(user.id()::equals).isPresent()) {
            return;
        }
        throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN",
                "Not allowed to check tickets for event " + eventId);
    }

    /** Empty = the event has no owner, or it does not exist. */
    private Optional<String> ownerOf(Long eventId) {
        Optional<String> cached = ownerByEvent.get(eventId);
        if (cached != null) {
            return cached;
        }
        Optional<String> owner;
        try {
            owner = Optional.ofNullable(eventClient.getEvent(eventId).organizerId());
        } catch (NotFoundException e) {
            return Optional.empty();
        }
        if (ownerByEvent.size() >= MAX_CACHED_EVENTS) {
            ownerByEvent.clear();
        }
        ownerByEvent.put(eventId, owner);
        return owner;
    }
}
