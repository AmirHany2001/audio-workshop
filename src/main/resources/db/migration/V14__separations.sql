-- Splitting a finished clip into stems on the separate worker (ADR-005, ADR-012). The results are temporary until the
-- owner saves them as clips.
CREATE TABLE separations (
  id            UUID PRIMARY KEY,
  owner_id      BIGINT      NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  clip_id       UUID        REFERENCES clips(id) ON DELETE SET NULL,  -- the files still need cleaning if the clip goes
  mode          VARCHAR(8)  NOT NULL CHECK (mode IN ('TWO','FOUR')),
  state         VARCHAR(8)  NOT NULL CHECK (state IN ('QUEUED','RUNNING','DONE','FAILED','EXPIRED')),
  worker_job_id VARCHAR(100),
  error_code    VARCHAR(40),
  created_at    TIMESTAMPTZ NOT NULL,
  started_at    TIMESTAMPTZ,
  finished_at   TIMESTAMPTZ,
  expires_at    TIMESTAMPTZ,
  CONSTRAINT ck_running_has_job CHECK (state <> 'RUNNING' OR (worker_job_id IS NOT NULL AND started_at IS NOT NULL)),
  CONSTRAINT ck_done_expires CHECK (state <> 'DONE' OR expires_at IS NOT NULL)
);
-- One separation at a time per person: the worker costs money. The database keeps the rule even under a double click.
CREATE UNIQUE INDEX ux_separations_one_active ON separations (owner_id) WHERE state IN ('QUEUED','RUNNING');
CREATE INDEX ix_separations_owner_created ON separations (owner_id, created_at DESC);
CREATE INDEX ix_separations_clip ON separations (clip_id);

CREATE TABLE separation_outputs (
  separation_id UUID        NOT NULL REFERENCES separations(id) ON DELETE CASCADE,
  stem          VARCHAR(10) NOT NULL CHECK (stem IN ('vocals','music','drums','bass','other')),
  storage_key   VARCHAR(200) NOT NULL,
  size_bytes    BIGINT      NOT NULL CHECK (size_bytes >= 0),
  duration_ms   INT         NOT NULL CHECK (duration_ms > 0),
  saved_at      TIMESTAMPTZ,            -- set: the file now belongs to a clip and the cleanup must leave it
  PRIMARY KEY (separation_id, stem)
);
