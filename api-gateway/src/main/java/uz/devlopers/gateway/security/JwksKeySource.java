package uz.devlopers.gateway.security;

import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSelector;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.jwk.source.JWKSourceBuilder;
import com.nimbusds.jose.jwk.source.RateLimitReachedException;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jose.util.DefaultResourceRetriever;
import java.net.MalformedURLException;
import java.net.URI;
import java.time.Duration;
import java.util.List;

/**
 * Public keys of identity-service, downloaded from its JWKS endpoint (same as common/JwksKeySource,
 * which the gateway cannot use: the common module is for servlet services).
 * <ul>
 *   <li>cached for 5 minutes (Nimbus default) and downloaded again when a token has an unknown "kid"
 *       (key rotation);</li>
 *   <li>downloaded again at most twice per 30 seconds (Nimbus rate limit): tokens with random "kid" values cannot make us
 *       call identity-service for every request. Such a token simply finds no key and gets 401.</li>
 *   <li>while identity-service is unreachable, the last downloaded keys stay in use for up to 30 minutes (outage
 *       tolerance), so tokens that were already issued keep working (they live 15 minutes); without it every
 *       request with a token would get 401 once the 5-minute cache expires during the outage.</li>
 * </ul>
 */
public final class JwksKeySource implements JWKSource<SecurityContext> {

    private static final int SIZE_LIMIT_BYTES = 50 * 1024;
    private static final Duration CACHE_TIME_TO_LIVE = Duration.ofMinutes(5);
    // the cache above keeps the last stale answer for one more time-to-live: 25 + 5 = at most 30 minutes
    private static final Duration OUTAGE_TOLERANCE = Duration.ofMinutes(25);

    private final JWKSource<SecurityContext> delegate;

    private JwksKeySource(JWKSource<SecurityContext> delegate) {
        this.delegate = delegate;
    }

    public static JwksKeySource create(String jwkSetUri, Duration connectTimeout, Duration readTimeout) {
        return create(jwkSetUri, connectTimeout, readTimeout, CACHE_TIME_TO_LIVE);
    }

    /**
     * The other times follow the cache time-to-live: for 5 minutes they are exactly the Nimbus defaults (refresh-ahead
     * and rate limit 30 s, cache refresh timeout 15 s). Tests use a short time-to-live.
     */
    static JwksKeySource create(String jwkSetUri, Duration connectTimeout, Duration readTimeout, Duration cacheTimeToLive) {
        long ttl = cacheTimeToLive.toMillis();
        DefaultResourceRetriever retriever = new DefaultResourceRetriever(
                (int) connectTimeout.toMillis(), (int) readTimeout.toMillis(), SIZE_LIMIT_BYTES);
        try {
            return new JwksKeySource(JWKSourceBuilder.<SecurityContext>create(URI.create(jwkSetUri).toURL(), retriever)
                    .cache(ttl, ttl / 20)
                    .refreshAheadCache(ttl / 10, false)
                    .rateLimited(ttl / 10)
                    .outageTolerant(OUTAGE_TOLERANCE.toMillis())
                    .build());
        } catch (MalformedURLException e) {
            throw new IllegalArgumentException("Invalid JWKS URL: " + jwkSetUri, e);
        }
    }

    @Override
    public List<JWK> get(JWKSelector selector, SecurityContext context) throws com.nimbusds.jose.KeySourceException {
        try {
            return delegate.get(selector, context);
        } catch (RateLimitReachedException e) {
            return List.of();
        }
    }
}
