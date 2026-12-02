# Audio Workshop

**Author:** mouri2001
**Date:** 2026-11-21
**Mode:** Brainstorm (six reviewer lenses: design, codebase-details, zoom-out, comprehension, implementation-readiness, structural). All six completed. No codebase exists, so all findings are about the concept text. Free-tier numbers below come from reviewer knowledge and are marked VERIFY. Check each on the vendor page before relying on it.

## Overview

Audio Workshop is a private web tool for a small theater group (about 5 people at first). A user registers, logs in, uploads an mp3 or mp4 file they own, applies edits, and downloads the result. Only the edited output is kept, private to its owner, for 30 days. The tool does not stream, host or catalog commercial music and does not fetch audio from YouTube or Spotify.

The project has two purposes: a real tool for the group, and a CV piece for a graduate learning Spring Boot. The budget is 2 hours a day for 2 to 3 months (about 120 to 180 hours), on free hosting, with each backend part explained before it is coded.

Planned stack: Spring Boot (Java 21, Maven), Spring Security, Spring Data JPA, PostgreSQL on Neon, FFmpeg, Demucs (optional), object storage (Cloudflare R2 preferred), React on Vercel, and a Docker-based backend host.

## Analysis

### Summary of findings

All six lenses agree on the main points:

1. **The full list does not fit the budget.** Estimates range from about 150 to 190 hours for the Stage 1 product alone, and 300 to 450 hours for everything. The teaching-first method adds 30 to 50 percent. Auth and account lifecycle are about 40 to 90 hours. The React editor UI (waveform, trim, job status) is a large hidden cost of about 25 to 60 hours.
2. **Demucs cannot run on free web hosts.** It needs roughly 3 to 8 GB RAM and runs several times slower than real time on CPU. Free web tiers offer about 512 MB RAM and a fraction of a CPU. It must be a separate worker, never in the Spring process, and should be out of the committed scope.
3. **Free hosting breaks in-process assumptions.** Render's free web service sleeps after about 15 minutes idle, has an ephemeral disk, and a 30 to 60 second cold start (VERIFY). Railway has no permanent free tier (VERIFY). A sleeping app never fires `@Scheduled`, and in-memory queues vanish on restart.
4. **The retention rule is under-specified.** "Deletion only after `reminder_sent_at`" has one timestamp for two reminders, no mail-failure behavior, no clock-start definition, and no catch-up rule for a sleeping host.
5. **"Delete the original after processing" is unsafe as written.** A failed job could lose the user's file, chained edits and merge need earlier outputs, and uploads that are never processed leak.
6. **The auth list is the largest scope risk.** JWT with refresh and revocation, Google OAuth2, verification, reset, lockout, roles and invite codes are each a sub-project. A stateless JWT with revocation also needs a stated design decision.
7. **"Private tool" contradicts open registration.** Strangers can consume the free compute and storage. Mandatory email verification only proves inbox ownership.
8. **Legal exposure is real but manageable at this scale.** Storing user-uploaded copyrighted audio makes the operator a host. Friends-only access, rights-confirmation terms, no public links, and a takedown contact keep it small. A ToS template is not legal advice.

### Technical points to carry into design

