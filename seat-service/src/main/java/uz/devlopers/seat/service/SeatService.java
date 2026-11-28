package uz.devlopers.seat.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uz.devlopers.common.exception.ApiException;
import uz.devlopers.common.exception.ConflictException;
import uz.devlopers.common.exception.NotFoundException;
import uz.devlopers.common.security.CurrentUser;
import uz.devlopers.seat.client.EventClient;
import uz.devlopers.seat.dto.CreateSeatsRequest;
import uz.devlopers.seat.dto.EventSummary;
import uz.devlopers.seat.dto.HoldSeatRequest;
import uz.devlopers.seat.dto.SeatAvailabilityResponse;
import uz.devlopers.seat.dto.SeatHoldResponse;
import uz.devlopers.seat.dto.SeatItem;
import uz.devlopers.seat.dto.SeatResponse;
import uz.devlopers.seat.entity.Seat;
import uz.devlopers.seat.entity.SeatStatus;
import uz.devlopers.seat.mapper.SeatMapper;
import uz.devlopers.seat.repository.SeatRepository;

@Service
public class SeatService {

    private static final String DEFAULT_CURRENCY = "UZS";

    private final SeatRepository seatRepository;
    private final SeatMapper seatMapper;
    private final EventClient eventClient;
    private final Clock clock;
    private final Duration maxHoldDuration;
    private final Duration holdGrace;

    public SeatService(SeatRepository seatRepository,
                       SeatMapper seatMapper,
                       EventClient eventClient,
                       Clock clock,
                       @Value("${seat.max-hold-duration:PT30M}") Duration maxHoldDuration,
                       @Value("${seat.hold-grace:PT30S}") Duration holdGrace) {
        this.seatRepository = seatRepository;
        this.seatMapper = seatMapper;
        this.eventClient = eventClient;
        this.clock = clock;
        this.maxHoldDuration = maxHoldDuration;
        this.holdGrace = holdGrace;
    }

    /**
     * Adds seats to an event of {@code user} (any event for an ADMIN). Another organizer's event answers
     * 404, as if it did not exist. Not @Transactional on purpose: the HTTP call to event-service must not
     * keep a DB connection open.
     */
    public List<SeatResponse> createSeats(CreateSeatsRequest request, CurrentUser user) {
        EventSummary event = eventClient.getEvent(request.eventId());
        if (!event.isManagedBy(user.id(), user.isAdmin())) {
            throw new NotFoundException("EVENT_NOT_FOUND", "Event " + request.eventId() + " not found");
        }
        if (event.isFinal()) {
            throw new ConflictException("EVENT_NOT_OPEN", "Event " + event.id() + " is " + event.status());
        }
        rejectDuplicatesInRequest(request.seats());

        Instant now = clock.instant();
        String currency = request.currency() != null ? request.currency() : DEFAULT_CURRENCY;
        List<Seat> seats = request.seats().stream().map(item -> {
            Seat seat = new Seat();
            seat.setEventId(request.eventId());
            seat.setRowLabel(item.rowLabel().trim());
            seat.setSeatNumber(item.seatNumber());
            seat.setPriceMinor(item.priceMinor());
            seat.setCurrency(currency);
            seat.setStatus(SeatStatus.AVAILABLE);
            seat.setCreatedAt(now);
            seat.setUpdatedAt(now);
            return seat;
        }).toList();

        try {
            return seatRepository.saveAllAndFlush(seats).stream()
                    .map(seat -> seatMapper.toResponse(seat, expiredBefore()))
                    .toList();
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("SEAT_ALREADY_EXISTS",
                    "One or more seats already exist for event " + request.eventId());
        }
    }

    @Transactional(readOnly = true)
    public List<SeatResponse> listSeats(Long eventId, boolean availableOnly) {
        Instant expiredBefore = expiredBefore();
        List<Seat> seats = availableOnly
                ? seatRepository.findAvailable(eventId, expiredBefore)
                : seatRepository.findByEventIdOrderByRowLabelAscSeatNumberAsc(eventId);
        return seats.stream().map(seat -> seatMapper.toResponse(seat, expiredBefore)).toList();
    }

    @Transactional(readOnly = true)
    public SeatResponse getSeat(Long seatId) {
        return seatMapper.toResponse(findSeat(seatId), expiredBefore());
    }

