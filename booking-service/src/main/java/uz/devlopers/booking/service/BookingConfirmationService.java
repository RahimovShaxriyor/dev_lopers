package uz.devlopers.booking.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import uz.devlopers.booking.client.SeatClient;
import uz.devlopers.booking.client.TicketClient;
import uz.devlopers.booking.client.TicketInfo;
import uz.devlopers.booking.dto.BookingResponse;
import uz.devlopers.booking.entity.Booking;
import uz.devlopers.booking.entity.BookingStatus;
import uz.devlopers.booking.mapper.BookingMapper;
import uz.devlopers.booking.repository.BookingRepository;
import uz.devlopers.common.exception.ApiException;
import uz.devlopers.common.exception.ConflictException;
import uz.devlopers.common.exception.NotFoundException;
import uz.devlopers.common.exception.ServiceUnavailableException;

/**
 * The payment side of a booking (called by payment-service):
 * <pre>
 * start payment (before the charge):
 *   1. booking must be PENDING, free and not expired by OUR clock
 *   2. extend the seat hold (same token) and the booking to now + payment window
 *   3. bind the payment  -> from now on cancel and the expiry job leave the booking alone
 * release payment (the charge failed): unbind, the booking can be paid again or expire
 * confirm (after a successful charge):
 *   1. attach payment  -> already bound by start payment; kept for payments started before it existed
 *   2. sell the seat   -> 409 means the hold was lost: booking EXPIRED, payment-service refunds
 *   3. issue ticket    -> booking CONFIRMED
 * </pre>
 * Safe to retry with the same paymentId: seat sell and ticket issue are idempotent on the other side.
 * If the event was cancelled meanwhile, seat-service refuses to extend or sell (409 EVENT_NOT_BOOKABLE): the booking is
 * cancelled, its seat released, and the 409 makes payment-service skip the charge (start, when the hold is extended -
 * almost always) or refund it (confirm).
 */
@Service
public class BookingConfirmationService {

    private static final Logger log = LoggerFactory.getLogger(BookingConfirmationService.class);
    private static final String EVENT_NOT_BOOKABLE = "EVENT_NOT_BOOKABLE";

    private final BookingRepository bookingRepository;
    private final BookingMapper bookingMapper;
    private final SeatClient seatClient;
    private final TicketClient ticketClient;
    private final Clock clock;
    private final Duration expiryGrace;
    private final Duration paymentWindow;
    private final Duration maxHold;

    public BookingConfirmationService(BookingRepository bookingRepository,
                                      BookingMapper bookingMapper,
                                      SeatClient seatClient,
                                      TicketClient ticketClient,
                                      Clock clock,
                                      @Value("${booking.expiry.grace:PT30S}") Duration expiryGrace,
                                      @Value("${booking.payment.window:PT15M}") Duration paymentWindow,
                                      @Value("${booking.payment.max-hold:PT25M}") Duration maxHold) {
        this.bookingRepository = bookingRepository;
        this.bookingMapper = bookingMapper;
        this.seatClient = seatClient;
        this.ticketClient = ticketClient;
        this.clock = clock;
        this.expiryGrace = expiryGrace;
        this.paymentWindow = paymentWindow;
        this.maxHold = maxHold;
    }

