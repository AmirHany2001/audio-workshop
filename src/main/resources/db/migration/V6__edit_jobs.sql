-- The job queue. One row is one piece of background work. The database IS the queue: a worker claims a row with
-- SELECT ... FOR UPDATE SKIP LOCKED, so two workers never take the same job and the job and its clip change together.
-- The table is created as designed for all stages; Stage 1 uses only type EDIT and runner APP.
CREATE TABLE edit_jobs (
  id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  owner_id      BIGINT      NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  clip_id       UUID        REFERENCES clips(id) ON DELETE CASCADE,        -- EDIT: the clip being produced
  input_clip_id UUID        REFERENCES clips(id) ON DELETE CASCADE,        -- SEPARATE or PREVIEW: the clip to process
  type          VARCHAR(10) NOT NULL DEFAULT 'EDIT' CHECK (type IN ('EDIT','SEPARATE','PREVIEW')),
  runner        VARCHAR(6)  NOT NULL DEFAULT 'APP' CHECK (runner IN ('APP','WORKER')),  -- who may claim it
  params        JSONB,                                    -- SEPARATE: mode and model id; PREVIEW: ops and strength
  state         VARCHAR(12) NOT NULL DEFAULT 'QUEUED'
                CHECK (state IN ('QUEUED','PROCESSING','DONE','FAILED','CANCELLED')),
  attempts      INT         NOT NULL DEFAULT 0 CHECK (attempts >= 0),
  max_attempts  INT         NOT NULL DEFAULT 3 CHECK (max_attempts > 0),
  run_after     TIMESTAMPTZ NOT NULL DEFAULT now(),       -- not before this time (retry back-off)
  locked_at     TIMESTAMPTZ,
  locked_by     VARCHAR(60),                              -- which instance and boot took it
  started_at    TIMESTAMPTZ,
  finished_at   TIMESTAMPTZ,
  error         VARCHAR(500),
  created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);
-- Each job type must point at the right clip column.
ALTER TABLE edit_jobs ADD CONSTRAINT ck_edit_jobs_shape CHECK (
  (type = 'EDIT'     AND clip_id IS NOT NULL AND input_clip_id IS NULL) OR
  (type IN ('SEPARATE','PREVIEW') AND input_clip_id IS NOT NULL AND clip_id IS NULL));
-- Separation always runs on the worker, never inside the app.
ALTER TABLE edit_jobs ADD CONSTRAINT ck_edit_jobs_separate_runner CHECK (type <> 'SEPARATE' OR runner = 'WORKER');
ALTER TABLE edit_jobs ADD CONSTRAINT ck_edit_jobs_separate_params CHECK (
  type <> 'SEPARATE' OR (params IS NOT NULL AND params->>'mode' IN ('VOCALS_MUSIC','FULL_SPLIT')));
CREATE INDEX ix_edit_jobs_clip       ON edit_jobs (clip_id);        -- foreign key
CREATE INDEX ix_edit_jobs_input_clip ON edit_jobs (input_clip_id);  -- foreign key
CREATE INDEX ix_edit_jobs_owner      ON edit_jobs (owner_id);       -- foreign key
-- The claim query looks only at waiting jobs.
CREATE INDEX ix_edit_jobs_queue ON edit_jobs (runner, type, run_after) WHERE state = 'QUEUED';
-- Finds jobs stuck in PROCESSING.
CREATE INDEX ix_edit_jobs_stuck ON edit_jobs (locked_at) WHERE state = 'PROCESSING';
-- At most one active job per clip: the database itself refuses a double submit.
CREATE UNIQUE INDEX uq_edit_jobs_one_active ON edit_jobs (clip_id) WHERE state IN ('QUEUED','PROCESSING');
CREATE UNIQUE INDEX uq_edit_jobs_one_active_sep ON edit_jobs (input_clip_id)
  WHERE type = 'SEPARATE' AND state IN ('QUEUED','PROCESSING');
-- At most one preview in flight per user; a preview does not take the clip's job slot.
CREATE UNIQUE INDEX uq_edit_jobs_one_preview ON edit_jobs (owner_id)
  WHERE type = 'PREVIEW' AND state IN ('QUEUED','PROCESSING');