- **FFmpeg invocation.** Use `ProcessBuilder` with an argument list, never a shell string. Use server-generated UUID file names, `-nostdin`, drain stderr (or the process hangs on a full pipe), `waitFor(timeout)` then `destroyForcibly()` including child processes, and `-protocol_whitelist file`. Run as a non-root user. Build filters from a typed operation model with validated numeric parameters.
- **File validation.** Check an extension allowlist, size and duration limits, magic bytes and `ffprobe` (real audio stream). Reject playlist-like containers. Re-encoding through FFmpeg is the sanitization step. Do not add malware scanning. mp4 uploads are mostly video, so extract the audio and cap duration as well as size.
- **Filter facts.** `atempo` keeps pitch (range limits depend on the FFmpeg version, so pin and test it). Pitch shift without tempo change is not a single simple filter (`rubberband` needs a build with it, or `asetrate` plus `atempo`). There is no native reverb filter (use `aecho`, or `afir` with an impulse response). `loudnorm` is accurate only in two passes. `areverse` and `aloop` buffer in memory, so cap length. Fade-out needs the duration from `ffprobe`. Merge needs matching sample rate and channels.
- **Upload path.** Vercel functions cap request bodies at about 4.5 MB (VERIFY), so uploads must not pass through Vercel. Options are a presigned PUT straight to object storage (saves free-tier bandwidth, adds a "complete" callback) or multipart to the backend (simpler, but the body crosses the free host). Decide this in an ADR.
- **Storage fit.** 5 users at up to 500 MB is about 2.5 GB. R2 offers about 10 GB free with no egress fees (VERIFY, card may be required). Supabase free is about 1 GB with a per-file cap near 50 MB (VERIFY), which conflicts with the upload goal.
- **Token and cookie design.** Vercel and Render are different sites, so refresh cookies hit SameSite and third-party-cookie blocking. Options are a shared parent domain, a Vercel rewrite to the backend (which has the body limit above), or in-memory access tokens with a refresh endpoint. Settle this in week 1. A server-side session cookie avoids most of this.
- **Google OAuth2.** The Spring redirect flow produces a session by default and needs a custom success handler to fit an SPA with JWT. An alternative is to verify a Google ID token from the SPA. Link accounts only by verified email.
- **Retention mechanics.** Queries must be catch-up safe (select everything due, not "exactly day 7"), with the object deleted before the row and not-found tolerated. Record a reminder timestamp only after the send succeeds. A free external pinger or cron (GitHub Actions, cron-job.org) can wake the host. Use ShedLock or a DB lock if it ever runs two instances.
- **Email.** Free hosts have no SMTP. Gmail app passwords are fragile and send from an unverified domain. Brevo or Resend need sender setup (VERIFY limits). Verification and reset mail is on the critical path, so deliverability matters.
- **Runtime.** Cap the JVM for a 512 MB host (for example `-XX:MaxRAMPercentage`), because FFmpeg memory is outside the heap. Use a bounded executor for FFmpeg jobs. Virtual threads do not help external CPU-bound processes. Set `server.forward-headers-strategy` so rate limiting sees client IPs. BCrypt cost can be slow on a throttled CPU, so measure login latency. Neon scales to zero, so configure Hikari for dropped idle connections. Check the current Spring Boot and Spring Security versions before following older tutorials.

### Missing requirements (consolidated)

