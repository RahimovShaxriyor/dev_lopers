package uz.devlopers.booking.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import uz.devlopers.booking.entity.Booking;
import uz.devlopers.booking.repository.BookingRepository;

/**
 * Marks unpaid bookings as EXPIRED and releases their seats.
 * A small grace period avoids racing with a payment that started right before the deadline.
 */
@Component
public class BookingExpiryJob {

    private static final Logger log = LoggerFactory.getLogger(BookingExpiryJob.class);
    private static final int BATCH_SIZE = 100;

    private final BookingRepository bookingRepository;
    private final BookingService bookingService;
    private final Clock clock;
    private final Duration grace;

    public BookingExpiryJob(BookingRepository bookingRepository,
                            BookingService bookingService,
                            Clock clock,
                            @Value("${booking.expiry.grace:PT30S}") Duration grace) {
        this.bookingRepository = bookingRepository;
        this.bookingService = bookingService;
        this.clock = clock;
        this.grace = grace;
    }

    @Scheduled(fixedDelayString = "${booking.expiry.interval:PT30S}")
    public void expireOverdueBookings() {
        Instant threshold = clock.instant().minus(grace);
        List<Booking> overdue = bookingRepository.findExpiredPending(threshold, Limit.of(BATCH_SIZE));
        int expired = 0;
        for (Booking booking : overdue) {
            if (bookingService.expire(booking, threshold)) {
                expired++;
            }
        }
        if (expired > 0) {
            log.info("Expired {} unpaid bookings", expired);
        }
    }
}
