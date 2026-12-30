-- Lyrics set to a melody (no singing). The lyrics are kept only while the job needs them. The result is a clip.
-- The five choices are AUTO or a value while waiting, and what was really used once DONE.
CREATE TABLE melodies (
  id          UUID         PRIMARY KEY,
  owner_id    BIGINT       NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  lyrics      TEXT,
  chars       INT          NOT NULL CHECK (chars > 0),
  mood        VARCHAR(12)  NOT NULL,
  speed       VARCHAR(12)  NOT NULL,
  style       VARCHAR(12)  NOT NULL,
  instrument  VARCHAR(12)  NOT NULL,
  maqam       VARCHAR(12)  NOT NULL,
  state       VARCHAR(10)  NOT NULL CHECK (state IN ('QUEUED','RUNNING','DONE','FAILED')),
  attempt     INT          NOT NULL DEFAULT 0,
  error_code  VARCHAR(40),
  clip_id     UUID         REFERENCES clips(id) ON DELETE SET NULL,
  created_at  TIMESTAMPTZ  NOT NULL,
  finished_at TIMESTAMPTZ
);
CREATE INDEX ix_melodies_owner ON melodies (owner_id, created_at DESC);
CREATE INDEX ix_melodies_clip ON melodies (clip_id);
CREATE UNIQUE INDEX ux_melodies_active ON melodies (owner_id) WHERE state IN ('QUEUED','RUNNING');

-- Melodies per day for one account. NULL = app.melody.daily-limit; 0 = switched off.
ALTER TABLE users ADD COLUMN daily_melodies_override INT CHECK (daily_melodies_override >= 0);
