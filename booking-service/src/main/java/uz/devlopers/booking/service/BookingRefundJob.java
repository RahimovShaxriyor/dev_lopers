package uz.devlopers.booking.service;

import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import uz.devlopers.booking.entity.Booking;
import uz.devlopers.booking.repository.BookingRepository;

/**
 * Finishes refunds whose steps failed or whose request died (REFUNDING with {@code refund_next_retry_at} due), so a
 * refund is never lost: after a restart the job simply continues (see {@link BookingRefundService}).
 */
@Component
public class BookingRefundJob {

    private static final Logger log = LoggerFactory.getLogger(BookingRefundJob.class);
    private static final int BATCH_SIZE = 50;

    private final BookingRepository bookingRepository;
    private final BookingRefundService bookingRefundService;
    private final Clock clock;

    public BookingRefundJob(BookingRepository bookingRepository, BookingRefundService bookingRefundService,
                            Clock clock) {
        this.bookingRepository = bookingRepository;
        this.bookingRefundService = bookingRefundService;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${booking.refund.interval:PT30S}")
    public void finishDueRefunds() {
        for (Booking booking : bookingRepository.findRefundsDue(clock.instant(), Limit.of(BATCH_SIZE))) {
            try {
                bookingRefundService.process(booking);
            } catch (RuntimeException e) {
                // one broken booking must not stop the others; it stays due and is tried on the next run
                log.error("Booking {}: refund step failed", booking.getId(), e);
            }
        }
    }
}
