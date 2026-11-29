package uz.devlopers.identity.service;

import io.micrometer.core.instrument.Metrics;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import uz.devlopers.common.exception.ApiException;
import uz.devlopers.identity.config.IdentityProperties;
import uz.devlopers.identity.repository.LoginFailureRepository;

/**
 * Protection against password guessing for one account, in addition to the per-IP limit of the gateway (which a
 * botnet with many addresses gets around): at most {@code max-failures} passwords are checked for an e-mail
 * within {@code lock-duration} of each other; then the e-mail is locked for {@code lock-duration} and even the right
 * password is refused (ACCOUNT_LOCKED, 429).
 * <ul>
 *   <li>Every attempt is counted atomically BEFORE the (slow) password check, and an attempt over the limit is
 *       refused without checking the password: 500 parallel requests still get only {@code max-failures}
 *       guesses.</li>
 *   <li>Unknown e-mails are counted and locked exactly like registered ones, so the answer never tells whether an
 *       account exists.</li>
 *   <li>Only a SHA-256 of the e-mail is stored and logged.</li>
 *   <li>A successful login clears the count (it was one of the allowed attempts).</li>
 * </ul>
 * The cost: somebody who knows a victim's e-mail can keep it locked (15 minutes per 5 requests). The per-IP limit
 * makes that slower; it is the usual trade-off of a lockout and is accepted (ADR 0012).
 */
@Component
public class LoginLockout {

    private static final Logger log = LoggerFactory.getLogger(LoginLockout.class);
    private static final Duration KEEP_STALE = Duration.ofDays(1);

    private final LoginFailureRepository repository;
    private final IdentityProperties.LoginLockout settings;
    private final Clock clock;

    public LoginLockout(LoginFailureRepository repository, IdentityProperties properties, Clock clock) {
        this.repository = repository;
        this.settings = properties.loginLockout();
        this.clock = clock;
    }

    /** The key of an e-mail in the table and in logs: SHA-256 of the normalized e-mail (hex). */
    public static String emailHash(String normalizedEmail) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(normalizedEmail.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available in the JDK", e);
        }
    }

    /**
     * Call before checking a password: throws ACCOUNT_LOCKED while the e-mail is locked or when this attempt is over
     * the limit. Otherwise the attempt is counted; call {@link #clear} after the right password.
     */
    public void beginAttempt(String emailHash) {
        if (settings.maxFailures() <= 0) {
            return; // switched off
        }
        Instant now = clock.instant();
        if (repository.isLocked(emailHash, now)) {
            throw locked();
        }
        int attempts = repository.countAttempt(emailHash, now, now.minus(settings.lockDuration()));
        if (repository.lockIfReached(emailHash, settings.maxFailures(), now, now.plus(settings.lockDuration())) > 0) {
            Metrics.counter("auth.login.locked").increment(); // Prometheus: auth_login_locked_total
            log.warn("login_locked emailHash={} for {}", shortHash(emailHash), settings.lockDuration());
        }
        if (attempts > settings.maxFailures()) {
            throw locked(); // parallel attempts passed the lock check together: this one is over the limit
        }
    }

    public void clear(String emailHash) {
        repository.clear(emailHash);
    }

    /** The first 16 hex characters: enough to match log lines, not the whole hash. */
    public static String shortHash(String emailHash) {
        return emailHash.substring(0, 16);
    }

    @Scheduled(fixedDelayString = "${identity.cleanup.interval:PT1H}")
    public void deleteStale() {
        int deleted = repository.deleteStale(clock.instant().minus(KEEP_STALE));
        if (deleted > 0) {
            log.info("Deleted {} old login failure records", deleted);
        }
    }

    private ApiException locked() {
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS, "ACCOUNT_LOCKED",
                "Too many failed logins for this account. Try again in " + settings.lockDuration().toMinutes()
                        + " minutes");
    }
}
