CREATE TABLE tickets
(
    id         UUID PRIMARY KEY,
    booking_id BIGINT      NOT NULL,
    user_id    VARCHAR(64) NOT NULL,
    event_id   BIGINT      NOT NULL,
    seat_id    BIGINT      NOT NULL,
    qr_token   VARCHAR(64) NOT NULL,
    status     VARCHAR(20) NOT NULL,
    issued_at  TIMESTAMPTZ NOT NULL,
    version    BIGINT      NOT NULL DEFAULT 0,
    -- exactly one ticket per booking (idempotent issuing)
    CONSTRAINT uq_tickets_booking UNIQUE (booking_id),
    CONSTRAINT uq_tickets_qr_token UNIQUE (qr_token),
    CONSTRAINT chk_tickets_status CHECK (status IN ('VALID', 'USED', 'CANCELLED'))
);
