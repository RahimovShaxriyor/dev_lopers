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
 */
public class ServiceTokenProvider {

    private static final Duration REFRESH_BEFORE_EXPIRY = Duration.ofSeconds(60);

    private final RestClient identityClient;
    private final String clientId;
    private final String clientSecret;
    private final Clock clock;

    private String token;
    private Instant refreshAt = Instant.MIN;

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
        if (token == null || !clock.instant().isBefore(refreshAt)) {
            fetch();
        }
        return token;
    }

    /** Forget the cached token (for example after a 401 from the called service). */
    public synchronized void invalidate() {
        token = null;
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
        token = response.accessToken();
        refreshAt = clock.instant().plus(reuseFor);
    }

    record TokenResponse(String accessToken, long expiresIn) {
    }
}
