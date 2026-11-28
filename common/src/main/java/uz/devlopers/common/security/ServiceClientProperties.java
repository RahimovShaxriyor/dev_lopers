package uz.devlopers.common.security;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Credentials of this service for service-to-service calls ({@code security.service-client.*}).
 * Only services that call /internal/** of other services set them (booking, payment, seat and ticket services).
 */
@ConfigurationProperties("security.service-client")
public record ServiceClientProperties(
        String clientId,
        String clientSecret,
        @DefaultValue("http://localhost:8086") String identityUrl) {
}
