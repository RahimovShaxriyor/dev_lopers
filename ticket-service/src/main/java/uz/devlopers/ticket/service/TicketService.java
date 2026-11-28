package uz.devlopers.ticket.service;

import java.time.Clock;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import uz.devlopers.common.exception.ConflictException;
import uz.devlopers.common.exception.NotFoundException;
import uz.devlopers.common.security.CurrentUser;
import uz.devlopers.ticket.dto.IssueTicketRequest;
import uz.devlopers.ticket.dto.PageResponse;
import uz.devlopers.ticket.dto.TicketResponse;
import uz.devlopers.ticket.dto.TicketValidationResponse;
import uz.devlopers.ticket.dto.ValidateTicketRequest;
import uz.devlopers.ticket.entity.Ticket;
import uz.devlopers.ticket.entity.TicketStatus;
import uz.devlopers.ticket.mapper.TicketMapper;
import uz.devlopers.ticket.repository.TicketRepository;

@Service
public class TicketService {

    private final TicketRepository ticketRepository;
    private final TicketMapper ticketMapper;
    private final QrTokens qrTokens;
    private final EventAccess eventAccess;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public TicketService(TicketRepository ticketRepository, TicketMapper ticketMapper,
                         QrTokens qrTokens, EventAccess eventAccess, TransactionTemplate transactionTemplate,
                         Clock clock) {
        this.ticketRepository = ticketRepository;
        this.ticketMapper = ticketMapper;
        this.qrTokens = qrTokens;
        this.eventAccess = eventAccess;
        this.transactionTemplate = transactionTemplate;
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
        ticket.setQrTokenHash(QrTokens.hash(qrTokens.tokenFor(ticket.getId())));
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

    /** The caller's own tickets, newest first. */
    @Transactional(readOnly = true)
    public PageResponse<TicketResponse> listOwn(String userId, int page, int size) {
        PageRequest pageRequest = PageRequest.of(page, size, Sort.by("issuedAt").descending().and(Sort.by("id").descending()));
        return PageResponse.of(ticketRepository.findByUserId(userId, pageRequest), ticketMapper::toResponse);
    }

    /**
     * booking-service refunds the booking: VALID -> CANCELLED, so the QR is refused at the entrance
     * (TICKET_CANCELLED). Idempotent. 409 TICKET_ALREADY_USED if it was already scanned (the person is inside),
     * 409 TICKET_BOOKING_MISMATCH if the ticket belongs to another booking.
     */
    public TicketResponse cancel(UUID id, Long bookingId) {
        Ticket ticket = ticketRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("TICKET_NOT_FOUND", "Ticket " + id + " not found"));
        if (!ticket.getBookingId().equals(bookingId)) {
            throw new ConflictException("TICKET_BOOKING_MISMATCH",
                    "Ticket " + id + " does not belong to booking " + bookingId);
        }
        ticketRepository.cancel(id, bookingId);
        Ticket current = ticketRepository.findById(id).orElseThrow();
        if (current.getStatus() == TicketStatus.USED) {
            throw new ConflictException("TICKET_ALREADY_USED",
                    "Ticket " + id + " was already used at the entrance and cannot be cancelled");
        }
        return ticketMapper.toResponse(current);
    }

    private static boolean canSee(Ticket ticket, CurrentUser user) {
        return ticket.getUserId().equals(user.id()) || user.isAdmin();
    }

    /**
     * Checks a scanned QR at the entrance of {@code request.eventId()} and uses the ticket up: the first
     * successful check marks it USED, every later one answers TICKET_ALREADY_USED with the first scan time.
     * The decision is one conditional UPDATE, so concurrent scans of the same QR let in exactly one person.
     * One transaction: the row stays locked by the UPDATE until the answer is read back, so the reply
     * always shows the state this scan wrote. The access check (it may call event-service) runs before the
     * transaction, so no database connection waits for HTTP.
     */
    public TicketValidationResponse validate(ValidateTicketRequest request, CurrentUser staff) {
        eventAccess.checkCanScan(staff, request.eventId());
        return transactionTemplate.execute(status -> markUsed(request, staff));
    }

    private TicketValidationResponse markUsed(ValidateTicketRequest request, CurrentUser staff) {
        String hash = QrTokens.hash(request.qrToken());
        for (int attempt = 1; ; attempt++) {
            int updated = ticketRepository.markUsed(hash, request.eventId(), staff.id(), clock.instant());
            Ticket ticket = ticketRepository.findByQrTokenHash(hash).orElse(null);
            if (ticket == null) {
                return ticketMapper.unknownToken();
            }
            if (updated == 1) {
                return ticketMapper.admitted(ticket);
            }
            TicketValidationResponse refused = ticketMapper.refused(ticket, request.eventId());
            if (refused != null) {
                return refused;
            }
            // VALID for this event although the update missed it: the ticket was created between the two
            // statements (a status never returns to VALID). Decide once more.
            if (attempt == 2) {
                throw new IllegalStateException("Ticket " + ticket.getId() + " was not marked USED");
            }
        }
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
