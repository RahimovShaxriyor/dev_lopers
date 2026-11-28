-- 1) The QR token is no longer stored in plain text. New tickets get a token derived as
--    HMAC-SHA256(QR_TOKEN_SECRET, ticket id); only its SHA-256 (hex) is stored and used for lookup,
--    so a database dump alone is not enough to forge an entry pass.
ALTER TABLE tickets ADD COLUMN qr_token_hash VARCHAR(64);
UPDATE tickets SET qr_token_hash = encode(sha256(convert_to(qr_token, 'UTF8')), 'hex');
ALTER TABLE tickets ALTER COLUMN qr_token_hash SET NOT NULL;
ALTER TABLE tickets ADD CONSTRAINT uq_tickets_qr_token_hash UNIQUE (qr_token_hash);

-- Tickets issued before this migration had a random plain token. It is kept here only until the Java
-- migration V3 (RekeyLegacyQrTokens) gives those tickets a derived token and drops the column.
ALTER TABLE tickets RENAME COLUMN qr_token TO legacy_qr_token;
ALTER TABLE tickets ALTER COLUMN legacy_qr_token DROP NOT NULL;
ALTER TABLE tickets RENAME CONSTRAINT uq_tickets_qr_token TO uq_tickets_legacy_qr_token;

-- 2) A ticket can be used once: who scanned it and when.
ALTER TABLE tickets ADD COLUMN used_at TIMESTAMPTZ;
ALTER TABLE tickets ADD COLUMN used_by VARCHAR(64);
-- the old code never set USED, but a row changed by hand must not block the migration
UPDATE tickets SET used_at = issued_at, used_by = 'legacy' WHERE status = 'USED';
ALTER TABLE tickets ADD CONSTRAINT chk_tickets_used
    CHECK (status <> 'USED' OR (used_at IS NOT NULL AND used_by IS NOT NULL));
