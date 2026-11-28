-- Refunds of paid bookings and the limit of unpaid bookings (stage 4 of the audit fixes, ADR 0011)

-- REFUNDING: the refund was accepted, its steps (ticket, payment, seat) are not all done yet (retried in the background)
-- REFUNDED: ticket cancelled, money handed to payment-service for the refund, seat back on sale. Final.
ALTER TABLE bookings DROP CONSTRAINT chk_bookings_status;
ALTER TABLE bookings ADD CONSTRAINT chk_bookings_status
    CHECK (status IN ('PENDING', 'CONFIRMED', 'CANCELLED', 'EXPIRED', 'REFUNDING', 'REFUNDED'));

-- a refunded booking was paid, so it keeps its payment and ticket
ALTER TABLE bookings DROP CONSTRAINT chk_bookings_confirmed;
ALTER TABLE bookings ADD CONSTRAINT chk_bookings_paid
    CHECK (status NOT IN ('CONFIRMED', 'REFUNDING', 'REFUNDED') OR (payment_id IS NOT NULL AND ticket_id IS NOT NULL));

-- refund_reason: USER_REQUEST or EVENT_CANCELLED; refund_retry_count / refund_next_retry_at: back-off of the refund steps
ALTER TABLE bookings ADD COLUMN refund_reason VARCHAR(30);
ALTER TABLE bookings ADD COLUMN refund_retry_count INTEGER NOT NULL DEFAULT 0;
ALTER TABLE bookings ADD COLUMN refund_next_retry_at TIMESTAMPTZ;
ALTER TABLE bookings ADD CONSTRAINT chk_bookings_refund_reason
    CHECK (status NOT IN ('REFUNDING', 'REFUNDED') OR refund_reason IS NOT NULL);
ALTER TABLE bookings ADD CONSTRAINT chk_bookings_refund_retry_count CHECK (refund_retry_count >= 0);

-- the refund job reads only refunds with work due
CREATE INDEX idx_bookings_refund_due ON bookings (refund_next_retry_at) WHERE status = 'REFUNDING';

-- "my bookings", newest first (GET /api/bookings): replaces the plain index on user_id
CREATE INDEX idx_bookings_user_created ON bookings (user_id, created_at DESC, id DESC);
DROP INDEX idx_bookings_user;

-- limit of unpaid bookings per user and event (BOOKING_LIMIT_REACHED)
CREATE INDEX idx_bookings_user_event_pending ON bookings (user_id, event_id) WHERE status = 'PENDING';
