package uz.devlopers.identity.config;

import java.time.Duration;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import uz.devlopers.common.config.SecretChecks;

/**
 * Settings of identity-service ({@code identity.*}).
 *
 * @param accessTokenTtl  life time of an access token (JWT)
 * @param refreshTokenTtl life time of a refresh token; every refresh gives a new token with a new expiry
 * @param serviceTokenTtl life time of a service-to-service token
 * @param privateKeyFile  RSA private key (PKCS#8 PEM) used to sign tokens; empty = temporary key (dev only)
 * @param refreshFamilyMaxAge   absolute life of a refresh token family (one login): after it the user logs in again,
 *                              however often the token was refreshed
 * @param refreshGraceMaxReuses how many extra tokens one refresh token may give inside the reuse grace (parallel
 *                              tabs of one browser); one more use inside the grace is treated as theft
 * @param loginLockout    temporary lock of an e-mail after too many wrong passwords
 * @param admin           first administrator, created at startup if it does not exist yet
 * @param serviceClients  client id -> secret of services allowed to get a service token; blank secret = disabled,
 *                        a set secret must have 32+ characters and must not be the .env.example placeholder
 */
@ConfigurationProperties("identity")
public record IdentityProperties(
        @DefaultValue("PT15M") Duration accessTokenTtl,
        @DefaultValue("P30D") Duration refreshTokenTtl,
        @DefaultValue("PT5M") Duration serviceTokenTtl,
        @DefaultValue("") String privateKeyFile,
        @DefaultValue("P90D") Duration refreshFamilyMaxAge,
        @DefaultValue("2") int refreshGraceMaxReuses,
        @DefaultValue LoginLockout loginLockout,
        @DefaultValue Admin admin,
        Map<String, String> serviceClients) {

    public IdentityProperties {
        serviceClients = serviceClients == null ? Map.of() : Map.copyOf(serviceClients);
        // a configured secret must be strong; a blank one switches the client off
        serviceClients.forEach((clientId, secret) -> {
            if (secret != null && !secret.isBlank()) {
                SecretChecks.requireStrongSecret("identity.service-clients." + clientId, secret);
            }
        });
    }

    /**
     * @param maxFailures  wrong passwords in a row (each within {@code lockDuration} of the previous one) that lock
     *                     the e-mail
     * @param lockDuration how long the e-mail stays locked; also the window in which failures are counted
     */
    public record LoginLockout(@DefaultValue("5") int maxFailures, @DefaultValue("PT15M") Duration lockDuration) {
    }

    public record Admin(@DefaultValue("") String email, @DefaultValue("") String password) {
    }
}
