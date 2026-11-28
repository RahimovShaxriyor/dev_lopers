package uz.devlopers.identity.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "refresh_tokens")
public class RefreshToken {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    /** All tokens created from one login share the family id; logout or theft revokes the whole family. */
    @Column(name = "family_id", nullable = false)
    private UUID familyId;

    /** SHA-256 of the token (hex). The token itself is shown to the client once and never stored. */
    @Column(name = "token_hash", nullable = false, unique = true, length = 64)
    private String tokenHash;

    /** When the family was started (the login). Copied to every token of the family; limits its whole life. */
    @Column(name = "family_created_at", nullable = false, updatable = false)
    private Instant familyCreatedAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Set when the token was exchanged for a new one. A used token must never work again. */
    @Column(name = "used_at")
    private Instant usedAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    /** The token this one was exchanged for (set by the first, normal rotation). */
    @Column(name = "replaced_by")
    private UUID replacedBy;

    /** Extra tokens given for this token inside the reuse grace (parallel tabs); bounded, see RefreshTokenService. */
    @Column(name = "grace_reuses", nullable = false)
    private int graceReuses;

    @Version
    private Long version;

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getUserId() {
        return userId;
    }

    public void setUserId(UUID userId) {
        this.userId = userId;
    }

    public UUID getFamilyId() {
        return familyId;
    }

    public void setFamilyId(UUID familyId) {
        this.familyId = familyId;
    }

    public String getTokenHash() {
        return tokenHash;
    }

    public void setTokenHash(String tokenHash) {
        this.tokenHash = tokenHash;
    }

    public Instant getFamilyCreatedAt() {
        return familyCreatedAt;
    }

    public void setFamilyCreatedAt(Instant familyCreatedAt) {
        this.familyCreatedAt = familyCreatedAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(Instant expiresAt) {
        this.expiresAt = expiresAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getUsedAt() {
        return usedAt;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }

    public UUID getReplacedBy() {
        return replacedBy;
    }

    public int getGraceReuses() {
        return graceReuses;
    }

    public Long getVersion() {
        return version;
    }
}
