-- Identity hardening (stage 5 of the audit fixes, ADR 0012)

-- ACTIVE: can log in. BLOCKED: login and refresh are refused (ACCOUNT_BLOCKED); set by an administrator.
ALTER TABLE users ADD COLUMN status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE';
ALTER TABLE users ADD CONSTRAINT chk_users_status CHECK (status IN ('ACTIVE', 'BLOCKED'));

-- family_created_at: the login that started the family; a family older than identity.refresh-family-max-age
--                    cannot be refreshed any more (the user logs in again)
-- replaced_by:       the token that this one was exchanged for (forensics: the chain of a family)
-- grace_reuses:      how many extra tokens were given for this token inside the reuse grace (parallel tabs);
--                    bounded by identity.refresh-grace-max-reuses, one more use is treated as theft
ALTER TABLE refresh_tokens ADD COLUMN family_created_at TIMESTAMPTZ;
UPDATE refresh_tokens t
SET family_created_at = (SELECT min(f.created_at) FROM refresh_tokens f WHERE f.family_id = t.family_id);
ALTER TABLE refresh_tokens ALTER COLUMN family_created_at SET NOT NULL;
ALTER TABLE refresh_tokens ADD COLUMN replaced_by UUID;
ALTER TABLE refresh_tokens ADD COLUMN grace_reuses INTEGER NOT NULL DEFAULT 0;
ALTER TABLE refresh_tokens ADD CONSTRAINT chk_refresh_tokens_grace_reuses CHECK (grace_reuses >= 0);

-- block / password change / role downgrade revoke every family of a user
CREATE INDEX idx_refresh_tokens_user ON refresh_tokens (user_id) WHERE revoked_at IS NULL;

-- Failed logins per e-mail (SHA-256 of the normalized e-mail, so unknown e-mails are not stored in clear text).
-- Unknown e-mails are counted and locked exactly like real ones: the answer never tells who is registered.
CREATE TABLE login_failures
(
    email_hash      VARCHAR(64) PRIMARY KEY,
    failures        INTEGER     NOT NULL,
    last_failure_at TIMESTAMPTZ NOT NULL,
    locked_until    TIMESTAMPTZ,
    CONSTRAINT chk_login_failures_failures CHECK (failures >= 0)
);

CREATE INDEX idx_login_failures_last ON login_failures (last_failure_at);

-- Security-relevant actions (role changes, block/unblock, password change, refresh token theft, admin bootstrap).
-- actor_id NULL = the system itself. Rows are never updated or deleted by the application.
CREATE TABLE audit_log
(
    id          BIGSERIAL PRIMARY KEY,
    actor_id    UUID,
    action      VARCHAR(40) NOT NULL,
    target_type VARCHAR(20),
    target_id   VARCHAR(64),
    details     JSONB       NOT NULL DEFAULT '{}'::jsonb,
    ip          VARCHAR(45),
    created_at  TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_audit_log_created ON audit_log (created_at DESC, id DESC);
CREATE INDEX idx_audit_log_actor ON audit_log (actor_id, created_at DESC);
CREATE INDEX idx_audit_log_action ON audit_log (action, created_at DESC);
