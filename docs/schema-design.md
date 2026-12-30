# Audio Workshop: PostgreSQL schema design

Status: DRAFT for learning review. Updated 2026-11-28 for features F1 to F9 (MP3 only, reusable clips, separation results, mix, Google sign-in, audio cleanup, Arabic and English, per-account limits, instrument separation). Database: PostgreSQL (Neon). Sources: concepts_brief.md, docs/system-design.md, ADR-002, ADR-003, ADR-005, ADR-008 to ADR-015.
This is a design. It becomes Flyway migrations (V1, V2, ...) only after the author says the part is understood. Hibernate runs with `ddl-auto=validate`, never `update`.

## 1. Main query patterns the schema is built for

1. Log in by email (case-insensitive). Look up a refresh or email token by its hash.
2. List one user's clips, newest first (at most 10 rows).
3. Fetch one clip by id AND owner (ownership check on every request).
4. Check quota (count and bytes) and reserve it without races.
5. Worker claims the next queued job, safely under concurrency.
6. Retention: find clips due for a 7-day reminder, a 2-day reminder, or purge. Find orphan uploads and stuck jobs.
7. Delete an account with all its data.
8. Create a derived clip from several saved clips: verify every input is owned by the user and DONE, sum their durations (20-minute limit), reserve quota.
9. Save or expire temporary separation results; find which clips and temporary results are inputs of active jobs so the purge and the cleanup skip them.
10. Sign in with Google: find the user by `google_sub`, else by verified email (linking rule, ADR-003).
11. A worker claims the next job for its runner; at most one preview in flight per user.

## 2. Entities and relationships

- users 1:N refresh_tokens, email_tokens, clips, user_consents
- invite_codes 1:N users (which code a user registered with)
- clips 1:N edit_jobs (only one active job per clip at a time)
- clips N:M clips through clip_sources (a derived clip is made from one or more source clips)
- edit_jobs 1:N job_outputs (temporary separation results; saving one links it to a new clip)
- users 1:N edit_jobs (ownership of jobs that have no output clip yet)
- a clip_sources row points to a saved clip OR to a temporary result in job_outputs (exactly one), so stems can be mixed before they are saved
- app_settings and job_runs stand alone

All stored audio is the standard MP3 (192 kbps, 44.1 kHz, stereo), so no format column is needed (ADR-010).

## 3. DDL

