package uz.devlopers.booking.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import uz.devlopers.booking.client.SeatClient;
import uz.devlopers.booking.client.SeatHold;
import uz.devlopers.booking.client.TicketClient;
import uz.devlopers.booking.client.TicketInfo;
import uz.devlopers.booking.dto.BookingResponse;
import uz.devlopers.booking.entity.Booking;
import uz.devlopers.booking.entity.BookingStatus;
import uz.devlopers.booking.exception.ApiException;
import uz.devlopers.booking.exception.ConflictException;
import uz.devlopers.booking.exception.NotFoundException;
import uz.devlopers.booking.exception.ServiceUnavailableException;
import uz.devlopers.booking.mapper.BookingMapper;
import uz.devlopers.booking.repository.BookingRepository;

/**
 * Orchestrates the booking flow (decision D1):
 * <pre>
 * create  : seat-service hold  -> save PENDING booking
 * confirm : attach payment -> seat-service sell -> ticket-service issue -> CONFIRMED
 * cancel  : CANCELLED -> seat-service release
 * expire  : (job) EXPIRED -> seat-service release
 * </pre>
 * HTTP calls are never made inside a database transaction.
 */
@Service
public class BookingService {

    private static final Logger log = LoggerFactory.getLogger(BookingService.class);

    private final BookingRepository bookingRepository;
    private final BookingMapper bookingMapper;
    private final SeatClient seatClient;
    private final TicketClient ticketClient;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final Duration holdDuration;
    private final Duration expiryGrace;

    public BookingService(BookingRepository bookingRepository,
                          BookingMapper bookingMapper,
                          SeatClient seatClient,
                          TicketClient ticketClient,
                          TransactionTemplate transactionTemplate,
                          Clock clock,
                          @Value("${booking.hold-duration:PT10M}") Duration holdDuration,
                          @Value("${booking.expiry.grace:PT30S}") Duration expiryGrace) {
        this.bookingRepository = bookingRepository;
        this.bookingMapper = bookingMapper;
        this.seatClient = seatClient;
        this.ticketClient = ticketClient;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
        this.holdDuration = holdDuration;
        this.expiryGrace = expiryGrace;
    }

    public BookingResponse create(String userId, Long seatId) {
        Instant now = clock.instant();
        UUID holdToken = UUID.randomUUID();
        // 1. Ask seat-service to hold the seat. Concurrent requests: only one gets it, the rest get 409.
        SeatHold hold;
        try {
            hold = seatClient.hold(seatId, holdToken, now.plus(holdDuration));
        } catch (ServiceUnavailableException e) {
            // timeout: seat-service may still have completed the hold -> release it by our token
            seatClient.releaseQuietly(seatId, holdToken);
            throw e;
        }

        // 2. Save the booking. If saving fails, give the seat back.
        try {
            Booking saved = transactionTemplate.execute(status -> {
                bookingRepository.expireStaleForSeat(seatId, now);
                return bookingRepository.saveAndFlush(newBooking(userId, hold, now));
            });
            return bookingMapper.toResponse(saved);
        } catch (DataIntegrityViolationException e) {
            seatClient.releaseQuietly(seatId, holdToken);
            throw new ConflictException("SEAT_ALREADY_BOOKED", "Seat " + seatId + " already has an active booking");
        } catch (RuntimeException e) {
            seatClient.releaseQuietly(seatId, holdToken);
            throw e;
        }
    }

    /** Public read: a user can see only own bookings (others get 404, not 403, to hide existence). */
    @Transactional(readOnly = true)
    public BookingResponse getForUser(Long id, String userId) {
        Booking booking = findBooking(id);
        if (!booking.isOwnedBy(userId)) {
            throw notFound(id);
        }
        return bookingMapper.toResponse(booking);
    }

    /** Internal read for payment-service. */
    @Transactional(readOnly = true)
    public BookingResponse get(Long id) {
        return bookingMapper.toResponse(findBooking(id));
    }

    /** Idempotent: cancelling an already cancelled booking returns it unchanged. */
    public BookingResponse cancel(Long id, String userId) {
        Booking booking = findBooking(id);
        if (!booking.isOwnedBy(userId)) {
            throw notFound(id);
        }
        if (booking.getStatus() == BookingStatus.CANCELLED) {
            return bookingMapper.toResponse(booking);
        }
        int updated = bookingRepository.cancel(id, clock.instant());
        if (updated == 0) {
            Booking current = findBooking(id);
            String reason = current.getPaymentId() != null && current.getStatus() == BookingStatus.PENDING
                    ? "payment is in progress"
                    : "status is " + current.getStatus();
            throw new ConflictException("BOOKING_NOT_CANCELLABLE", "Booking " + id + " cannot be cancelled: " + reason);
        }
        seatClient.releaseQuietly(booking.getSeatId(), booking.getHoldToken());
        return bookingMapper.toResponse(findBooking(id));
    }

