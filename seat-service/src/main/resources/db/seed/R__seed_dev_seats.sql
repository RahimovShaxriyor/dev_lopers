-- Demo seats for the "dev" profile only (db/seed; the prod profile refuses this location). Event ids come from
-- event-service demo data (R__seed_dev_events.sql: 1-3 and the reserved range 900001-900027).
--
-- DEMO DATA - MUST BE REPLACED BEFORE THE PUBLIC LAUNCH.
--
-- Re-applied on every start (${flyway:timestamp} changes the checksum, so flyway_schema_history gets one more
-- row per start - accepted for the local dev profile; run time: ${flyway:timestamp}). Insert only: a seat that
-- already exists at a (event, row, number) of the layouts is never changed - whoever made it (an earlier run, an
-- admin through the API, a booking or a refund). A repeat run therefore does nothing; to apply a changed layout
-- or price on an existing dev database, delete the demo seats of that event first.
--
-- Prices are in tiyin (long): 15000000 = 150 000 UZS. Tiers are rows, the most expensive at the front (row A):
--   club     tables A-B (6 per row), VIP C-D (12), dance floor E-L (20)             196 seats
--   hall     VIP A-C (16), stalls D-K (20), back rows L-P (20)                      308 seats
--   arena    VIP A-D (20), floor E-N (24), stands O-T (24)                          464 seats
--   standup  front A-C (12), back D-H (12)                                           96 seats
--   openair  VIP A-B (20), general C-L (25)                                         290 seats
--
-- "Sold" seats: a share of each event (sold_pct) is created SOLD, picked by an md5 hash of (event, row, number)
-- (stable, unlike hashtext). 900013 is sold out (100); 2, 900001, 900011, 900023 are nearly sold out (>= 90;
-- 900015 is close). These SOLD seats have a random hold token and no booking, payment or ticket rows in the
-- other services: they only make the poster look real (free seats, "almost sold out"). Nothing releases them -
-- a SOLD seat goes back on sale only through a refund of its booking, and they have none.
-- The seat seed cannot see event-service's database, so it does not know an event's state or owner: it also
-- fills a demo id whose event was cancelled locally (such seats cannot be booked - hold checks the event), and
-- on a database where ids 1-3 were created by an organizer instead of the old demo seed it would add demo seats
-- there too (dev databases always got ids 1-3 from the demo seed, so this needs a hand-made DB).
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

INSERT INTO seats (event_id, row_label, seat_number, price_minor, currency, status, hold_token, created_at,
                   updated_at)
SELECT d.event_id, d.row_label, d.seat_number, d.price_minor, 'UZS',
       CASE WHEN d.sold THEN 'SOLD' ELSE 'AVAILABLE' END,
       CASE WHEN d.sold THEN gen_random_uuid() END,
       now(), now()
FROM (SELECT e.event_id, r.row_label, n AS seat_number,
             CASE l.tier WHEN 1 THEN e.price1 WHEN 2 THEN e.price2 ELSE e.price3 END AS price_minor,
             e.sold_pct = 100
                 OR ('x' || substr(md5(e.event_id || ':' || r.row_label || ':' || n), 1, 8))::bit(32)::bigint % 100
                        < e.sold_pct AS sold
      FROM demo_event e
               JOIN demo_layout l ON l.layout = e.layout
               CROSS JOIN LATERAL unnest(l.row_labels) AS r(row_label)
               CROSS JOIN LATERAL generate_series(1, l.seats_per_row) AS n) d
ON CONFLICT (event_id, row_label, seat_number) DO NOTHING;

-- Free seats of the first seed (before the layouts), recognised by their old position and price: event 1 rows A-B
-- 1-5 (200 000 / 150 000 UZS) and event 2 row S1 1-10 (80 000 UZS) get the price of their new tier. They are
-- never sold here (they may be back on sale after a real refund); bought ones keep the price they were sold at.
UPDATE seats
SET price_minor = CASE event_id WHEN 1 THEN 45000000 ELSE 20000000 END,
    updated_at  = now(),
    version     = version + 1
WHERE status = 'AVAILABLE'
  AND seat_number BETWEEN 1 AND 10
  AND ((event_id = 1 AND row_label = 'A' AND price_minor = 20000000 AND seat_number <= 5)
    OR (event_id = 1 AND row_label = 'B' AND price_minor = 15000000 AND seat_number <= 5)
    OR (event_id = 2 AND row_label = 'S1' AND price_minor = 8000000));

DROP TABLE pg_temp.demo_layout;
DROP TABLE pg_temp.demo_event;
