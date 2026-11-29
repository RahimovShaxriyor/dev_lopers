package uz.devlopers.seat.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uz.devlopers.common.exception.ApiException;
import uz.devlopers.common.exception.ConflictException;
import uz.devlopers.common.exception.NotFoundException;
import uz.devlopers.common.security.CurrentUser;
import uz.devlopers.seat.client.EventClient;
import uz.devlopers.seat.dto.CreateSeatsRequest;
import uz.devlopers.seat.dto.EventSeatSummary;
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
import uz.devlopers.seat.repository.SeatRepository.SeatSummaryRow;

@Service
public class SeatService {

    private static final String DEFAULT_CURRENCY = "UZS";

    private final SeatRepository seatRepository;
    private final SeatMapper seatMapper;
    private final EventClient eventClient;
    private final Clock clock;
    private final Duration maxHoldDuration;
    private final Duration holdGrace;
    private final int maxSeatsPerEvent;

    public SeatService(SeatRepository seatRepository,
                       SeatMapper seatMapper,
                       EventClient eventClient,
                       Clock clock,
                       @Value("${seat.max-hold-duration:PT30M}") Duration maxHoldDuration,
                       @Value("${seat.hold-grace:PT30S}") Duration holdGrace,
                       @Value("${seat.max-seats-per-event:5000}") int maxSeatsPerEvent) {
        this.seatRepository = seatRepository;
        this.seatMapper = seatMapper;
        this.eventClient = eventClient;
        this.clock = clock;
        this.maxHoldDuration = maxHoldDuration;
        this.holdGrace = holdGrace;
        this.maxSeatsPerEvent = maxSeatsPerEvent;
    }

    /**
     * Adds seats to an event of {@code user} (any event for an ADMIN). Another organizer's event answers
     * 404, as if it did not exist. An event has at most {@code seat.max-seats-per-event} seats (409
     * SEAT_LIMIT_REACHED), so the seat list of an event stays bounded. Not @Transactional on purpose: the HTTP
     * call to event-service must not keep a DB connection open.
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
        if (seatRepository.countByEventId(request.eventId()) + request.seats().size() > maxSeatsPerEvent) {
            // two parallel requests of the same organizer may pass this check together; the list limit below
            // still holds, and the organizer sees the overflow in the seat count
            throw new ConflictException("SEAT_LIMIT_REACHED",
                    "An event can have at most " + maxSeatsPerEvent + " seats");
        }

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

    /**
     * Seats of an event that {@code viewer} may see (null = anonymous): a DRAFT only for its organizer and ADMINs,
     * otherwise 404 EVENT_NOT_FOUND. Not @Transactional: the event-service call must not hold a DB connection.
     */
    public List<SeatResponse> listSeats(Long eventId, boolean availableOnly, CurrentUser viewer) {
        checkVisible(eventId, viewer);
        Instant expiredBefore = expiredBefore();
        Limit limit = Limit.of(maxSeatsPerEvent);
        List<Seat> seats = availableOnly
                ? seatRepository.findAvailable(eventId, expiredBefore, limit)
                : seatRepository.findByEventIdOrderByRowLabelAscSeatNumberAsc(eventId, limit);
        return seats.stream().map(seat -> seatMapper.toResponse(seat, expiredBefore)).toList();
    }

    /**
     * Prices and free seats of several events at once (the cards of a poster page): one call to event-service for
     * all of them and one GROUP BY over the seats. Events {@code viewer} may not see (another organizer's DRAFT) and
     * unknown ids are left out of the answer, never reported as an error. The order follows {@code eventIds}.
     * Not @Transactional: the event-service call must not hold a DB connection.
     */
    public List<EventSeatSummary> summarize(List<Long> eventIds, CurrentUser viewer) {
        Set<Long> requested = new LinkedHashSet<>(eventIds);
        Set<Long> visible = new HashSet<>();
        Set<Long> closed = new HashSet<>();
        for (EventSummary event : eventClient.getEvents(requested)) {
            if (viewer == null ? event.isVisibleTo(null, false) : event.isVisibleTo(viewer.id(), viewer.isAdmin())) {
                visible.add(event.id());
                if (event.isFinal()) {
                    closed.add(event.id());
                }
            }
        }
        if (visible.isEmpty()) {
            return List.of();
        }
        Map<Long, List<SeatSummaryRow>> rows = seatRepository.summarize(visible, expiredBefore()).stream()
                .collect(Collectors.groupingBy(SeatSummaryRow::getEventId));
        return requested.stream()
                .filter(visible::contains)
                .map(id -> toSummary(id, rows.getOrDefault(id, List.of()), closed.contains(id)))
                .toList();
    }

