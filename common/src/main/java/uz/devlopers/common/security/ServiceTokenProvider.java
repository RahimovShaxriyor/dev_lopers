package uz.devlopers.common.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

/**
 * Gets and caches this service's own access token (role SERVICE) from identity-service
 * (client credentials: client id + secret). Used to call other services' /internal/** endpoints.
 * <ul>
 *   <li>The token is reused until 60 s before it expires; then ONE thread gets a new one while the others
 *       keep using the old, still valid token (nobody waits).</li>
 *   <li>If identity-service fails, the still valid token is used. Without a valid token the call fails,
 *       and for the next 5 s further calls fail at once instead of each waiting for the timeouts.</li>
 *   <li>Threads without a valid token wait for at most one fetch that is already running.</li>
 * </ul>
 */
public class ServiceTokenProvider {

    private static final Duration REFRESH_BEFORE_EXPIRY = Duration.ofSeconds(60);
    private static final Duration RETRY_AFTER_FAILURE = Duration.ofSeconds(5);

    private final RestClient identityClient;
    private final String clientId;
    private final String clientSecret;
    private final Clock clock;
    private final ReentrantLock fetchLock = new ReentrantLock();

    private final AtomicReference<CachedToken> cached = new AtomicReference<>();
    private volatile Instant nextAttemptAt = Instant.MIN;

    public ServiceTokenProvider(RestClient identityClient, String clientId, String clientSecret, Clock clock) {
        if (clientId == null || clientId.isBlank() || clientSecret == null || clientSecret.isBlank()) {
            throw new IllegalStateException(
                    "security.service-client.client-id and client-secret must be set (see .env.example)");
        }
        this.identityClient = identityClient;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.clock = clock;
    }

    /**
     * Throws {@link org.springframework.web.client.RestClientException} or {@link IllegalStateException}
     * if no valid token is available.
     */
    public String token() {
        CachedToken current = cached.get();
        Instant now = clock.instant();
        if (current != null && now.isBefore(current.refreshAt())) {
            return current.value();
        }
        if (current != null && now.isBefore(current.expiresAt())) {
            // time to renew, but the token still works: only one thread renews, nobody waits
            if (!now.isBefore(nextAttemptAt) && fetchLock.tryLock()) {
                try {
                    fetchAndRemember();
                } catch (RuntimeException e) {
                    // keep using the current token; try again after the back-off
                } finally {
                    fetchLock.unlock();
                }
            }
            CachedToken latest = cached.get();
            return latest != null ? latest.value() : current.value();
        }
        return fetchWithoutValidToken();
    }

    /**
     * The called service answered 401 to {@code rejectedToken} (for example after a key rotation): forget it.
     * A newer token that another thread has already fetched is kept, and the back-off is not reset.
     */
    public void invalidate(String rejectedToken) {
        CachedToken current = cached.get();
        if (current != null && current.value().equals(rejectedToken)) {
            cached.compareAndSet(current, null);
        }
    }

    private String fetchWithoutValidToken() {
        failFastDuringBackOff();
        fetchLock.lock();
        try {
            CachedToken current = cached.get();
            if (current != null && clock.instant().isBefore(current.expiresAt())) {
                return current.value(); // another thread has just got it
            }
            failFastDuringBackOff(); // another thread has just failed
            return fetchAndRemember();
        } finally {
            fetchLock.unlock();
        }
    }

    private void failFastDuringBackOff() {
        if (clock.instant().isBefore(nextAttemptAt)) {
            throw new IllegalStateException("identity-service failed a moment ago, not trying again yet");
        }
    }

    private String fetchAndRemember() {
        try {
            TokenResponse response = identityClient.post()
                    .uri("/internal/auth/token")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("clientId", clientId, "clientSecret", clientSecret))
                    .retrieve()
                    .body(TokenResponse.class);
            if (response == null || response.accessToken() == null || response.expiresIn() <= 0) {
                throw new IllegalStateException("identity-service returned no service token");
            }
            Duration lifetime = Duration.ofSeconds(response.expiresIn());
            Duration reuseFor = lifetime.compareTo(REFRESH_BEFORE_EXPIRY.multipliedBy(2)) > 0
                    ? lifetime.minus(REFRESH_BEFORE_EXPIRY)
                    : lifetime.dividedBy(2);
            Instant now = clock.instant();
            cached.set(new CachedToken(response.accessToken(), now.plus(reuseFor), now.plus(lifetime)));
            return response.accessToken();
        } catch (RuntimeException e) {
            // measured AFTER the failed call: a slow identity-service must not eat the back-off time
            nextAttemptAt = clock.instant().plus(RETRY_AFTER_FAILURE);
            throw e;
        }
    }

    private record CachedToken(String value, Instant refreshAt, Instant expiresAt) {
    }

    record TokenResponse(String accessToken, long expiresIn) {
    }
}