```sql
-- Timestamps are TIMESTAMPTZ and always stored in UTC.
-- Short fixed vocabularies use VARCHAR + CHECK (not PostgreSQL ENUM: easier to change in migrations).

CREATE TABLE invite_codes (
  id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  code_hash    CHAR(64)    NOT NULL UNIQUE,          -- SHA-256 of the code, never the code itself
  max_uses     INT         NOT NULL DEFAULT 1 CHECK (max_uses > 0),
  used_count   INT         NOT NULL DEFAULT 0 CHECK (used_count >= 0),
  expires_at   TIMESTAMPTZ,
  revoked_at   TIMESTAMPTZ,
  created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
  CHECK (used_count <= max_uses)
);

CREATE TABLE users (
  id                 BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  email              VARCHAR(254) NOT NULL,
  password_hash      VARCHAR(100),                   -- BCrypt; NULL for Google-only accounts
  google_sub         VARCHAR(255) UNIQUE,            -- Google's stable user id, never the email; NULL if Google is not used (ADR-003)
  role               VARCHAR(10)  NOT NULL DEFAULT 'USER'   CHECK (role IN ('USER','ADMIN')),
  status             VARCHAR(12)  NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','SUSPENDED')),
  email_verified_at  TIMESTAMPTZ,
  failed_login_count INT          NOT NULL DEFAULT 0 CHECK (failed_login_count >= 0),
  locked_until       TIMESTAMPTZ,
  invite_code_id     BIGINT REFERENCES invite_codes(id) ON DELETE SET NULL,
  preferred_language VARCHAR(2)   NOT NULL DEFAULT 'en' CHECK (preferred_language IN ('ar','en')),  -- ADR-013: UI and emails
  max_clips_override INT          CHECK (max_clips_override > 0),   -- F8: per-account limits; NULL = use app_settings
  max_bytes_override BIGINT       CHECK (max_bytes_override > 0),
  created_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
  -- Every account must have some way to sign in.
  CONSTRAINT ck_users_has_credential CHECK (password_hash IS NOT NULL OR google_sub IS NOT NULL)
);
CREATE UNIQUE INDEX uq_users_email_lower ON users (lower(email));  -- "A@x.com" = "a@x.com"
CREATE INDEX ix_users_invite_code ON users (invite_code_id);       -- FK index

CREATE TABLE user_consents (
  id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  user_id     BIGINT      NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  document    VARCHAR(20) NOT NULL CHECK (document IN ('TERMS','PRIVACY')),
  version     VARCHAR(20) NOT NULL,
  accepted_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (user_id, document, version)                -- also serves as the FK index on user_id
);

CREATE TABLE refresh_tokens (
  id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  user_id     BIGINT      NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  token_hash  CHAR(64)    NOT NULL UNIQUE,           -- SHA-256 of the random token
  family_id   UUID        NOT NULL,                  -- all rotations of one login share it (reuse detection)
  expires_at  TIMESTAMPTZ NOT NULL,
  revoked_at  TIMESTAMPTZ,
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ix_refresh_tokens_user   ON refresh_tokens (user_id);
CREATE INDEX ix_refresh_tokens_family ON refresh_tokens (family_id);
CREATE INDEX ix_refresh_tokens_expiry ON refresh_tokens (expires_at);   -- cleanup job

CREATE TABLE email_tokens (
  id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  user_id     BIGINT      NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  purpose     VARCHAR(20) NOT NULL CHECK (purpose IN ('VERIFY_EMAIL','RESET_PASSWORD')),
  token_hash  CHAR(64)    NOT NULL UNIQUE,
  expires_at  TIMESTAMPTZ NOT NULL,
  used_at     TIMESTAMPTZ,
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ix_email_tokens_user ON email_tokens (user_id);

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
  output_duration_ms  INT    CHECK (output_duration_ms > 0),   -- needed for the 20-minute merge limit
  ops                 JSONB,                         -- ordered list of typed operations
  ops_version         INT NOT NULL DEFAULT 1,        -- shape of ops can evolve
  quota_bytes         BIGINT NOT NULL DEFAULT 0 CHECK (quota_bytes >= 0),  -- what this clip counts against the user
  error_code          VARCHAR(40),
  version             INT NOT NULL DEFAULT 0,        -- JPA @Version (optimistic locking)
  created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
  done_at             TIMESTAMPTZ,
  expires_at          TIMESTAMPTZ,                   -- set when state becomes DONE (done_at + 30 days)
  reminder_7d_sent_at TIMESTAMPTZ,
  reminder_2d_sent_at TIMESTAMPTZ,
  -- Invariant: a finished clip must have its output and an expiry date.
  CONSTRAINT ck_done_has_output CHECK (state <> 'DONE'
      OR (output_key IS NOT NULL AND expires_at IS NOT NULL AND done_at IS NOT NULL))
);
-- Query 2 and 3: list a user's clips newest first. Leading column owner_id also covers the FK.
CREATE INDEX ix_clips_owner_created ON clips (owner_id, created_at DESC);
-- Query 6: retention scans touch only DONE rows, so partial indexes stay tiny.
CREATE INDEX ix_clips_expiry ON clips (expires_at) WHERE state = 'DONE';
-- Orphan sweep: uploads never turned into an edit.
CREATE INDEX ix_clips_orphans ON clips (created_at) WHERE state IN ('PENDING_UPLOAD','UPLOADED');

CREATE TABLE edit_jobs (
  id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  owner_id      BIGINT      NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  clip_id       UUID        REFERENCES clips(id) ON DELETE CASCADE,        -- EDIT: the clip being produced
  input_clip_id UUID        REFERENCES clips(id) ON DELETE CASCADE,        -- SEPARATE or PREVIEW: the clip to process
  type          VARCHAR(10) NOT NULL DEFAULT 'EDIT' CHECK (type IN ('EDIT','SEPARATE','PREVIEW')),
  runner        VARCHAR(6)  NOT NULL DEFAULT 'APP' CHECK (runner IN ('APP','WORKER')),  -- who may claim it
  params        JSONB,                               -- SEPARATE: mode and pinned model id; PREVIEW: ops and strength
  state         VARCHAR(12) NOT NULL DEFAULT 'QUEUED'
                CHECK (state IN ('QUEUED','PROCESSING','DONE','FAILED','CANCELLED')),
  attempts      INT         NOT NULL DEFAULT 0 CHECK (attempts >= 0),
  max_attempts  INT         NOT NULL DEFAULT 3 CHECK (max_attempts > 0),
  run_after     TIMESTAMPTZ NOT NULL DEFAULT now(),  -- retry back-off
  locked_at     TIMESTAMPTZ,
  locked_by     VARCHAR(60),                         -- worker identity
  started_at    TIMESTAMPTZ,
  finished_at   TIMESTAMPTZ,
  error         VARCHAR(500),
  created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);
-- Each job type must point at the right clip column.
-- Separation always runs on the worker. An EDIT job runs on the worker only when it has an AI cleanup stage.
ALTER TABLE edit_jobs ADD CONSTRAINT ck_edit_jobs_shape CHECK (
  (type = 'EDIT'     AND clip_id IS NOT NULL AND input_clip_id IS NULL) OR
  (type IN ('SEPARATE','PREVIEW') AND input_clip_id IS NOT NULL AND clip_id IS NULL));
ALTER TABLE edit_jobs ADD CONSTRAINT ck_edit_jobs_separate_runner CHECK (type <> 'SEPARATE' OR runner = 'WORKER');
ALTER TABLE edit_jobs ADD CONSTRAINT ck_edit_jobs_separate_params CHECK (
  type <> 'SEPARATE' OR (params IS NOT NULL AND params->>'mode' IN ('VOCALS_MUSIC','FULL_SPLIT')));
CREATE INDEX ix_edit_jobs_clip       ON edit_jobs (clip_id);        -- FK index
CREATE INDEX ix_edit_jobs_input_clip ON edit_jobs (input_clip_id);  -- FK index
CREATE INDEX ix_edit_jobs_owner      ON edit_jobs (owner_id);       -- FK index
-- Claim query scans only waiting jobs.
CREATE INDEX ix_edit_jobs_queue ON edit_jobs (runner, type, run_after) WHERE state = 'QUEUED';
-- Find jobs stuck in PROCESSING past the timeout.
CREATE INDEX ix_edit_jobs_stuck ON edit_jobs (locked_at) WHERE state = 'PROCESSING';
-- At most one active job per clip: the DB refuses a double submit.
CREATE UNIQUE INDEX uq_edit_jobs_one_active ON edit_jobs (clip_id) WHERE state IN ('QUEUED','PROCESSING');
CREATE UNIQUE INDEX uq_edit_jobs_one_active_sep ON edit_jobs (input_clip_id)
  WHERE type = 'SEPARATE' AND state IN ('QUEUED','PROCESSING');
-- At most one preview in flight per user; a preview does not take the clip's job slot.
CREATE UNIQUE INDEX uq_edit_jobs_one_preview ON edit_jobs (owner_id)
  WHERE type = 'PREVIEW' AND state IN ('QUEUED','PROCESSING');

-- Which clips a derived clip was made from (merge, mix). Provenance only: ADR-011. Built in V11 (merge, 2026-12-21)
-- without source_output_id, which comes with the separation stage.
CREATE TABLE clip_sources (
  derived_clip_id UUID         NOT NULL REFERENCES clips(id) ON DELETE CASCADE,
  position        SMALLINT     NOT NULL CHECK (position >= 0),     -- order for MERGE
  source_clip_id  UUID         REFERENCES clips(id) ON DELETE CASCADE,   -- a saved clip; or NULL when source_output_id is set (added below)
  gain            NUMERIC(3,2) NOT NULL DEFAULT 1.00 CHECK (gain >= 0 AND gain <= 2.00), -- MIX: 0 to 200 percent
  PRIMARY KEY (derived_clip_id, position),
  CHECK (derived_clip_id <> source_clip_id)
);
CREATE INDEX ix_clip_sources_source ON clip_sources (source_clip_id);  -- FK index; also "is this clip an input?"

-- Temporary results: separation stems and cleanup previews. Not clips until saved: ADR-012.
CREATE TABLE job_outputs (
  id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  job_id         BIGINT      NOT NULL REFERENCES edit_jobs(id) ON DELETE CASCADE,
  kind           VARCHAR(12) NOT NULL CHECK (kind IN ('VOCALS','INSTRUMENTAL','DRUMS','BASS','GUITAR','PIANO','OTHER','PREVIEW')),
                 -- mode A (vocals + music): VOCALS, INSTRUMENTAL. mode B (full split): VOCALS, DRUMS, BASS, GUITAR, PIANO, OTHER. PREVIEW: cleanup preview.
  storage_key    VARCHAR(200) NOT NULL,
  size_bytes     BIGINT      NOT NULL CHECK (size_bytes >= 0),
  duration_ms    INT         NOT NULL CHECK (duration_ms > 0),
  expires_at     TIMESTAMPTZ NOT NULL,                  -- created_at + unsaved_result_ttl_hours
  saved_clip_id  UUID        REFERENCES clips(id) ON DELETE SET NULL,   -- set when the user saves it
  created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (job_id, kind)                                 -- also the FK index on job_id
);
CREATE INDEX ix_job_outputs_saved  ON job_outputs (saved_clip_id);
-- Cleanup scans only results nobody saved.
CREATE INDEX ix_job_outputs_unsaved_expiry ON job_outputs (expires_at) WHERE saved_clip_id IS NULL;

-- MIX can take a temporary result as an input (ADR-011): exactly one of the two sources is set.
ALTER TABLE clip_sources ADD COLUMN source_output_id BIGINT REFERENCES job_outputs(id) ON DELETE CASCADE;
ALTER TABLE clip_sources ADD CONSTRAINT ck_clip_sources_one_source CHECK ((source_clip_id IS NOT NULL) <> (source_output_id IS NOT NULL));
CREATE INDEX ix_clip_sources_output ON clip_sources (source_output_id);   -- FK index; also "is this result an input?"

CREATE TABLE app_settings (
  key         VARCHAR(60) PRIMARY KEY,
  value       VARCHAR(200) NOT NULL,
  description VARCHAR(300),
  updated_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
-- Seed (ADR-009, ADR-008, ADR-010 to ADR-012): max_clips_per_user=10, max_bytes_per_user=104857600,
-- max_upload_bytes=157286400 (150 MB), max_upload_seconds=600,
-- max_output_bytes=31457280 (30 MB: a 20-minute standard MP3 is about 28.8 MB),
-- retention_days=30, reminder_first_days=7, reminder_second_days=2, registration_mode=INVITE_ONLY,
-- max_merge_clips=10, max_merge_total_seconds=1200, unsaved_result_ttl_hours=24,
-- max_separate_seconds=300 (VERIFY on the worker host), separate_job_timeout_seconds (set from a measured run),
-- mix_gain_max_percent=200, max_unsaved_results=10 (per account, F9), preview_ttl_minutes=60 (F6),
-- max_cleanup_seconds=600 (F6), feature flags per AI operation (separation, cleanup) so each can be turned off without a release.

CREATE TABLE job_runs (                              -- last run of each scheduled job
  job_name     VARCHAR(40) PRIMARY KEY,
  last_run_at  TIMESTAMPTZ NOT NULL,
  last_status  VARCHAR(10) NOT NULL CHECK (last_status IN ('OK','FAILED')),
  detail       VARCHAR(500)
);
```

