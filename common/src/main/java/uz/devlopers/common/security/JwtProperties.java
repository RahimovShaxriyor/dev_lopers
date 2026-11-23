package uz.devlopers.common.security;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * How access tokens are checked ({@code security.jwt.*}). The same issuer and audience are used by
 * identity-service when it creates tokens, so a token is accepted only if it was made for this system.
 *
 * @param jwkSetUri      where the public keys of identity-service are published (JWKS)
 * @param issuer         expected "iss" claim
 * @param audience       expected value inside the "aud" claim
 * @param connectTimeout timeout for downloading the JWKS
 * @param readTimeout    timeout for downloading the JWKS
 */
@ConfigurationProperties("security.jwt")
public record JwtProperties(
        @DefaultValue("http://localhost:8086/.well-known/jwks.json") String jwkSetUri,
        @DefaultValue("ticket-booking-identity") String issuer,
        @DefaultValue("ticket-booking-api") String audience,
        @DefaultValue("PT2S") Duration connectTimeout,
        @DefaultValue("PT5S") Duration readTimeout) {
}
