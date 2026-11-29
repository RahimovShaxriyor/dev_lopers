package uz.devlopers.identity.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;
import uz.devlopers.common.security.JwtProperties;
import uz.devlopers.common.security.PasswordChangeRequiredFilter;
import uz.devlopers.common.security.Roles;
import uz.devlopers.common.security.ServiceSecurity;
import uz.devlopers.identity.config.IdentityProperties;
import uz.devlopers.identity.entity.User;

/**
 * Creates signed access tokens (JWT, RS256). Claims: iss, aud, sub (user id), iat, exp, jti, roles, and
 * {@code pwd_change_required=true} while the user must change the password (only then).
 * No e-mail or other personal data is put into the token.
 */
@Component
public class AccessTokenIssuer {

    private final JwtEncoder jwtEncoder;
    private final JwtProperties jwtProperties;
    private final IdentityProperties identityProperties;
    private final Clock clock;

    public AccessTokenIssuer(JwtEncoder jwtEncoder, JwtProperties jwtProperties,
                             IdentityProperties identityProperties, Clock clock) {
        this.jwtEncoder = jwtEncoder;
        this.jwtProperties = jwtProperties;
        this.identityProperties = identityProperties;
        this.clock = clock;
    }

    public IssuedToken forUser(User user) {
        List<String> roles = user.getRoles().stream().map(Enum::name).sorted().toList();
        return issue(user.getId().toString(), roles, identityProperties.accessTokenTtl(), user.isMustChangePassword());
    }

    public IssuedToken forService(String clientId) {
        return issue(ServiceSecurity.SERVICE_SUBJECT_PREFIX + clientId, List.of(Roles.SERVICE),
                identityProperties.serviceTokenTtl(), false);
    }

    private IssuedToken issue(String subject, List<String> roles, Duration ttl, boolean passwordChangeRequired) {
        Instant now = clock.instant();
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer(jwtProperties.issuer())
                .audience(List.of(jwtProperties.audience()))
                .subject(subject)
                .issuedAt(now)
                .expiresAt(now.plus(ttl))
                .id(UUID.randomUUID().toString())
                .claim(Roles.CLAIM, roles);
        if (passwordChangeRequired) {
            claims.claim(PasswordChangeRequiredFilter.CLAIM, true);
        }
        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).build();
        String value = jwtEncoder.encode(JwtEncoderParameters.from(header, claims.build())).getTokenValue();
        return new IssuedToken(value, ttl.toSeconds());
    }

    public record IssuedToken(String value, long expiresInSeconds) {
    }
}