    /**
     * No rows = no seats yet; several rows = several currencies (prices cannot be compared, counts still add up). A
     * CANCELLED or COMPLETED event ({@code closed}) sells nothing: no free seats and no "from" price.
     */
    private static EventSeatSummary toSummary(Long eventId, List<SeatSummaryRow> rows, boolean closed) {
        long total = rows.stream().mapToLong(SeatSummaryRow::getTotalSeats).sum();
        long available = closed ? 0 : rows.stream().mapToLong(SeatSummaryRow::getAvailableSeats).sum();
        if (rows.size() != 1) {
            return new EventSeatSummary(eventId, null, null, null, null, total, available);
        }
        SeatSummaryRow row = rows.get(0);
        return new EventSeatSummary(eventId, row.getMinPriceMinor(), row.getMaxPriceMinor(),
                closed ? null : row.getMinAvailablePriceMinor(), row.getCurrency(), total, available);
    }

    public SeatResponse getSeat(Long seatId, CurrentUser viewer) {
        Seat seat = findSeat(seatId);
        checkVisible(seat.getEventId(), viewer);
        return seatMapper.toResponse(seat, expiredBefore());
    }

    public SeatAvailabilityResponse getAvailability(Long seatId, CurrentUser viewer) {
        Seat seat = findSeat(seatId);
        checkVisible(seat.getEventId(), viewer);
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
        checkEventStillOpen(findSeat(seatId));
        int updated = seatRepository.extendHold(seatId, request.holdToken(), request.heldUntil(), now.minus(holdGrace), now);
        if (updated == 0) {
            throw new ConflictException("SEAT_HOLD_MISMATCH", "Seat " + seatId + " is not held with the given token");
        }
        return seatMapper.toHoldResponse(findSeat(seatId));
    }

    /**
     * Sells the seat held by {@code holdToken}. 409 EVENT_NOT_BOOKABLE if the event was cancelled or is over
     * meanwhile (booking-service then cancels the booking and payment-service refunds the charge). A retry of a sale
     * that already happened is answered as before: the booking is then refunded with the other paid bookings.
     */
    public SeatResponse sell(Long seatId, UUID holdToken) {
        Seat seat = findSeat(seatId);
        if (seat.getStatus() == SeatStatus.SOLD && holdToken.equals(seat.getHoldToken())) {
            return seatMapper.toResponse(seat, expiredBefore());
        }
        checkEventStillOpen(seat);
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

    /** A refunded booking gives its sold seat back. Idempotent: does nothing if the token no longer owns it. */
    public void returnSold(Long seatId, UUID holdToken) {
        findSeat(seatId);
        seatRepository.returnSold(seatId, holdToken, clock.instant());
    }

    /** Background cleanup of holds whose time (plus grace) is over. */
    public int releaseExpiredHolds() {
        return seatRepository.releaseExpiredHolds(expiredBefore(), clock.instant());
    }

    /** 404 EVENT_NOT_FOUND for a DRAFT that {@code viewer} does not manage (or an unknown event). */
    private void checkVisible(Long eventId, CurrentUser viewer) {
        EventSummary event = eventClient.getEvent(eventId);
        boolean visible = viewer == null ? event.isVisibleTo(null, false) : event.isVisibleTo(viewer.id(), viewer.isAdmin());
        if (!visible) {
            throw new NotFoundException("EVENT_NOT_FOUND", "Event " + eventId + " not found");
        }
    }

    /**
     * A held seat may be kept or sold only while its event is not CANCELLED or COMPLETED. The start time is not
     * checked: a payment that started right before the start may still finish.
     */
    private void checkEventStillOpen(Seat seat) {
        EventSummary event = eventClient.getEvent(seat.getEventId());
        if (event.isFinal()) {
            throw new ConflictException("EVENT_NOT_BOOKABLE",
                    "Event " + event.id() + " is " + event.status() + ", the seat cannot be sold");
        }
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