    /**
     * Called by payment-service after a successful payment. Safe to retry with the same paymentId:
     * seat sell and ticket issue are idempotent on the other side.
     */
    public BookingResponse confirm(Long id, Long paymentId) {
        Booking booking = findBooking(id);
        if (booking.getStatus() == BookingStatus.CONFIRMED) {
            if (paymentId.equals(booking.getPaymentId())) {
                return bookingMapper.toResponse(booking);
            }
            throw new ConflictException("BOOKING_ALREADY_CONFIRMED", "Booking " + id + " was paid by another payment");
        }

        Instant now = clock.instant();
        // 1. Attach the payment. From now on cancel and the expiry job leave this booking alone.
        //    The grace period lets a payment that started right before the deadline finish.
        if (bookingRepository.attachPayment(id, paymentId, now.minus(expiryGrace), now) == 0) {
            Booking current = findBooking(id);
            if (current.getStatus() == BookingStatus.CONFIRMED && paymentId.equals(current.getPaymentId())) {
                // a parallel retry with the same payment finished first: this is a success, not an error
                return bookingMapper.toResponse(current);
            }
            throw confirmRejected(current, now);
        }

        // 2. Sell the seat. 409 here means the hold was lost (expired and taken by someone else).
        try {
            seatClient.sell(booking.getSeatId(), booking.getHoldToken());
        } catch (ConflictException e) {
            bookingRepository.expireAfterLostSeat(id, paymentId, clock.instant());
            throw new ConflictException("BOOKING_EXPIRED",
                    "Booking " + id + " expired: the seat is no longer held (" + e.getCode() + ")");
        }

        // 3. Issue the ticket and mark the booking as confirmed. The seat is already sold, so any error
        //    here must be retryable (503), never a 404/409 that would make payment-service refund.
        TicketInfo ticket;
        try {
            ticket = ticketClient.issue(booking);
        } catch (ServiceUnavailableException e) {
            throw e;
        } catch (ApiException e) {
            throw new ServiceUnavailableException("TICKET_ISSUE_FAILED",
                    "Seat is sold but the ticket could not be issued yet (" + e.getCode() + "), retry later");
        }
        bookingRepository.markConfirmed(id, paymentId, ticket.id(), clock.instant());
        log.info("Booking {} confirmed with payment {}, ticket {}", id, paymentId, ticket.id());
        return bookingMapper.toResponse(findBooking(id));
    }

    /**
     * Expires one overdue booking and releases its seat.
     *
     * @return true if this call expired the booking
     */
    public boolean expire(Booking booking, Instant threshold) {
        int updated = bookingRepository.expire(booking.getId(), threshold, clock.instant());
        if (updated == 0) {
            return false; // paid, cancelled or expired by another request meanwhile
        }
        seatClient.releaseQuietly(booking.getSeatId(), booking.getHoldToken());
        return true;
    }

    private ConflictException confirmRejected(Booking booking, Instant now) {
        if (booking.getStatus() == BookingStatus.CONFIRMED) {
            return new ConflictException("BOOKING_ALREADY_CONFIRMED",
                    "Booking " + booking.getId() + " was paid by another payment");
        }
        if (booking.getStatus() == BookingStatus.PENDING && booking.getPaymentId() != null) {
            return new ConflictException("BOOKING_PAYMENT_MISMATCH",
                    "Booking " + booking.getId() + " is being paid by payment " + booking.getPaymentId());
        }
        if (booking.getStatus() == BookingStatus.EXPIRED
                || (booking.getStatus() == BookingStatus.PENDING
                    && !booking.getExpiresAt().isAfter(now.minus(expiryGrace)))) {
            return new ConflictException("BOOKING_EXPIRED", "Booking " + booking.getId() + " has expired");
        }
        return new ConflictException("BOOKING_NOT_PENDING",
                "Booking " + booking.getId() + " is " + booking.getStatus());
    }

    private Booking newBooking(String userId, SeatHold hold, Instant now) {
        Booking booking = new Booking();
        booking.setUserId(userId);
        booking.setEventId(hold.eventId());
        booking.setSeatId(hold.seatId());
        booking.setAmountMinor(hold.priceMinor());
        booking.setCurrency(hold.currency());
        booking.setStatus(BookingStatus.PENDING);
        booking.setHoldToken(hold.holdToken());
        booking.setExpiresAt(hold.heldUntil());
        booking.setCreatedAt(now);
        booking.setUpdatedAt(now);
        return booking;
    }

    private Booking findBooking(Long id) {
        return bookingRepository.findById(id).orElseThrow(() -> notFound(id));
    }

    private static NotFoundException notFound(Long id) {
        return new NotFoundException("BOOKING_NOT_FOUND", "Booking " + id + " not found");
    }
}