    /**
     * Called before the money is charged. Idempotent for the same paymentId. 409 BOOKING_EXPIRED when the booking's
     * time (by this service's clock) is over or the seat hold was lost; 409 BOOKING_PAYMENT_MISMATCH when another
     * payment is in progress.
     */
    public BookingResponse startPayment(Long id, Long paymentId) {
        Booking booking = findBooking(id);
        if (isStartedOrConfirmedBy(booking, paymentId)) {
            return bookingMapper.toResponse(booking);
        }
        Instant now = clock.instant();
        if (booking.getStatus() != BookingStatus.PENDING || booking.getPaymentId() != null) {
            throw rejection(booking, now);
        }
        if (!booking.getExpiresAt().isAfter(now)) {
            throw expired(booking);
        }
        Instant payUntil = paymentDeadline(booking, now);
        if (payUntil.isAfter(booking.getExpiresAt())) {
            try {
                seatClient.extendHold(booking.getSeatId(), booking.getHoldToken(), payUntil);
            } catch (ConflictException | NotFoundException e) {
                if (EVENT_NOT_BOOKABLE.equals(e.getCode())) {
                    if (bookingRepository.cancel(id, now) == 1) {
                        seatClient.releaseQuietly(booking.getSeatId(), booking.getHoldToken());
                    }
                    throw eventClosed(booking);
                }
                bookingRepository.expireAfterLostHold(id, now);
                throw new ConflictException("BOOKING_EXPIRED",
                        "Booking " + id + " expired: the seat is no longer held (" + e.getCode() + ")");
            }
        }
        if (bookingRepository.startPayment(id, paymentId, payUntil, now) == 1) {
            log.info("Booking {}: payment {} started, held until {}", id, paymentId, payUntil);
            return bookingMapper.toResponse(findBooking(id));
        }
        Booking current = findBooking(id);
        if (isStartedOrConfirmedBy(current, paymentId)) {
            return bookingMapper.toResponse(current); // a parallel retry with the same payment was first
        }
        if (current.getStatus() == BookingStatus.PENDING && current.getPaymentId() == null) {
            throw expired(current); // the only remaining reason: its time ran out meanwhile
        }
        throw rejection(current, now);
    }

    /** The payment failed without taking money. Idempotent; does nothing if the booking is not bound to it. */
    public void releasePayment(Long id, Long paymentId) {
        findBooking(id);
        if (bookingRepository.releasePayment(id, paymentId, clock.instant()) == 1) {
            log.info("Booking {}: failed payment {} released", id, paymentId);
        }
    }

    public BookingResponse confirm(Long id, Long paymentId) {
        Booking booking = findBooking(id);
        Optional<Booking> alreadyConfirmed = attachPayment(booking, paymentId);
        if (alreadyConfirmed.isPresent()) {
            return bookingMapper.toResponse(alreadyConfirmed.get());
        }
        sellSeat(booking, paymentId);
        TicketInfo ticket = issueTicket(booking);
        if (bookingRepository.markConfirmed(id, paymentId, ticket.id(), clock.instant()) == 0) {
            Booking current = findBooking(id);
            if (!isConfirmedBy(current, paymentId)) {
                // the seat is sold and the ticket issued, so this must never become a refund: retry later
                log.error("Booking {} could not be marked CONFIRMED for payment {}: it is {} (payment {})",
                        id, paymentId, current.getStatus(), current.getPaymentId());
                throw new ServiceUnavailableException("BOOKING_CONFIRMATION_CONFLICT",
                        "Booking " + id + " changed while it was being confirmed, retry later");
            }
            return bookingMapper.toResponse(current); // a parallel retry with the same payment was first
        }
        log.info("Booking {} confirmed with payment {}, ticket {}", id, paymentId, ticket.id());
        return bookingMapper.toResponse(findBooking(id));
    }

    /** now + payment window, but never shorter than the current deadline and never beyond created + max hold. */
    private Instant paymentDeadline(Booking booking, Instant now) {
        Instant wanted = now.plus(paymentWindow);
        Instant limit = booking.getCreatedAt().plus(maxHold);
        Instant until = wanted.isBefore(limit) ? wanted : limit;
        return until.isAfter(booking.getExpiresAt()) ? until : booking.getExpiresAt();
    }

    /**
     * @return the booking if it is already confirmed by this payment (retry), otherwise empty
     * @throws ConflictException if the booking cannot be paid by this payment
     */
    private Optional<Booking> attachPayment(Booking booking, Long paymentId) {
        if (isConfirmedBy(booking, paymentId)) {
            return Optional.of(booking);
        }
        Instant now = clock.instant();
        // the grace period lets a payment that started right before the deadline finish
        if (bookingRepository.attachPayment(booking.getId(), paymentId, now.minus(expiryGrace), now) == 1) {
            return Optional.empty();
        }
        Booking current = findBooking(booking.getId());
        if (isConfirmedBy(current, paymentId)) {
            return Optional.of(current); // a parallel retry with the same payment finished first
        }
        throw rejection(current, now);
    }

