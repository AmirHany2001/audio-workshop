# Audio Workshop: System Design (Phase 1 + how later stages fit)

Status: DRAFT, updated 2026-11-28 with features F1 to F9 (docs/feature-requests.md) and ADR-010 to ADR-015. Licences: docs/licences.md. Words and tools: docs/glossary.md. Source: concepts_brief.md. Every item marked ADR needs a decision record before coding. Free-tier numbers are unverified (VERIFY).

## 1. Requirements

Functional (Phase 1):
- Register, verify email, log in, log out, reset password, and sign in with Google from the first auth stage (ADR-003). Registration needs an invite code, also for first-time Google users.
- Interface, errors, success messages and emails in Arabic and English (ADR-013).
- Upload mp3, mp4, wav or m4a, validate it, convert it to the standard MP3 (ADR-010), apply edits (Phase 1: trim), then download the result.
- Reuse saved clips: merge, mix, edit again (ADR-011). Temporary stems can be mixed before they are saved.
- Audio cleanup: reduce background noise, and reduce wind and hum, each with three strength levels and a full-length preview (ADR-014). Echo removal was dropped.
- Instrument separation, one button with two modes: vocals plus music, or a full split into vocals, drums, bass, guitar, piano and other; temporary results, save selected (ADR-012, later stage, worker needed).
- Limits can be set per account by the admin (ADR-009).
- List and delete own clips. Clips are private and expire after 30 days (Stage 3).

Non-functional:
- Users: about 2 shared accounts now (the author and a friends group), built to production-like standards and able to grow. Load is tiny; the cost is per-job CPU/RAM, not request rate.
- Cost: free tiers only. Free hosts sleep, have about 512 MB RAM and ephemeral disk (VERIFY).
- Safety: owner-only access, no public links, no catalog, no link fetching.
- Learning: each part is explained before it is coded, so the design stays small and boring.

Constraints: one developer, 2 h/day, Java 21, Spring Boot, PostgreSQL (Neon), React (Vercel), object storage (R2 preferred).

## 2. High-level design

```
 Browser (React PWA on Vercel)
    |  HTTPS, JSON + multipart upload
    v
 Spring Boot API (one deployable, Docker, FFmpeg installed)
 +--------------------------------------------------------------+
 |  web      controllers + DTOs, error envelope                 |
 |  identity register/login/refresh/verify/reset                |
 |  clip     upload, list, download, delete, quota, ownership   |
 |  editing  EditJob, operation model, ffmpeg engine            |
 |  jobs     DB-backed queue + bounded executor                 |
 |  retention (Stage 3) purge + reminders, catch-up queries     |
 |  platform StorageService, MailSender, Clock, ProcessExecutor |
 +--------------------------------------------------------------+
    |                 |                     |
    v                 v                     v
 PostgreSQL (Neon)   Object storage (R2)   SMTP/API (Brevo/Resend)
 metadata, jobs,     original (temp),      verification, reset,
 users, tokens       edited output         retention reminders

 Later (separate deployable, host not decided, ADR-005):
 Worker (Demucs separation, AI cleanup) --pulls jobs with runner=WORKER via an
 authenticated API --gets presigned GET and PUT URLs for that job only (no
 database or storage admin credentials) --heartbeat, kills process tree on timeout
```

Key choices (each becomes an ADR):
1. One Spring Boot app, package-by-feature, no microservices.
2. All edits are asynchronous `EditJob`s (ADR-002, accepted). One pipeline serves Stage 1 and Demucs later.
3. Queue is a Postgres `jobs` table claimed with `SELECT ... FOR UPDATE SKIP LOCKED`, plus a bounded executor. No Redis or Kafka.
4. Audio lives in object storage, never in PostgreSQL. Local disk only as a dev/test adapter behind `StorageService`.
5. Upload goes straight to the backend as multipart (simple to learn, 50 MB cap). Presigned upload is a later optimization.
6. Demucs is a separate pull-based worker, not part of the Spring process.
7. One stored format: standard MP3 (192 kbps, 44.1 kHz, stereo). Every upload is converted first (ADR-010).
8. Saved clips are reusable inputs. Every merge, mix or further edit creates a new independent clip; inputs are kept only as provenance (ADR-011).
9. Separation results are temporary (24 hours) until the user saves them (ADR-012).
10. Google sign-in with the Authorization Code flow on the backend, our own JWT afterwards, link by verified email only, invite code for first-time users (ADR-003).
11. Arabic and English everywhere: translation files, error codes with translated messages, per-user language (ADR-013).
12. Cleanup is two operations with three strength levels; filters in the app, AI on the worker after a spike (ADR-014).
13. Private non-commercial scope; licences documented; hard stop before any public or paid step (ADR-015).