- **Quota model.** "10 clips" and "30 to 50 MB per user" imply 3 to 5 MB per clip, which a 10-minute mp3 (about 10 to 24 MB) exceeds. Choose one rule (count, bytes or both), define what counts (in-flight uploads, failed jobs), enforce it in the same transaction that reserves the clip row, add a reaper for abandoned reservations, and show "X of Y used".
- **Edit model.** Decide whether one job applies an ordered list of operations or each edit is a separate job. Define operation order and invalid combinations. Re-editing an output of a lossy format loses quality each time, so warn the user. Merge conflicts with "one source" and "delete original", so decide its semantics first.
- **Original and upload lifecycle.** Define states for the upload and the clip (for example `PENDING_UPLOAD, UPLOADED, QUEUED, PROCESSING, DONE, FAILED, EXPIRED, DELETED`), preview behavior, retry after a wrong trim, a sweep for orphaned uploads (for example 24 hours), and safe ordering: write output, verify with `ffprobe`, commit `DONE`, then delete the original, with a retry row if the delete fails.
- **Retention timeline.** Define when the 30-day clock starts, two separate reminder columns, behavior when mail fails or the quota is exhausted, handling a clip created inside the 7-day window, whether a download or "keep" action extends expiry, what happens to the DB row after deletion (tombstone or hard delete), and the time zone for emails and dates.
- **Open registration versus private.** Choose invite-only (mandatory code or allowlist) or open with global caps on storage and daily jobs. Define who is ADMIN, how invites are issued and revoked, and whether an admin may read audio (recommended no).
- **Job UX.** Define how users see queued, running, failed and done (polling first), cancel and retry rules, actionable error text, and whether Stage 1 operations are synchronous or asynchronous.
- **Download semantics.** Authenticated stream or a short-lived signed URL (a signed URL is technically a link, which sits oddly beside "no links"). State filename sanitization, `Content-Disposition: attachment`, and whether multiple downloads are allowed.
- **Definitions.** "Normalize" (peak or loudness target), "merge", "loop", "noise reduction", trim input format and accuracy, parameter ranges (speed, fade, volume, EQ), one set of limits (the 50 to 100 MB and "about 10 min" figures are inconsistent), "production-like", and a glossary (clip, upload, edit, job, original).
- **Account and legal.** Consent record (ToS version, timestamp), who writes the ToS and privacy text, takedown contact, ordered account deletion (revoke tokens, cancel jobs, delete objects, delete rows), a statement about database backups containing deleted data, and language and accessibility scope.
- **Engineering baseline.** Flyway migrations with `ddl-auto=validate`, a structured `ops` JSON with a version field, environment config and a secrets policy, tests, CI, local Docker Compose (Postgres, MinIO, Mailpit), an OpenAPI contract, a backup and restore drill for Neon, structured logs with job ids, a health endpoint that also serves as the keep-alive target, and recording last-run time for scheduled jobs.

### Suggested structure (for the teaching-first build)

- One Maven module, package-by-feature: `identity`, `user`, `clip` (entity, quota, ownership), `editing` (job, engine, operations), `jobs` (generic queue), `retention`, `notification`, `platform` (clock, errors, storage port), and later `admin` and `billing`.
- Layers per feature: web (controller and DTOs), application (`@Service`, transactions), domain (rules), infra (adapters). Never hold a transaction open across an FFmpeg or storage call.
- Ports worth having now: `StorageService`, `MailSender`, `EditEngine`, `Clock`. Define a `JobRunner` port with a DB-backed adapter. Do not abstract JPA. Keep billing to an `EntitlementService` (for example the clip cap read from it) and defer checkout and webhooks.
- Enforce one-way dependencies with ArchUnit or Spring Modulith (also useful CV evidence).
- Enforce ownership in one place (`findByIdAndOwner`), return 404 rather than 403 for another user's clip, and use one `ProcessExecutor` for all external process calls.
- Put the limits (10 clips, 30 days, reminder offsets, length and timeout values) in one configuration table that code reads.

## Goals vs. Non-Goals

### Goals

- A working editing tool for the theater group: upload, edit with Stage 1 operations, download.
- Owner-only private storage with a 30-day lifetime and a reminder before deletion.
- A CV-grade backend: tests, Flyway migrations, CI, Docker image, ADRs, OpenAPI, ownership tests.
- Run on free tiers with honest documentation of cold starts and limits.
- Each backend part explained before it is coded.

### Non-Goals

- Streaming, hosting or cataloging music, and any sharing, public link or discovery page.
- Fetching audio from YouTube, Spotify or any link.
- Jamendo or open-licence catalog integration.
- Native or React Native mobile app. The PWA is installable only, with no offline editing.
- Payments in the MVP. Only an entitlement stub is kept.
- SMS and phone verification.
- Demucs inside the hosted backend process.
- Malware scanning, live preview, and an admin UI in early stages.

## Alternatives Weighed