    private void sellSeat(Booking booking, Long paymentId) {
        try {
            seatClient.sell(booking.getSeatId(), booking.getHoldToken());
        } catch (ConflictException e) {
            if (EVENT_NOT_BOOKABLE.equals(e.getCode())) {
                if (bookingRepository.cancelForClosedEvent(booking.getId(), paymentId, clock.instant()) == 1) {
                    seatClient.releaseQuietly(booking.getSeatId(), booking.getHoldToken());
                }
                throw eventClosed(booking);
            }
            bookingRepository.expireAfterLostSeat(booking.getId(), paymentId, clock.instant());
            throw new ConflictException("BOOKING_EXPIRED",
                    "Booking " + booking.getId() + " expired: the seat is no longer held (" + e.getCode() + ")");
        }
    }

    /**
     * The seat is already sold, so no error here may trigger a refund (409/404 would). ticket-service down: 503,
     * retried. ticket-service refused (4xx, e.g. TICKET_BOOKING_MISMATCH): retrying cannot help, so 422 - payment-service
     * marks the payment NEEDS_ATTENTION for a person to look at.
     */
    private TicketInfo issueTicket(Booking booking) {
        try {
            return ticketClient.issue(booking);
        } catch (ServiceUnavailableException e) {
            throw e;
        } catch (ApiException e) {
            log.error("Booking {}: seat is sold but ticket-service refused the ticket with {}", booking.getId(), e.getCode());
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "TICKET_ISSUE_REJECTED",
                    "Seat is sold but ticket-service refused to issue the ticket (" + e.getCode() + ")");
        }
    }

    private ConflictException rejection(Booking booking, Instant now) {
        if (booking.getStatus() == BookingStatus.CONFIRMED) {
            return new ConflictException("BOOKING_ALREADY_CONFIRMED",
                    "Booking " + booking.getId() + " was paid by another payment");
        }
        if (booking.getStatus() == BookingStatus.PENDING && booking.getPaymentId() != null) {
            return new ConflictException("BOOKING_PAYMENT_MISMATCH",
                    "Booking " + booking.getId() + " is being paid by payment " + booking.getPaymentId());
        }
        boolean overdue = !booking.getExpiresAt().isAfter(now.minus(expiryGrace));
        if (booking.getStatus() == BookingStatus.EXPIRED || (booking.getStatus() == BookingStatus.PENDING && overdue)) {
            return new ConflictException("BOOKING_EXPIRED", "Booking " + booking.getId() + " has expired");
        }
        return new ConflictException("BOOKING_NOT_PENDING", "Booking " + booking.getId() + " is " + booking.getStatus());
    }

    private static ConflictException eventClosed(Booking booking) {
        return new ConflictException(EVENT_NOT_BOOKABLE,
                "Booking " + booking.getId() + " was cancelled: event " + booking.getEventId() + " is no longer open");
    }

    private static ConflictException expired(Booking booking) {
        return new ConflictException("BOOKING_EXPIRED", "Booking " + booking.getId() + " has expired");
    }

    private static boolean isStartedOrConfirmedBy(Booking booking, Long paymentId) {
        return paymentId.equals(booking.getPaymentId())
                && (booking.getStatus() == BookingStatus.PENDING || booking.getStatus() == BookingStatus.CONFIRMED);
    }

    private static boolean isConfirmedBy(Booking booking, Long paymentId) {
        return booking.getStatus() == BookingStatus.CONFIRMED && paymentId.equals(booking.getPaymentId());
    }

    private Booking findBooking(Long id) {
        return bookingRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("BOOKING_NOT_FOUND", "Booking " + id + " not found"));
    }
}
