# Component Design: Audio Workshop backend, Stage 0 and Stage 1

Design only. No application code. Sources read: system-design.md, schema-design.md, database-reference.md, feature-requests.md, glossary.md, ADR-002, 003, 004, 009, 010, 011, 013, 015. I did not read ADR-001, 005 to 008, 012, 014. ADR-007 (keep-alive) matters for /health and Neon, so check it before task S0-2.

How to read: sections 1 to 6 are the six-step answers. "Detailed design" parts A to L cover items (a) to (l). The build sequence is (m) and (n). Risks and decisions are (o). The VERIFY list is (p). The class catalog (Part M) answers "what is this class for and what will they ask me".

---

## 0. Conflicts and gaps found in the docs (flagged, not silently resolved)

| # | Where | Problem | What this design does |
|---|---|---|---|
| C1 | system-design 1 and 2 say 50 MB cap; ADR-009 update says 150 MB | Old number | Use 150 MB (`max_upload_bytes=157286400`). |
| C2 | system-design 3 uses `/api/clips/...`; section 4 uses `/api/v1` | Inconsistent prefix | Use `/api/v1` everywhere. |
| C3 | ADR-003 body says Google is a later stage; its 2026-11-28 update moves it into the first auth stage. Status is still Proposed. | Contradiction inside one ADR | Follow the update. The Stage 0 cookie test settles the Proposed status. |
| C4 | ADR-003 says an unverified password account with the same email "has its credentials removed and a new account is created". The unique index `lower(email)` forbids two rows. | Cannot insert before deleting | In one transaction: delete the old unverified row (cascade removes its tokens), then insert the new Google user. |
| C5 | ADR-010: "convert is the first step of every job". No endpoint creates a job without edits. | Gap | `POST /clips/{id}/edits` accepts an empty `ops` list, which means "convert only". |
| C6 | system-design 3: "delete the original (retry row if delete fails)". The schema has no retry table. | Gap | A DONE clip whose `source_key` is still non-null is the retry marker. The sweep finishes the delete. No new table. |
| C7 | Quota reserves `max_output_bytes` (30 MB) per pending clip. The default quota is 100 MB. | Consequence, not a bug | A user with 3 uploads in flight cannot start a 4th at default limits. Show it in the UI. See risks. |
| C8 | FAILED clips count as 0 quota. Retry moves FAILED back to QUEUED. | Retry could exceed quota | Retry re-runs the quota check under the user-row lock. |
| C9 | system-design 4 has no "resend verification" or "create invite code" endpoint. Invite codes are needed in Stage 1. | Gap | Add `POST /auth/verify-email/resend` and `POST /admin/invite-codes` (see decisions D5). |
| C10 | system-design Stage 1 lists trim, speed, fade, volume and normalize. | Scope | Trim first (S1-19), the other four in S1-24 (done). They are Stage 1 features, not optional. |
| C11 | Tombstones: the schema says purge leaves `DELETED` tombstones. It does not say what user delete or the orphan sweep do. | Gap | Only the retention purge (Stage 3) leaves tombstones. User delete and orphan sweep hard-delete the row (D7). |

---

## 1. Context

A single Spring Boot 4.x (VERIFY) deployable on Java 21. It is a REST API (Spring MVC, JSON plus multipart, `/api/v1`), a DB-backed background job executor, three scheduled tasks, and outbound integrations: Google OAuth2 (Authorization Code with OIDC), email (SMTP in dev, HTTP API in prod), and S3-compatible object storage (MinIO in dev, R2 in prod). FFmpeg and ffprobe run as child processes.

Latency model:
- Request paths finish in milliseconds, except upload and download, which stream.
- Anything that touches audio is asynchronous (ADR-002).
- The client polls `GET /clips/{id}`.

Failure model:
- The host sleeps and restarts, and RAM is about 512 MB.
- Neon drops idle connections.
- No in-memory state is trusted. The database is the source of truth, and the sweeps use catch-up queries ("everything due", never "since last run").

Concurrency model:
- Request threads (Tomcat).
- One scheduler thread that only polls and dispatches.
- A bounded job executor (1 or 2 threads, set by config) that runs FFmpeg.
- A small mail executor.

Stage boundaries:

| Stage | In scope here |
|---|---|
| 0 | Skeleton, profiles, Docker Compose, Flyway and the first entity, the cookie/rewrite test (ADR-003), and the hosting and FFmpeg memory test (ADR-002 action 3). |
| 1 | Auth (email, password, Google, invite codes, verification, reset, lockout), clips (upload, list, detail, download, delete, quota), jobs (queue, executor, convert, trim), the error envelope in Arabic and English, sweeps, health and logging. |
| Not now | merge, mix, separation, cleanup, retention, reminders, the worker, `clip_sources`, `job_outputs`, billing. |

---

## 2. Data model

- Entities touched in Stage 1: `users`, `invite_codes`, `user_consents`, `refresh_tokens`, `email_tokens`, `clips`, `edit_jobs`, `app_settings`, `job_runs`.
- Not created yet: `clip_sources` and `job_outputs` (a later migration, Stage 2 and 4). The `edit_jobs` columns for SEPARATE and PREVIEW (`input_clip_id`, `runner`, `params`) are created now, as the authoritative DDL has them. This avoids an expand/contract migration later.
- Invariants stay in the database, exactly as in schema-design.md section 3:
  - `uq_users_email_lower`, `ck_users_has_credential`.
  - `ck_done_has_output`.
  - `uq_edit_jobs_one_active` (partial unique).
  - `ck_edit_jobs_shape`.
  - UNIQUE `token_hash` columns.
  - `ck_invites` (`used_count <= max_uses`).
- Schema changes beyond schema-design.md: none.
- Queries the design implies:

| Query | Access path |
|---|---|
| Login by email | `lower(email)` unique index |
| Refresh token by hash | UNIQUE `token_hash` |
| Email token by hash | UNIQUE `token_hash` |
| Invite by hash | UNIQUE `code_hash` |
| List my clips | `ix_clips_owner_created` |
| One clip by id and owner | PK plus filter (`findByIdAndOwnerId`) |
| Quota count and sum | `ix_clips_owner_created`, with the user row locked |
| Claim next job | `ix_edit_jobs_queue` |
| Stuck jobs | `ix_edit_jobs_stuck` |
| Orphan sweep | `ix_clips_orphans` |
| Token cleanup | `ix_refresh_tokens_expiry` and a scan of `email_tokens` by `expires_at` (small table, no index needed) |

### D. Flyway and the entity mapping (item d)

Settings: `spring.jpa.hibernate.ddl-auto=validate`. Flyway runs first at startup. An applied migration is never edited (expand, migrate, contract).

| Migration | Contents | Task |
|---|---|---|
| V1__identity_core.sql | `invite_codes`, `users` (all columns, including `preferred_language` and overrides), `user_consents`, `app_settings` plus the seed rows from the DDL comment (only the Stage 1 keys, plus `registration_mode`) | S0-3 |
| V2__refresh_tokens.sql | `refresh_tokens` (with `rotated_at`). `email_tokens` moved to the migration of S1-6, the first task that needs it. | S1-4 (done) |
| V3__email_tokens_and_mail_outbox.sql | `email_tokens` (hash only, single use) and `mail_outbox` (what must be sent; no token and no text) | S1-6 (done) |
| V4__mail_outbox_reset_type.sql | Widens the `mail_outbox.type` CHECK with `RESET_PASSWORD` (V3 is already applied, so it is never edited) | S1-7 (done) |
| V5__clips.sql | `clips` plus its three indexes and CHECK | S1-12 |
| V6__edit_jobs.sql | `edit_jobs`, its CHECKs, queue, stuck and unique indexes | S1-16 |
| V7__job_runs.sql | `job_runs` | S1-21 |
| `db/dev/R__dev_seed.sql` | Repeatable, dev profile only (`spring.flyway.locations` adds `classpath:db/dev`). Known test invite-code hash and a dev admin user. Never in prod. | S1-8 |

Mapping rules, with the reason for each:

| Schema feature | Entity mapping | Teaching point or gotcha |
|---|---|---|
| `BIGINT GENERATED ALWAYS AS IDENTITY` | `Long` id, `@GeneratedValue(strategy = IDENTITY)` | The database makes the id. IDENTITY turns off JDBC insert batching, which is fine here. |
| `clips.id UUID` | `UUID` id, `@GeneratedValue(strategy = UUID)` (made in Java) | The key is known before the insert, which the storage key needs. The DB default stays as a safety net. |
| `TIMESTAMPTZ` | `java.time.Instant`, `hibernate.jdbc.time_zone=UTC` | Never use `Date` or `LocalDateTime` for instants. Set times from the `Clock` bean, not `now()` in SQL. |
| `VARCHAR + CHECK` vocabularies | Java enum with `@Enumerated(EnumType.STRING)` | Never ORDINAL. A parity test inserts one row per enum value, so the enum and the CHECK cannot drift. |
| `CHAR(64)` hashes | `String` with `@JdbcTypeCode(SqlTypes.CHAR)` and `@Column(length = 64)` | Without this, `validate` fails with "found bpchar, expecting varchar" (VERIFY on the Hibernate version). |
| `JSONB` ops | `List<Operation>` with `@JdbcTypeCode(SqlTypes.JSON)`, with `ops_version` next to it | Jackson polymorphism (`@JsonTypeInfo`/`@JsonSubTypes`). If Hibernate and Jackson 3 clash (VERIFY), fall back to a `String` plus `AttributeConverter`. |
| `NUMERIC(3,2)`, `SMALLINT` | `BigDecimal`, `short` | Only needed when `clip_sources` arrives in Stage 2. |
| `clips.version` | `@Version int` | Optimistic locking. Two writers on one clip: the second gets `OptimisticLockingFailureException`, mapped to 409. |
| FK `clips.owner_id` | `@ManyToOne(fetch = LAZY) User owner` | See the exception rule below. No `CascadeType.ALL`, no `EAGER`. |
| Partial indexes, CHECKs, unique indexes | Not checked by `validate` | Verified by Testcontainers tests that try to break each rule (Part K). |
| `edit_jobs.params`, `ops` | `@JdbcTypeCode(JSON)` | `params` stays unused in Stage 1. |

The cross-feature rule for associations:
- `@ManyToOne(LAZY)` is allowed inside a feature, and to `User` from `identity` and `clip` (User is the shared kernel).
- Everything else crosses features by plain id. For example, `EditJob.clipId` is a `UUID` field, not a relation. This keeps features independent.
- `findByIdAndOwnerId` works with `owner` as a relation because Spring Data resolves `OwnerId` as `owner.id`.

Neon and Hikari:
- Use the direct (non-pooled) Neon endpoint, so Flyway and `FOR UPDATE` behave (VERIFY).
- Pool size 4 or 5 in prod.
- `maxLifetime` about 4 minutes, shorter than Neon's idle drop.
- `connectionTimeout` 30 s in prod, because a cold Neon start takes seconds.
- `minimumIdle=0`.
- Hikari checks a connection before lending it, so a dropped connection is replaced. A failure here shows as a 503 or a logged poll error, never as data loss.
- `spring.jpa.open-in-view=false`. This is a major interview question. It stops a database connection staying open during a download stream.

---

## 3. Failure modes

| Failure | Detect | Surface | Recover |
|---|---|---|---|
| Upload cut midway | `getPart` or the stream copy throws `IOException`. The request thread sees a premature end. | The client sees a network error (the server cannot answer a closed socket). A log line has the clip id. | `finally` removes the work file. A catch block marks the clip row failed and releases its quota. If the process died, the orphan sweep removes `PENDING_UPLOAD` rows older than 2 h. |
| Upload too big or the wrong type | The `Content-Length` pre-check, the multipart limit, extension, magic bytes, ffprobe | 413 `UPLOAD_TOO_LARGE`, 415 `UPLOAD_TYPE_UNSUPPORTED`, 422 `UPLOAD_NO_AUDIO` or `UPLOAD_TOO_LONG` | Delete the work file. The reservation row is released. The user retries with another file. |
| FFmpeg crashes (non-zero exit) | `ProcessResult.exitCode != 0` | Job `FAILED` or retried. Clip `FAILED` with `error_code=EDIT_FAILED`. The stderr tail goes to the log only. | Permanent errors (bad input) do not retry. Unknown errors retry up to `max_attempts` with back-off. The user retries manually from FAILED. |
| FFmpeg hangs | `waitFor(timeout)` returns false | `EDIT_TIMEOUT` | Kill the process tree (`descendants()` then the process, `destroyForcibly`). A timeout is retried once, then FAILED. |
| Host sleeps or restarts mid-job | A job stays `PROCESSING`. `locked_by` has an old boot id. | None until recovery. The user sees "processing". | On startup, jobs locked by a different boot id are re-queued (APP runner only). The stuck-job task is the backstop. |
| Double submit of an edit | The pre-check `exists active job`, and the unique partial index as the race fallback | 409 `JOB_ALREADY_ACTIVE` | None needed. The first job continues. |
| Quota race | The user-row lock serializes the reservation | 409 `QUOTA_EXCEEDED` with counts | The user deletes a clip and retries. |
| Neon drops a connection | `SQLTransientConnectionException` or a Hikari validation failure | 503 `SERVICE_UNAVAILABLE` for a request. A WARN for the poller. | Hikari opens a new connection. The next poll succeeds. No data is lost, because writes are transactions. |
| Google callback error | The failure handler receives `OAuth2AuthenticationException` (denied, bad state, token exchange failed, email not verified) | A redirect to the frontend with `?error=<code>`, never raw details | The user starts again. The log has an error id and no tokens. |
| Email not sent | Exception in the mail adapter (timeout, 4xx, 5xx) | The register response is still 202 (the row stays in the outbox). A WARN log line and a failure counter. | The dispatcher retries with back-off (max 5 attempts), then marks the row FAILED with a WARN. The user can call resend. A 4xx is not retried (bad API key or address). The outbox (part 5) means a crash after commit does not lose the mail. |
| Storage error on put or get | `StorageException` (wraps the SDK error) | Upload: 502 `STORAGE_UNAVAILABLE`. Job: transient, retried. | Retry. If the job fails, the source is kept. Orphan objects are removed by the sweep. |
| Storage delete fails | Exception | None for the user | Delete object first, tolerate not-found. If it fails, the row stays and the sweep retries. |
| Refresh token reuse | The token's `rotated_at` is older than the grace window | 401 `REFRESH_REUSED` | Revoke the whole family. Log WARN `refresh_reuse_detected` with user id and family id (no token). The user logs in again. |
| Refresh token expired or unknown | Not found or expired | 401 `REFRESH_INVALID` | Log in again. |
| Invite code invalid or used up | The atomic UPDATE changes 0 rows | 422 `INVITE_INVALID` (one answer for every cause) | Ask the admin for a new code. |
| Login brute force | The failure counter or the IP limiter | 429 `AUTH_TOO_MANY_ATTEMPTS` with `Retry-After` | The lock expires, or a password reset clears it. |
| Work disk full | `IOException` on a write | Upload 507 or job transient failure | Work directories are removed in `finally`. A startup sweep clears the work directory. |
| Scheduled task throws | Caught in the recorder | `job_runs.last_status=FAILED` with detail | The next run catches up. |
| Late completion after recovery | The completion UPDATE matches 0 rows (fenced by `locked_by` and `attempts`) | WARN `job_completion_fenced` | The result is discarded and its output object is deleted. |

