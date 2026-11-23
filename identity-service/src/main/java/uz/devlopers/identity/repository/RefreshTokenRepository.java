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

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update RefreshToken t set t.revokedAt = :now, t.version = t.version + 1
            where t.familyId = :familyId and t.revokedAt is null
            """)
    int revokeFamily(UUID familyId, Instant now);

    @Transactional
    @Modifying
    @Query("delete from RefreshToken t where t.expiresAt < :before")
    int deleteExpiredBefore(Instant before);
}
