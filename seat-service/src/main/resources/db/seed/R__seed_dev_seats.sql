-- Demo seats for the "dev" profile only (db/seed; the prod profile refuses this location). Event ids come from
-- event-service demo data (R__seed_dev_events.sql: 1-3 and the reserved range 900001-900027).
--
-- DEMO DATA - MUST BE REPLACED BEFORE THE PUBLIC LAUNCH.
--
-- Re-applied on every start (${flyway:timestamp} changes the checksum, so flyway_schema_history gets one more
-- row per start - accepted for the local dev profile; run time: ${flyway:timestamp}) and safe
-- to repeat: seats are upserted by (event, row, number), only seats that are still AVAILABLE get a new price,
-- so seats held or bought through the site are never touched.
--
-- Prices are in tiyin (long): 15000000 = 150 000 UZS. Tiers are rows, the most expensive at the front (row A):
--   club     tables A-B (6 per row), VIP C-D (12), dance floor E-L (20)             196 seats
--   hall     VIP A-C (16), stalls D-K (20), back rows L-P (20)                      308 seats
--   arena    VIP A-D (20), floor E-N (24), stands O-T (24)                          464 seats
--   standup  front A-C (12), back D-H (12)                                           96 seats
--   openair  VIP A-B (20), general C-L (25)                                         290 seats
--
-- "Sold" seats: a share of each event (sold_pct) is SOLD, picked by a hash of the seat. Only seats never touched
-- since the seed created them (version 0) are sold, so a repeat sells nothing new and a seat put back on sale
-- by a real refund stays on sale. 900013 is sold out (100); 2, 900001, 900011, 900023 are nearly sold out
-- (>= 90; 900015 is close). These SOLD seats have a random hold token and no booking, payment or ticket rows in the other
-- services: they only make the poster look real (free seats, "almost sold out"). Nothing releases them - a SOLD
-- seat goes back on sale only through a refund of its booking, and they have none.
-- The seat seed cannot see event-service's database, so it does not know an event's state or owner: it also
-- fills a demo id whose event was cancelled locally (such seats cannot be booked - hold checks the event), and
-- on a database where ids 1-3 were created by an organizer instead of the old demo seed it would add and sell
-- demo seats there too (dev databases always got ids 1-3 from the demo seed, so this needs a hand-made DB).
DROP TABLE IF EXISTS pg_temp.demo_seat;
DROP TABLE IF EXISTS pg_temp.demo_layout;
DROP TABLE IF EXISTS pg_temp.demo_event;

CREATE TEMP TABLE demo_layout (layout, tier, row_labels, seats_per_row) AS
VALUES ('club', 1, ARRAY['A', 'B'], 6),
       ('club', 2, ARRAY['C', 'D'], 12),
       ('club', 3, ARRAY['E', 'F', 'G', 'H', 'I', 'J', 'K', 'L'], 20),
       ('hall', 1, ARRAY['A', 'B', 'C'], 16),
       ('hall', 2, ARRAY['D', 'E', 'F', 'G', 'H', 'I', 'J', 'K'], 20),
       ('hall', 3, ARRAY['L', 'M', 'N', 'O', 'P'], 20),
       ('arena', 1, ARRAY['A', 'B', 'C', 'D'], 20),
       ('arena', 2, ARRAY['E', 'F', 'G', 'H', 'I', 'J', 'K', 'L', 'M', 'N'], 24),
       ('arena', 3, ARRAY['O', 'P', 'Q', 'R', 'S', 'T'], 24),
       ('standup', 1, ARRAY['A', 'B', 'C'], 12),
       ('standup', 2, ARRAY['D', 'E', 'F', 'G', 'H'], 12),
       ('openair', 1, ARRAY['A', 'B'], 20),
       ('openair', 2, ARRAY['C', 'D', 'E', 'F', 'G', 'H', 'I', 'J', 'K', 'L'], 25);

