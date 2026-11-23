package uz.devlopers.gateway.security;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Same settings as {@code security.jwt.*} in the services (see common/JwtProperties). */
@ConfigurationProperties("security.jwt")
public record GatewayJwtProperties(
        @DefaultValue("http://localhost:8086/.well-known/jwks.json") String jwkSetUri,
        @DefaultValue("ticket-booking-identity") String issuer,
        @DefaultValue("ticket-booking-api") String audience,
        @DefaultValue("PT2S") Duration connectTimeout,
        @DefaultValue("PT5S") Duration readTimeout) {
}
