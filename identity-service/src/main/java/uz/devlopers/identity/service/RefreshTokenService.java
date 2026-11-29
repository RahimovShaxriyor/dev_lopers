package uz.devlopers.identity.service;

import io.micrometer.core.instrument.Metrics;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uz.devlopers.identity.audit.AuditService;
import uz.devlopers.identity.config.IdentityProperties;
import uz.devlopers.identity.entity.AuditAction;
import uz.devlopers.identity.entity.RefreshToken;
import uz.devlopers.identity.repository.RefreshTokenRepository;

/**
 * Refresh tokens with rotation and reuse detection:
 * <ol>
 *   <li>a token is 256 random bits; only its SHA-256 hash is stored;</li>
 *   <li>each refresh marks the old token as used (and remembers its successor in {@code replaced_by}) and creates
 *       a new one in the same family;</li>
 *   <li>if a used token comes again later than a few seconds after its use, somebody has a copy of it:
 *       the whole family is revoked and the user has to log in again (a token of a family with any revoked
 *       token never works);</li>
 *   <li>within the grace (identity.refresh-reuse-grace, 5 s) a second use is a parallel refresh of the same browser
 *       (several tabs share one cookie) and gets its own new token, but only
 *       {@code identity.refresh-grace-max-reuses} (2) times per token: one more use inside the grace is treated as
 *       theft. The successor itself cannot be returned again (only its hash is stored), so the grace hands out a
 *       small, bounded number of extra tokens of the same family instead of an unlimited number (ADR 0012);</li>
 *   <li>a family lives at most {@code identity.refresh-family-max-age} (90 days) from its login, however often it is
 *       refreshed; no token of it expires later than that.</li>
 * </ol>
 * Methods return an empty Optional instead of throwing, so the revocation is committed.
 */
@Service
public class RefreshTokenService {

    private static final Logger log = LoggerFactory.getLogger(RefreshTokenService.class);
    private static final int TOKEN_BYTES = 32;

    private final RefreshTokenRepository repository;
    private final IdentityProperties properties;
    private final AuditService auditService;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();
    private final Duration reuseGrace;

    public RefreshTokenService(RefreshTokenRepository repository, IdentityProperties properties,
                               AuditService auditService, Clock clock,
                               @Value("${identity.refresh-reuse-grace:PT5S}") Duration reuseGrace) {
        this.repository = repository;
        this.properties = properties;
        this.auditService = auditService;
        this.clock = clock;
        this.reuseGrace = reuseGrace;
    }

    /** Starts a new family (new login). Returns the token to give to the client. */
    @Transactional
    public String startFamily(UUID userId) {
        return create(userId, UUID.randomUUID(), clock.instant()).rawToken();
    }

    /**
     * Exchanges a valid token for a new one. Empty if the token is unknown, expired, revoked, reused or its family
     * is older than the family limit.
     */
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
        if (!familyEnd(token.getFamilyCreatedAt()).isAfter(now)) {
            return Optional.empty(); // the login is too old: log in again (not a theft, nothing is revoked)
        }
        // markUsed is atomic: a second request with the same token (stolen copy or parallel retry) gets 0
        if (repository.markUsed(token.getId(), now) == 0) {
            if (graceReuseAllowed(token.getId(), now)) {
                // the same browser refreshed several times at once (tabs, session restore): not a theft
                return Optional.of(new Rotation(token.getUserId(),
                        create(token.getUserId(), token.getFamilyId(), token.getFamilyCreatedAt()).rawToken()));
            }
            int revoked = repository.revokeFamily(token.getFamilyId(), now);
            Metrics.counter("auth.refresh_token.reuse").increment(); // Prometheus: auth_refresh_token_reuse_total
            log.warn("Refresh token reuse detected for user {}: revoked {} tokens of family {}",
                    token.getUserId(), revoked, token.getFamilyId());
            auditService.record(null, AuditAction.REFRESH_TOKEN_REUSE, token.getUserId(),
                    Map.of("familyId", token.getFamilyId().toString(), "revokedTokens", revoked));
            return Optional.empty();
        }
        Created successor = create(token.getUserId(), token.getFamilyId(), token.getFamilyCreatedAt());
        repository.markReplaced(token.getId(), successor.id());
        return Optional.of(new Rotation(token.getUserId(), successor.rawToken()));
    }

    /**
     * True if the token was used for a refresh within the last {@code reuseGrace} and may still give an extra
     * token. Several tabs of one browser share the refresh cookie and may send it at the same moment; a reuse after
     * the grace, or more reuses than allowed inside it, mean theft.
     */
    private boolean graceReuseAllowed(UUID tokenId, Instant now) {
        if (!reuseGrace.isPositive() || properties.refreshGraceMaxReuses() <= 0) {
            return false; // no grace: every second use is treated as theft
        }
        return repository.takeGraceReuse(tokenId, now.minus(reuseGrace), properties.refreshGraceMaxReuses(), now) > 0;
    }

    /** Ends every session of the user (block, password change, fewer roles). Returns the number of revoked tokens. */
    @Transactional
    public int revokeAllOfUser(UUID userId) {
        return repository.revokeAllOfUser(userId, clock.instant());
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

    private Created create(UUID userId, UUID familyId, Instant familyCreatedAt) {
        byte[] bytes = new byte[TOKEN_BYTES];
        random.nextBytes(bytes);
        String rawToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant now = clock.instant();
        Instant expiresAt = now.plus(properties.refreshTokenTtl());
        Instant familyEnd = familyEnd(familyCreatedAt);
        RefreshToken token = new RefreshToken();
        token.setId(UUID.randomUUID());
        token.setUserId(userId);
        token.setFamilyId(familyId);
        token.setFamilyCreatedAt(familyCreatedAt);
        token.setTokenHash(hash(rawToken));
        token.setCreatedAt(now);
        token.setExpiresAt(expiresAt.isBefore(familyEnd) ? expiresAt : familyEnd);
        repository.save(token);
        return new Created(token.getId(), rawToken);
    }

    private Instant familyEnd(Instant familyCreatedAt) {
        return familyCreatedAt.plus(properties.refreshFamilyMaxAge());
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

    private record Created(UUID id, String rawToken) {
    }
}
