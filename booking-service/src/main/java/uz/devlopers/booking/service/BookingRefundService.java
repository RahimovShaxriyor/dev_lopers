package uz.devlopers.booking.service;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Metrics;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import uz.devlopers.booking.client.EventClient;
import uz.devlopers.booking.client.EventInfo;
import uz.devlopers.booking.client.PaymentClient;
import uz.devlopers.booking.client.SeatClient;
import uz.devlopers.booking.client.TicketClient;
import uz.devlopers.booking.dto.BookingResponse;
import uz.devlopers.booking.entity.Booking;
import uz.devlopers.booking.entity.BookingStatus;
import uz.devlopers.booking.entity.RefundReason;
import uz.devlopers.booking.mapper.BookingMapper;
import uz.devlopers.booking.repository.BookingRepository;
import uz.devlopers.common.exception.ApiException;
import uz.devlopers.common.exception.ConflictException;
import uz.devlopers.common.exception.NotFoundException;
import uz.devlopers.common.exception.ServiceUnavailableException;

/**
 * Refunds of paid bookings and closing the bookings of cancelled events (ADR 0011):
 * <pre>
 * refund (owner, before the event starts; or every paid booking of a cancelled event):
 *   CONFIRMED -> REFUNDING (one conditional UPDATE, one winner)
 *   1. ticket-service: ticket VALID -> CANCELLED (its QR answers TICKET_CANCELLED)
 *   2. payment-service: payment SUCCESS -> REFUND_PENDING -> REFUNDED (it retries the provider itself)
 *   3. seat-service: the sold seat goes back on sale (a cancelled event's seat cannot be booked again)
 *   REFUNDING -> REFUNDED
 * cancelled event: unpaid bookings without a payment in progress -> CANCELLED, seat released
 * </pre>
 * Every step is idempotent on the other side, so the steps are simply repeated until all succeed: a step that
 * fails (service down) leaves the booking REFUNDING with {@code refund_next_retry_at} for {@link BookingRefundJob}
 * (exponential back-off, never given up; a refusal is retried every max-delay and logged NEEDS_ATTENTION).
 * A ticket already used at the entrance stops a refund the user asked for (back to CONFIRMED,
 * 409 TICKET_ALREADY_USED); for a cancelled event the money goes back anyway.
 * HTTP calls are never made inside a database transaction.
 */
@Service
public class BookingRefundService {

    private static final Logger log = LoggerFactory.getLogger(BookingRefundService.class);
    /** Prometheus: bookings_refund_needs_attention_total - alert when it grows. */
    private static final Counter NEEDS_ATTENTION = Counter.builder("bookings.refund.needs_attention")
            .description("Refunds that keep failing and need a person to look at them")
            .register(Metrics.globalRegistry);
    private static final int MAX_BACKOFF_DOUBLINGS = 20;
    private static final String TICKET_ALREADY_USED = "TICKET_ALREADY_USED";

    private final BookingRepository bookingRepository;
    private final BookingMapper bookingMapper;
    private final EventClient eventClient;
    private final TicketClient ticketClient;
    private final PaymentClient paymentClient;
    private final SeatClient seatClient;
    private final Clock clock;
    private final Duration baseDelay;
    private final Duration maxDelay;
    private final int attentionAfter;
    private final Duration firstCheckAfter;

    public BookingRefundService(BookingRepository bookingRepository,
                                BookingMapper bookingMapper,
                                EventClient eventClient,
                                TicketClient ticketClient,
                                PaymentClient paymentClient,
                                SeatClient seatClient,
                                Clock clock,
                                @Value("${booking.refund.base-delay:PT30S}") Duration baseDelay,
                                @Value("${booking.refund.max-delay:PT30M}") Duration maxDelay,
                                @Value("${booking.refund.attention-after:10}") int attentionAfter,
                                @Value("${booking.refund.first-check-after:PT2M}") Duration firstCheckAfter) {
        this.bookingRepository = bookingRepository;
        this.bookingMapper = bookingMapper;
        this.eventClient = eventClient;
        this.ticketClient = ticketClient;
        this.paymentClient = paymentClient;
        this.seatClient = seatClient;
        this.clock = clock;
        this.baseDelay = baseDelay;
        this.maxDelay = maxDelay;
        this.attentionAfter = attentionAfter;
        this.firstCheckAfter = firstCheckAfter;
    }

    /**
     * The owner asks for the money back (100 % before the event starts, decision D5). Idempotent: a booking that is
     * already being refunded or refunded is returned as it is. Answers REFUNDED, or REFUNDING when a step must be
     * retried in the background. 404 for another user's booking, 409 BOOKING_NOT_REFUNDABLE (not paid),
     * 409 EVENT_ALREADY_STARTED, 409 TICKET_ALREADY_USED.
     */
    public BookingResponse requestRefund(Long id, String userId) {
        Booking booking = findBooking(id);
        if (!booking.isOwnedBy(userId)) {
            throw notFound(id);
        }
        if (isRefundStarted(booking)) {
            return bookingMapper.toResponse(booking);
        }
        if (booking.getStatus() != BookingStatus.CONFIRMED) {
            throw new ConflictException("BOOKING_NOT_REFUNDABLE",
                    "Booking " + id + " is " + booking.getStatus() + ", only a paid booking can be refunded");
        }
        Instant now = clock.instant();
        EventInfo event = eventClient.getEvent(booking.getEventId());
        RefundReason reason;
        if (event.isCancelled()) {
            reason = RefundReason.EVENT_CANCELLED; // would be refunded by the cancellation job anyway
        } else if (event.acceptsRefundAt(now)) {
            reason = RefundReason.USER_REQUEST;
        } else {
            throw new ConflictException("EVENT_ALREADY_STARTED",
                    "Event " + booking.getEventId() + " has already started (" + event.status()
                            + "), the booking cannot be refunded");
        }
        if (bookingRepository.startRefund(id, reason, now.plus(firstCheckAfter), now) == 0) {
            Booking current = findBooking(id);
            if (isRefundStarted(current)) {
                return bookingMapper.toResponse(current); // a parallel request was first
            }
            throw new ConflictException("BOOKING_NOT_REFUNDABLE", "Booking " + id + " is " + current.getStatus());
        }
        log.info("Booking {}: refund requested by its owner ({})", id, reason);
        Booking result = process(findBooking(id));
        if (result.getStatus() == BookingStatus.CONFIRMED) {
            throw new ConflictException(TICKET_ALREADY_USED,
                    "The ticket of booking " + id + " was already used at the entrance, it cannot be refunded");
        }
        return bookingMapper.toResponse(result);
    }

