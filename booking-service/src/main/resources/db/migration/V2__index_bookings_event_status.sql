-- Bookings of an event by status (event cancellation, "sold" counts, organizer reports)
CREATE INDEX idx_bookings_event_status ON bookings (event_id, status);
