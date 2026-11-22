-- Demo data for the "dev" profile only. Idempotent: safe to run many times.
-- IDs are fixed so that seat-service demo seats can reference them.
INSERT INTO events (id, title, description, venue, starts_at, status, created_at, updated_at)
VALUES (1, 'Jazz Night Tashkent', 'Live jazz evening with local bands', 'Turkiston Palace, Tashkent',
        date_trunc('hour', now()) + INTERVAL '30 days', 'PUBLISHED', now(), now()),
       (2, 'Pakhtakor vs Navbahor', 'Uzbekistan Super League match', 'Pakhtakor Stadium, Tashkent',
        date_trunc('hour', now()) + INTERVAL '45 days', 'PUBLISHED', now(), now()),
       (3, 'Stand-up Comedy Show', 'Draft event, not open for booking yet', 'Ilhom Theatre, Tashkent',
        date_trunc('hour', now()) + INTERVAL '60 days', 'DRAFT', now(), now())
ON CONFLICT (id) DO NOTHING;

-- Move the identity sequence past the fixed IDs so that new events do not collide.
SELECT setval(pg_get_serial_sequence('events', 'id'), GREATEST((SELECT MAX(id) FROM events), 1));
