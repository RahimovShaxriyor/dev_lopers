-- Demo seats for the "dev" profile. Event IDs 1 and 2 come from event-service demo data.
-- Prices are in tiyin: 15000000 = 150 000 UZS.
INSERT INTO seats (event_id, row_label, seat_number, price_minor, currency, status, created_at, updated_at)
SELECT 1, r.row_label, n, CASE WHEN r.row_label = 'A' THEN 20000000 ELSE 15000000 END, 'UZS', 'AVAILABLE', now(), now()
FROM (VALUES ('A'), ('B')) AS r(row_label)
         CROSS JOIN generate_series(1, 5) AS n
ON CONFLICT (event_id, row_label, seat_number) DO NOTHING;

INSERT INTO seats (event_id, row_label, seat_number, price_minor, currency, status, created_at, updated_at)
SELECT 2, 'S1', n, 8000000, 'UZS', 'AVAILABLE', now(), now()
FROM generate_series(1, 10) AS n
ON CONFLICT (event_id, row_label, seat_number) DO NOTHING;
