package uz.devlopers.identity.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uz.devlopers.identity.config.IdentityProperties;
import uz.devlopers.identity.entity.RefreshToken;
import uz.devlopers.identity.repository.RefreshTokenRepository;

/**
 * Refresh tokens with rotation and reuse detection:
 * <ol>
 *   <li>a token is 256 random bits; only its SHA-256 hash is stored;</li>
 *   <li>each refresh marks the old token as used and creates a new one in the same family;</li>
 *   <li>if a used token comes again later than a few seconds after its use, somebody has a copy of it:
 *       the whole family is revoked and the user has to log in again (a token of a family with any revoked
 *       token never works). Within the grace (identity.refresh-reuse-grace, 5 s) a second use is a parallel
 *       refresh of the same browser (two tabs) and gets its own new token.</li>
 * </ol>
 * Methods return an empty Optional instead of throwing, so the revocation is committed.
 */
@Service
public class RefreshTokenService {

    private static final Logger log = LoggerFactory.getLogger(RefreshTokenService.class);
    private static final int TOKEN_BYTES = 32;

    private final RefreshTokenRepository repository;
    private final IdentityProperties properties;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();
    private final Duration reuseGrace;

    public RefreshTokenService(RefreshTokenRepository repository, IdentityProperties properties, Clock clock,
                               @Value("${identity.refresh-reuse-grace:PT5S}") Duration reuseGrace) {
        this.repository = repository;
        this.properties = properties;
        this.clock = clock;
        this.reuseGrace = reuseGrace;
    }

    /** Starts a new family (new login). Returns the token to give to the client. */
    @Transactional
    public String startFamily(UUID userId) {
        return create(userId, UUID.randomUUID());
    }

    /** Exchanges a valid token for a new one. Empty if the token is unknown, expired, revoked or reused. */
    @Transactional
    public Optional<Rotation> rotate(String rawToken) {
        Instant now = clock.instant();
        Optional<RefreshToken> found = repository.findByTokenHash(hash(rawToken));
        if (found.isEmpty()) {
            return Optional.empty();
        }
        RefreshToken token = found.get();
        // The family check also covers a token created by a parallel request at the moment of revocation
        if (token.getRevokedAt() != null || !token.getExpiresAt().isAfter(now)
                || repository.existsByFamilyIdAndRevokedAtIsNotNull(token.getFamilyId())) {
            return Optional.empty();
        }
        // markUsed is atomic: a second request with the same token (stolen copy or parallel retry) gets 0
        if (repository.markUsed(token.getId(), now) == 0) {
            if (usedJustNow(token.getId(), now)) {
                // the same browser refreshed twice at once (two tabs, session restore): not a theft
                return Optional.of(new Rotation(token.getUserId(), create(token.getUserId(), token.getFamilyId())));
            }
            int revoked = repository.revokeFamily(token.getFamilyId(), now);
            log.warn("Refresh token reuse detected for user {}: revoked {} tokens of family {}",
                    token.getUserId(), revoked, token.getFamilyId());
            return Optional.empty();
        }
        return Optional.of(new Rotation(token.getUserId(), create(token.getUserId(), token.getFamilyId())));
    }

    /**
     * True if the token was used for a refresh within the last {@code reuseGrace}. Several tabs of one browser
     * share the refresh cookie and may send it at the same moment; only a reuse after the grace means theft.
     */
    private boolean usedJustNow(UUID tokenId, Instant now) {
        if (!reuseGrace.isPositive()) {
            return false; // no grace: every second use is treated as theft
        }
        return repository.findById(tokenId)
                .map(RefreshToken::getUsedAt)
                .filter(usedAt -> usedAt != null && !usedAt.isBefore(now.minus(reuseGrace)))
                .isPresent();
    }

    /** Logout: revokes the family of this token. Unknown tokens are ignored (logout is idempotent). */
    @Transactional
    public void revoke(String rawToken) {
        repository.findByTokenHash(hash(rawToken))
                .ifPresent(token -> repository.revokeFamily(token.getFamilyId(), clock.instant()));
    }

    public long ttlSeconds() {
        return properties.refreshTokenTtl().toSeconds();
    }

    private String create(UUID userId, UUID familyId) {
        byte[] bytes = new byte[TOKEN_BYTES];
        random.nextBytes(bytes);
        String rawToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant now = clock.instant();
        RefreshToken token = new RefreshToken();
        token.setId(UUID.randomUUID());
        token.setUserId(userId);
        token.setFamilyId(familyId);
        token.setTokenHash(hash(rawToken));
        token.setCreatedAt(now);
        token.setExpiresAt(now.plus(properties.refreshTokenTtl()));
        repository.save(token);
        return rawToken;
    }

    static String hash(String rawToken) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(rawToken.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available in the JDK", e);
        }
    }

    public record Rotation(UUID userId, String newToken) {
    }
}