---

## 4. Authorization

- **Principal:** the user from a verified access JWT. The claims are `sub` (user id), `role` (USER or ADMIN) and `lang`. The principal is an `AuthUser(id, role)` record in the SecurityContext. Public endpoints are listed in part E.
- **Scope:** a user touches only their own clips, jobs and downloads. Another user's clip returns 404 `CLIP_NOT_FOUND`, byte-identical to a clip that does not exist. Admin only has `POST /admin/invite-codes` in Stage 1.
- **Enforcement points (three layers):**
  1. The Spring Security filter chain. It does authentication, a default deny (`anyRequest().denyAll()` after the explicit rules), role rules for `/admin/**`, and JSON 401 and 403 handlers.
  2. The service layer. Every clip read takes `ownerId` and calls `findByIdAndOwnerId`. No controller or other feature can load a clip by bare id. An ArchUnit rule enforces this. The only exception is `ClipSystemAccess`, used by the job code.
  3. The database. UNIQUE and CHECK constraints are the last guard.

| Endpoint group | Who | Notes |
|---|---|---|
| `/auth/register, login, refresh, logout, verify-email(+resend), password-reset/*`, Google start and callback, `/auth/google/invite`, `/health` | Anyone | `refresh` and `logout` need the refresh cookie. The invite step needs the pending-signup cookie. |
| `GET/PATCH /me`, `DELETE /me` | Any signed-in user | |
| `/clips/**` | Signed-in and email verified (a verified claim is checked at login, because only verified users get tokens) | Owner only |
| `POST /admin/invite-codes` | Role ADMIN | `hasRole("ADMIN")` in the chain, so this teaches roles |

A suspended user is blocked at login and refresh. An access token already issued stays valid until it expires (15 min, accepted, D8).

---

## 5. Idempotence and concurrency

- **Replay safety:**
  - Register with an existing email: 422 `REGISTRATION_REJECTED` with a vague message (S1-2). The neutral 202 answer plus mail comes in S1-6 (see D8 item 3).
  - Verify and reset tokens are single use. An atomic `UPDATE ... WHERE used_at IS NULL` returns 0 rows on replay.
  - A refresh token replay revokes the family.
  - An edit replay hits the unique index and returns 409.
  - A job step replay is safe because completion is fenced and objects are written to fresh UUID keys.
  - An upload replay creates a second clip. This is accepted, and the UI disables the button (D9).
- **Concurrency model:**

| Resource | Mechanism |
|---|---|
| Quota | `SELECT ... FOR UPDATE` on the user row (`@Lock(PESSIMISTIC_WRITE)` query) inside a short transaction |
| One job per clip | Unique partial index `uq_edit_jobs_one_active`, plus a friendly pre-check |
| Job claim | Native `FOR UPDATE SKIP LOCKED` query, in a short transaction |
| Job completion | Fenced UPDATE: `WHERE id=? AND state='PROCESSING' AND locked_by=? AND attempts=?` |
| Clip edits | `@Version` (optimistic). Sweepers use guarded UPDATEs (`WHERE state='UPLOADED'`). |
| Refresh rotation | Row lock on the token row (`FOR UPDATE`) |
| Invite use | One atomic UPDATE with the conditions in the WHERE clause. No lock needed. |
| Login counter | Atomic `UPDATE ... failed_login_count = failed_login_count + 1` |
| Scheduled tasks | Single instance now. ShedLock is the later answer for more instances (named, not built). |

- **Idempotency-Key header:** not required. The unique index and single-use tokens give natural idempotence. Reason: these endpoints are rare and low-load, and a header table is extra code.
- **Cross-store writes:**
  - Decision 2026-12-10 (author): mail uses a transactional outbox from S1-6. The registration transaction inserts a `mail_outbox` row (type, user id, language, status, attempts, next_attempt_at; no token and no email text) together with the user. A dispatcher claims rows with `FOR UPDATE SKIP LOCKED` and a short lease, sends outside any transaction, then marks the row sent or schedules a retry with back-off. It runs right after commit (fast path, async) and from a `@Scheduled` poller (safety net, also catches rows after a restart or sleep). The verification token is created at send time (only its hash is stored), so the outbox never holds a usable secret. Delivery is at-least-once: a duplicate mail is possible and harmless.
  - Storage and database: the DB row is created first (reservation), the object is written second, and the commit marks it complete. A crash leaves a row with no object or an object with no row. The sweeps remove both (delete the object first, then the row).
  - The same `SKIP LOCKED` queue technique is used for `edit_jobs` (ADR-002), so S1-6 is also practice for the job queue.

---

## 6. Observability (item l)

- **Logs:**
  - Boundaries: request in and out (method, path template, status, duration, requestId), job claimed and finished, sweeps, auth events.
  - Format: Boot structured logging (`logging.structured.format.console=logstash`, VERIFY the name) in prod. Plain text in dev.
  - Fields: `requestId`, `userId`, `clipId`, `jobId`, `attempt`, `event`, `durationMs`, `outcome`, `errorCode`.
  - A `RequestIdFilter` sets `requestId` in MDC and returns it in the `X-Request-Id` header. Its input is accepted only if it matches `[A-Za-z0-9-]{8,64}`.
  - The job runner sets `jobId`, `clipId` and `userId` in MDC with try-with-resources. A `TaskDecorator` copies MDC to async threads.
  - Levels: INFO normal, WARN expected failures (reuse, fenced completion, mail failure), ERROR unexpected.
  - Never log: passwords, any token, invite codes, `Authorization`, cookies, Google secrets, emails (use the user id), or raw FFmpeg arguments with paths (log the job id). A `NoSecretsInLogsTest` runs the auth flows and asserts that known token strings are absent.
- **Metrics (Micrometer, a few counters and timers, not exposed in Stage 1 but visible in logs):** `aw.jobs.duration` (timer), `aw.jobs.outcome{result}` (counter), `aw.upload.rejected{reason}` (counter), `aw.auth.failures{kind}` (counter). Queue health: queue depth and oldest queued age are logged by the poller every few minutes. A scraper arrives later.
- **Healthcheck:** `GET /health` via Actuator (`management.endpoints.web.base-path=/`, exposure limited to `health`, details never shown). It is the keep-alive target (ADR-007, check). Liveness answers 200 fast. Readiness adds a database ping (this also wakes Neon). ffmpeg and ffprobe are checked once at startup and cached. Storage is checked cached for 60 s (R2 operations are counted, so not on every ping).
- **job_runs:** each scheduled task writes `job_name`, `last_run_at`, `last_status`, `detail` through `JobRunRecorder` using `INSERT ... ON CONFLICT (job_name) DO UPDATE`. This answers "did the task run while the host slept?".
- **Trace propagation:** inbound `X-Request-Id`. Outbound to Google, mail API and storage: no standard headers, so the id is only in our own logs. Mail API calls send it as a custom header only if the provider allows (low value).

---

# Detailed design

## A. Maven layout, packages, allowed directions (item a)

Project: one Maven module, Maven Wrapper committed (`mvnw`), Java 21, `spring-boot-starter-parent`. Base package: `com.audioworkshop` (placeholder, decision D1).

Spring Boot version: the spring.io project page showed Spring Boot 4.2.0 as the current release on 2026-11-28. I could not confirm the line's Java baseline or Security version from that page. Recommendation: create the project from start.spring.io with the latest stable 4.x. Alternative: 3.5.x, which is better covered by tutorials but whose OSS support ended in mid-2026 (VERIFY). Consequence of 4.x: many online examples use 3.x names. The ones to expect:

| Topic | Likely difference in 4.x (VERIFY each) |
|---|---|
| Starters | Modular, some renamed (for example `spring-boot-starter-security-oauth2-client`, `spring-boot-starter-flyway`) |
| Spring Security 7 | Lambda DSL only, `and()` is gone |
| Jackson 3 | New package `tools.jackson`, `JsonMapper` |
| Hibernate 7 | Mapping checks stricter |
| Tests | `@MockitoBean` instead of `@MockBean` |
| Testcontainers | `@ServiceConnection` |

Dependencies by purpose (added task by task, not all on day one): web, validation, security, security-oauth2-client, data-jpa, flyway plus the Flyway PostgreSQL module, postgresql driver, actuator, mail, AWS SDK v2 S3 (sync client), Caffeine, and for tests spring-boot-starter-test, spring-security-test, Testcontainers (postgresql, junit-jupiter, optional minio) and ArchUnit. No Lombok (D3). No Thymeleaf in Stage 1 (D6).

```
audio-workshop/
  pom.xml, mvnw, Dockerfile, docker-compose.yml, .env.example, .gitignore, .gitattributes
  src/main/java/com/audioworkshop/{platform,user,identity,clip,jobs,editing}/
      each feature: web/  application/  domain/  infra/
  src/main/resources/{application.yml, application-dev.yml, application-prod.yml,
      messages.properties, messages_ar.properties, db/migration/, db/dev/}
  src/test/java/...   src/test/resources/fixtures/audio/
```

Allowed dependency directions (a package may import only what is on its row):

| Package | May depend on | Must not depend on |
|---|---|---|
| `platform` | JDK and libraries only | any feature |
| `user` | platform | identity, clip, jobs, editing |
| `identity` | user, platform | clip, jobs, editing |
| `clip` | user, platform | identity, jobs, editing |
| `jobs` | platform | every other feature (it knows nothing about audio) |
| `editing` | clip, jobs, platform | identity |
| later `retention`, `notification` | clip, user, platform, jobs | identity |

Inversion trick for jobs: `jobs` defines an interface `JobHandler`. `editing` implements it. Spring injects all handlers into `jobs`. So the arrow points from editing to jobs while the call goes the other way (the Dependency Inversion Principle). The same trick is used for `AccountDataEraser`: `user` defines it, and `clip` and `identity` implement it.

Rules inside a feature: `web` calls `application`. `application` uses `domain` and ports. `infra` implements ports and holds adapters. `domain` imports nothing from `web` or `infra`. One feature never uses another feature's repository or entity. It calls the other feature's `application` classes (its public API). ArchUnit tests enforce all of this. Alternative: Spring Modulith, which teaches the same idea with more magic.

## B. Layers per feature (item b)

| Layer | Contains | Rules |
|---|---|---|
| `web` | `@RestController`, request and response DTOs (Java `record`s), web mappers (static methods or small `@Component`), cookie helpers, exception-to-HTTP mapping | Never returns an entity. Never has `@Transactional`. Validation annotations live on request records. |
| `application` | `@Service` classes with `@Transactional`, command and result records, ports (interfaces) owned by the feature | The only layer with transaction boundaries. Throws feature `ApiException` subclasses. |
| `domain` | `@Entity` classes, enums, value objects, Spring Data repository interfaces, small rules (for example `ClipState.canMoveTo`) | JPA-annotated entities are accepted for simplicity (pure hexagonal is the alternative, rejected as too much ceremony). No Spring web types. |
| `infra` | Adapters to outside systems (S3, SMTP, FFmpeg, Google handler), `@Configuration` classes | Implements ports. Holds the framework wiring. |

Where things live:
- **DTOs:** `web`. Entities never leave `application`, except as input to a mapper.
- **Mappers:** hand-written in `web` (no MapStruct, so the author sees every field).
- **Read paths:** the clip list uses a Spring Data projection or a constructor-expression DTO, not full entities.
- **JSON shape of ops:** the `Operation` types are API-visible, so they are in `editing.domain` and are used by both the API and the JSONB column. A validator guards them.

## C. Configuration (item c)

Three tiers, so the reader always knows where a value comes from:

| Tier | Holds | Where | Bound by |
|---|---|---|---|
| Secrets | JWT key, Google client id and secret, DB password, storage keys, mail API key | Environment variables only. `.env` is git-ignored. | `@ConfigurationProperties` records, validated at startup (fail fast if missing or too short) |
| Environment tunables (non-secret) | JWT lifetimes, cookie flags, CORS origins, poll interval, executor threads, FFmpeg paths and timeouts, work dir, sweep ages, base URLs | `application.yml` with `application-dev.yml` and `application-prod.yml` overrides | `@ConfigurationProperties` records with `@Validated` |
| Business limits | `max_clips_per_user`, `max_bytes_per_user`, `max_upload_bytes`, `max_upload_seconds`, `max_output_bytes`, `registration_mode`, retention days | The `app_settings` table, read through `LimitsService` (typed getters, 30 s cache) | Not `@ConfigurationProperties`. A missing key fails startup (a startup check). |

Why: limits change without a release (ADR-009). Secrets must never be in git or in the database.

Profiles:

