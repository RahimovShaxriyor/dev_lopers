package uz.devlopers.booking.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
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
 * Confirms a booking after a successful payment (called by payment-service):
 * <pre>
 * 1. attach payment  -> from now on cancel and the expiry job leave the booking alone
 * 2. sell the seat   -> 409 means the hold was lost: booking EXPIRED, payment-service refunds
 * 3. issue ticket    -> booking CONFIRMED
 * </pre>
 * Safe to retry with the same paymentId: seat sell and ticket issue are idempotent on the other side.
 */
@Service
public class BookingConfirmationService {

    private static final Logger log = LoggerFactory.getLogger(BookingConfirmationService.class);

    private final BookingRepository bookingRepository;
    private final BookingMapper bookingMapper;
    private final SeatClient seatClient;
    private final TicketClient ticketClient;
    private final Clock clock;
    private final Duration expiryGrace;

    public BookingConfirmationService(BookingRepository bookingRepository,
                                      BookingMapper bookingMapper,
                                      SeatClient seatClient,
                                      TicketClient ticketClient,
                                      Clock clock,
                                      @Value("${booking.expiry.grace:PT30S}") Duration expiryGrace) {
        this.bookingRepository = bookingRepository;
        this.bookingMapper = bookingMapper;
        this.seatClient = seatClient;
        this.ticketClient = ticketClient;
        this.clock = clock;
        this.expiryGrace = expiryGrace;
    }

    public BookingResponse confirm(Long id, Long paymentId) {
        Booking booking = findBooking(id);
        Optional<Booking> alreadyConfirmed = attachPayment(booking, paymentId);
        if (alreadyConfirmed.isPresent()) {
            return bookingMapper.toResponse(alreadyConfirmed.get());
        }
        sellSeat(booking, paymentId);
        TicketInfo ticket = issueTicket(booking);
        bookingRepository.markConfirmed(id, paymentId, ticket.id(), clock.instant());
        log.info("Booking {} confirmed with payment {}, ticket {}", id, paymentId, ticket.id());
        return bookingMapper.toResponse(findBooking(id));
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
            bookingRepository.expireAfterLostSeat(booking.getId(), paymentId, clock.instant());
            throw new ConflictException("BOOKING_EXPIRED",
                    "Booking " + booking.getId() + " expired: the seat is no longer held (" + e.getCode() + ")");
        }
    }

    /** The seat is already sold, so every error here must be retryable (503), never a refund trigger. */
    private TicketInfo issueTicket(Booking booking) {
        try {
            return ticketClient.issue(booking);
        } catch (ServiceUnavailableException e) {
            throw e;
        } catch (ApiException e) {
            throw new ServiceUnavailableException("TICKET_ISSUE_FAILED",
                    "Seat is sold but the ticket could not be issued yet (" + e.getCode() + "), retry later");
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

    private static boolean isConfirmedBy(Booking booking, Long paymentId) {
        return booking.getStatus() == BookingStatus.CONFIRMED && paymentId.equals(booking.getPaymentId());
    }

    private Booking findBooking(Long id) {
        return bookingRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("BOOKING_NOT_FOUND", "Booking " + id + " not found"));
    }
}
