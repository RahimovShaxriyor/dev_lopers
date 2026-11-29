-- Fields of the event card on the poster ("afisha"). Old rows get the defaults: category OTHER, city Tashkent,
-- no image, no line-up, no tags, no age limit.

-- Cover image: a path on our own site ("/images/events/...") or an https:// URL. The API checks the same rule;
-- the CHECK keeps javascript:, data: and protocol-relative ("//host") values out even if a row is written directly.
ALTER TABLE events ADD COLUMN image_url VARCHAR(500);
ALTER TABLE events ADD CONSTRAINT chk_events_image_url
    CHECK (image_url IS NULL OR image_url ~ '^(/[^/]|https://)');

ALTER TABLE events ADD COLUMN category VARCHAR(20) NOT NULL DEFAULT 'OTHER';
ALTER TABLE events ADD CONSTRAINT chk_events_category
    CHECK (category IN ('CLUB', 'CONCERT', 'OPEN_AIR', 'PARTY', 'FESTIVAL', 'STANDUP', 'JAZZ', 'OTHER'));

-- Artist names in the order of the poster (at most 20).
ALTER TABLE events ADD COLUMN lineup TEXT[] NOT NULL DEFAULT '{}';
ALTER TABLE events ADD CONSTRAINT chk_events_lineup_size CHECK (cardinality(lineup) <= 20);

-- Minimum age of a visitor (0-21); NULL = not stated.
ALTER TABLE events ADD COLUMN age_limit SMALLINT;
ALTER TABLE events ADD CONSTRAINT chk_events_age_limit CHECK (age_limit IS NULL OR age_limit BETWEEN 0 AND 21);

ALTER TABLE events ADD COLUMN city VARCHAR(100) NOT NULL DEFAULT 'Tashkent';

-- Free labels ("techno", "rooftop"), at most 10.
ALTER TABLE events ADD COLUMN tags TEXT[] NOT NULL DEFAULT '{}';
ALTER TABLE events ADD CONSTRAINT chk_events_tags_size CHECK (cardinality(tags) <= 10);

-- Poster filters: by genre in date order. (status, starts_at) is already indexed (V1: idx_events_status_starts_at).
CREATE INDEX idx_events_category_starts_at ON events (category, starts_at);