| | dev | prod | test |
|---|---|---|---|
| Logs | Plain text | Structured JSON | Quiet |
| Mail adapter | SMTP to Mailpit | HTTP provider (D4) | Recording fake |
| Storage | MinIO (path-style) | R2 | Local disk adapter or MinIO container |
| Cookie `Secure` | configurable (off on plain http) | on | on |
| CORS origins | `http://localhost:5173` | Vercel domain | n/a |
| Flyway locations | migration plus `db/dev` | migration only | migration |
| DB | Compose Postgres | Neon | Testcontainers |
| Poll interval | 2 s | 5 min fallback (D10) | controlled |

`.env.example` (committed, names only, placeholder values like `change-me`, no secrets): `SPRING_PROFILES_ACTIVE`, `DB_URL`, `DB_USER`, `DB_PASSWORD`, `JWT_SECRET` (at least 32 random bytes, generate locally), `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET`, `FRONTEND_BASE_URL`, `CORS_ORIGINS`, `STORAGE_ENDPOINT`, `STORAGE_REGION`, `STORAGE_BUCKET`, `STORAGE_ACCESS_KEY`, `STORAGE_SECRET_KEY`, `MAIL_PROVIDER`, `MAIL_SMTP_HOST`, `MAIL_SMTP_PORT`, `MAIL_API_KEY`, `MAIL_FROM`, `WORK_DIR`, `FFMPEG_PATH`, `FFPROBE_PATH`.

Docker Compose (`docker compose up` starts only the dependencies by default):

| Service | Image idea | Notes |
|---|---|---|
| `postgres` | `postgres` at the Neon major version (VERIFY) | Named volume, `pg_isready` healthcheck |
| `minio` | `minio/minio` | Ports 9000 and 9001, named volume, healthcheck. A one-shot init service (`minio/mc`) creates the bucket. |
| `mailpit` | `axllent/mailpit` | SMTP 1025, web UI 8025 |
| `app` | built from the project Dockerfile | Behind a Compose profile (`--profile app`) so the IDE can run the app while the dependencies run in Docker. `depends_on` with `condition: service_healthy`. |

Dockerfile: multi-stage (JDK build, then a JRE 21 runtime), installs FFmpeg from the distro (VERIFY `libmp3lame`, and `arnndn` later), creates a non-root user, `JAVA_TOOL_OPTIONS` with `-XX:MaxRAMPercentage` about 50 (leave RAM for FFmpeg, VERIFY by measuring), and a work volume or tmpfs. Windows tip: add `.gitattributes` with `*.sh text eol=lf`, otherwise CRLF shell scripts fail inside the Linux container.

## E. Security (item e)

### E1. Two filter chains

| Chain | Matches | Sessions | Purpose |
|---|---|---|---|
| `@Order(1) oauthChain` | `/oauth2/**`, `/login/oauth2/**` | `IF_REQUIRED` (a short-lived HttpSession holds the OAuth `state`) | Spring `oauth2Login` |
| `@Order(2) apiChain` | everything else | `STATELESS` | `JwtAuthenticationFilter`, CSRF off (no cookie auth on API calls), CORS on, default deny |

Alternative to a session in the OAuth chain: an `AuthorizationRequestRepository` that stores the request in a cookie (more code, no session). Chosen: session, because one instance, and the flow lasts seconds. Revisit if there are two instances.

### E2. The access token path
- Passwords: `BCryptPasswordEncoder` (cost about 10 to 12, measure on the host, VERIFY). A password may be at most 72 bytes in UTF-8 (BCrypt cuts off after 72, and Arabic letters take 2 bytes each). Validate bytes, not characters. Minimum length 10.
- Access JWT: HS256 (symmetric, one verifier, so no key pair needed; alternative RS256 if a second service verifies). Claims: `sub`, `iat`, `exp` (15 min), `iss`, `aud` (as built in S1-3: `role` and `lang` are not in the token; the filter loads the user row per request and requires status ACTIVE, D8 item 1 and 2). An invalid or missing token leaves the request anonymous and the authorization rules answer 401, so public endpoints still work if a client sends a stale token. The algorithm is fixed to HS256 in the decoder and the timestamp check has no extra grace time. Error codes are `INVALID_CREDENTIALS` and `ACCOUNT_SUSPENDED` in `AuthErrorCode`, `UNAUTHENTICATED` and `FORBIDDEN` in `CommonErrorCode`. Built and verified with Nimbus `JwtEncoder` and `JwtDecoder` (comes with the OAuth2 client dependency, VERIFY). A custom `JwtAuthenticationFilter extends OncePerRequestFilter` reads `Authorization: Bearer`, verifies, and puts an `AuthUser` in the `SecurityContext`. Alternative: Spring's resource-server support does this with one line, but teaches less.
- Exceptions from the filters happen before MVC, so `@RestControllerAdvice` cannot see them. `ApiAuthenticationEntryPoint` (401) and `ApiAccessDeniedHandler` (403) write the same error envelope by hand.

### E3. Refresh tokens with rotation and reuse detection
- Token: 32 random bytes from `SecureRandom`, URL-safe Base64. The database stores only SHA-256 hex (`token_hash`). A new login creates a new `family_id`.
- Two timestamps with two meanings: `rotated_at` = "exchanged for a new token" (soft, has a grace window), `revoked_at` = "dead" (logout, theft, suspended user; hard).
- Refresh in one transaction (`RefreshTokenService.rotate`, implemented in S1-4):
  1. Load the row by hash with `FOR UPDATE` (`@Lock(PESSIMISTIC_WRITE)`). Missing or blank cookie, unknown token, `revoked_at` set, or expired: result `INVALID` (401 `REFRESH_INVALID`).
  2. User suspended or deleted: revoke the family, `INVALID`.
  3. `rotated_at` set and older than the grace window (10 s, config `app.refresh.grace-seconds`): reuse. Revoke the whole family, log WARN (user id and family id, never the token), result `REUSED` (401 `REFRESH_REUSED`). This revoke must commit even though we answer with an error. Throwing a runtime exception would roll it back, so the service returns a sealed result object (`Rotated` or `Rejected`) and the controller throws the `ApiException` after the transaction has committed. This is a classic interview trap.
  4. `rotated_at` set but inside the grace window (two tabs, retry after a lost response): issue a new child in the same family, revoke nothing.
  5. Otherwise set `rotated_at=now`, insert a new row in the same family, return a new access token and set the new cookie.
- The row lock makes two simultaneous requests with the same token run one after the other; the second then falls into step 4.
- Logout revokes the family and clears the cookie; it is idempotent (no cookie or unknown token still answers 204). A password change or reset revokes all of the user's tokens (S1-7).
- Lifetime: 14 days sliding (`app.refresh.ttl-days`). `app.refresh.cookie-secure` is true by default and false only in the dev profile.
- Both `/auth/refresh` and `/auth/logout` require the header `X-Requested-With: audio-workshop`; without it the answer is 403 `FORBIDDEN` and the token is not consumed.

### E4. Cookie, rewrite and CORS (ADR-003, Proposed)
- Cookie `aw_refresh`: `HttpOnly`, `Secure`, `Path=/api/v1/auth`, `Max-Age` = lifetime, built with `ResponseCookie`. `SameSite=Lax` if the rewrite works (first-party), `None` only in the fallback of calling the API directly.
- CSRF reasoning for the refresh cookie: SameSite, a required custom header (`X-Requested-With: audio-workshop`, which forces a CORS preflight for cross-origin callers), and the CORS allowlist.
- Plan: Vercel rewrites `/api/**` JSON calls (and `/oauth2/**`, `/login/oauth2/**` for Google) to the API host, so the browser sees one site. Uploads go straight to the API host (Vercel body limit about 4.5 MB, VERIFY) with the access token in a header. The API host needs `server.forward-headers-strategy=framework` to see the original scheme and client IP.
- Stage 0 acceptance test (task S0-4, written result in ADR-003):
  1. Set-Cookie passes through the rewrite.
  2. The cookie is stored and sent back.
  3. Refresh works after a page reload.
  4. It works in Chrome and Safari or Firefox.
  5. The Google redirect URI works through the rewrite.
  6. The client IP seen by the API is usable.
  
  Failing more than a few hours means the fallback: server session cookie behind the same rewrite (option B).
- CORS (`CorsConfigurationSource`, allowlist from config): applies to direct upload calls. Allowed origins: the Vercel domain and localhost. Allowed headers: `Authorization`, `Content-Type`, `Accept-Language`, `X-Request-Id`, `X-Requested-With`. Exposed headers: `Content-Range`, `Accept-Ranges`, `Content-Disposition`, `Retry-After`, `X-Request-Id`. `allowCredentials=false` (uploads use a header token, so credentials are not needed). Preflight cache 1 hour.

### E5. Registration, verification, reset
- Register: validates the body, checks the invite code (when `registration_mode=INVITE_ONLY`), then in one transaction: creates the user (unverified, language from request), consumes the invite (atomic UPDATE on `used_count`), stores consents (terms and privacy versions), creates a `VERIFY_EMAIL` token (24 h). After commit it sends the mail (event plus `@Async`). Duplicate email returns 422 `REGISTRATION_REJECTED` with a vague message that does not say the email exists (D8 item 3, decided by the author on 2026-12-07; the hash is computed before the email check so timing is equal). S1-6 upgrades this to the always-neutral 202.
- Verify: the link opens a frontend page. The page sends `POST /auth/verify-email` with the token. It is a POST, not a GET, because mail scanners open links and would burn a single-use token. Consumption is one atomic UPDATE (`used_at IS NULL AND expires_at > now`). Then `email_verified_at` is set.
- Resend: `POST /auth/verify-email/resend`. It always answers 202. It is rate limited, and it marks old unused tokens used.
- Login of an unverified user (correct password): 403 `AUTH_EMAIL_NOT_VERIFIED`.
- Reset request: always 202 (no enumeration), token 1 hour. Confirm: atomic consume, new BCrypt hash, revoke all refresh tokens, clear failed count and lock, set `email_verified_at` (receiving the mail proves ownership). If the old account was unverified, the old password is simply replaced (this blocks the pre-hijack case). A Google-only account that resets gets a password too.

### E6. Login limits (implemented in S1-5)
- Per account: after 5 failures in a row (`app.lockout.max-failures`), `locked_until = now + 15 min` (`app.lockout.lock-minutes`). A locked account answers 429 `TOO_MANY_ATTEMPTS` with `Retry-After`, without checking the password (a correct one does not unlock it). Failures while locked are not counted. A correct password resets the counter. If a lock has expired, the next failure counts from 1.
- The counter is one atomic `UPDATE ... failed_login_count = failed_login_count + 1` (no lost updates when requests arrive together). It runs in its own transaction (`UserRepository` method with `@Transactional`, `LoginService` is not transactional), so it stays saved although the login then answers 401.
- Unknown emails are locked the same way: a bounded Caffeine cache (10,000 entries, keyed by the SHA-256 of the lower-cased email, entries forgotten after a day) counts failures for emails that have no row. Without it, only real accounts could ever answer 429, and that would reveal which emails exist (same reason as D8). Accepted limits: this part is lost on restart and not shared between instances; a real account keeps its count until a correct login, an unknown email forgets after a day.
- Timing: every path that reaches the password check does one BCrypt comparison. An unknown email or an account without a password (Google only) is compared against a dummy hash made at startup with the configured strength. A password longer than 72 bytes returns early (it says nothing about the account). A small difference remains (the real account does one extra UPDATE); it is far below network noise.
- Per address: `RateLimitFilter` (created with `new`, not a bean) with an in-memory Caffeine token bucket on `POST /auth/login` and `POST /auth/register` (10 per minute per address, separate bucket per endpoint, `app.rate-limit.auth-per-minute`). Over the limit: 429 `TOO_MANY_REQUESTS` with `Retry-After`. Reset request and resend will join in S1-6/S1-7. State is lost on restart (accepted).
- Finding (S1-5): with `server.forward-headers-strategy=framework`, Spring puts the LEFTMOST `X-Forwarded-For` entry into `getRemoteAddr()`. Through Vercel that is the real client, but a client that calls the API host directly can send any value and get a fresh per-address bucket on every request (`RateLimitBackstopIntegrationTest`). So a second, global bucket per endpoint (`app.rate-limit.global-auth-per-minute`, 120) counts all addresses together and ignores headers. It bounds the total number of BCrypt checks on the 0.1 CPU host. Cost: a flood can also use up the global bucket and slow down real logins for a minute (accepted for a private tool).
- Measured on Render (2026-12-10, S1-5 deployed): 15 login requests sent straight to the API host, each with a different forged `X-Forwarded-For`, all passed (15 x 401, per-address limit of 10 never triggered). The same 15 requests without the header hit 429 after 11. So Render does NOT overwrite a client-supplied value: the per-address bucket protects only the normal path through Vercel, and the global bucket (`app.rate-limit.global-auth-per-minute`) plus per-account lockout are the real protection against direct calls. Also verified live: an unknown email answers 429 `TOO_MANY_ATTEMPTS` with `Retry-After: 900` on the 6th failure. Alternatives later: Tomcat `RemoteIpValve` (`native` strategy) with a trusted-proxy list, or Bucket4j.

