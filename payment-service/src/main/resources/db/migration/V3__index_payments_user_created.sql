-- "My payments", newest first (GET /api/payments)
CREATE INDEX idx_payments_user_created ON payments (user_id, created_at DESC, id DESC);
