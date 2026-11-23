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
 * </ul>
 */
public final class JwksKeySource implements JWKSource<SecurityContext> {

    private static final int SIZE_LIMIT_BYTES = 50 * 1024;

    private final JWKSource<SecurityContext> delegate;

    private JwksKeySource(JWKSource<SecurityContext> delegate) {
        this.delegate = delegate;
    }

    public static JwksKeySource create(String jwkSetUri, Duration connectTimeout, Duration readTimeout) {
        DefaultResourceRetriever retriever = new DefaultResourceRetriever(
                (int) connectTimeout.toMillis(), (int) readTimeout.toMillis(), SIZE_LIMIT_BYTES);
        try {
            return new JwksKeySource(JWKSourceBuilder.<SecurityContext>create(URI.create(jwkSetUri).toURL(), retriever)
                    .rateLimited(true)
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
