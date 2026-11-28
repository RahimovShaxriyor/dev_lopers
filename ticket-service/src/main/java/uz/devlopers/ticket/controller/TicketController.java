package uz.devlopers.ticket.controller;

import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import uz.devlopers.common.security.CurrentUser;
import uz.devlopers.ticket.dto.PageResponse;
import uz.devlopers.ticket.dto.TicketResponse;
import uz.devlopers.ticket.dto.TicketValidationResponse;
import uz.devlopers.ticket.dto.ValidateTicketRequest;
import uz.devlopers.ticket.service.TicketService;

/** Public API (exposed through the gateway as /api/tickets/**). */
@Tag(name = "Tickets", description = "Own tickets and QR check")
@RestController
@RequestMapping("/api/tickets")
public class TicketController {

    private final TicketService ticketService;

    public TicketController(TicketService ticketService) {
        this.ticketService = ticketService;
    }

    @GetMapping("/{id}")
    public TicketResponse get(@PathVariable UUID id, CurrentUser user) {
        return ticketService.get(id, user);
    }

    /** The caller's own tickets, newest first. */
    @GetMapping
    public PageResponse<TicketResponse> list(@RequestParam(defaultValue = "0") @Min(0) @Max(10_000) int page,
                                             @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
                                             CurrentUser user) {
        return ticketService.listOwn(user.id(), page, size);
    }

    @GetMapping(params = "bookingId")
    public TicketResponse getByBooking(@RequestParam @Positive Long bookingId, CurrentUser user) {
        return ticketService.getByBooking(bookingId, user);
    }

    /**
     * Checks a scanned QR token at the entrance of an event (ORGANIZER or ADMIN) and uses the ticket up.
     * Always 200: the answer is in the {@code valid} field ({@code reason} says why not).
     */
    @PostMapping("/validate")
    public TicketValidationResponse validate(@Valid @RequestBody ValidateTicketRequest request, CurrentUser user) {
        return ticketService.validate(request, user);
    }
}