## 4. Key transactions

Quota reservation (query 4). Two uploads at the same moment must not both pass a 10-clip limit:
1. `BEGIN`
2. `SELECT id FROM users WHERE id = :owner FOR UPDATE` (serializes this user's reservations; other users are not blocked)
3. Count clips and sum `quota_bytes` for this owner where `state NOT IN ('FAILED','EXPIRED','DELETED')`. Reject if over the account's limits: `users.max_clips_override` and `users.max_bytes_override` when set, else the defaults in `app_settings`.
4. Insert the clip with `state='PENDING_UPLOAD'` and `quota_bytes` = the output cap.
5. `COMMIT`. When the job finishes, `quota_bytes` is set to the real `output_size_bytes`; on failure or deletion it counts as 0.

Job claim (query 5). One short transaction, never held open while FFmpeg runs:
1. `BEGIN`
2. Select the next row: `state='QUEUED' AND run_after <= now()` for the right `type`, `ORDER BY run_after, id`, `LIMIT 1`, `FOR UPDATE SKIP LOCKED` (rows locked by another worker are skipped, not waited for).
3. Update it to `PROCESSING` with `locked_at = now()`, `locked_by`, `attempts = attempts + 1`.
4. `COMMIT`, then run FFmpeg outside any transaction.
5. On finish: one transaction sets the job `DONE`, the clip `DONE` with output fields and `expires_at`.
6. A recovery job re-queues rows stuck in `PROCESSING` longer than the timeout (until `attempts = max_attempts`, then `FAILED`).

Retention (ADR-008), all catch-up safe:
- Reminder 1: `state='DONE' AND reminder_7d_sent_at IS NULL AND expires_at <= now() + interval '7 days'`. Set the column only after the mail send succeeds.
- Reminder 2: the same with 2 days and `reminder_2d_sent_at`.
- Purge: `state='DONE' AND expires_at <= now() AND reminder_2d_sent_at IS NOT NULL`, and the clip is not an input of a QUEUED or PROCESSING job (look it up through `clip_sources` joined to `edit_jobs`, and through `edit_jobs.input_clip_id`). Delete the storage object first, tolerate not-found, then mark `DELETED` (tombstone), clear the keys and set `quota_bytes = 0`. Using a clip as an input never changes its `expires_at`.
- As built (Stage 3, 2026-12-22): a late second reminder moves `expires_at` two days ahead; a removed clip is deleted like a user delete (no tombstone); one mail per person lists all due clips.

Derived clip (ADR-011), one transaction:
1. Lock the user row (`FOR UPDATE`), check count and bytes quota.
2. Load all input clips with `WHERE id IN (...) AND owner_id = :owner AND state = 'DONE'`. If fewer rows come back than ids requested, fail with 404 (a missing, foreign or expired id looks the same). Check count (at most `max_merge_clips`) and the sum of `output_duration_ms` (at most `max_merge_total_seconds`). A MIX input may also be a temporary result: load it by id, require that its job belongs to the requester and `expires_at > now()`, and store it in `clip_sources.source_output_id`.
3. Insert the new clip (`state='QUEUED'`, `quota_bytes` = `max_output_bytes`), the `clip_sources` rows (position and gain), and the `edit_jobs` row.
4. Commit. The worker later sets the real `output_size_bytes` and `quota_bytes`.

Save selected temporary results (ADR-012), one transaction, all or nothing:
1. Lock the user row, then lock the chosen `job_outputs` rows in id order (`FOR UPDATE`) and check for each one that its job belongs to this owner, `expires_at > now()` and `saved_clip_id IS NULL`. This prevents saving racing with the cleanup job.
2. Check quota for all of them together (slots and bytes, with the account's overrides when set). If there are too few free slots, return the free count and the number chosen (for example 2 free, 3 chosen) and save nothing. A refusal changes nothing: unsaved results keep their full 24 hours.
3. Insert one clip per output (`state='DONE'`, `output_key` = the output's `storage_key`, sizes copied, `expires_at` = now plus 30 days, a readable title such as "Song - drums") and a `clip_sources` row pointing at the input clip. No file copy.
4. Set each `job_outputs.saved_clip_id`. The cleanup job skips them from now on.

Submit a SEPARATE job: check the account has fewer than `max_unsaved_results` unsaved results and at least one free quota slot (warn when fewer than the number of stems the mode can produce), check `max_separate_seconds`, then insert the job with `runner = 'WORKER'` and `params` (mode, pinned model id).

Cleanup of unsaved results: select `saved_clip_id IS NULL AND expires_at <= now()` that are not inputs of a QUEUED or PROCESSING job (through `clip_sources.source_output_id`), delete the storage object first, tolerate not-found, then delete the row. `PREVIEW` results use the short preview TTL.

Account deletion: the app deletes storage objects first, then deletes the user. `ON DELETE CASCADE` removes tokens, consents, clips and jobs as a safety net.

## 5. Why (decisions)

- UUID for clips, BIGINT identity for the rest: clip ids appear in URLs, so they should not be guessable or countable. Internal tables stay small and fast with integers.
- Hash every token (refresh, email, invite) and keep only the hash: a database leak must not leak working tokens.
- `lower(email)` unique index: stops two accounts that differ only by letter case.
- VARCHAR + CHECK instead of PostgreSQL ENUM: adding a state is a simple migration. Map in Java with `@Enumerated(EnumType.STRING)`, never ordinal.
- CHECK `ck_done_has_output`: the database itself refuses a DONE clip with no output, even if the app has a bug.
- Partial indexes: retention and queue queries only look at a small subset, so those indexes stay tiny and fast.
- Partial unique index on `edit_jobs`: one active job per clip is enforced by the database, not only by code.
- Limits live in `app_settings`: change a number without a release. Trade-off: values are text, so the app parses and validates them.
- `ops` as JSONB with `ops_version`: operations are an ordered list with different parameters each, and the list is read and written as a whole. Not queried by field. A fully normalized operations table would add joins for no benefit.
- `clip_sources` is a join table (N:M) and not an array in `clips.ops`: the database enforces that both ids exist and gives an index to answer "is this clip used as an input?" for the purge. The gain per input lives there because it belongs to the relationship (clip A at 150 percent inside mix X), not to the clip itself.
- `job_outputs` is separate from `clips` because a separation result is not yet a clip: it has no 30-day expiry, no quota and does not appear in the list until saved. Saving reuses the same storage object, so there is no copy and no second upload.
- `edit_jobs` has two nullable clip columns and one CHECK that makes exactly one of them required per job type, so the database refuses a malformed job. The `owner_id` column exists because a SEPARATE job has no output clip to find its owner through.
- `ON DELETE CASCADE` from `edit_jobs` to `job_outputs`: removing a job removes its temporary results rows, but the app must delete the storage objects first (same rule as clips).
- DECIDED (author, 2026-11-21): after a purge the clip row stays as a tombstone with `state='DELETED'`. On purge the app clears `source_key` and `output_key`, sets `quota_bytes = 0`, and keeps the metadata (title, dates, state) so the user's list and history stay consistent. The tombstone never counts toward quota. Account deletion still removes every row through `ON DELETE CASCADE`, tombstones included.

- `users.google_sub` is separate from `email`: the email can change at Google, the `sub` cannot. It is UNIQUE, and `ck_users_has_credential` guarantees every account can sign in somehow. Linking by verified email follows ADR-003.
- `users.preferred_language` drives UI language and email language (ADR-013). The check allows only `ar` and `en`; a third language is a one-line migration.
- `users.max_clips_override` and `max_bytes_override` (F8): NULL means "use the default from `app_settings`", so the shared friends account can get larger limits without a release.
- `edit_jobs.runner` separates who may claim a job. The app claims `APP` jobs; the worker claims `WORKER` jobs. One column avoids copying the claim query per job type. `params` holds mode and pinned model id so results stay traceable after a model change.
- `PREVIEW` jobs do not take the clip's one-active-job slot, and one preview per user is enforced by a partial unique index.
- `clip_sources` points to a clip or to a temporary result through two nullable columns and an exactly-one-of CHECK, so a mix of unsaved stems is possible without spending quota slots. The foreign key cascade removes only the provenance row when a temporary result expires.

## 6. Normalization in this schema (with the anomaly each rule prevents)

- 1NF: no repeated column groups. Operations are one JSONB list (a single value), tokens are rows, not `token1, token2` columns.
- 2NF and 3NF: user data lives only in `users`; clips store `owner_id`, not the owner's email. If the email were copied into each clip, changing it would need to update many rows (update anomaly) and a deleted account could leave stray copies (delete anomaly).
- Deliberate denormalization: `quota_bytes` on `clips` could be computed from sizes, but it encodes a rule (what counts now). Reason: the reservation needs a value before the output exists.

## 7. Alternatives

| Choice | Alternative | When the alternative fits | Trade-off |
|---|---|---|---|
| Postgres table as queue | JobRunr or db-scheduler library | You want retries and a dashboard for free | Less hand-written locking to learn |
| Lock the user row for quota | Serializable transactions, or a counter column | Many concurrent writers per user | More retries or a second source of truth |
| ops as JSONB | `clip_operations` table | You must query by operation type | More tables and joins |
| Tombstone rows | Hard delete | You need an audit trail of deletions | Stores metadata of deleted clips |
| Settings as key-value | Single-row table with typed columns | Fixed small set of settings | Less flexible, safer types |

## 8. Spring / JPA bridge (explained when we implement)

- `@Entity` per table; `@ManyToOne(fetch = LAZY)` for `clip.owner`; avoid `EAGER` and `CascadeType.ALL` (deleting a user through JPA would silently load and remove everything).
- `@Version` on `clips.version`: two requests changing the same clip cannot overwrite each other silently.
- Read paths (clip list) use projections or DTOs, not full entities.
- Ownership queries: `findByIdAndOwnerId(id, ownerId)` only.
- Migrations are Flyway files; an applied migration is never edited (expand, then migrate, then contract).

## 9. Learn more

Isolation levels and the anomalies each allows; `SELECT ... FOR UPDATE SKIP LOCKED`; partial and composite index column order; reading `EXPLAIN`; optimistic vs pessimistic locking; Flyway expand/contract migrations.

## Separations (V14)

`separations` (owner, clip, mode, state, worker job id, error code, times) and `separation_outputs` (stem, storage key,
size, length, `saved_at`). A partial unique index allows one queued or running separation per person. `clip_id` is set
to NULL when the clip goes, so the cleanup can still find the files. Rows older than 24 hours are removed with their
unsaved files.

## One account's own limits (V15)
`users.max_clips_override`, `max_bytes_override` (from V1) and `daily_splits_override` (V15): NULL follows the default, a number replaces it; `daily_splits_override = 0` switches separation off for that account. Set from the admin page (`POST /api/v1/admin/users/{id}/limits`), audited as `LIMITS`.

## Voiceovers (V16)
`voiceovers` (owner, voice, text, character count, state, attempt, error code, clip). The text is set to NULL when the job
ends. A partial unique index allows one queued or running job per person. `attempt` rises each time a job is picked up,
and only the current attempt may finish it, so an old instance during a deploy cannot save a second clip.
`users.daily_chars_override`: NULL follows `app.voiceover.daily-chars`, 0 switches voiceover off for that account.
`voiceover_previews` (owner, time) only counts voice samples in 24 hours; no text is kept.

## Melodies (V17)
`melodies` (owner, lyrics, the five choices, state, attempt, error code, clip), handled like `voiceovers`. The choices hold
what was asked while waiting and what was used once done. The lyrics are set to NULL when the job ends.
`users.daily_melodies_override`: NULL follows `app.melody.daily-limit`, 0 switches composing off for that account.

V18 adds `melodies.words`: the words with their times as JSON text, for karaoke. The trigger `melodies_forget_words` empties it when `clip_id` becomes NULL, which the foreign key does when the clip row is deleted; the API also leaves it out unless the clip is DONE.

V19 removes the melody feature: it drops `melodies`, its trigger function and `users.daily_melodies_override`. V17 and V18 stay as files, because Flyway checks that every applied migration is still there.
