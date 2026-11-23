package uz.devlopers.ticket.service;

import java.time.Clock;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uz.devlopers.common.exception.ConflictException;
import uz.devlopers.common.exception.NotFoundException;
import uz.devlopers.common.security.CurrentUser;
import uz.devlopers.ticket.dto.IssueTicketRequest;
import uz.devlopers.ticket.dto.TicketResponse;
import uz.devlopers.ticket.dto.TicketValidationResponse;
import uz.devlopers.ticket.entity.Ticket;
import uz.devlopers.ticket.entity.TicketStatus;
import uz.devlopers.ticket.mapper.TicketMapper;
import uz.devlopers.ticket.repository.TicketRepository;

@Service
public class TicketService {

    private final TicketRepository ticketRepository;
    private final TicketMapper ticketMapper;
    private final QrTokenGenerator qrTokenGenerator;
    private final Clock clock;

    public TicketService(TicketRepository ticketRepository, TicketMapper ticketMapper,
                         QrTokenGenerator qrTokenGenerator, Clock clock) {
        this.ticketRepository = ticketRepository;
        this.ticketMapper = ticketMapper;
        this.qrTokenGenerator = qrTokenGenerator;
        this.clock = clock;
    }

    /**
     * Idempotent: if a ticket for this booking already exists it is returned unchanged.
     * Two concurrent calls for the same booking cannot create two tickets (UNIQUE booking_id).
     */
    public IssueResult issue(IssueTicketRequest request) {
        var existing = ticketRepository.findByBookingId(request.bookingId());
        if (existing.isPresent()) {
            return new IssueResult(checkSameBooking(existing.get(), request), false);
        }

        Ticket ticket = new Ticket();
        ticket.setId(UUID.randomUUID());
        ticket.setBookingId(request.bookingId());
        ticket.setUserId(request.userId());
        ticket.setEventId(request.eventId());
        ticket.setSeatId(request.seatId());
        ticket.setQrToken(qrTokenGenerator.newToken());
        ticket.setStatus(TicketStatus.VALID);
        ticket.setIssuedAt(clock.instant());
        try {
            return new IssueResult(ticketMapper.toResponse(ticketRepository.saveAndFlush(ticket)), true);
        } catch (DataIntegrityViolationException e) {
            // another request created the ticket at the same moment
            Ticket winner = ticketRepository.findByBookingId(request.bookingId()).orElseThrow(() -> e);
            return new IssueResult(checkSameBooking(winner, request), false);
        }
    }

    /** Only the owner or an admin can see a ticket (it contains the QR token); others get 404. */
    @Transactional(readOnly = true)
    public TicketResponse get(UUID id, CurrentUser user) {
        return ticketRepository.findById(id)
                .filter(ticket -> canSee(ticket, user))
                .map(ticketMapper::toResponse)
                .orElseThrow(() -> new NotFoundException("TICKET_NOT_FOUND", "Ticket " + id + " not found"));
    }

    @Transactional(readOnly = true)
    public TicketResponse getByBooking(Long bookingId, CurrentUser user) {
        return ticketRepository.findByBookingId(bookingId)
                .filter(ticket -> canSee(ticket, user))
                .map(ticketMapper::toResponse)
                .orElseThrow(() -> new NotFoundException("TICKET_NOT_FOUND",
                        "Ticket for booking " + bookingId + " not found"));
    }

    private static boolean canSee(Ticket ticket, CurrentUser user) {
        return ticket.getUserId().equals(user.id()) || user.isAdmin();
    }

    @Transactional(readOnly = true)
    public TicketValidationResponse validate(String qrToken) {
        return ticketRepository.findByQrToken(qrToken)
                .map(ticketMapper::toValidation)
                .orElseGet(() -> new TicketValidationResponse(false, "UNKNOWN_TOKEN", null, null, null, null));
    }

    private TicketResponse checkSameBooking(Ticket ticket, IssueTicketRequest request) {
        boolean same = ticket.getUserId().equals(request.userId())
                && ticket.getEventId().equals(request.eventId())
                && ticket.getSeatId().equals(request.seatId());
        if (!same) {
            throw new ConflictException("TICKET_BOOKING_MISMATCH",
                    "Ticket for booking " + request.bookingId() + " already exists with different data");
        }
        return ticketMapper.toResponse(ticket);
    }

    /** @param created true if a new ticket was created, false if an existing one was returned */
    public record IssueResult(TicketResponse ticket, boolean created) {
    }
}
