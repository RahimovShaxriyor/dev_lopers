package uz.devlopers.event.controller;

import io.swagger.v3.oas.annotations.Hidden;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.Instant;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import uz.devlopers.event.dto.InternalEventResponse;
import uz.devlopers.event.service.EventService;

/**
 * Service-to-service API (role SERVICE) used by seat-service, ticket-service and booking-service: the event in any
 * status, with its owner, and the list of cancelled events. The gateway does NOT route /internal/**.
 */
@Hidden
@RestController
@RequestMapping("/internal/events")
public class InternalEventController {

    private final EventService eventService;

    public InternalEventController(EventService eventService) {
        this.eventService = eventService;
    }

    @GetMapping("/{id}")
    public InternalEventResponse get(@PathVariable Long id) {
        return eventService.getInternal(id);
    }

    /** Ids of events cancelled at or after {@code since} (ISO-8601), newest first. */
    @GetMapping("/cancelled")
    public List<Long> cancelled(@RequestParam Instant since,
                                @RequestParam(defaultValue = "1000") @Min(1) @Max(1000) int limit) {
        return eventService.cancelledSince(since, limit);
    }
}
