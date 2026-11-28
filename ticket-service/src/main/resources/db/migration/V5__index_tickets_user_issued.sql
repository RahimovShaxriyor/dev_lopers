-- "My tickets", newest first (GET /api/tickets): replaces the plain index on user_id
CREATE INDEX idx_tickets_user_issued ON tickets (user_id, issued_at DESC, id DESC);
DROP INDEX idx_tickets_user;