    @Transactional(readOnly = true)
    public SeatAvailabilityResponse getAvailability(Long seatId) {
        Seat seat = findSeat(seatId);
        SeatResponse view = seatMapper.toResponse(seat, expiredBefore());
        return new SeatAvailabilityResponse(seat.getId(), seat.getEventId(),
                view.status() == SeatStatus.AVAILABLE, view.status());
    }

    /**
     * Temporarily holds a seat for a booking. Exactly one of many concurrent callers succeeds:
     * the check and the change happen in one atomic UPDATE (see {@link SeatRepository#hold}).
     */
    public SeatHoldResponse hold(Long seatId, HoldSeatRequest request) {
        Instant now = clock.instant();
        checkHoldTime(request, now);
        Seat seat = findSeat(seatId);
        EventSummary event = eventClient.getEvent(seat.getEventId());
        if (!event.isBookableAt(now)) {
            throw new ConflictException("EVENT_NOT_BOOKABLE",
                    "Event " + event.id() + " is not open for booking (status " + event.status() + ")");
        }

        int updated = seatRepository.hold(seatId, request.holdToken(), request.heldUntil(), now.minus(holdGrace), now);
        if (updated == 0) {
            throw new ConflictException("SEAT_NOT_AVAILABLE", "Seat " + seatId + " is not available");
        }
        return seatMapper.toHoldResponse(findSeat(seatId));
    }

    /**
     * Gives the current holder more time (a payment has started). 409 if the hold was lost: released,
     * expired beyond the grace period or taken by another booking.
     */
    public SeatHoldResponse extendHold(Long seatId, HoldSeatRequest request) {
        Instant now = clock.instant();
        checkHoldTime(request, now);
        findSeat(seatId);
        int updated = seatRepository.extendHold(seatId, request.holdToken(), request.heldUntil(), now.minus(holdGrace), now);
        if (updated == 0) {
            throw new ConflictException("SEAT_HOLD_MISMATCH", "Seat " + seatId + " is not held with the given token");
        }
        return seatMapper.toHoldResponse(findSeat(seatId));
    }

    public SeatResponse sell(Long seatId, UUID holdToken) {
        findSeat(seatId);
        int updated = seatRepository.sell(seatId, holdToken, clock.instant());
        if (updated == 0) {
            throw new ConflictException("SEAT_HOLD_MISMATCH",
                    "Seat " + seatId + " is not held with the given token");
        }
        return seatMapper.toResponse(findSeat(seatId), expiredBefore());
    }

    /** Idempotent: releasing a seat that is no longer held by this token does nothing. */
    public void release(Long seatId, UUID holdToken) {
        findSeat(seatId);
        seatRepository.release(seatId, holdToken, clock.instant());
    }

    /** Background cleanup of holds whose time (plus grace) is over. */
    public int releaseExpiredHolds() {
        return seatRepository.releaseExpiredHolds(expiredBefore(), clock.instant());
    }

    private void checkHoldTime(HoldSeatRequest request, Instant now) {
        if (!request.heldUntil().isAfter(now) || request.heldUntil().isAfter(now.plus(maxHoldDuration))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_HOLD_TIME",
                    "heldUntil must be in the future and not later than " + maxHoldDuration + " from now");
        }
    }

    /**
     * A hold is treated as expired only {@code holdGrace} after its deadline (same rule as booking-service's
     * expiry grace). This keeps the seat for a payment that started right before the deadline.
     */
    private Instant expiredBefore() {
        return clock.instant().minus(holdGrace);
    }

    private Seat findSeat(Long seatId) {
        return seatRepository.findById(seatId)
                .orElseThrow(() -> new NotFoundException("SEAT_NOT_FOUND", "Seat " + seatId + " not found"));
    }

    private void rejectDuplicatesInRequest(List<SeatItem> items) {
        Set<String> keys = new HashSet<>();
        for (SeatItem item : items) {
            if (!keys.add(item.rowLabel().trim() + "#" + item.seatNumber())) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "DUPLICATE_SEAT_IN_REQUEST",
                        "Seat " + item.rowLabel() + "-" + item.seatNumber() + " is listed twice");
            }
        }
    }
}
