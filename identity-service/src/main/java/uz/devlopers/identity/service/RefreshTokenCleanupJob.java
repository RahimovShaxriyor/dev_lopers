package uz.devlopers.identity.service;

import java.time.Clock;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import uz.devlopers.identity.repository.RefreshTokenRepository;

/** Every refresh adds a row; expired tokens are deleted a day after they expire. */
@Component
public class RefreshTokenCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(RefreshTokenCleanupJob.class);
    private static final Duration KEEP_AFTER_EXPIRY = Duration.ofDays(1);

    private final RefreshTokenRepository repository;
    private final Clock clock;

    public RefreshTokenCleanupJob(RefreshTokenRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${identity.cleanup.interval:PT1H}")
    public void deleteExpiredTokens() {
        int deleted = repository.deleteExpiredBefore(clock.instant().minus(KEEP_AFTER_EXPIRY));
        if (deleted > 0) {
            log.info("Deleted {} expired refresh tokens", deleted);
        }
    }
}
