package uz.devlopers.identity.repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;
import uz.devlopers.identity.entity.RefreshToken;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {

    Optional<RefreshToken> findByTokenHash(String tokenHash);

    /** True if any token of the family was revoked: then no token of the family may be used. */
    boolean existsByFamilyIdAndRevokedAtIsNotNull(UUID familyId);

    /**
     * Atomically marks a token as used. Returns 1 only for the first caller: two parallel refreshes
     * with the same token cannot both succeed.
     */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update RefreshToken t set t.usedAt = :now, t.version = t.version + 1
            where t.id = :id and t.usedAt is null and t.revokedAt is null and t.expiresAt > :now
            """)
    int markUsed(UUID id, Instant now);

    /** Remembers which token replaced this one (the chain of a family, for investigations). */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update RefreshToken t set t.replacedBy = :successorId, t.version = t.version + 1 where t.id = :id")
    int markReplaced(UUID id, UUID successorId);

    /**
     * Atomically takes one of the {@code maxReuses} extra tokens a just-used token may give inside the grace.
     * Returns 1 only while the token was used after {@code graceStart} and has extra tokens left.
     */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update RefreshToken t set t.graceReuses = t.graceReuses + 1, t.version = t.version + 1
            where t.id = :id and t.usedAt >= :graceStart and t.graceReuses < :maxReuses
              and t.revokedAt is null and t.expiresAt > :now
            """)
    int takeGraceReuse(UUID id, Instant graceStart, int maxReuses, Instant now);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update RefreshToken t set t.revokedAt = :now, t.version = t.version + 1
            where t.familyId = :familyId and t.revokedAt is null
            """)
    int revokeFamily(UUID familyId, Instant now);

    /** Every session of the user ends (block, password change, fewer roles). */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update RefreshToken t set t.revokedAt = :now, t.version = t.version + 1
            where t.userId = :userId and t.revokedAt is null
            """)
    int revokeAllOfUser(UUID userId, Instant now);

    @Transactional
    @Modifying
    @Query("delete from RefreshToken t where t.expiresAt < :before")
    int deleteExpiredBefore(Instant before);
}
