-- Background recovery of payments (stage 3 of the audit fixes, ADR 0010)

-- REFUND_PENDING: the booking rejected a charged payment and the refund is not confirmed by the provider yet
ALTER TABLE payments DROP CONSTRAINT chk_payments_status;
ALTER TABLE payments ADD CONSTRAINT chk_payments_status
    CHECK (status IN ('PENDING', 'SUCCESS', 'FAILED', 'REFUND_PENDING', 'REFUNDED'));

-- retry_count / next_retry_at: exponential back-off of the current background step;
-- needs_attention: the step gave up (permanent error or too many attempts), a person must look at it
ALTER TABLE payments ADD COLUMN retry_count INTEGER NOT NULL DEFAULT 0;
ALTER TABLE payments ADD COLUMN next_retry_at TIMESTAMPTZ;
ALTER TABLE payments ADD COLUMN needs_attention BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE payments ADD CONSTRAINT chk_payments_retry_count CHECK (retry_count >= 0);

-- Work left over from before: PENDING payments (provider answer lost) and charged but unconfirmed ones
UPDATE payments
SET next_retry_at = updated_at
WHERE status = 'PENDING'
   OR (status = 'SUCCESS' AND booking_confirmed = FALSE);

-- The recovery job reads only payments with work due
CREATE INDEX idx_payments_due ON payments (next_retry_at) WHERE next_retry_at IS NOT NULL AND needs_attention = FALSE;

-- An Idempotency-Key belongs to one user: two users may (by chance or on purpose) send the same key.
-- Its index starts with user_id, so it also serves "payments of a user" - no separate index on user_id.
ALTER TABLE payments DROP CONSTRAINT uq_payments_idempotency_key;
ALTER TABLE payments ADD CONSTRAINT uq_payments_user_idempotency_key UNIQUE (user_id, idempotency_key);
