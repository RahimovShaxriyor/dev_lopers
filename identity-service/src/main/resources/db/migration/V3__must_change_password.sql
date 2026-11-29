-- The first administrator is created from IDENTITY_ADMIN_PASSWORD in .env: that password is known to whoever set up
-- the server, so the administrator must replace it before doing anything else (stage 6 of the audit fixes).
-- Existing users keep FALSE; identity-service sets TRUE only for an administrator it creates at startup.
-- While TRUE, access tokens carry pwd_change_required=true and only change-password and /api/users/me work.
ALTER TABLE users ADD COLUMN must_change_password BOOLEAN NOT NULL DEFAULT FALSE;
