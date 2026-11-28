package uz.devlopers.booking.service;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import uz.devlopers.booking.client.EventClient;
import uz.devlopers.booking.entity.Booking;
import uz.devlopers.booking.repository.BookingRepository;
import uz.devlopers.common.exception.ApiException;

/**
 * Closes the bookings of cancelled events (decision D5, ADR 0011). There is no message broker: booking-service asks
 * event-service for the events cancelled within {@code booking.event-cancellation.lookback} and closes what is still
 * open - unpaid bookings are cancelled, paid ones refunded in full. Nothing is remembered between runs: the bookings
 * table itself says what is left, so a restart, a failed call or a second instance simply means the next run does
 * the rest (every step is a conditional UPDATE or idempotent on the other side).
 */
@Component
public class EventCancellationJob {

    private static final Logger log = LoggerFactory.getLogger(EventCancellationJob.class);
    private static final int EVENTS_PER_QUERY = 100;
    /** Each paid booking makes up to three HTTP calls; a small batch keeps one run short (the rest: next run). */
    private static final int BOOKINGS_PER_RUN = 50;

    private final EventClient eventClient;
    private final BookingRepository bookingRepository;
    private final BookingRefundService bookingRefundService;
    private final Clock clock;
    private final Duration lookback;

    public EventCancellationJob(EventClient eventClient,
                                BookingRepository bookingRepository,
                                BookingRefundService bookingRefundService,
                                Clock clock,
                                @Value("${booking.event-cancellation.lookback:P30D}") Duration lookback) {
        this.eventClient = eventClient;
        this.bookingRepository = bookingRepository;
        this.bookingRefundService = bookingRefundService;
        this.clock = clock;
        this.lookback = lookback;
    }

    @Scheduled(fixedDelayString = "${booking.event-cancellation.interval:PT30S}")
    public void closeBookingsOfCancelledEvents() {
        List<Long> eventIds;
        try {
            eventIds = eventClient.cancelledSince(clock.instant().minus(lookback));
        } catch (ApiException e) {
            log.warn("Cancelled events could not be read, will retry: {}", e.getMessage());
            return;
        }
        int closed = 0;
        for (int from = 0; from < eventIds.size() && closed < BOOKINGS_PER_RUN; from += EVENTS_PER_QUERY) {
            List<Long> chunk = eventIds.subList(from, Math.min(from + EVENTS_PER_QUERY, eventIds.size()));
            for (Booking booking : bookingRepository.findOpenOfEvents(chunk, Limit.of(BOOKINGS_PER_RUN - closed))) {
                try {
                    bookingRefundService.closeForCancelledEvent(booking);
                } catch (RuntimeException e) {
                    // one broken booking must not stop the others; it is still open and tried on the next run
                    log.error("Booking {} of cancelled event {} could not be closed", booking.getId(),
                            booking.getEventId(), e);
                }
                closed++;
            }
        }
        if (closed > 0) {
            log.info("Closed {} bookings of cancelled events", closed);
        }
    }
}
