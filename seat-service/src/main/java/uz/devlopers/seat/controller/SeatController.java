package uz.devlopers.seat.controller;

import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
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
import uz.devlopers.seat.dto.EventSeatSummary;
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

    /**
     * All seats of an event (at most {@code seat.max-seats-per-event}, 5000), open to everybody. Seats of a DRAFT
     * event are shown only to its organizer and ADMINs; for anybody else the event answers 404.
     */
    @GetMapping
    public List<SeatResponse> list(@RequestParam @Positive Long eventId,
                                   @RequestParam(defaultValue = "false") boolean availableOnly,
                                   @AuthenticationPrincipal Jwt jwt) {
        return seatService.listSeats(eventId, availableOnly, viewer(jwt));
    }

    /**
     * Prices and free seats of up to 100 events at once ({@code eventIds=1,2,3}), open to everybody. Events the caller
     * may not see (another organizer's DRAFT) and unknown ids are left out of the list.
     */
    @GetMapping("/summary")
    public List<EventSeatSummary> summary(
            @RequestParam @NotEmpty @Size(max = 100) List<@NotNull @Positive Long> eventIds,
            @AuthenticationPrincipal Jwt jwt) {
        return seatService.summarize(eventIds, viewer(jwt));
    }

    @GetMapping("/{id}")
    public SeatResponse get(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt) {
        return seatService.getSeat(id, viewer(jwt));
    }

    @GetMapping("/{id}/availability")
    public SeatAvailabilityResponse availability(@PathVariable Long id, @AuthenticationPrincipal Jwt jwt) {
        return seatService.getAvailability(id, viewer(jwt));
    }

    /** Reading is open, so the caller may be anonymous ({@code null}). */
    private static CurrentUser viewer(Jwt jwt) {
        return jwt == null ? null : CurrentUser.from(jwt);
    }
}