-- price of tier 1 / 2 / 3 in tiyin (a layout with two tiers ignores the third)
CREATE TEMP TABLE demo_event (event_id, layout, price1, price2, price3, sold_pct) AS
VALUES (1, 'hall', 45000000, 25000000, 15000000, 35),
       (2, 'arena', 60000000, 30000000, 20000000, 97),
       (3, 'standup', 25000000, 15000000, 0, 0),
       (900001, 'club', 100000000, 50000000, 25000000, 95),
       (900002, 'club', 90000000, 40000000, 15000000, 40),
       (900003, 'hall', 55000000, 30000000, 20000000, 60),
       (900004, 'hall', 40000000, 25000000, 15000000, 50),
       (900005, 'standup', 30000000, 15000000, 0, 70),
       (900006, 'club', 90000000, 45000000, 20000000, 55),
       (900007, 'arena', 60000000, 30000000, 20000000, 45),
       (900008, 'openair', 40000000, 15000000, 0, 20),
       (900009, 'club', 90000000, 40000000, 15000000, 65),
       (900010, 'club', 95000000, 45000000, 20000000, 30),
       (900011, 'hall', 60000000, 30000000, 20000000, 92),
       (900012, 'hall', 50000000, 25000000, 15000000, 50),
       (900013, 'club', 120000000, 60000000, 30000000, 100),
       (900014, 'hall', 50000000, 30000000, 20000000, 40),
       (900015, 'standup', 30000000, 15000000, 0, 85),
       (900016, 'hall', 40000000, 20000000, 15000000, 25),
       (900017, 'club', 100000000, 50000000, 25000000, 60),
       (900018, 'arena', 60000000, 30000000, 20000000, 55),
       (900019, 'openair', 40000000, 15000000, 0, 15),
       (900020, 'club', 90000000, 40000000, 15000000, 45),
       (900021, 'arena', 60000000, 35000000, 25000000, 70),
       (900022, 'club', 90000000, 40000000, 15000000, 35),
       (900023, 'hall', 45000000, 25000000, 15000000, 95),
       (900024, 'arena', 50000000, 30000000, 20000000, 30),
       (900025, 'standup', 25000000, 15000000, 0, 50),
       (900026, 'club', 90000000, 40000000, 15000000, 20),
       (900027, 'hall', 50000000, 30000000, 20000000, 40);

-- The seed's own seats: (event, row, number) of the layouts with their price. Every statement below works only on
-- these, never on other seats of the same event (e.g. a row an admin added through the API).
CREATE TEMP TABLE demo_seat AS
SELECT e.event_id, r.row_label, n AS seat_number,
       CASE l.tier WHEN 1 THEN e.price1 WHEN 2 THEN e.price2 ELSE e.price3 END AS price_minor,
       e.sold_pct
FROM demo_event e
         JOIN demo_layout l ON l.layout = e.layout
         CROSS JOIN LATERAL unnest(l.row_labels) AS r(row_label)
         CROSS JOIN LATERAL generate_series(1, l.seats_per_row) AS n;

INSERT INTO seats (event_id, row_label, seat_number, price_minor, currency, status, created_at, updated_at)
SELECT d.event_id, d.row_label, d.seat_number, d.price_minor, 'UZS', 'AVAILABLE', now(), now()
FROM demo_seat d
ON CONFLICT (event_id, row_label, seat_number) DO UPDATE
    -- no version bump: a seat only repriced by the seed still counts as untouched (version 0) below; nothing
    -- else runs while Flyway migrates, so no stale copy can exist
    SET price_minor = EXCLUDED.price_minor,
        updated_at  = now()
    WHERE seats.status = 'AVAILABLE'
      AND seats.price_minor <> EXCLUDED.price_minor;

-- Rows of the first seed that are not in the new layouts: event 2 row S1 (80 000 UZS). The free ones only get
-- the cheapest arena price (never sold: they may be back on sale after a real refund); the ones bought earlier
-- keep their price (on such an old database the summary of event 2 still shows that old price as the minimum).
UPDATE seats
SET price_minor = 20000000,
    updated_at  = now()
WHERE event_id = 2
  AND row_label = 'S1'
  AND status = 'AVAILABLE'
  AND price_minor = 8000000;

-- Hash of (event, row, number) in 0..99 below the event's share, only the seed's seats still untouched (version 0).
UPDATE seats s
SET status     = 'SOLD',
    hold_token = gen_random_uuid(),
    held_until = NULL,
    updated_at = now(),
    version    = s.version + 1
FROM demo_seat d
WHERE s.event_id = d.event_id
  AND s.row_label = d.row_label
  AND s.seat_number = d.seat_number
  AND s.status = 'AVAILABLE'
  AND s.version = 0
  AND (d.sold_pct = 100
    OR mod(abs(hashtext(s.event_id || ':' || s.row_label || ':' || s.seat_number)::bigint), 100) < d.sold_pct);

DROP TABLE pg_temp.demo_seat;
DROP TABLE pg_temp.demo_layout;
DROP TABLE pg_temp.demo_event;
