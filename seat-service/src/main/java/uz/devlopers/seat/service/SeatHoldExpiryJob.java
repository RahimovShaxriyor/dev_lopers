package uz.devlopers.seat.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Returns expired holds to AVAILABLE. Even without this job an expired hold can be
 * re-held (see SeatRepository#hold); the job keeps the stored status accurate.
 */
@Component
public class SeatHoldExpiryJob {

    private static final Logger log = LoggerFactory.getLogger(SeatHoldExpiryJob.class);

    private final SeatService seatService;

    public SeatHoldExpiryJob(SeatService seatService) {
        this.seatService = seatService;
    }

    @Scheduled(fixedDelayString = "${seat.hold-cleanup-interval:PT30S}")
    public void releaseExpiredHolds() {
        int released = seatService.releaseExpiredHolds();
        if (released > 0) {
            log.info("Released {} expired seat holds", released);
        }
    }
}
