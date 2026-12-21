-- Which saved clips a derived clip was made from (merge now, mix later): provenance only (ADR-011).
-- Deleting a source clip removes only its row here; the derived clip stays, as its own file. Deleting the derived clip
-- removes its rows. "gain" is for MIX (0 to 200 percent); a merge leaves it at 1.00.
-- A temporary stem as a source (source_output_id) comes with the separation stage, in its own migration.
CREATE TABLE clip_sources (
  derived_clip_id UUID         NOT NULL REFERENCES clips(id) ON DELETE CASCADE,
  position        SMALLINT     NOT NULL CHECK (position >= 0),
  source_clip_id  UUID         NOT NULL REFERENCES clips(id) ON DELETE CASCADE,
  gain            NUMERIC(3,2) NOT NULL DEFAULT 1.00 CHECK (gain >= 0 AND gain <= 2.00),
  PRIMARY KEY (derived_clip_id, position),
  CHECK (derived_clip_id <> source_clip_id)
);
-- Foreign key index, and the answer to "is this clip an input of something?".
CREATE INDEX ix_clip_sources_source ON clip_sources (source_clip_id);