### E7. Google sign-in (ADR-003 update, option A)
- Setup: the author creates the Google Cloud OAuth client and gives `GOOGLE_CLIENT_ID` and `GOOGLE_CLIENT_SECRET` as env variables. Scopes `openid profile email`. OIDC discovery gives the endpoints. Spring handles the state and nonce. PKCE: enable it explicitly for the authorization request if the default does not (VERIFY).
- Redirect URI (registered at Google): **changed in S1-9** to live under `/api/` so the existing Vercel rewrite (`/api/:path*`) carries it with no extra rule: start `GET /api/v1/auth/oauth2/authorization/google`, callback `https://<frontend>/api/v1/auth/oauth2/callback`. Local: `http://localhost:5173/api/v1/auth/oauth2/callback` through the Vite proxy. The redirect URI is built from `app.google.frontend-base-url`, never from the request Host header.
- **Implemented in S1-10 (rules in `GoogleLoginSuccessHandler`, checked in this order):** (1) the OIDC `email_verified` is not true: `?error=GOOGLE_EMAIL_UNVERIFIED`, nothing is created or linked (also for a known sub). (2) a user has this `google_sub`: sign in (ACTIVE only). (3) no sub match, a user has the same e-mail (case-insensitive) and `email_verified_at` is set: attach Google with the atomic `UPDATE ... SET google_sub WHERE google_sub IS NULL` (the password stays; a suspended account is refused; an account that already has ANOTHER Google account gives `?error=GOOGLE_LINK_CONFLICT`). (4) and (5) the e-mail belongs to an UNVERIFIED account, or to nobody: a NEW account is needed. `CLOSED` gives `?error=REGISTRATION_CLOSED`; otherwise the pending cookie `aw_gsignup` is set and the browser goes to `?status=invite_required` (`INVITE_ONLY`) or `?status=terms_required` (`OPEN`; consent is still needed). An unverified account is NEVER linked: whoever registered it never proved the address, so linking would hand the real owner's Google login to the attacker who knows the password (pre-hijack). It is deleted at the next step instead.
- **`POST /auth/google/invite`** (body `inviteCode` optional in OPEN, `acceptTerms` must be true; header `X-Requested-With: audio-workshop` required; cookie `aw_gsignup`): `GoogleSignupTokens` verifies the cookie (JWT, same HS256 key, audience `<jwt audience>:google-signup`, claim `purpose=google-signup`, 10 minutes; the access-token decoder rejects its audience and this decoder rejects access tokens). The e-mail and sub come ONLY from the cookie. `GoogleAccountCreator` (one transaction): consume the invite (INVITE_ONLY), refuse if the sub already exists or a VERIFIED account with the address appeared meanwhile (`GOOGLE_SIGNUP_INVALID`, invite use given back), delete an unverified account with the address (cascade removes its tokens and outbox rows), create the user (`email_verified_at` set, no password, `preferred_language` from `Accept-Language`), store the consents. Answer: 200 with the access token, `aw_refresh` cookie set and `aw_gsignup` cleared (it works once; a failed attempt such as a wrong code keeps it so the person can retry). The endpoint is rate limited (group `google-invite`) because it is a second place to try invite codes. Simultaneous submits: the unique indexes let one win, the others get `GOOGLE_SIGNUP_INVALID`.
- **Implemented in S1-9:** `GoogleOAuthConfig` (only exists when `GOOGLE_CLIENT_ID` is set; the client registration is built from `CommonOAuth2Provider.GOOGLE`, not from issuer discovery, so startup needs no network). A second `SecurityFilterChain` (`@Order(1)`, `securityMatcher("/api/v1/auth/oauth2/**")`, session `IF_REQUIRED`, PKCE added) handles the OAuth paths; the API chain (`@Order(2)`) stays stateless. The only `HttpSession` is the OAuth state; its cookie is limited to `Path=/api/v1/auth/oauth2`, `HttpOnly`, `SameSite=Lax`, 10 minutes, and the success and failure handlers destroy it. `GoogleLoginSuccessHandler` covers row 2 only (existing `google_sub`, ACTIVE) and redirects to `<frontend>/auth/callback?status=ok` with the refresh cookie; other outcomes redirect with `?error=GOOGLE_ACCOUNT_NOT_FOUND` / `ACCOUNT_SUSPENDED` until S1-10. `GoogleLoginFailureHandler` redirects with `GOOGLE_ACCESS_DENIED` or `GOOGLE_LOGIN_FAILED` and logs only the OAuth error code.
- `OAuth2LoginSuccessHandler` decision tree (principal is an `OidcUser`):

| # | Condition | Action |
|---|---|---|
| 1 | `email_verified` not true | Redirect `/auth/callback?error=GOOGLE_EMAIL_UNVERIFIED`. Create nothing. |
| 2 | A user exists with this `google_sub` | If ACTIVE, issue our tokens (refresh cookie). Redirect `?status=ok`. |
| 3 | No sub match, a user exists with the same email (case-insensitive) and `email_verified_at` is set | Link: set `google_sub`, keep the password. Issue tokens. |
| 4 | Same email exists but is unverified | Do not link. Go to the pending-signup path (step 5), flagged "replace unverified account". |
| 5 | No user | Pending signup. Set a signed cookie `aw_gsignup` (JWT with purpose, `sub`, `email`, 10 min, `HttpOnly`, `Path=/api/v1/auth/google`). Redirect `?status=invite_required`. If `registration_mode=OPEN`, create the user directly. |

- `POST /auth/google/invite` with the invite code, accepted terms and language, reading the pending cookie: validates the code atomically, then in one transaction deletes the unverified old row if flagged (C4), creates the user (`email_verified_at` set, no password), writes consents, and issues tokens. It clears the pending cookie.
- Never put tokens in a redirect URL. The frontend lands on `/auth/callback`, then calls `POST /auth/refresh` (which uses the cookie) to get its access token. After the handler runs it invalidates the HttpSession and clears the SecurityContext, so no OAuth login lingers.
- `OAuth2LoginFailureHandler`: redirects with a stable error code. Details go to the log (without tokens).
- Tests use Spring Security's test support for OIDC login (`oidcLogin()` post-processor), so Google is never called.

### E8. Roles
Enum `Role { USER, ADMIN }`. There is no `role` claim: `JwtAuthenticationFilter` reads the role from the user row on every request and sets the authority `ROLE_USER` or `ROLE_ADMIN`, so a role change applies at once to an existing token. The `/admin/**` rule (`hasRole("ADMIN")`) is in the chain.

**Implemented in S1-8:** `POST /admin/invite-codes` (body optional: `maxUses` 1-100, default 1; `expiresInDays` 1-365, default none). The code is `XXXX-XXXX-XXXX` from Crockford base32 (60 bits, no I L O U), shown once in the response, stored only as the SHA-256 of its normalized form (upper case, no spaces or dashes) so hand-typed codes work. `PATCH /me` changes `preferredLanguage` only (`ar` or `en`). Dev seed `db/dev/R__dev_seed.sql` (dev profile only): `admin@example.test` / `dev-admin-password` and invite `DEVX-0000-0000`. Tests keep the seed out through a `DynamicPropertyRegistrar`; `DevSeedTest` loads it. `@EnableMethodSecurity` plus `@PreAuthorize("hasRole('ADMIN')")` is shown once as the alternative.

## F. Clips (item f)

Clip state machine (Stage 1 states):

| From | To | Trigger |
|---|---|---|
| (none) | PENDING_UPLOAD | Reservation transaction |
| PENDING_UPLOAD | UPLOADED | Upload and validation succeeded |
| PENDING_UPLOAD | FAILED, or row removed | Upload failed, or orphan sweep |
| UPLOADED, FAILED | QUEUED | Edit submitted (FAILED re-checks quota, C8) |
| QUEUED | PROCESSING | Job claimed |
| PROCESSING | DONE | Job finished (`ck_done_has_output` holds) |
| PROCESSING | QUEUED | Retry after a transient error, or stuck recovery |
| PROCESSING | FAILED | Attempts exhausted, or a permanent error |
| any except QUEUED/PROCESSING | DELETED then row removed | User delete (D7) |

Upload `POST /clips/uploads` (multipart, bearer token):
1. Authentication happens in the filter chain before any body byte is read. A cheap pre-check rejects a missing or oversized `Content-Length` with 413.
2. Multipart config: `spring.servlet.multipart.max-file-size` and `max-request-size` slightly above 150 MB, `file-size-threshold=0` (always spool to disk), `location` set to the work dir, and `resolve-lazily=true`. With lazy resolution the controller takes `HttpServletRequest`, and the body is parsed only when the code calls `getPart("file")`. This lets us reserve quota before accepting the bytes. Alternative: Commons FileUpload streaming API (true single pass, early abort), noted as an upgrade if the Stage 0 test shows double disk writes are a problem.
3. Transaction 1 (short): lock the user row, count clips and sum `quota_bytes` where state not in (FAILED, EXPIRED, DELETED), compare with the effective limits (`users` override, else `app_settings`), insert the clip as PENDING_UPLOAD with `quota_bytes = max_output_bytes`. Commit. Also require the user to be verified.
4. Outside any transaction: copy the part stream to `WORK_DIR/uploads/<clipId>` through a counting stream that aborts above `max_upload_bytes`. Memory use stays constant (a fixed copy buffer).
5. Validate: extension allowlist (mp3, mp4, wav, m4a plus similar; the filename is display only and never a path), magic bytes (ID3 or MPEG frame sync for MP3, `RIFF....WAVE`, `ftyp` for mp4 and m4a, and so on), then `ffprobe` (JSON): at least one audio stream, duration at most `max_upload_seconds`.
6. `StorageService.put` the work file under a server-made key (`src/<uuid>`). The SDK uploads from the file with no memory buffering.
7. Transaction 2: set UPLOADED with source key, size, duration, title (sanitized original name, 200 chars). `finally` always deletes the work file. On any failure after step 3: clip marked failed or removed, quota released, storage object removed best-effort.

**S1-14 as built:** `ClipController` (`POST /clips/uploads`, `GET /clips`, `GET /clips/{id}`), `UploadService` (reserve, then ask for the part, copy bounded, `UploadRules` magic bytes, ffprobe, `storage.put`, `ClipWriter.markUploaded`; any failure runs `ClipWriter.abandon`), `ClipQueries`, `ClipResponse`, `QuotaView`. The reservation is made with placeholder names (the file name is inside the body) and the real names are set at the end. Errors: `UPLOAD_LENGTH_REQUIRED` 411, `UPLOAD_TOO_LARGE` 413, `UPLOAD_MISSING_FILE` 400, `UPLOAD_TYPE_UNSUPPORTED` 415, `UPLOAD_NO_AUDIO` and `UPLOAD_TOO_LONG` 422, `CLIP_NOT_FOUND` 404. Settings `spring.servlet.multipart.*` (lazy, spool to disk) and `app.upload.work-dir`.