## 3. Data flow

Upload and edit:
1. Client `POST /api/clips/uploads` (multipart, bearer token).
2. API checks auth, quota (reserves a clip row in the same transaction), extension (mp3, mp4, wav, m4a), size; stores to a temp object; runs `ffprobe` (real audio stream, duration limit). Clip state `UPLOADED`.
3. Client `POST /api/clips/{id}/edits` with an ordered list of typed operations (Phase 1: one `TRIM` with start/end). API validates parameters and inserts an `EditJob` as `QUEUED`.
4. A worker thread claims the job (`SKIP LOCKED`), marks `PROCESSING`, runs FFmpeg via `ProcessBuilder` with an argument list (the source is converted to the standard MP3 and all operations run in one pass), writes the output to storage, verifies it with `ffprobe`, commits `DONE`, then deletes the original (retry row if delete fails).
5. Client polls `GET /api/clips/{id}`; on `DONE` calls `GET /api/clips/{id}/download` (authenticated stream, `Content-Disposition: attachment`).

Clip states: `PENDING_UPLOAD, UPLOADED, QUEUED, PROCESSING, DONE, FAILED, EXPIRED, DELETED`. A failed job keeps the original so the user can retry. An orphan sweep removes uploads never edited after 24 h. After a purge the row stays as a `DELETED` tombstone with its file keys cleared.

Derived clips (merge, mix, edit again), ADR-011:
1. Client `POST /api/clips/derive` with an ordered input list (clip ids, optional gain per input) and operations.
2. API checks that every input belongs to the requester and is `DONE`, checks the 10 clips and 20 minutes limits and the quota, then in one transaction creates the new clip row (state `QUEUED`), the `clip_sources` rows and the `EditJob`.
3. The job reads the input files, runs one FFmpeg pass (`MERGE` concatenates, `MIX` overlays with per-input gain and a limiter), writes the new standard MP3, commits `DONE`. Inputs are never changed. The purge job skips inputs of queued or running jobs.

