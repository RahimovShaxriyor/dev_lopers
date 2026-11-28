package uz.devlopers.booking.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import uz.devlopers.booking.client.SeatClient;
import uz.devlopers.booking.client.SeatHold;
import uz.devlopers.booking.dto.BookingResponse;
import uz.devlopers.booking.dto.PageResponse;
import uz.devlopers.booking.entity.Booking;
import uz.devlopers.booking.entity.BookingStatus;
import uz.devlopers.booking.mapper.BookingMapper;
import uz.devlopers.booking.repository.BookingRepository;
import uz.devlopers.common.exception.ConflictException;
import uz.devlopers.common.exception.NotFoundException;
import uz.devlopers.common.exception.ServiceUnavailableException;

/**
 * Booking lifecycle except confirmation (see {@link BookingConfirmationService}):
 * <pre>
 * create  : seat-service hold  -> limit check (user + event) -> save PENDING booking
 * cancel  : CANCELLED -> seat-service release
 * expire  : (job) EXPIRED -> seat-service release
 * </pre>
 * Refunds and cancelled events: {@link BookingRefundService}.
 * HTTP calls are never made inside a database transaction.
 */
@Service
public class BookingService {

    private final BookingRepository bookingRepository;
    private final BookingMapper bookingMapper;
    private final SeatClient seatClient;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final Duration holdDuration;
    private final int maxPendingPerEvent;

    public BookingService(BookingRepository bookingRepository,
                          BookingMapper bookingMapper,
                          SeatClient seatClient,
                          TransactionTemplate transactionTemplate,
                          Clock clock,
                          @Value("${booking.hold-duration:PT10M}") Duration holdDuration,
                          @Value("${booking.max-pending-per-event:10}") int maxPendingPerEvent) {
        this.bookingRepository = bookingRepository;
        this.bookingMapper = bookingMapper;
        this.seatClient = seatClient;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
        this.holdDuration = holdDuration;
        this.maxPendingPerEvent = maxPendingPerEvent;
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

        // 2. Check the limit and save the booking in one transaction. If either fails, give the seat back.
        //    The event is known only from the hold (one seat per booking), so the limit is checked after it.
        try {
            Booking saved = transactionTemplate.execute(status -> {
                checkPendingLimit(userId, hold.eventId(), now);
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

    /** The caller's own bookings, newest first. */
    @Transactional(readOnly = true)
    public PageResponse<BookingResponse> listOwn(String userId, int page, int size) {
        PageRequest pageRequest = PageRequest.of(page, size, Sort.by("createdAt").descending().and(Sort.by("id").descending()));
        return PageResponse.of(bookingRepository.findByUserId(userId, pageRequest), bookingMapper::toResponse);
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

    /**
     * At most {@code booking.max-pending-per-event} unpaid bookings (held seats) per user and event (decision D6),
     * so one account cannot hold a whole hall. Runs inside the saving transaction under an advisory lock on
     * (user, event): parallel requests of the same user are counted one after another.
     */
    private void checkPendingLimit(String userId, Long eventId, Instant now) {
        bookingRepository.lockUserEvent(userId + ":" + eventId);
        if (bookingRepository.countActivePending(userId, eventId, now) >= maxPendingPerEvent) {
            throw new ConflictException("BOOKING_LIMIT_REACHED",
                    "At most " + maxPendingPerEvent + " unpaid bookings per event: pay or cancel one first");
        }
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
