package uz.devlopers.common.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

/**
 * Gets and caches this service's own access token (role SERVICE) from identity-service
 * (client credentials: client id + secret). Used to call other services' /internal/** endpoints.
 * The token is reused until shortly before it expires.
 * <p>
 * If identity-service cannot be reached: a token that has not expired yet is still used; otherwise the
 * call fails, and for the next few seconds further calls fail at once instead of each waiting for the
 * connection timeout (one slow identity-service must not make every booking wait in a queue).
 */
public class ServiceTokenProvider {

    private static final Duration REFRESH_BEFORE_EXPIRY = Duration.ofSeconds(60);
    private static final Duration RETRY_AFTER_FAILURE = Duration.ofSeconds(5);

    private final RestClient identityClient;
    private final String clientId;
    private final String clientSecret;
    private final Clock clock;

    private String token;
    private Instant refreshAt = Instant.MIN;
    private Instant expiresAt = Instant.MIN;
    private Instant nextAttemptAt = Instant.MIN;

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

    /** Throws {@link org.springframework.web.client.RestClientException} if identity-service cannot be reached. */
    public synchronized String token() {
        Instant now = clock.instant();
        if (token != null && now.isBefore(refreshAt)) {
            return token;
        }
        boolean stillValid = token != null && now.isBefore(expiresAt);
        if (now.isBefore(nextAttemptAt)) {
            if (stillValid) {
                return token;
            }
            throw new IllegalStateException("identity-service failed a moment ago, not trying again yet");
        }
        try {
            fetch();
        } catch (RuntimeException e) {
            nextAttemptAt = now.plus(RETRY_AFTER_FAILURE);
            if (stillValid) {
                return token;
            }
            throw e;
        }
        return token;
    }

    /** Forget the cached token (for example after a 401 from the called service). */
    public synchronized void invalidate() {
        token = null;
        nextAttemptAt = Instant.MIN;
    }

    private void fetch() {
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
        token = response.accessToken();
        refreshAt = now.plus(reuseFor);
        expiresAt = now.plus(lifetime);
    }

    record TokenResponse(String accessToken, long expiresIn) {
    }
}