Instrument separation (later stage), ADR-012 and ADR-005:
1. Client `POST /api/clips/{id}/separate` with a mode: `VOCALS_MUSIC` (Mode A) or `FULL_SPLIT` (Mode B). API checks ownership, `DONE`, the song length cap (`max_separate_seconds`, VERIFY), fewer than 10 unsaved results on the account and at least one free quota slot (a warning when fewer than the mode's number of stems). It inserts a `SEPARATE` job with `runner = WORKER` and `params` (mode, pinned model id).
2. The worker pulls the job, decodes, runs the model, writes standard MP3 stems (two for Mode A; vocals, drums, bass, guitar, piano and other for Mode B) and reports them. Mode A may be the sum of the non-vocal stems on decoded audio. The API creates the `job_outputs` rows with `expires_at` = now plus 24 hours and marks the job DONE only after all stems are stored.
3. The client lists the outputs, previews one stem at a time through an authenticated stream with Range support (and a browser-side mix preview of at most 3 tracks), and then saves selected stems (all or nothing; each becomes a normal clip) or sends stems to `MIX` and saves only the mix. Unsaved results stay for 24 hours whatever else the user does, and the UI shows the hours left.
4. A cleanup job deletes unsaved outputs after they expire, skipping outputs used by a running job.

Audio cleanup (ADR-014):
1. `DEWIND` (wind, rumble, fan, hum) runs in the app with FFmpeg filters. `DENOISE` starts with `arnndn` in the app (VERIFY); a stronger AI stage runs on the worker only after the spike and the host decision.
2. A job with an AI stage has three steps: decode to a temporary WAV and trim; the AI model; the final FFmpeg step that applies the rest and encodes the MP3 once (ADR-010). Fixed order: trim, cleanup, EQ, speed, fade, volume, normalize, limiter.
3. Preview: `POST /api/clips/{id}/previews` creates a full-length `PREVIEW` job (one per user at a time, result kept about 1 hour, no quota). The client toggles original and processed at the same position.

## 4. API (REST, JSON, `/api/v1`)

| Method and path | Purpose | Auth |
| --- | --- | --- |
| POST /auth/register | create user, send verification mail | none |
| POST /auth/verify-email | consume token | none |
| POST /auth/login | access token + refresh token | none |
| POST /auth/refresh | rotate refresh token | refresh |
| POST /auth/logout | revoke refresh token | user |
| POST /auth/password-reset/request and /confirm | reset by email | none |
| GET /oauth2/authorization/google and /login/oauth2/code/google | start and finish Google sign-in (Spring defaults, ADR-003) | none |
| POST /auth/google/invite | give an invite code to complete a first-time Google sign-up | pending sign-in |
| PATCH /me | change preferred language and profile | user |
| GET /me, DELETE /me | profile, delete account and all data | user |
| POST /clips/uploads | upload source file | user |
| GET /clips, GET /clips/{id} | list, detail, status, quota used | owner |
| POST /clips/{id}/edits | queue edit job | owner |
| GET /clips/{id}/download | stream result | owner |
| DELETE /clips/{id} | delete clip and objects | owner |
| POST /clips/derive | merge, mix or edit saved clips into a new clip | owner of every input |
| POST /clips/{id}/separate | queue separation with a mode | owner |
| POST /clips/{id}/previews | queue a cleanup preview | owner |
| GET /jobs/{id}/outputs | list temporary results and hours left | owner |
| GET /jobs/{id}/outputs/{kind}/stream | preview a result (Range supported) | owner |
| POST /jobs/{id}/outputs/save | save selected results, all or nothing | owner |
| PATCH /admin/users/{id}/limits | set per-account clip and byte limits | admin |
| POST /worker/jobs/claim, /heartbeat, /complete, /fail | worker contract with presigned URLs (ADR-005) | worker credential |
| GET /health | health and keep-alive target | none |

Rules: another user's clip returns 404, not 403. One error envelope with a stable code. Ownership enforced in one place (`findByIdAndOwner`). Admin endpoints and invite codes come later.

## 5. Data model (sketch, detailed by db-design-mentor)

users, refresh_tokens (hashed, rotated), email_tokens (verify/reset, expiry), invite_codes, clips (owner, state, source name, size, duration, output_key, ops JSON with version, expires_at, reminder_7d_sent_at, reminder_2d_sent_at), clip_sources (which clips a derived clip was made from, position, gain), edit_jobs (EDIT, SEPARATE or PREVIEW, runner APP or WORKER, params, owner, output or input clip, state, attempts, locked_at, error), job_outputs (temporary stems and previews with expiry), users with google_sub, preferred_language and per-account limit overrides, consent records, app_settings (limits in one table), job_runs. Full detail in docs/schema-design.md.

## 6. Security shape

- Passwords: BCrypt. Access token: short-lived JWT. Refresh token: random, stored hashed, rotated on use, revocable.
- Cross-site problem: Vercel and Render are different sites, so refresh cookies hit SameSite rules. Proposed: Vercel rewrite for small `/api` JSON calls (same origin as the page), uploads sent directly to the backend with the access token in a header. ADR.
- Registration: invite-only by default (setting), also for first-time Google users. Email verification mandatory (for Google users, only when Google says the email is verified). Rate limit on login and register.
- Google: link an identity to an existing account only when that account's email is verified; find users by `google_sub` first (ADR-003). Client id and secret in environment variables.
- Worker: no database or storage admin credentials; authenticated claim; presigned URLs for one job; pinned model versions and SHA-256 checksums; never load an unknown checkpoint (ADR-005, ADR-015).
- Files: server-generated UUID object keys, extension allowlist, magic-byte check plus `ffprobe`, no user text in FFmpeg arguments, `-nostdin`, drain stderr, timeout then kill process tree, run as non-root.
- Legal: no public links, terms and privacy text, takedown contact, account deletion removes objects, rows and tokens.

## 7. Scale and reliability

- Load: 5 users, maybe 20 edits a day. A trim of a few minutes of audio takes seconds. The only real risk is memory when FFmpeg runs next to a 512 MB JVM.
- Limits: JVM capped (`MaxRAMPercentage`), executor with 1 or 2 threads, queue depth cap, per-user job cap, file size and duration caps.
- Sleeping host: no in-memory state is trusted. The queue and retention use catch-up queries (select everything due). An external pinger hits `/health` and triggers the retention job.
- Neon scales to zero, so the connection pool must tolerate dropped connections.
- Failure rules: mail failure never causes deletion; delete object first then row, tolerate not-found; a job stuck in `PROCESSING` longer than the timeout is re-queued with an attempt count.
- Monitoring: structured logs with job id, `/health`, last-run time recorded for scheduled jobs. Metrics later.

## 8. How later stages fit

| Stage | Change | Impact on this design |
| --- | --- | --- |
| 1 | Auth stage with email, password and Google sign-in, invite codes, Arabic and English from the first screen. Stage 1 operations: trim, speed, fade, volume, normalize. Upload conversion to standard MP3 (replaces the old convert and mp4-extract tools) | Google adds 15 to 25 hours (ADR-003); translation files, right-to-left layout and translated errors and emails (ADR-013); typed operations in the ops model and ffmpeg engine; conversion is the first step of every job (ADR-010). |
| 2 | Pitch, EQ, echo/reverb effect (adds an echo), reverse, loop; **more processing effects the author asked for on 2026-12-21: chorus, compressor (candidates also flanger/phaser, distortion, noise gate; final list to be chosen with the author); ready-made sound effects (claps, doors, hits) to lay over a clip through `MIX`, which needs a sound library and a licence check, see F7**; `DEWIND` and baseline `DENOISE` with filters in the app, strength levels, full-length preview (after the F6 spike); "my projects" library with `MERGE` and `MIX` over saved clips (gain 0 to 200 percent, limiter, browser preview with Web Audio) | New typed operations; `clip_sources`; input validation for many clip ids; purge skips inputs of active jobs (ADR-011); ordered-operation validation and `PREVIEW` jobs (ADR-014). `MIX` does not need Demucs. |
| 3 | Retention and reminders | Two scheduled jobs, two timestamp columns, `MailSender` port. |
| 4 | Worker host decision and spike; Demucs separation with two modes, choose-to-save screen, remix sliders; AI cleanup if the spike passes | Separate worker claims `runner = WORKER` jobs through an authenticated endpoint, concurrency 1, song length cap and run-time limit, own host. Results are temporary `job_outputs` kept 24 hours (ADR-012). The slider shortcut reuses `MIX`. Spike on 2 or 3 of the author's songs and a sample set for cleanup comes first (ADR-005, ADR-014). |
| 5 | Admin UI, per-account limits screen, billing (not planned) | Admin role endpoints, an `EntitlementService` reading limits; no payments in the current scope (ADR-015). |
| 6 | Mobile | Same API; PWA installable first. |

## 9. Trade-offs

- Async for everything costs one status-polling UI, but avoids building two pipelines.
- A Postgres queue is slower than Redis but survives restarts and adds no extra service.
- Multipart through the backend uses free-host bandwidth; presigned upload would save it but adds a callback.
- A single deployable keeps learning simple; the cost is that CPU-heavy work shares memory with the API.
- JWT with rotating refresh tokens teaches more than server sessions but needs the cross-site decision above.

## 10. What to revisit as the system grows

Move FFmpeg to a worker too; presigned uploads; Redis or a managed queue; read replicas are not needed; CDN for downloads; observability stack; open registration with global caps; a real payment provider behind `EntitlementService`.

## 11. Local environment: Docker Compose (requirement)

A `docker-compose.yml` at the repo root (run with `docker compose up`) is part of Stage 0, so the whole stack starts with one command and every machine behaves the same:
- `postgres`: local database with a named volume, matching the Neon version.
- `minio`: S3-compatible storage that stands in for R2 in development and tests.
- `mailpit`: catches outgoing mail (verification, reset, reminders) so nothing real is sent.
- `app` (optional profile): the Spring Boot image with FFmpeg, built from the same Dockerfile used for deployment.
- Later: `worker` (Demucs and AI cleanup) as its own service with its own image.
Rules: config through environment variables with a `.env.example` committed and the real `.env` ignored by git; health checks and `depends_on` so services start in order; named volumes for data; no secrets in the file. The same Dockerfile is what the hosting platform builds, so "works on my machine" and "works deployed" match.

## 12. Open questions before ADRs

Resolved: async jobs (ADR-002), 30-day deletion is required (ADR-008), quota rule and numbers with a 150 MB upload limit and per-account overrides (ADR-009), MP3 only (ADR-010), reusable clips with provenance only and mixing temporary stems (ADR-011), temporary results and save selected (ADR-012), Arabic and English (ADR-013), cleanup design (ADR-014, pending the spike), private non-commercial scope (ADR-015), Google sign-in with option A and invite codes (ADR-003).

Still open: hosting verification (Dockerfile with FFmpeg, RAM, sleep behavior), R2 vs alternative, the JWT and cross-site cookie setup (ADR-003, Stage 0 test), the worker host and how it pulls jobs (ADR-005, decided when testing starts), one model or two for separation (spike), which cleanup model if any (spike), and every VERIFY item in docs/licences.md.