- **Fetch audio from YouTube/Spotify links.** Rejected by author: server-side fetching circumvents platform terms and redistributes derived copyrighted works.
- **Jamendo / open-licence catalog.** Rejected by author: little value once the product became upload-and-edit, and ND-licensed tracks cannot be edited.
- **React Native mobile app.** Rejected by author: dropped from scope.
- **Payments in the MVP (Stripe).** Rejected by author: dropped from the MVP. Stripe is unavailable for merchants in some countries (for example Egypt), so a provider such as Paymob or Kashier would sit behind an adapter later. Reviewers advise keeping only an entitlement interface, not a payment abstraction.
- **SMS and phone verification.** Rejected by author: cost, personal-data liability, and not needed because email is the channel.
- **Storing audio in PostgreSQL.** Rejected by author: Neon free tier is about 0.5 GB, so audio goes to object storage and the DB holds metadata only.
- **Supabase Storage as the object store.** Reviewer-flagged, not yet decided by the author: free tier is about 1 GB with a per-file cap near 50 MB (VERIFY), which cannot hold 2.5 GB or 100 MB uploads. R2 is the preferred option.
- **Running Demucs on the free web host.** Not workable on technical grounds: it needs several GB of RAM and long CPU time, against about 512 MB and a throttled CPU. Hugging Face Spaces (free CPU, sleeps, needs its own HTTP interface and auth, VERIFY), Oracle Always Free ARM (capacity and reclaim risk, VERIFY) and the author's own machine as a pull-based worker remain candidates. Any of them must be a separate worker.
- **Redis, RabbitMQ or Kafka for the job queue.** Rejected on technical grounds: a Postgres `jobs` table claimed with `SELECT ... FOR UPDATE SKIP LOCKED` plus a bounded executor is enough at this scale, survives restarts, and adds no extra free-tier service. JobRunr or db-scheduler are optional libraries.
- **Running Stage 1 FFmpeg synchronously in the request thread.** Rejected on technical grounds for the hosted version: free-host request timeouts (about 100 seconds, VERIFY) and memory limits apply, and a second pipeline would later be added for Demucs. One `EditJob` model for all stages is preferred. (The zoom-out lens argued that synchronous processing is acceptable with a tight cap. This is an open decision.)
- **Relying on `@Scheduled` alone on a sleeping host.** Rejected on technical grounds: it does not fire while asleep. Use catch-up queries plus an external trigger.
- **Gmail SMTP as the long-term mail path.** Weak on technical grounds: app-password policy changes, and mail from an unverified domain lands in spam. Brevo or Resend behind a `MailSender` port are better (VERIFY limits).
- **Hand-rolled stateless JWT with per-request revocation.** Weak on technical grounds: a stateless access token cannot be revoked, so revocation applies to the refresh token (hashed, rotated, stored in the DB), with a short access lifetime. A server-side session cookie is simpler and avoids most cross-site cookie problems.
- **Open registration as the default.** Not recommended on technical and legal grounds: it exposes free compute and storage to strangers and turns a friends tool into a public host of user-uploaded copyrighted audio. Invite-only by default, with open mode as an option later.
- **Full PWA with offline support.** Not recommended on technical grounds: an editor needs the network. A manifest for installability is enough.
- **Server-rendered UI (Thymeleaf with htmx) instead of React.** Raised by the zoom-out lens as a way to remove the CORS, cookie and two-host problems. It is not chosen here because the author wants React as a CV item, but it is a valid fallback if hours run short.
- **Local-disk storage on the host.** Rejected on technical grounds for production: free disks are ephemeral. It is acceptable as a dev and test adapter behind `StorageService`.

## Key Decisions & Staging for Next Steps

### Decisions needed before coding (write each as a short ADR)

1. **Hosting and upload path.** Verify Render (or alternative) free limits, whether a Dockerfile with FFmpeg deploys, RAM and disk, and the Neon and R2 limits. Choose presigned direct upload or multipart through the backend.
2. **Auth design.** One token strategy: session cookie, or short access JWT plus hashed, rotated refresh token. Cross-site cookie solution. Google OAuth later.
3. **Registration posture.** Recommended: invite-only for the MVP.
4. **Edit and lifecycle model.** Ordered operation list or single operation per job, re-edit policy, original deletion order, state machine, quota rule, and merge semantics.
5. **Retention rules.** Clock start, two reminder columns, failure behavior, catch-up, external trigger.
6. **Demucs.** Out of committed scope. If pursued, a separate worker on a host that is verified.
7. **Fixed limits.** One set of numbers for upload size, duration, per-user bytes and count, job timeout, and queue depth.

