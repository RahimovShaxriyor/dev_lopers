package uz.devlopers.identity.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Failed logins of one e-mail (table login_failures). Changed only with the atomic queries of the repository. */
@Entity
@Table(name = "login_failures")
public class LoginFailure {

    /** SHA-256 (hex) of the normalized e-mail. */
    @Id
    @Column(name = "email_hash", length = 64)
    private String emailHash;

    @Column(nullable = false)
    private int failures;

    @Column(name = "last_failure_at", nullable = false)
    private Instant lastFailureAt;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    protected LoginFailure() {
    }

    public String getEmailHash() {
        return emailHash;
    }

    public int getFailures() {
        return failures;
    }

    public Instant getLastFailureAt() {
        return lastFailureAt;
    }

    public Instant getLockedUntil() {
        return lockedUntil;
    }
}
