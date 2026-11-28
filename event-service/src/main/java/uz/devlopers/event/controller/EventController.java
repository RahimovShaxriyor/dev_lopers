package uz.devlopers.event.controller;

import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import uz.devlopers.common.security.CurrentUser;
import uz.devlopers.event.dto.CreateEventRequest;
import uz.devlopers.event.dto.EventResponse;
import uz.devlopers.event.dto.PageResponse;
import uz.devlopers.event.dto.UpdateEventRequest;
import uz.devlopers.event.entity.EventStatus;
import uz.devlopers.event.service.EventService;

@Tag(name = "Events", description = "Events catalogue")
@RestController
@RequestMapping("/api/events")
public class EventController {

    private final EventService eventService;

    public EventController(EventService eventService) {
        this.eventService = eventService;
    }

    @PostMapping
    public ResponseEntity<EventResponse> create(@Valid @RequestBody CreateEventRequest request, CurrentUser user) {
        EventResponse created = eventService.create(request, user);
        return ResponseEntity.created(URI.create("/api/events/" + created.id())).body(created);
    }

    /** Open to everybody; drafts are listed only for their organizer (and all of them for an ADMIN). */
    @GetMapping
    public PageResponse<EventResponse> list(@RequestParam(required = false) EventStatus status,
                                            @RequestParam(defaultValue = "0") @Min(0) @Max(10_000) int page,
                                            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
                                            @AuthenticationPrincipal Jwt jwt) {
        return eventService.list(status, page, size, viewer(jwt));
    }

    @GetMapping("/{id}")
    public EventResponse get(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt) {
        return eventService.get(id, viewer(jwt));
    }

    /** Only the organizer who created the event or an ADMIN; for anybody else 404. */
    @PutMapping("/{id}")
    public EventResponse update(@PathVariable Long id, @Valid @RequestBody UpdateEventRequest request,
                                CurrentUser user) {
        return eventService.update(id, request, user);
    }

    /** Reading is open, so the caller may be anonymous ({@code null}). */
    private static CurrentUser viewer(Jwt jwt) {
        return jwt == null ? null : CurrentUser.from(jwt);
    }
}
