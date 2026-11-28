package uz.devlopers.event.controller;

import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import uz.devlopers.event.dto.InternalEventResponse;
import uz.devlopers.event.service.EventService;

/**
 * Service-to-service API (role SERVICE) used by seat-service and ticket-service: the event in any status,
 * with its owner. The gateway does NOT route /internal/**.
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
}