Other endpoints:
- List `GET /clips`: newest first, with a hard cap of 100 rows, plus a `quota` object (`clipsUsed`, `clipsMax`, `bytesUsed`, `bytesMax`). Excludes DELETED.
- Detail `GET /clips/{id}`: owner only. Returns state, `errorCode`, durations, sizes, `expiresAt`, and the latest job's state and attempt. This is what the client polls.
- Download `GET /clips/{id}/download`: state must be DONE. Sets `Content-Type: audio/mpeg`, `Content-Disposition: attachment`, `Accept-Ranges: bytes`, with the bytes written by a `StreamingResponseBody` straight from storage (no buffering). Range: parse with `HttpRange`, support one range, answer 206 with `Content-Range`, answer 416 if unsatisfiable, ignore multi-range (answer 200). Storage does a ranged read (S3 `Range` header). No database connection is held during streaming (open-in-view is off). The browser `<audio>` element cannot send an `Authorization` header, so the SPA must fetch as a blob in Stage 1 (R7).
- Source `GET /clips/{id}/source` (added in S1-28): the uploaded file of a clip in state UPLOADED, so the edit screen can draw and play it before the first edit. Owner only (another user's clip is 404), any other state is 409 `CLIP_NOT_READY`, one range is supported like `/download`, `Content-Type` comes from the upload's extension (wav, mp4 or m4a, else mpeg), always `attachment`.
- Delete `DELETE /clips/{id}`: step 1 in a transaction: owner check, reject with 409 `CLIP_BUSY` if QUEUED or PROCESSING, set state DELETED and `quota_bytes=0`. Step 2: delete the source and output objects (tolerate not-found). Step 3: delete the row. The orphan sweep finishes any DELETED row that still has keys, so a crash is safe.
- **S1-15 as built:** `ClipDownloads` (`plan` = short read-only transaction, `send` = the copy; `choose` is the pure range decision), `ClipDeleter` plus the two transactions in `ClipWriter` (`markDeleted`, `removeRow`). Delete answers 200 `{code: CLIP_DELETED, message}` (localized by `ApiMessages`), not 204; a clip that is PENDING_UPLOAD, QUEUED or PROCESSING gives 409 `CLIP_BUSY`; a clip that is not DONE cannot be downloaded (409 `CLIP_NOT_READY`). `JwtAuthenticationFilter` now also runs on the async dispatch that a streamed body needs.
- Edit `POST /clips/{id}/edits` (in `editing`): see part G.

## G. Jobs and editing (item g)

### G1. Job state
| From | To | By | Note |
|---|---|---|---|
| (none) | QUEUED | `EditService` | Same transaction sets the clip QUEUED. The unique index guards a double submit. |
| QUEUED | PROCESSING | `JobQueue.claim` | `attempts+1`, `locked_at`, `locked_by` (instance id plus boot id), `started_at` |
| PROCESSING | DONE | `EditJobHandler` | The fenced UPDATE |
| PROCESSING | QUEUED | failure policy or recovery | `run_after = now + back-off` (30 s, 2 min, 10 min) |
| PROCESSING | FAILED | failure policy or recovery | After `max_attempts` or a permanent error |
| QUEUED | CANCELLED | not offered in Stage 1 | The state exists in the schema only |

### G2. The queue and the executor
- Claim: one short transaction. A native query selects the next row (`state='QUEUED' AND runner='APP' AND run_after <= :now`, ordered by `run_after, id`, `LIMIT 1`, `FOR UPDATE SKIP LOCKED`), then updates it to PROCESSING, then commits. The time `:now` comes from the `Clock` bean, so tests control it.
- Bounded executor: a `ThreadPoolTaskExecutor` named `jobExecutor` with core = max = N (config, default 1), no queue. A `Semaphore` with N permits sits in front of it. The poller acquires a permit before it claims, and releases it in `finally`. So the app never claims more jobs than it can run.
- The poller (`@Scheduled(fixedDelay)` on the single scheduler thread) does only claim and dispatch, so it stays fast.
- Neon cost: polling every 2 s keeps Neon awake and burns free compute hours (VERIFY). Chosen: wake the poller from an `AFTER_COMMIT` event when a job is queued, poll once at startup, and run a slow fallback poll (prod: 5 minutes, config). Retries and recovery use the fallback.
- Single-instance assumption: at startup, any APP-runner job in PROCESSING locked by another boot id is re-queued.
- Shutdown: Boot graceful shutdown. On `ContextClosedEvent`, `ProcessExecutor` kills tracked child processes. FFmpeg does not die with the JVM by itself.
- Virtual threads are not used for the job executor (CPU-bound, must be bounded).

**S1-16 as built:** migration `V6__edit_jobs.sql` (the full designed table, indexes and CHECKs), `com.split.editing`: `EditJob`, `EditJobState/Type/Runner`, `EditJobRepository.lockNextDue` (native, `FOR UPDATE SKIP LOCKED`), `JobQueue.enqueue(ownerId, clipId)` and `claim(workerId)` returning `ClaimedJob`, `JobQueued` event, `EditingErrorCode.JOB_ALREADY_ACTIVE` (409). `ClipRepository` became public so `editing` can use it. The poller, executor and handler are S1-17.

**S1-17 as built:** `JobRunner` (permits + bounded `job-` executor, one claiming `job-poller-` thread, wakes on `JobQueued`, at startup after 15 s, and every `app.jobs.poll-interval` = 5 min), `EditJobHandler` (no transaction; downloads the source, calls `EditEngine`, uploads `out/<uuid>`, fenced completion), `JobStateWriter` (fenced `complete` and `fail`), `EditEngine` port with `UnavailableEditEngine` until S1-18, `WorkerIdentity` (`host-bootId`). Settings: `app.jobs.threads` (1), `app.jobs.auto-run` (false in tests), `app.jobs.poll-interval`. Stuck-job recovery stays in S1-21.

### G3. What the job handler does (no transaction open during FFmpeg)
1. Claim transaction (clip becomes PROCESSING in the same transaction).
2. Short read transaction: load clip data.
3. Download the source object to `WORK_DIR/jobs/<jobId>/in`.
4. `EditEngine.render` runs FFmpeg (no database connection held; this is tested, see part K).
5. Verify the output with ffprobe: mp3, 44.1 kHz, 2 channels, about 192 kbps, duration above 0 and within 1 s of the expected value.
6. Upload to storage under a new key `out/<uuid>`.
7. Completion transaction (fenced): job DONE, clip DONE with `output_key`, sizes, duration, `ops`, `ops_version`, `done_at`, `expires_at = done_at + retention_days`, `quota_bytes = real size`. If 0 rows match, delete the output object and stop.
8. After commit: delete the source object. If it fails, `source_key` stays and the sweep retries (C6). Clear `source_key` once deleted.
9. `finally`: delete the work directory.

Failure policy (`JobFailurePolicy`): permanent (bad input, ffmpeg decode error, invalid ops): FAILED at once. Transient (storage I/O, timeout, unknown): retry until `max_attempts`, then FAILED. FAILED sets the clip FAILED with `error_code` and `quota_bytes=0`, and keeps the source so the user can retry.

### G4. EditEngine port and the first operations
- Port: `EditEngine.render(EditRequest(inputPath, outputPath, operations, timeout))` returns `EditResult(durationMs, sizeBytes)`. The adapter `FfmpegEditEngine` uses a pure `FfmpegCommandBuilder` (easy to unit test) and the `ProcessExecutor`.
- Argument list (conceptual, one `List<String>`, never a shell string): quiet banner and log level, `-nostdin`, overwrite, input path, `-vn` (drop video), a map for the first audio stream, strip metadata, seek and duration for trim, sample rate 44100, 2 channels, `libmp3lame`, `-b:a 192k`, output path. No user text ever enters the list. Only numbers from the validated model and server-made paths do. VERIFY that this FFmpeg build has `libmp3lame`.
- Convert only: `ops=[]`. Trim: `Trim(startMs, endMs)`.
- Typed model: sealed interface `Operation` with record `Trim`, written to JSON with a `type` discriminator, stored as JSONB with `ops_version=1`. A change in shape means a new `ops_version` and a reader for old ones.
- `OperationValidator`: at most N ops (config); `0 <= start < end <= source duration`; the minimum result length is 1 s. The fixed order rule (trim, speed, fade, volume, normalize, limiter, per system-design) is checked here, so later operations drop in.
- Exact FFmpeg seek behavior (input seeking versus output seeking) must be tested on the fixtures (R9).

**S1-18 as built:** `FfmpegCommandBuilder.convert` (pure; `-vn -map 0:a:0 -map_metadata -1 -ar 44100 -ac 2 -c:a libmp3lame -b:a 192k`), `FfmpegEditEngine` (probes the source, runs FFmpeg with `app.ffmpeg.edit-timeout-seconds` = 300, probes the result: mp3, 44.1 kHz, stereo, duration within 1 s). Codes: `EDIT_FAILED`, `EDIT_TIMEOUT`, `OUTPUT_INVALID`, `ENGINE_NOT_INSTALLED`; the handler adds `OUTPUT_TOO_LARGE` (size over `max_output_bytes`, checked before upload). The engine port and `UnavailableEditEngine` placeholder are replaced.

**S1-19 as built:** `POST /api/v1/clips/{id}/edits` (`EditController`, body `EditRequest{ops}`, 202 with the clip). `Operation` (sealed, `@JsonTypeInfo type`) with `Trim(startMs, endMs)`; `OperationValidator` (max 10 operations, one Trim, `0 <= start < end <= length`, result at least 1 s; errors `EDIT_INVALID_RANGE`, `EDIT_TOO_SHORT`, `EDIT_TOO_MANY_OPERATIONS`, `EDIT_DUPLICATE_OPERATION`, all 422). `JobQueue.enqueue(owner, clip, ops)` accepts UPLOADED or DONE; from DONE the earlier result becomes the source (`Clip.beginReedit`), the quota reserves old size plus room (`QuotaService.ensureRoomFor`), and a failed run restores DONE with the old result (`restoreAfterFailedReedit`). `clips.ops` (jsonb, read and written as text) and `ops_version = 1` are mapped. `EditEngine.render(source, workDir, EditPlan)`; `FfmpegCommandBuilder.build` uses `-ss/-t` after the input when it re-encodes and `-c copy` before the input when the source is already the standard MP3 and the only operation is the trim. Settings: `app.edits.max-operations`, `app.edits.min-result-ms`.

### G5. ProcessExecutor (platform)
- Takes a `List<String>`, a working directory, a timeout and a stdout mode (discard, or capture up to 1 MB for ffprobe JSON).
- Built with `ProcessBuilder`: a cleared environment with only a safe `PATH`. Stdin is closed immediately, and `-nostdin` is passed as well.
- A separate thread drains stderr continuously into a ring buffer (last about 8 KB). This is essential: if nobody reads stderr the pipe fills up and FFmpeg blocks forever. This is the classic ProcessBuilder trap.
- `waitFor(timeout)`. On timeout: `process.descendants()` are killed forcibly, then the process itself, then a short wait. Returns `ProcessResult(exitCode, timedOut, stderrTail, stdout)`.
- Tracks live processes so the shutdown hook can kill them. The Docker image runs as a non-root user, so a bad FFmpeg run cannot touch system files.

**S1-13 as built:** `com.split.platform.ProcessExecutor` (`run(command, workDir, timeout, stdoutLimitBytes)` returns `ProcessResult(exitCode, timedOut, stderrTail, stdout, stdoutTruncated)`; throws `ProcessExecutionException` when the program cannot start), `RingBuffer`; `com.split.media`: `MediaProbe` port, `FfprobeMediaProbe`, `MediaInfo`, `MediaProbeException(notInstalled)`. Settings `app.ffmpeg.*` (limitation L38). Fixtures in `src/test/resources/fixtures/audio/`. CI installs ffmpeg and sets `REQUIRE_FFMPEG=true`.

**S1-20 as built:** `JobFailurePolicy` (PERMANENT: `EDIT_FAILED`, `OUTPUT_INVALID`, `OUTPUT_TOO_LARGE`, `SOURCE_MISSING`; `EDIT_TIMEOUT` max `app.jobs.timeout-max-attempts` = 2; everything else transient up to the job's `max_attempts` = 3; delays `app.jobs.retry-delays` = PT30S,PT2M,PT10M). `JobStateWriter.fail` returns `FailResult(FENCED|RETRY|FAILED)`: a retry is a fenced `requeueOwned` (job and clip QUEUED, `run_after` later, unlocked); the handler then publishes `JobRescheduled` and `JobRunner` wakes at the due time. The engine reports exit codes of 128 or more as `EDIT_CRASHED`; storage errors become `STORAGE_ERROR` (transient) or `SOURCE_MISSING` (final). `POST /clips/{id}/edits` also accepts a FAILED clip that still has its source, with the quota checked again.

**S1-21 as built:** `JobRunRecorder` (V7 `job_runs`, upsert, catches exceptions), `StuckJobRecovery` (startup: PROCESSING with another boot id; every 5 min: `locked_at` older than `app.jobs.stuck-after` = 15 min; goes through `JobStateWriter.fail` with code `JOB_LOST`, so retry or FAILED by the same policy), `OrphanSweeper` (every 15 min and at startup: PENDING_UPLOAD 2 h, UPLOADED 24 h, FAILED 7 days after the last job, DELETED rows, DONE with a leftover `source_key`; guarded UPDATE to DELETED, then files, then row), `WorkDirCleaner` (startup), `HousekeepingJob` now reports to `job_runs`. After a successful edit `source_key` is cleared only after the object is deleted. `app.sweep.enabled=false` in tests. **Agreed order of the remaining work:** S1-21, S1-24 (speed, fade, volume, normalize; not optional), S1-22, S1-23, then the frontend.

**S1-22 as built:** prod profile logs JSON (`logging.structured.format.console=logstash`); `AccessLogFilter` writes one `request method path-template status durationMs userId` line per call (health at DEBUG, query string never); `JwtAuthenticationFilter` puts `userId` in the MDC (removed in `finally`) and in a request attribute; `DependencyHealth` adds `ffmpeg` (checked once) and `storage` (cached 60 s) as DEGRADED-not-DOWN indicators in the group `/actuator/health/dependencies`, so the main health still depends on the database only; `JobRunner` logs `queue_status` on its poll and the handler logs `durationMs` on `job_done`; `org.hibernate.orm.core` pinned to INFO; `NoSecretsInLogsTest`. Metrics are not built (L70).

**S1-23 as built:** `ArchitectureTest` (ArchUnit 1.4.1: no cycles between features; allowed dependencies per feature written in the test; controllers use no repository or entity and are not transactional; only `com.split.clip`, `JobQueue` and `JobStateWriter` use `ClipRepository`; no field injection, standard streams, `java.util.logging` or generic exceptions; found `MeController` using `UserRepository`, fixed with `MeService`), `MessageKeysTest` (placeholders, scripts, duplicates), `DockerfileTest` (static checks), a `docker` CI job (builds the image, runs `ffmpeg` and `ffprobe`, checks the user id).

**S1-24 as built:** sealed `Operation` now has `Trim`, `Speed` (0.5 to 2.0), `Fade` (inMs, outMs), `Volume` (-40 to +20 dB) and `Normalize` (no settings); each at most once, any order in the request. `OperationValidator` checks them in the fixed order and returns the length after trim and speed; fades must fit inside that length. `FfmpegCommandBuilder.filters` writes the chain in the fixed order `atempo, afade in, afade out, volume (+ alimiter 0.95 if the boost is above 0 and there is no normalize), loudnorm I=-16 TP=-1.5 LRA=11`; the trim stays `-ss/-t`. Copy mode is used only for a lone trim of a standard MP3. New error codes `EDIT_INVALID_SPEED`, `EDIT_INVALID_FADE`, `EDIT_INVALID_VOLUME` (422, both languages).

**S1-25 as built:** `DELETE /api/v1/me` with `{"confirmation": ...}` answers 204. An account with a password confirms with the current password (not counted as a failed login, L80); a Google-only account confirms by typing its own e-mail (any case). A last active administrator gets 409 `LAST_ADMIN`. `AccountDeletionSteps.begin` (one transaction, row locked) checks the confirmation, sets the status DELETING (new in V8) and revokes all refresh tokens; then `AccountDeletionService` calls every `AccountDataEraser` (`user` defines it, `clip` implements `ClipAccountEraser`: source and result objects of every clip, including DELETED rows) with no transaction open; then `removeRow` deletes the user and the database cascades. If anything after the first step fails, the account stays DELETING and `AccountDeletionRecovery` (startup and every 15 minutes, deletions older than 10 minutes) finishes it. A job running at that moment is harmless: its completion is fenced out and it deletes its own output (S1-20).

### G6. Stuck-job recovery
Scheduled every 5 minutes (config) and at startup: select `PROCESSING` APP jobs with `locked_at` older than the job time limit plus a margin (default 15 minutes). Each is re-queued (if `attempts < max_attempts`) or failed, one transaction per job. The fenced completion handles a thread that was only slow.

## H. Error envelope (item h)

- Response shape (a short snippet, the contract):
```
{ "code": "CLIP_NOT_FOUND", "message": "<translated>", "requestId": "...",
  "fieldErrors": [ { "field": "email", "code": "validation.email", "message": "<translated>" } ] }
```
  Alternative: RFC 9457 `ProblemDetail` with extra members. Chosen: our own record, because ADR-013 describes exactly "code plus message". The handler class extends `ResponseEntityExceptionHandler` and overrides its body building, so Spring's own errors (bad JSON, wrong method, upload too big, 404 no route) also use the envelope.
- Codes: an `ErrorCode` interface (code string, HTTP status, message key) in `platform`. Each feature has its own enum implementing it (`AuthErrorCode`, `ClipErrorCode`, `EditErrorCode`, `CommonErrorCode`). Domain code throws `ApiException(errorCode, args)`. Codes are stable strings, never reworded.
- Messages: `messages.properties` (English, the default) and `messages_ar.properties`, plus `spring.messages.fallback-to-system-locale=false`. UTF-8 is the Boot default. Parameters use `{0}` placeholders.
- Language choice (ADR-013 order): the saved preference first, then `Accept-Language`. The saved preference arrives as the `lang` claim in the access JWT (no database hit). A custom `LocaleResolver` reads it and falls back to `Accept-Language`, limited to `ar` and `en`. A preference change takes effect after the next token refresh (at most 15 minutes, D8). Errors thrown by the security filters (no user yet) use the request's `Accept-Language`.
- Validation: Bean Validation annotations on request records, with message keys such as `validation.required` instead of English text. The handler turns each violation into a `fieldErrors` entry whose `code` is that key. 
- Status map: 400 malformed or validation, 401 not authenticated, 403 not allowed (role) or unverified email, 404 missing or not yours, 409 conflict (duplicate, active job, busy, quota, optimistic lock), 413 too big, 415 wrong type, 422 well-formed but invalid (no audio, bad invite), 429 limits, 502 and 503 integrations.
- Unexpected exceptions: log with the request id, answer 500 `INTERNAL_ERROR` with no detail.
- Parity checks in tests: every enum entry has a key in both message files, and both files have identical key sets (ADR-013 CI action).

## I. Ports and adapters (item i)

| Port | Methods (in prose) | Adapters | Notes |
|---|---|---|---|
| `StorageService` | `put(key, file, contentType)`, `open(key)`, `openRange(key, offset, length)`, `delete(key)` (not found is fine), `exists(key)` | `S3StorageService` (AWS SDK v2: MinIO with path-style and an endpoint override, R2 with region `auto`), `LocalDiskStorageService` (tests; rejects keys containing `..` or starting with `/`) | Selected by `app.storage.type`. Newer SDK versions add default checksums that some S3-compatible stores reject, so set "calculate only when required" (VERIFY on R2). Use the sync client and file-based request bodies, never byte arrays. One abstract contract test runs against both adapters. |
| `MailSender` | `send(OutgoingMail(to, subject, body))` | `SmtpMailSender` (Spring `JavaMailSender`, Mailpit in dev), `HttpApiMailSender` (`RestClient` with timeouts, prod, D4) | Render's free tier may block SMTP ports (ADR-004 note), which is why prod uses HTTP. Subject and body come from `MessageSource` with the user's language, in plain text (D6). Links point to the frontend. |
| `Clock` | JDK `java.time.Clock` bean | `Clock.systemUTC()`, a fixed clock in tests | Services never call `Instant.now()` directly. |
| `EditEngine`, `MediaProbe` | see G and F | `FfmpegEditEngine`, `FfprobeMediaProbe` | Fake engine in job tests. |

## J. Scheduled tasks, Stage 1 only (item j)

Setup: `@EnableScheduling`, scheduler pool size 2. Each task is wrapped by `JobRunRecorder`, runs once at startup (after `ApplicationReadyEvent`) as catch-up, and processes in batches (for example 100 per run) with one transaction per item.

| Task | Interval | Catch-up query | Action |
|---|---|---|---|
| `OrphanUploadSweeper` | 15 min | (a) `PENDING_UPLOAD` older than 2 h. (b) `UPLOADED` older than 24 h. (c) `FAILED` older than 7 days (D7). (d) `DELETED` rows that still have keys. (e) `DONE` rows whose `source_key` is not null. | Delete objects first (tolerate not-found), then the row, or clear `source_key` for (e). Each UPDATE or DELETE is guarded by the expected state. |
| `StuckJobRecovery` | 5 min | `PROCESSING` older than the limit | See G6 |
| `HousekeepingJob` (implemented; replaces `TokenCleanup`, every 6 h) | `refresh_tokens` expired more than 7 days ago, `email_tokens` expired or used more than 7 days ago | Batched deletes |

The host sleeps, so a task may run late or skip an interval. Because every query is "everything due" and not "since last run", a late run gives the same result. Unverified accounts that never verify are not removed in Stage 1 (R5).

## K. Testing strategy (item k)

| Level | What | Tools |
|---|---|---|
| Unit | `FfmpegCommandBuilder`, `OperationValidator`, `JobFailurePolicy`, `TokenHasher`, `FileValidator` magic bytes, state transitions, `Range` parsing | JUnit 5, AssertJ, Mockito, fixed `Clock` |
| Web slice | Controllers, validation, error envelope, Arabic and English messages, security rules | `@WebMvcTest`, `MockMvc`, `spring-security-test` |
| Data slice | Repositories, constraints, migrations, `ddl-auto=validate` passing | `@DataJpaTest` with Testcontainers PostgreSQL (`@ServiceConnection`). Not an in-memory DB: partial indexes and `SKIP LOCKED` need real PostgreSQL. |
| Constraint tests | For each key rule, try to break it: duplicate lower-case email, `ck_done_has_output`, two active jobs for one clip, `used_count > max_uses`, enum vs CHECK parity | Testcontainers |
| Integration | Register, verify, login, refresh, reuse, reset (fake `MailSender` records the mail), Google (`oidcLogin`), upload to download | `@SpringBootTest` with a Testcontainers DB and the local storage adapter |
| Ownership | For every `/clips/{id}` route, user B uses user A's clip id. The expected answer is 404 with a body identical to a random id. A matrix test iterates the routes. | `@SpringBootTest` |
| Quota race | 8 threads reserve at once with a limit of 3. Exactly 3 succeed. This must not be `@Transactional` (the test needs real commits), so it cleans up itself. | `@SpringBootTest`, `ExecutorService`, `CountDownLatch` |
| Claim concurrency | 20 jobs, 4 claimers: each job is claimed exactly once. Double submit gives one active job. | Same |
| Job flow | A fake `EditEngine` that blocks. While it runs, a test asserts the DB connection count stays at the idle level (proves no open transaction). Fenced completion after recovery discards the result. | Hikari pool metrics |
| FFmpeg | Tiny fixtures (1 to 3 s): mp3, wav, m4a, mp4 with video, mp4 with no audio stream, corrupt file, a text file named `.mp3`. Assertions via ffprobe: codec, 44.1 kHz, stereo, 192 kbps, trim duration. Timeout test with a Java helper that sleeps (portable, since the author uses Windows). | `@Tag("ffmpeg")`, skipped when the binary is missing (`Assumptions`) |
| Storage contract | One abstract test for both adapters | Local disk and the MinIO container |
| Architecture | Dependency table (part A), no `findById` on clips outside `ClipSystemAccess`, no `@Transactional` in `web` | ArchUnit |
| i18n | Key parity, every error code has both messages | Plain JUnit |
| Logs | No token, password or invite code appears in captured logs during the auth flows | `OutputCaptureExtension` |

Each task in the build sequence names its own tests. Windows note: Testcontainers needs Docker Desktop running.

## M. Class catalog (what, why, which concept, what they ask)

Layers are written in the package column. Interview questions are the typical ones.

### platform

| Class | Plain purpose | Concept | Interview question |
|---|---|---|---|
| `AudioWorkshopApplication` | Starts the app | `@SpringBootApplication` = `@Configuration` + `@EnableAutoConfiguration` + `@ComponentScan` | What does `@SpringBootApplication` do? How does auto-configuration decide? |
| `AppProperties` family (records) | Typed settings and secrets | `@ConfigurationProperties`, `@Validated`, relaxed binding | `@Value` vs `@ConfigurationProperties`? |
| `ClockConfig` | Provides the `Clock` bean | `@Configuration`, `@Bean` | `@Component` vs `@Bean`? Why inject a clock? |
| `LimitsService`, `AppSetting`, `AppSettingRepository` | Reads typed limits from `app_settings`, cached 30 s | Spring Data repository, simple caching | How would you change config without a restart? |
| `ErrorCode`, `ApiException`, `ApiError`, `GlobalExceptionHandler` | One error format | `@RestControllerAdvice`, `@ExceptionHandler`, `ResponseEntityExceptionHandler` | Why can't an advice catch filter exceptions? |
| `RequestIdFilter` | Adds a request id to logs and responses | `OncePerRequestFilter`, MDC | Filter vs interceptor? |
| `UserAwareLocaleResolver`, `MessageSource` config | Picks `ar` or `en` | `LocaleResolver`, `MessageSource`, `Accept-Language` | How does Spring pick the locale? |
| `JwtService` | Creates and verifies access tokens | JWT structure, signing | Is a JWT encrypted? How do you revoke one? |
| `JwtAuthenticationFilter` | Turns a bearer token into a logged-in user | Filter chain, `SecurityContextHolder` | Where does the SecurityContext live per request? |
| `AuthUser` | The authenticated principal | `@AuthenticationPrincipal` | Principal vs authorities? |
| `ApiAuthenticationEntryPoint`, `ApiAccessDeniedHandler` | JSON 401 and 403 | Security exception handling | 401 vs 403? |
| `CorsConfig` | Browser cross-origin rules | CORS, preflight | Why does the browser send OPTIONS? |
| `RateLimiter`, `RateLimitFilter` | Slows request floods | Filters, Caffeine | Where should rate limits live? |
| `StorageService` plus adapters, `StorageKeys` | Hides where files live | Port and adapter, `@ConditionalOnProperty` | Why interfaces here? How to avoid path traversal? |
| `MailSender` plus adapters | Hides how mail leaves | Same, `JavaMailSender`, `RestClient` | SMTP vs HTTP API? |
| `ProcessExecutor`, `ProcessResult` | Runs external programs safely | `ProcessBuilder`, threads, timeouts | How do you avoid deadlock reading process output? How do you stop command injection? |
| `JobRunRecorder`, `JobRun` | Records scheduled-task results | `@Transactional`, upsert | Idempotent upsert? |
| `AsyncConfig`, `SchedulingConfig`, `MdcTaskDecorator` | Executors for mail and scheduling | `@EnableAsync`, `@EnableScheduling`, `TaskDecorator` | What thread runs `@Async`? Why is MDC lost? |
| `HealthIndicators` | Custom health checks | Actuator | Liveness vs readiness? |

### user

| Class | Plain purpose | Concept | Interview question |
|---|---|---|---|
| `User`, `Role`, `UserStatus` | The account row | `@Entity`, `@Enumerated(STRING)` | Why not ORDINAL? Why no setters everywhere? |
| `UserRepository` | Finds users, locks the user row for quota | Spring Data derived queries, `@Lock(PESSIMISTIC_WRITE)` | How does a derived query get built? |
| `UserService` | Profile, language, create user | `@Service`, `@Transactional` | What does `@Transactional` really do (proxy)? Why does self-invocation break it? |
| `MeController`, `MeResponse`, `UserMapper` | `/me` | `@RestController`, records | `@Controller` vs `@RestController`? |
| `AccountDataEraser`, `AccountDeletionService` | Erase all data of a user | Dependency inversion, injecting `List<Interface>` | Why not call clip code directly? |

### identity

| Class | Plain purpose | Concept | Interview question |
|---|---|---|---|
| `AuthController` + request and response records | Register, login, refresh, logout, verify, reset endpoints | `@RequestBody`, `@Valid`, `ResponseEntity` | `@Valid` vs `@Validated`? |
| `RegistrationService` | Register in one transaction | Transaction boundary, rollback rules | Which exceptions roll back by default? |
| `LoginService`, `LoginAttemptService` | Check password, count failures | `PasswordEncoder`, `REQUIRES_NEW` | Why store a failure counter in its own transaction? |
| `RefreshTokenService`, `RefreshCookieFactory` | Rotation, reuse detection, cookie | Row locking, `ResponseCookie` | How do rotating refresh tokens work? What if a token is stolen? |
| `EmailVerificationService`, `PasswordResetService` | Single-use tokens | Atomic UPDATE, `@TransactionalEventListener(AFTER_COMMIT)` | Why send mail after commit? |
| `GoogleSignInService`, `OAuth2LoginSuccessHandler`, `OAuth2LoginFailureHandler`, `GoogleSignupController` | The Google flow | OAuth2, OIDC, Authorization Code | Explain the Authorization Code flow. What is `state`? Why link by verified email only? |
| `InviteCodeService`, `InviteCode` | Code gate | Atomic conditional UPDATE | How do you avoid two people using the last use? |
| `TokenHasher`, `SecureTokenGenerator` | SHA-256 and random tokens | `SecureRandom`, hashing | Why hash a token and not BCrypt it? (High-entropy random tokens do not need slow hashes.) |
| `RefreshToken`, `EmailToken`, `UserConsent` and repositories | Rows | `@Entity`, `@ManyToOne(LAZY)` | What is the N+1 problem? What is LAZY? |
| `SecurityConfig` | Builds both filter chains | `SecurityFilterChain` bean, `@Order`, `securityMatcher` | How does Spring pick a chain? What order are filters in? |
| `TokenCleanupTask` | Daily cleanup | `@Scheduled` | What if two instances run? |

### clip

| Class | Plain purpose | Concept | Interview question |
|---|---|---|---|
| `Clip`, `ClipState`, `ClipRepository` | The clip row, `findByIdAndOwnerId` | `@Version`, lazy owner | Optimistic vs pessimistic locking? |
| `QuotaService` | Reserve quota with the user row locked | `@Transactional`, `FOR UPDATE` | How do you prevent a race that exceeds a limit? |
| `UploadController`, `UploadService`, `FileValidator`, `MediaProbe` and `FfprobeMediaProbe` | Streaming upload and validation | Multipart handling, streams | How do you handle a 150 MB upload without memory? Why check magic bytes? |
| `ClipController`, `ClipQueryService`, `ClipMapper` | List and detail | Projections, DTOs | Why not return entities? |
| `DownloadController`, `DownloadService` | Streaming and Range | `StreamingResponseBody`, `HttpRange`, 206/416 | What is HTTP Range and who uses it? |
| `ClipDeleteService` | Three-step delete | Idempotence, order of operations | Why delete the file before the row? |
| `ClipLifecycleService` | State changes used by editing | Guarded transitions | Where do you keep state-machine rules? |
| `ClipSystemAccess` | The only place that loads clips by bare id, for the job code | Guard rails, ArchUnit | How do you stop an IDOR bug? |
| `OrphanUploadSweeper` | Cleanup | `@Scheduled`, catch-up | How do you make a scheduled job safe after downtime? |
| `ClipErrorCode` | Stable error codes | Enum with interface | |

### jobs and editing

| Class | Plain purpose | Concept | Interview question |
|---|---|---|---|
| `EditJob`, `JobState`, `JobType`, `JobRunner`, `EditJobRepository` | The queue row | `@Entity`, native query | Why a DB table as a queue? |
| `JobQueue` | `enqueue` and `claim` | `FOR UPDATE SKIP LOCKED` | What does SKIP LOCKED do? What if two workers run? |
| `JobPoller`, `JobExecutorConfig` | Poll, permits, dispatch | `@Scheduled`, `ThreadPoolTaskExecutor`, `Semaphore` | Why bound the pool? What is backpressure? |
| `JobHandler` (interface) | What the jobs package calls | Dependency inversion | Why does jobs not know editing? |
| `JobFailurePolicy`, `StuckJobRecovery` | Retry, back-off, recovery | State machines | At-least-once vs exactly-once? |
| `EditController`, `SubmitEditRequest`, `EditService` | Queue an edit | Validation, unique-index conflict mapping | What happens to a transaction when a constraint is violated? |
| `Operation`, `Trim`, `OperationValidator` | Typed operation model | Sealed types, Jackson polymorphism | Why not accept free-form FFmpeg options? |
| `EditEngine`, `FfmpegEditEngine`, `FfmpegCommandBuilder` | Runs FFmpeg | Port and adapter | How do you test code that calls an external binary? |
| `EditJobHandler` | Orchestrates part G3 | Short transactions | Why no transaction during FFmpeg? |

## Build sequence (items m and n)

Each task is a few hours (the author has about 2 h a day, so most are 2 to 4 days). "Teach first" is the concept to explain before coding. Do not start a task until its done condition for the previous one holds.

| # | Task | Teach first | Done when |
|---|---|---|---|
| S0-1 | Project from start.spring.io, Maven wrapper, `GET /api/v1/ping`, profiles dev and prod, one `@ConfigurationProperties` record with validation | Maven basics, Spring container and DI, `@SpringBootApplication`, `@RestController`, profiles, `@ConfigurationProperties` | `./mvnw verify` green. `ping` returns JSON. A different value shows per profile. Missing required property stops startup with a clear message. One `@WebMvcTest`. |
| S0-2 | Docker Compose (postgres, minio, mailpit, app profile), `.env.example`, Actuator `/health` with a DB check | DataSource, Hikari, Docker basics, Actuator | `docker compose up` shows all healthy. `/health` is UP. Stopping postgres turns it to 503. `.env` is ignored by git. |
| S0-3 | Flyway V1, `User` entity and repository, `ddl-auto=validate`, Testcontainers base class | JPA, entity mapping, Flyway, `@DataJpaTest`, Testcontainers | App starts only if the schema matches. Renaming a column on purpose fails startup (demo). Constraint tests for the unique lower-case email and `ck_users_has_credential` pass. |
| S0-4 | Cookie and rewrite spike: a throwaway endpoint, a tiny page on Vercel with a rewrite, deployed API | Cookies (HttpOnly, Secure, SameSite), CORS, reverse proxy, forwarded headers | The six checks in E4 are answered in writing. ADR-003 updated with option A or B. |
| S0-5 | Dockerfile with FFmpeg (non-root), deploy, run a manual 10-minute trim, record memory and time | Docker multi-stage, JVM memory flags | RAM numbers and the sleep and wake behavior are recorded in the docs. The decision on the host is made or flagged (R1). |
| S1-1 | Error envelope, `MessageSource` en and ar, validation, `@RestControllerAdvice`, locale resolver (header only for now) | Exception handling, Bean Validation, i18n | One endpoint returns the same error code in English and Arabic by header. Key-parity test passes. |
| S1-2 | Registration (no mail yet): DTOs, `RegistrationService`, invite consumption, consents, BCrypt, permissive security | `@Service`, `@Transactional` (proxy, rollback), Spring Security basics (what the starter does by default), `PasswordEncoder` | Register works with a valid invite. Used or invalid invites fail. A duplicate email gives 422 `REGISTRATION_REJECTED` (vague message, invite not consumed). No password hash in any response or log. The invite race test passes. |
| S1-3 | Security filter chain, login, access JWT, `/me`, JSON 401 and 403 | Filter chain, `SecurityContext`, stateless, `OncePerRequestFilter`, JWT | `/me` works with a token, 401 without. A tampered or expired token gives 401. Default deny is proven by a test. |
| S1-4 | V2, refresh tokens, rotation, reuse detection, logout, cookie, CORS | Cookies, CORS, `REQUIRES_NEW`, row locking | Rotate works. Replay of an old token revokes the family and the new token stops working too. A test proves the revoke survives the 401. Cookie flags correct. |
| S1-5 | Login lockout, per-IP rate limiter, timing equalization | Filters again, Caffeine, atomic UPDATE | Five bad passwords lock the account. The counter survives the failed request. The IP limiter returns 429 with `Retry-After`. |
| S1-6 | `MailSender` port, Mailpit adapter, after-commit async mail, verification and resend | `@TransactionalEventListener`, `@Async`, `JavaMailSender`, `MessageSource` with arguments | Registering sends an Arabic mail visible in Mailpit. Verify works once and fails the second time. An unverified login gives 403. A mail failure does not fail registration. |
| S1-7 | Password reset | Atomic single-use tokens, no-enumeration responses | Reset works end to end. Old refresh tokens die. The same answer is returned for known and unknown emails. |
| S1-8 | Roles, `POST /admin/invite-codes`, `PATCH /me` language with the `lang` claim, dev seed | Authorities, `hasRole`, method security | A USER gets 403 on the admin route, an ADMIN gets 201. Language preference changes the error language after refresh. |
| S1-9 | Google part 1: oauth chain, `oauth2Login`, success handler for existing `google_sub` users | OAuth2 and OIDC, Authorization Code flow, why the session, two chains | A real Google login for a hand-inserted user lands on the frontend with a refresh cookie and no token in the URL. |
| S1-10 | Google part 2: linking rule, unverified account rule, pending signup cookie, invite step, failure handler | Account-linking security (pre-hijack attack), signed cookies | Tests cover: verified link, unverified replace, new user needs invite, unverified Google email refused, denial redirect. |
| S1-11 (done) | `Clock`, `StorageService` port, local and S3 adapters, contract test | Ports and adapters, `@ConditionalOnProperty`, AWS SDK | The contract test passes on local disk and on MinIO. Keys with `..` are refused. |
| S1-12 (done) | V5, `Clip` entity, `QuotaService`, race test | Pessimistic locking, `@Version`, isolation levels | The quota race test passes repeatedly (run it 20 times). `ck_done_has_output` has a failing-insert test. |
| S1-13 | `ProcessExecutor`, ffprobe wrapper, audio fixtures | `ProcessBuilder`, streams, threads, process trees | Probe results are right for every fixture. A hanging child is killed within the timeout (no leftover process). A noisy-stderr test does not deadlock. |
| S1-14 | Upload endpoint, validation, list and detail | Multipart, streaming, `HttpServletRequest`, projections, `open-in-view=false` | 150 MB upload works with a small heap (set the heap low in the test). Wrong type and no-audio files rejected. A cut upload leaves no work file and no quota leak. |
| S1-15 | Download with Range, delete | `StreamingResponseBody`, `HttpRange`, status 206 and 416 | `curl -r` returns 206 with the right bytes. Delete frees quota. The ownership matrix test passes for all clip routes. |
| S1-16 | V4, `EditJob`, `JobQueue` enqueue and claim, wake-up event | `SKIP LOCKED`, native queries, events | The 4-claimer test claims each job once. A second submit for one clip gives 409 (index). |
| S1-17 | Executor, poller, permits, `EditJobHandler` skeleton with a fake engine, fencing | `@Scheduled`, thread pools, `MdcTaskDecorator` | A fake job moves through all states. A test shows no DB connection is held during the engine call. A late completion is discarded. |
| S1-18 | `FfmpegEditEngine`, convert-only job end to end | Port and adapter in practice | Uploading an mp4 and submitting `ops=[]` yields a standard MP3 verified by ffprobe, and the source object is gone. |
| S1-19 | Operation model, validator, `POST /clips/{id}/edits`, trim | Sealed types, Jackson polymorphism, JSONB mapping | A trim of 2 s to 5 s gives a 3 s output (within tolerance). Bad ranges return 422 in both languages. |
| S1-20 | Failure policy: retries, back-off, timeout kill, FAILED, retry from FAILED with the quota recheck | Error classification, state machines | Forced failures produce each outcome in the table. A hung FFmpeg is killed and the job fails or retries. |
| S1-21 | V5, `JobRunRecorder`, stuck recovery, orphan sweep, token cleanup, startup catch-up | `@Scheduled`, catch-up queries, idempotent sweeps | Each task has a test with a fixed clock. Restarting mid-job re-queues it. `job_runs` shows all three. |
| S1-22 | Structured logs, MDC, health indicators, no-secrets test | MDC, Actuator, structured logging | JSON log lines carry the ids in prod profile. The log test passes. |
| S1-23 | ArchUnit rules, i18n parity, Dockerfile check, deploy | Architecture tests, supply chain basics | The pipeline is green and the deployed app passes a manual end-to-end run. |
| S1-24 | Speed, fade, volume, normalize operations with the fixed order | FFmpeg filters (`atempo`, `volume`, `loudnorm`) | Each has a fixture test and an order test. |
| S1-25 | `DELETE /me` with `AccountDataEraser` | Dependency inversion, ordered deletion | Objects removed first, then rows. Another user's data is untouched. |

Concept ladder (the teaching order in one list): Boot and DI, profiles and properties, JPA and Flyway, validation and exceptions, transactions, Security chain, JWT, cookies and CORS, async and events, OAuth2, ports and adapters, locking, processes and threads, multipart and streaming, scheduling, observability.

---

## Risks and open questions

### Decisions that still need the author (o)

| ID | Decision | Default used in this design |
|---|---|---|
| D1 | Maven group id and base package | `com.audioworkshop` (placeholder) |
| D2 | Spring Boot line: 4.x latest, or 3.5.x | 4.x. Tutorials mostly show 3.x. |
| D3 | Lombok | No. Records and explicit entity code, so every field is visible. |
| D4 | Production mail provider (Brevo, Resend, other) and domain verification | An HTTP adapter behind the port. Provider not chosen. |
| D5 | How the first invite code and the first admin appear | Dev seed. In prod: temporarily set `registration_mode=OPEN`, register, promote to ADMIN by SQL, set INVITE_ONLY back. Plus the small admin invite endpoint (a Stage 1 addition to system-design 4). |
| D6 | Email format | Plain text from `MessageSource`. HTML with Thymeleaf later. |
| D7 | Row removal rules: user delete and the orphan sweep hard-delete (only retention tombstones). FAILED clips swept after 7 days. PENDING_UPLOAD after 2 h. UPLOADED after 24 h. | As stated |
| D8 | Accepted weaker points: suspended users keep a valid access token up to 15 min. A language change applies after the next refresh. Duplicate-email register reveals existence. Refresh reuse has no grace period. | As stated |
| D9 | Upload idempotence: no key, the UI blocks double clicks | No key |
| D10 | Poll strategy for Neon: wake-up events plus a 5-minute fallback (retries wait up to 5 min), or poll every few seconds and accept Neon always awake | Wake-up plus 5-minute fallback |
| D11 | Whether `DELETE /me` is Stage 1 (task S1-25) or Stage 2 | Done in Stage 1 (S1-25) (the legal rule says deletion removes objects) |
| D12 | JWT: HS256 symmetric (default) or RS256 | HS256 |
| D13 | Cleanup of never-verified accounts (they hold an email and a consumed invite use) | Not removed in Stage 1 |

### Risks

- R1: The host is not fully verified (sleep and wake time, SMTP blocked, outbound ports). S0-5 exists for this.
  - **Measured on Render Free on 2026-12-02 (S0-5, temporary bench endpoint, since removed):** 10 minutes of stereo pink noise, MP3 128k, libmp3lame. Generate: 47.8 s. Trim 2:00 to 5:00 with re-encode: 16.7 s. FFmpeg peak RSS about 50 to 53 MB. Container peak memory 287 MB of 512 MB (JVM max heap 297 MB, used heap 36 MB). Locally with a 512 MB, 0.5 CPU limit: 27.8 s and 8.5 s, same FFmpeg memory.
  - **Reading:** memory is not the problem for convert and trim (about 225 MB free at the peak). Time scales with audio length: about 1.7 s per minute of source for a trim on 0.1 CPU, so a 10-minute upload converts in under a minute. Demucs (hundreds of MB to GBs) cannot run on this host, so it stays on a separate worker (ADR-005).
  - **Still not measured:** cold start after the 15-minute sleep, SMTP and outbound ports. Measure the cold start on the next idle period.
- R2: The cookie and rewrite plan may fail (ADR-003 Proposed). Fallback is a server session behind the same rewrite. This changes E3 and E4 only, not the clip or job design.
- R3: The OAuth session in the OAuth chain depends on one instance. Two instances need a cookie-based authorization-request store.
- R4: Neon cold starts (seconds) can make the first request after idle slow or time out, and always-on polling uses free compute hours.
- R5: Pending quota reservation of 30 MB per upload (C7) makes the 100 MB default feel tight. Consider reserving the real source size estimate instead (author decision, would need ADR-009 update).
- R6: Rate limiting by IP behind a proxy. S0-4 showed the API sees the real client IP through the rewrite, but S1-5 found the leftmost `X-Forwarded-For` entry is client-controlled on direct calls. Mitigated by the global bucket (E6). Measured: Render does not overwrite a forged header (E6).
- R7: `<audio src>` cannot send a bearer header, so Stage 1 playback must use blob fetch. Short-lived signed stream URLs are the later alternative (needs an ADR, ADR-004 says authenticated streams only).
- R8: Hibernate 7 and Jackson 3 may conflict on JSONB mapping (fallback converter ready).
- R9: Trim accuracy for MP3 (frame boundaries), and the `-ss` position relative to `-i`, must be measured on fixtures.
- R10: Two disk copies of an upload (Tomcat temp file, then our work file) can double disk use on a small ephemeral disk. Streaming upload is the upgrade.
- R11: Google OAuth consent screen in testing mode limits test users and token lifetime (VERIFY, ADR-003).
- R12: Boot 4 and tutorial mismatch will cost beginner time. Keep a short "what changed in 4" note per task.
- R13: A long job near the stuck limit could be re-queued while still running. The fencing prevents wrong results, but wastes work. The limit must exceed the FFmpeg timeout plus transfer time.

### What to verify (p)

| Item | How |
|---|---|
| Spring Boot version (page showed 4.2.0 on 2026-11-28), Java baseline 21 supported, starter names | start.spring.io and the Boot release notes |
| Spring Security version and DSL (7.x expected), PKCE default for `oauth2Login`, `oidcLogin()` test support | Security reference docs for the chosen version |
| Hibernate version, `validate` behavior for `CHAR` and `JSONB`, Jackson 3 compatibility | A throwaway test in S0-3 |
| Flyway PostgreSQL module requirement, Neon direct vs pooled endpoint with Flyway and `FOR UPDATE` | S0-3 and Neon docs |
| Neon: Postgres major version, idle suspend time, free compute hours, connection limits | Neon docs (ADR-004 notes are from 2026-11-22) |
| FFmpeg and ffprobe build: version, `libmp3lame`, later `arnndn`, `afftdn` | `ffmpeg -version` and `-encoders` in the Docker image |
| AWS SDK v2 checksum behavior with R2 and MinIO, path-style setting | MinIO and R2 trials in S1-11 |
| R2 free limits and signup requirements | Cloudflare docs (ADR-004 action) |
| Render or chosen host: RAM, SMTP blocking, sleep, disk | S0-5 |
| Vercel rewrite: cookie pass-through, body and timeout limits, forwarded IP | S0-4 |
| Structured logging property names for the chosen Boot version | Boot docs |
| Bean Validation messages resolved through `MessageSource` | Small test in S1-1 |
| Google Cloud consent screen status and redirect URI rules | Google Cloud console |
| ADR-007 keep-alive design versus this /health and polling plan | Read ADR-007 before S0-2 |

Relevant files (all read-only inputs): C:\Users\godsa\Desktop\Audio Workshop\docs\system-design.md, C:\Users\godsa\Desktop\Audio Workshop\docs\schema-design.md, C:\Users\godsa\Desktop\Audio Workshop\docs\database-reference.md, C:\Users\godsa\Desktop\Audio Workshop\docs\feature-requests.md, C:\Users\godsa\Desktop\Audio Workshop\docs\glossary.md, and the ADRs in C:\Users\godsa\Desktop\Audio Workshop\docs\adr.
---

## Author decisions log (added after the blueprint)

2026-11-28:
- D1 decided: Maven group id and base package `com.split`.
- D3 decided: the author wants Lombok. Rules agreed with the author: write the first entity (S0-3) by hand once, then adopt Lombok so the author sees what it generates. Allowed: `@Getter`, `@Setter` on plain fields, `@NoArgsConstructor(access = PROTECTED)` on entities, `@RequiredArgsConstructor` for constructor injection in services, `@Slf4j`. Not allowed: `@Data`, `@EqualsAndHashCode`, `@ToString` and `@Builder` on JPA entities (they break lazy loading and equality, and can loop through relations). DTOs are Java records and need no Lombok. Lombok licence is MIT.
- D2 open: the author asked for Spring Boot 3.x. Facts found by web search on 2026-11-28 (to confirm on spring.io): Boot 3.5 reached end of open-source support on 2026-06-30 (last OSS release 3.5.16), so it gets no free security fixes; Boot 4.0 was released in November 2025 and the 4.0 line's OSS support is reported to end in December 2026, but newer 4.x lines exist. The blueprint default (latest 4.x) stands until the author decides.
- D4 leaning: Brevo (300 emails a day free, HTTPS API). Not confirmed: whether a single sender address can be verified without owning a domain. Resend free: 100 emails a day and 3,000 a month, domain verification needed. Decide when task S1-6 starts.
- Open: D5 to D13 defaults stay as in the table above unless the author objects. The quota reservation in risk R5 needs a decision (proposal: reserve the maximum at upload start, then shrink to the estimate from the probed duration, which is about 1.44 MB per minute).

2026-11-28 (later answers):
- D2 decided: Spring Boot 4.x (latest 4.x line; VERIFY the exact version on start.spring.io). Add a short "what changed in 4" note per task.
- D8 reversed by the author. These replace the "accepted weaker points" and change parts of section E (security) and the access-token claims:
  1. A suspended or deleted user stops at once. The security filter loads the user row by id on every authenticated request (one indexed query) and rejects with 401 when `status` is not ACTIVE. Suspending also revokes all refresh tokens. This gives up part of the "stateless JWT" idea on purpose; the trade-off is a known interview topic (a token that can be revoked needs some server state).
  2. **Corrected 2026-12-10 (S1-8, author's point).** The language of API errors always follows the `Accept-Language` header: the frontend sets it from its language switch, so the page and the errors agree (a saved Arabic preference must not force Arabic errors on a page the user switched to English). `users.preferred_language` is NOT used for errors. It is used for e-mails (no request exists) and as the starting language of a new device (`GET /me`). `PATCH /me` saves it. There is no `lang` claim in the token.
  3. Registration never reveals whether an email exists. The response is identical for a new and an existing email (a neutral "check your email" message). When the email already exists, the existing owner receives an email saying someone tried to register and suggesting login or password reset. Login errors are generic. Password reset answers the same for known and unknown emails. Response time is equalized (hash anyway). The author asked for a message like "this email can't be used"; any different answer for existing emails leaks existence, so the neutral answer was chosen instead (author to confirm). **Update 2026-12-07:** the author confirmed the vague message. S1-2 ships it as 422 `REGISTRATION_REJECTED` (still distinguishable from the 201 success, which is the known limit). S1-6 replaces it with the neutral 202 plus mail once mail exists.
  4. Two tabs open together must work. When two tabs refresh the same refresh token at the same time, the second one looks like token reuse. Fix, both parts: (a) a short grace window on the server (about 10 seconds): a token that was just rotated is accepted once more and issues a new token in the same family without revoking it; reuse after the window revokes the family; (b) the frontend coordinates tabs (Web Locks or BroadcastChannel) so only one tab refreshes. Update tasks S1-4 and the frontend plan.
- D12: the author asked for an explanation of HS256 versus RS256; it will be taught in the JWT lesson (tasks S1-3 and S1-4).
- D7: the author wants failed clips handled properly from the start, not a bare 7-day deletion. Proposal pending confirmation: show the error reason in the user's language, a Retry button (quota recheck), a Delete button, no quota used while failed, and an automatic cleanup after 7 days with a visible countdown.
- R5: quota reservation fix (reserve the maximum at upload start, shrink to an estimate after probing the duration) is treated as accepted unless the author objects.

2026-11-28 (confirmed): D7 failed-clip design accepted (error reason in the user language, retry with quota recheck, delete, no quota while failed, automatic cleanup after 7 days with a countdown). Neutral registration response and the two-tab grace window accepted. R5 quota fix accepted.

## S1-11 as built: storage layer
- Package `com.split.storage`. Port `StorageService` (`put`, `open`, `openRange`, `delete`, `exists`), `StorageException` and `StorageNotFoundException`. Adapters: `LocalDiskStorageService` (a folder; temp file plus atomic move) and `S3StorageService` (AWS SDK v2 sync client, uploads from a file, ranges with the `Range` header). `StorageConfig` creates only the chosen adapter from `app.storage.type` (`local` or `s3`, env `STORAGE_TYPE`).
- `StorageKeys.require` is the single key rule for both adapters: segments of `[A-Za-z0-9._-]` separated by single `/`, no `..`, no leading dot or slash, at most 200 characters. An unsafe key is an `IllegalArgumentException` (a bug), not a `StorageException`. The local adapter also checks that the resolved path stays under the root.
- Contract: a missing key gives `StorageNotFoundException`; deleting a missing key is fine; a range cut by the end of the object returns what exists; a range starting at or after the end is a `StorageException`; storing again replaces.
- The S3 client sets `requestChecksumCalculation` and `responseChecksumValidation` to `WHEN_REQUIRED` (newer SDKs add checksums to every request and some S3-compatible stores reject them), path-style addressing from `app.storage.path-style`, and an endpoint override for MinIO and R2. Netty is excluded (sync client only).
- Tests: one abstract `StorageServiceContract` run by `LocalDiskStorageServiceTest`, `S3StorageServiceMinioTest` (Testcontainers with the same Chainguard image as `docker-compose.yml`) and `S3StorageServiceR2Test` (skipped unless `R2_TEST_*` variables exist). The Chainguard MinIO image passes every S3 operation (the ADR-004 "VERIFY" is closed).
- R2 verified on a real bucket (26 contract tests). Not done on purpose: no storage health indicator and no orphan sweep yet (they need clips); production uses the local adapter until R2 is configured (L29, L30).

## S1-12 as built: clips table and quota
- `V5__clips.sql` (the design said V3 before the mail migrations took V3 and V4): the `clips` table with the state CHECK, `ck_done_has_output`, size and duration CHECKs, `ON DELETE CASCADE` to the owner, and the three indexes. `ops`, `ops_version` and the two reminder columns exist in the table and are mapped by the tasks that use them.
- Package `com.split.clip`: `Clip` (UUID id made in Java, `@Version`, LAZY owner, no cascade), `ClipState` (with the three states that hold no quota: FAILED, EXPIRED, DELETED), `ClipRepository` (one aggregate `usageOf` query), `ClipErrorCode.QUOTA_EXCEEDED` (409), `LimitsService`, `QuotaService`.
- `LimitsService` reads `app_settings` (a missing or non-positive value throws: fail closed) and caches the result for `app.limits.cache-seconds` (15; 0 in tests). `forUser` applies the account overrides.
- `QuotaService.reserve(userId, title, filename)`: ONE transaction: `UserRepository.lockById` (`SELECT ... FOR UPDATE` on the user row), THEN count clips and sum `quota_bytes` of live states, refuse if clips + 1 or bytes + 30 MB passes the limits, else insert a PENDING_UPLOAD clip holding `max_output_bytes`. Counting after the lock is what makes the result right under READ COMMITTED. The lock is per user and is held only for these few statements.
- Tests: `ClipSchemaTest` (the database refuses a DONE clip without output, a bad state, negative sizes; cascade), `QuotaServiceTest` (count limit, byte limit with reservations, free states, every live state, overrides, other users), `QuotaRaceTest` (8 threads, room for 3, 20 repetitions; verified to fail 20 of 20 when the lock is removed), `ClipVersionTest` (second writer refused), `LimitsServiceTest` (15 s cache with a fake clock, no cache with 0, fail closed).
- Not in this task (by design): the shrink of the reservation after probing the duration and the release when an upload fails (S1-14), delete (S1-15), the sweep (S1-16 and later).


### Account endpoints added in S1-29

- `GET /me` also returns `hasPassword` (false for a Google-only account).
- `POST /me/password` `{currentPassword,newPassword}` -> 204 and the refresh cookie cleared. New password rules as at sign-up; wrong current password 403 `CURRENT_PASSWORD_INVALID` (counted in `LoginAttempts`, locks like sign-in, 429 `TOO_MANY_ATTEMPTS`); Google-only 409 `NO_PASSWORD`; same password 422 `PASSWORD_UNCHANGED`. All refresh tokens are revoked in the same transaction as the hash change.
- `POST /me/logout-all` -> 204, revokes every refresh token of the user and clears the cookie.
- `DELETE /me` now checks the lock first and counts a wrong confirmation (closes L80); the count is written outside the transaction that rolls back.

### Admin tools added in S1-30

All under `/api/v1/admin/**` (role ADMIN, read from the database on every request). The admin never sees a password, a hash, a token, or the title or audio of a clip; the list returns only counts and sizes through `AccountUsageReader` (defined in `user`, implemented in `clip`, so `identity` still does not know the clips).

- `GET /admin/users?q=&page=&size=` (page of 20, search = e-mail contains, `%` and `_` literal). Fields: status (effective: an expired suspension reads ACTIVE), suspendedUntil, hasPassword/hasGoogle, emailVerified, createdAt, lastActiveAt, clipCount, usedBytes.
- `POST /admin/users/{id}/password-reset` and `/verification-email`: queue the mail through the outbox with the normal cooldown (429 `MAIL_RECENTLY_SENT`). The admin never sets a password: the person chooses it from the link.
- `POST /admin/users/{id}/suspend {days 1..365, reason}` / `unsuspend`: status SUSPENDED with `suspended_until`, every refresh token revoked. The end is applied lazily at the next sign-in (`AccountStanding`) and written down by `HousekeepingJob`.
- `POST /admin/bans {email, reason}` / `GET /admin/bans` / `POST /admin/bans/{id}/remove`: the address goes in `banned_emails` (survives deleting the account); an existing account becomes BANNED and is signed out everywhere. Checked at password sign-up, at the Google login and at the end of the Google sign-up; an unban reopens a BANNED account.
- `DELETE /admin/users/{id} {confirmEmail, reason}`: same closing and erasing as the owner's deletion, without a password. Admin accounts and the caller are never targets (403 `ADMIN_TARGET_FORBIDDEN`).
- `GET /admin/invite-codes` (note, state, uses, who used it; never the code), `POST /admin/invite-codes/{id}/revoke`, and `note` on create.
- `GET /admin/audit?page=` : every action above with the admin's and the target's e-mail, copied in because the account may be deleted afterwards (L120).
- Migration `V10__admin_tools.sql`: status BANNED, `users.suspended_until`, `banned_emails`, `admin_audit_log`, `invite_codes.note`.
