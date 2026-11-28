-- "My tickets" (by user) and the tickets of an event (event cancellation, entrance reports)
CREATE INDEX idx_tickets_user ON tickets (user_id);
CREATE INDEX idx_tickets_event ON tickets (event_id);
