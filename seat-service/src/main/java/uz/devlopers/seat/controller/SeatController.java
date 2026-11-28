package uz.devlopers.seat.controller;

import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import uz.devlopers.common.security.CurrentUser;
import uz.devlopers.seat.dto.CreateSeatsRequest;
import uz.devlopers.seat.dto.SeatAvailabilityResponse;
import uz.devlopers.seat.dto.SeatResponse;
import uz.devlopers.seat.service.SeatService;

/** Public API (exposed through the gateway as /api/seats/**). */
@Tag(name = "Seats", description = "Seats and availability")
@RestController
@RequestMapping("/api/seats")
public class SeatController {

    private final SeatService seatService;

    public SeatController(SeatService seatService) {
        this.seatService = seatService;
    }

    /** Only the organizer of the event or an ADMIN; for anybody else the event answers 404. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public List<SeatResponse> create(@Valid @RequestBody CreateSeatsRequest request, CurrentUser user) {
        return seatService.createSeats(request, user);
    }

    @GetMapping
    public List<SeatResponse> list(@RequestParam @Positive Long eventId,
                                   @RequestParam(defaultValue = "false") boolean availableOnly) {
        return seatService.listSeats(eventId, availableOnly);
    }

    @GetMapping("/{id}")
    public SeatResponse get(@PathVariable Long id) {
        return seatService.getSeat(id);
    }

    @GetMapping("/{id}/availability")
    public SeatAvailabilityResponse availability(@PathVariable Long id) {
        return seatService.getAvailability(id);
    }
}
