-- A clip: an uploaded audio file and, once a job has run, its result. Files live in object storage; this row keeps
-- only the metadata and the storage keys.
CREATE TABLE clips (
  id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),   -- appears in URLs: not guessable
  owner_id            BIGINT      NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  state               VARCHAR(16) NOT NULL DEFAULT 'PENDING_UPLOAD'
                      CHECK (state IN ('PENDING_UPLOAD','UPLOADED','QUEUED','PROCESSING',
                                       'DONE','FAILED','EXPIRED','DELETED')),
  title               VARCHAR(200) NOT NULL,
  original_filename   VARCHAR(255) NOT NULL,         -- display only, never used as a path
  source_key          VARCHAR(200),                  -- storage key of the original; NULL after it is deleted
  source_size_bytes   BIGINT CHECK (source_size_bytes >= 0),
  source_duration_ms  INT    CHECK (source_duration_ms > 0),
  output_key          VARCHAR(200),
  output_size_bytes   BIGINT CHECK (output_size_bytes >= 0),
  output_duration_ms  INT    CHECK (output_duration_ms > 0),
  ops                 JSONB,                         -- ordered list of typed operations (mapped in a later task)
  ops_version         INT NOT NULL DEFAULT 1,        -- shape of ops can evolve
  quota_bytes         BIGINT NOT NULL DEFAULT 0 CHECK (quota_bytes >= 0),  -- what this clip counts against the user
  error_code          VARCHAR(40),
  version             INT NOT NULL DEFAULT 0,        -- JPA @Version (optimistic locking)
  created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
  done_at             TIMESTAMPTZ,
  expires_at          TIMESTAMPTZ,                   -- set when state becomes DONE
  reminder_7d_sent_at TIMESTAMPTZ,
  reminder_2d_sent_at TIMESTAMPTZ,
  -- Invariant: a finished clip must have its output and an expiry date, whatever code wrote the row.
  CONSTRAINT ck_done_has_output CHECK (state <> 'DONE'
      OR (output_key IS NOT NULL AND expires_at IS NOT NULL AND done_at IS NOT NULL))
);
-- List a user's clips newest first, and count/sum for the quota. The leading owner_id also covers the foreign key.
CREATE INDEX ix_clips_owner_created ON clips (owner_id, created_at DESC);
-- Retention scans touch only DONE rows, so this partial index stays tiny.
CREATE INDEX ix_clips_expiry ON clips (expires_at) WHERE state = 'DONE';
-- Orphan sweep: uploads that never turned into an edit.
CREATE INDEX ix_clips_orphans ON clips (created_at) WHERE state IN ('PENDING_UPLOAD','UPLOADED');
