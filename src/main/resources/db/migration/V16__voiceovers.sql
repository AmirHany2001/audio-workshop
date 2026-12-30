-- Text to speech. The text is kept only while the job needs it (NULL afterwards). The result is an ordinary clip.
CREATE TABLE voiceovers (
  id          UUID         PRIMARY KEY,
  owner_id    BIGINT       NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  voice       VARCHAR(20)  NOT NULL,
  script      TEXT,
  chars       INT          NOT NULL CHECK (chars > 0),
  state       VARCHAR(10)  NOT NULL CHECK (state IN ('QUEUED','RUNNING','DONE','FAILED')),
  attempt     INT          NOT NULL DEFAULT 0,
  error_code  VARCHAR(40),
  clip_id     UUID         REFERENCES clips(id) ON DELETE SET NULL,
  created_at  TIMESTAMPTZ  NOT NULL,
  finished_at TIMESTAMPTZ
);
CREATE INDEX ix_voiceovers_owner ON voiceovers (owner_id, created_at DESC);
CREATE INDEX ix_voiceovers_clip ON voiceovers (clip_id);
CREATE UNIQUE INDEX ux_voiceovers_active ON voiceovers (owner_id) WHERE state IN ('QUEUED','RUNNING');

-- Characters of voiceover per day for one account. NULL = app.voiceover.daily-chars; 0 = switched off.
ALTER TABLE users ADD COLUMN daily_chars_override INT CHECK (daily_chars_override >= 0);

-- One row per voice sample a person heard, only to count them. No text is kept.
CREATE TABLE voiceover_previews (
  id         UUID        PRIMARY KEY,
  owner_id   BIGINT      NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  created_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX ix_voiceover_previews_owner ON voiceover_previews (owner_id, created_at);