### Recommended cut and stage plan

Reviewers' estimates differ. The table gives a merged plan. Totals are for Stages 0 to 3.

| Stage | Content | Rough hours |
| --- | --- | --- |
| 0. Foundations and spike | Spring skeleton, Docker Compose (Postgres, MinIO, Mailpit), Flyway V1 schema, CI, error envelope, ADRs. Deployment spike: Dockerfile with FFmpeg, host, Neon, R2, one hard-coded trim. Decide here whether free hosting works. | 20 to 30 |
| 1. Walking skeleton | Password login (BCrypt), owner-only authorization with tests, upload with validation and quota, one operation (trim) through `EditJob` and the DB-backed queue, clip list, download, delete. | 40 to 55 |
| 2. Stage 1 product | Remaining Stage 1 operations (speed, fade, volume/normalize, convert, mp4 extraction), simple React UI with a trim form and basic waveform, job polling, cold-start message, deployed for the group. | 35 to 50 |
| 3. Lifecycle and hardening | Daily purge with catch-up, reminder emails with two timestamps, email verification and password reset (if registration is not invite-only), login rate limiting, ToS and privacy text, delete-account. | 25 to 40 |
| Buffer | Hosting surprises, first-project overruns. | 20 to 30 |

Definition of done for the friends release: Stages 0 to 3 with the Stage 1 operations. If time runs short, cut Google OAuth and Stage 2, not ownership checks, deletion or security.

### Deferred backlog (not scheduled)

- Stage 2 operations as filter entries added one at a time (echo via `aecho`, reverse, loop, EQ, pitch via `rubberband` or `asetrate` plus `atempo`). Merge last, and noise reduction limited to `afftdn`.
- Google OAuth2, admin role and suspend flag (SQL or a protected endpoint until a UI is needed), open registration with global caps, billing adapter beyond an entitlement stub.
- Stage 3 Demucs on a separate worker: pull-based, concurrency 1, length cap about 5 minutes, hard timeout with process-tree kill, own deployment. Estimate 20 to 40 hours, only after a worker host is verified.
- Observability polish: Sentry free tier, Micrometer counters, uptime check, bucket-versus-DB reconciliation, scheduled `pg_dump` backup with a tested restore.

### Open questions for the author

- Is the 30-day auto-delete a real need of the group, or a showpiece? At 5 users with a 10-clip cap, manual delete may suffice. If it stays, build it after the core.
- Is the React split required, or is a server-rendered UI acceptable if hours run short?
- Do the users edit on phones? This decides mobile layout work.
- Should Stage 1 operations be synchronous (simpler) or all asynchronous (one pipeline, proven before any Demucs work)?
- What does "production-like" mean as a checklist (suggested: CI, Flyway, Dockerfile, tests, env config, OpenAPI, ADRs)?

### Teaching notes (one Spring concept per stage)

- Stage 0: configuration, profiles, Flyway, project layout.
- Stage 1: Spring Security filter chain, controllers and DTOs, service transactions, JPA ownership queries.
- Stage 2: `ProcessBuilder`, bounded executors, testing with Testcontainers and real FFmpeg fixtures.
- Stage 3: `@Scheduled`, idempotent jobs, injected `Clock`, mail sending, rate limiting.

## Update 2026-11-22: accepted feature changes
After this brief the author added four features and decided several open points. The authoritative texts are docs/feature-requests.md, ADR-002 and ADR-008 to ADR-012, docs/system-design.md and docs/schema-design.md. In short: async jobs (accepted), 30-day auto-delete required, MP3-only with conversion on upload, reusable saved clips with MERGE and MIX, vocal separation with choose-to-save and 24-hour temporary results, remix sliders, and the full scope kept (about 300 to 450 hours) with a usable release planned around Stages 0 to 3.
