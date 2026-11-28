package uz.devlopers.ticket.controller;

import io.swagger.v3.oas.annotations.Hidden;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import uz.devlopers.ticket.dto.CancelTicketRequest;
import uz.devlopers.ticket.dto.IssueTicketRequest;
import uz.devlopers.ticket.dto.TicketResponse;
import uz.devlopers.ticket.service.TicketService;

/** Service-to-service API used by booking-service (issue, cancel); not routed by the gateway. */
@Hidden
@RestController
@RequestMapping("/internal/tickets")
public class InternalTicketController {

    private final TicketService ticketService;

    public InternalTicketController(TicketService ticketService) {
        this.ticketService = ticketService;
    }

    /** 201 when a new ticket is created, 200 when the ticket for this booking already existed. */
    @PostMapping
    public ResponseEntity<TicketResponse> issue(@Valid @RequestBody IssueTicketRequest request) {
        TicketService.IssueResult result = ticketService.issue(request);
        if (result.created()) {
            return ResponseEntity.created(URI.create("/api/tickets/" + result.ticket().id())).body(result.ticket());
        }
        return ResponseEntity.ok(result.ticket());
    }

    /** The booking was refunded (by its owner or because the event was cancelled). Idempotent. */
    @PostMapping("/{id}/cancel")
    public TicketResponse cancel(@PathVariable UUID id, @Valid @RequestBody CancelTicketRequest request) {
        return ticketService.cancel(id, request.bookingId());
    }
}
