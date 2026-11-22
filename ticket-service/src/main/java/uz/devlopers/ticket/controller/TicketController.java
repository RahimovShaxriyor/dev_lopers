package uz.devlopers.ticket.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import uz.devlopers.ticket.dto.TicketResponse;
import uz.devlopers.ticket.dto.TicketValidationResponse;
import uz.devlopers.ticket.dto.ValidateTicketRequest;
import uz.devlopers.ticket.service.TicketService;

/** Public API (exposed through the gateway as /api/tickets/**). */
@RestController
@RequestMapping("/api/tickets")
public class TicketController {

    private final TicketService ticketService;

    public TicketController(TicketService ticketService) {
        this.ticketService = ticketService;
    }

    @GetMapping("/{id}")
    public TicketResponse get(@PathVariable UUID id) {
        return ticketService.get(id);
    }

    @GetMapping
    public TicketResponse getByBooking(@RequestParam @Positive Long bookingId) {
        return ticketService.getByBooking(bookingId);
    }

    /** Checks a scanned QR token. Always 200: the answer is in the {@code valid} field. */
    @PostMapping("/validate")
    public TicketValidationResponse validate(@Valid @RequestBody ValidateTicketRequest request) {
        return ticketService.validate(request.qrToken());
    }
}
