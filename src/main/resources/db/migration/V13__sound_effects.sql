-- The ready-made sounds (claps, doors, hits) a user can lay over a clip with MIX. The files are in storage under
-- object_key; the application fills this table from the library shipped inside the jar (SoundLibrarySync), so a
-- sound is never uploaded by a user. A sound is never deleted: active = false hides it, and the clips already made
-- with it are separate files that do not depend on it.
CREATE TABLE sound_effects (
  id          UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
  slug        VARCHAR(60)  NOT NULL UNIQUE,
  name_en     VARCHAR(100) NOT NULL,
  name_ar     VARCHAR(100) NOT NULL,
  category    VARCHAR(40)  NOT NULL,
  duration_ms INTEGER      NOT NULL CHECK (duration_ms > 0),
  size_bytes  BIGINT       NOT NULL CHECK (size_bytes > 0),
  object_key  VARCHAR(200) NOT NULL,
  licence     VARCHAR(40)  NOT NULL,
  credit      VARCHAR(200) NOT NULL,
  source_url  VARCHAR(300) NOT NULL,
  active      BOOLEAN      NOT NULL DEFAULT FALSE
);

-- A source of a derived clip is a saved clip OR a ready-made sound, never both and never none.
ALTER TABLE clip_sources ALTER COLUMN source_clip_id DROP NOT NULL;
ALTER TABLE clip_sources ADD COLUMN source_sound_id UUID REFERENCES sound_effects(id);
ALTER TABLE clip_sources ADD CONSTRAINT ck_clip_sources_one_source CHECK (num_nonnulls(source_clip_id, source_sound_id) = 1);
CREATE INDEX ix_clip_sources_sound ON clip_sources (source_sound_id);
