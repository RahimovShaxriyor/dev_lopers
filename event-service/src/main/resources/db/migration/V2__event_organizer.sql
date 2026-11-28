-- Owner of the event: the identity-service user id (JWT "sub") of the organizer who created it.
-- Only the owner and ADMINs may change the event or add seats to it, and only they see it while it is a DRAFT.
--
-- NULL = owned by the platform administrators: only an ADMIN may change such an event. Events created
-- before owners existed (demo data) stay NULL - they belong to the administrators (decision D8). The
-- migration cannot know the bootstrap admin's id (it lives in identity-service), and NULL keeps that
-- ownership independent of which admin account exists. Every event created through the API gets an owner.
ALTER TABLE events ADD COLUMN organizer_id VARCHAR(64);

-- "my drafts" and the visibility filter of the list
CREATE INDEX idx_events_organizer_status ON events (organizer_id, status) WHERE organizer_id IS NOT NULL;
