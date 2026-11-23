package uz.devlopers.identity.config;

import java.time.Duration;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of identity-service ({@code identity.*}).
 *
 * @param accessTokenTtl  life time of an access token (JWT)
 * @param refreshTokenTtl life time of a refresh token; every refresh gives a new token with a new expiry
 * @param serviceTokenTtl life time of a service-to-service token
 * @param privateKeyFile  RSA private key (PKCS#8 PEM) used to sign tokens; empty = temporary key (dev only)
 * @param admin           first administrator, created at startup if it does not exist yet
 * @param serviceClients  client id -> secret of services allowed to get a service token; blank secret = disabled
 */
@ConfigurationProperties("identity")
public record IdentityProperties(
        @DefaultValue("PT15M") Duration accessTokenTtl,
        @DefaultValue("P30D") Duration refreshTokenTtl,
        @DefaultValue("PT5M") Duration serviceTokenTtl,
        @DefaultValue("") String privateKeyFile,
        @DefaultValue Admin admin,
        Map<String, String> serviceClients) {

    public IdentityProperties {
        serviceClients = serviceClients == null ? Map.of() : Map.copyOf(serviceClients);
    }

    public record Admin(@DefaultValue("") String email, @DefaultValue("") String password) {
    }
}