    /**
     * Used by {@link EventCancellationJob} for a booking of a cancelled event: an unpaid booking is cancelled and its
     * seat released, a paid one is refunded in full.
     */
    public void closeForCancelledEvent(Booking booking) {
        Instant now = clock.instant();
        if (booking.getStatus() == BookingStatus.PENDING) {
            if (bookingRepository.cancel(booking.getId(), now) == 1) {
                seatClient.releaseQuietly(booking.getSeatId(), booking.getHoldToken());
                log.info("Booking {} cancelled: event {} was cancelled", booking.getId(), booking.getEventId());
            }
            return;
        }
        if (booking.getStatus() == BookingStatus.CONFIRMED
                && bookingRepository.startRefund(booking.getId(), RefundReason.EVENT_CANCELLED, now.plus(firstCheckAfter), now) == 1) {
            log.info("Booking {}: event {} was cancelled, refunding", booking.getId(), booking.getEventId());
            process(findBooking(booking.getId()));
        }
    }

    /**
     * Does the refund steps of a REFUNDING booking (used by the request, the job and the cancellation job).
     *
     * @return the booking afterwards: REFUNDED, still REFUNDING (retry planned) or CONFIRMED (refund stopped)
     */
    public Booking process(Booking booking) {
        if (booking.getStatus() != BookingStatus.REFUNDING) {
            return booking;
        }
        Long id = booking.getId();
        try {
            if (!cancelTicket(booking)) {
                return findBooking(id);
            }
            paymentClient.refund(booking.getPaymentId(), id, booking.getRefundReason().name());
            seatClient.returnSold(booking.getSeatId(), booking.getHoldToken());
            if (bookingRepository.markRefunded(id, clock.instant()) == 1) {
                log.info("Booking {} refunded ({}), payment {}", id, booking.getRefundReason(), booking.getPaymentId());
            }
        } catch (ServiceUnavailableException e) {
            log.warn("Booking {}: refund step failed, will retry: {}", id, e.getCode());
            scheduleRetry(booking, e.getCode(), false);
        } catch (ApiException e) {
            // another service refused for good (e.g. 409 from payment-service): retrying is unlikely to help, but
            // the money must not be forgotten - keep trying slowly and tell a person
            log.error("Booking {}: refund step refused with {}: {}", id, e.getCode(), e.getMessage());
            scheduleRetry(booking, e.getCode(), true);
        }
        return findBooking(id);
    }

    /**
     * @return false if the refund the user asked for was stopped because the ticket is already used
     */
    private boolean cancelTicket(Booking booking) {
        try {
            ticketClient.cancel(booking);
            return true;
        } catch (ConflictException e) {
            if (!TICKET_ALREADY_USED.equals(e.getCode())) {
                throw e;
            }
            if (booking.getRefundReason() == RefundReason.EVENT_CANCELLED) {
                return true; // the person was let in before the cancellation: the money goes back anyway
            }
            if (bookingRepository.abortRefund(booking.getId(), clock.instant()) == 1) {
                log.warn("Booking {}: refund stopped, the ticket was already used at the entrance", booking.getId());
            }
            return false;
        }
    }

    /** One more failed attempt: next after base-delay * 2^(attempt - 1), at most max-delay (at once for a refusal). */
    private void scheduleRetry(Booking booking, String reason, boolean refused) {
        int attempts = booking.getRefundRetryCount() + 1;
        Duration delay = refused ? maxDelay : backoff(attempts);
        Instant now = clock.instant();
        bookingRepository.scheduleRefundRetry(booking.getId(), attempts, now.plus(delay), now);
        if (refused || attempts == attentionAfter) {
            // a stable marker for log alerts, and a counter for metric alerts
            NEEDS_ATTENTION.increment();
            log.error("NEEDS_ATTENTION booking={} payment={} status=REFUNDING attempts={} reason={}",
                    booking.getId(), booking.getPaymentId(), attempts, reason);
        }
    }

    private Duration backoff(int attempt) {
        Duration delay = baseDelay.multipliedBy(1L << Math.min(attempt - 1, MAX_BACKOFF_DOUBLINGS));
        return delay.compareTo(maxDelay) > 0 ? maxDelay : delay;
    }

    private static boolean isRefundStarted(Booking booking) {
        return booking.getStatus() == BookingStatus.REFUNDING || booking.getStatus() == BookingStatus.REFUNDED;
    }

    private Booking findBooking(Long id) {
        return bookingRepository.findById(id).orElseThrow(() -> notFound(id));
    }

    private static NotFoundException notFound(Long id) {
        return new NotFoundException("BOOKING_NOT_FOUND", "Booking " + id + " not found");
    }
}
