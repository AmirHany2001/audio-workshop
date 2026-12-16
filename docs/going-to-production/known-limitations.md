# Known limitations (accepted for the private phase)

Each entry: what is weak, why we accepted it, what makes it matter, and **how to close it**. Status:
**Open** (a fix is planned), **Done**, or **Accepted** (a trade-off we keep on purpose; the trigger says when to
reconsider). Add a line whenever a task takes a shortcut on purpose. Last review: 2026-12-10.

How the groups of fixes are meant to be done:
- **Plan** (finish the planned work): L24, L25, L14, L11, L10, L20, L27.
- **Domain** (comes with buying the domain): L15, and part of L1 (a proxy that sets a trusted client address).
- **Small code change**: L1, L4, L6, L7, L17, L21, L22, L23.
- **Move state out of memory** (needed with a second instance): L3, L26.
- **Money or infrastructure**: L10, L12, L19.
- **Accepted for good**: L2, L5, L6, L13 (documented trade-offs).

## Security and abuse

| # | Limitation | Why accepted | Matters when | Status and how to close it |
|---|---|---|---|---|
| L1 | The per-address rate limit can be bypassed by calling the API host directly with a forged `X-Forwarded-For` (measured on Render, 2026-12-10: not overwritten; Spring `framework` mode takes the leftmost entry). Code: `RateLimitFilter`, `RateLimiter`, `RateLimitBackstopIntegrationTest`, backend-design E6/R6, ADR-003 check 6. | The global bucket and per-account lockout still hold. Few users, invite only. | Open sign-up, or anyone targeting the API | **Open.** Put Cloudflare (free) in front so a trusted header carries the real address, then use Tomcat `RemoteIpValve` with a trusted-proxy list (or accept calls only through the frontend domain). |
| L2 | The global bucket can be used up by a flood, which slows real logins for a minute (`app.rate-limit.global-auth-per-minute`). | Better than unlimited BCrypt checks on a 0.1 CPU host. | Real users who log in often | **Accepted.** Becomes smaller once L1 is closed and Turnstile is added. |
| L3 | Rate-limit buckets and the lockout counters of unknown emails live in memory: lost on restart, not shared between instances (`RateLimiter`, `LoginAttempts`). | One instance, rare restarts. | More than one instance, or attackers who can cause restarts | **Open (when scaling).** Move them to PostgreSQL or Redis (Bucket4j with JDBC is the simplest). |
| L4 | A real account keeps its failed count until a correct login (no decay); an unknown email forgets after a day. A slow attacker could tell the difference (`LoginAttempts`, `UserRepository.recordLoginFailure`). | Needs many hours per guess and gives one bit. | High-value targets | **Open, small.** Reset the counter after 24 hours without failures. |
| L5 | Lockout can be used to annoy a user (lock their account on purpose every 15 minutes) (`app.lockout.*`). | Short lock, auto unlock, per-address limit. | Open sign-up, hostile users | **Accepted.** If it hurts: Cloudflare Turnstile after 3 failures, or lock per account and address together. |
| L6 | A tiny timing difference remains between a real account and an unknown email (one extra UPDATE, about a millisecond) (`LoginService`). | Below network noise. | A precise attacker very close to the server | **Accepted.** Closable by running an equivalent dummy UPDATE for unknown emails. |
| L7 | HS256 JWT with one shared secret and no key id. Rotation logs everyone out (`JwtConfig`, `AppProperties.Jwt`). | Simple and fine for one service. | Several services verify tokens, or planned rotations | **Open, small.** Add `kid` and accept two keys during a rotation. |
| L8 | Email verification, password reset and mail were not built. | Not needed for friends. | | **Done** in S1-6 and S1-7 (verification enforced on login, reset with single-use tokens, outbox). Mail only goes out once L24 is done. |
| L9 | No admin or invite endpoint in production. | Planned task. | | **Done** in S1-8 (`POST /admin/invite-codes`). The first production admin is created by hand (checklist section 3). |

## Hosting and data

| # | Limitation | Why accepted | Matters when | Status and how to close it |
|---|---|---|---|---|
| L10 | Render Free sleeps; the first request after idle waits for a cold start (measured 2026-12-10: the application itself took 137 s to start on Render Free, 0.1 CPU, before the first request could be answered; the cold start after sleep adds the container start), and `@Scheduled` jobs (mail poller, housekeeping) do not run while asleep (ADR-007). | Free. Retention logic uses catch-up queries; mails are also sent right after commit. | Anyone waiting for the first page | **Open.** Measure it in the manual test. Fix with Render Starter (about 7 USD a month, no sleep) when it matters. |
| L11 | BCrypt strength 10 was chosen without measuring on Render (0.1 CPU) (`app.security.bcrypt-strength`). | Measure later. | Slow logins | **Open.** Measure in the manual test; change the strength only if needed. |
| L12 | Neon Free cold start and a small size limit (backend-design R4). | Free. | First request after idle, many clips | **Open.** Paid Neon plan or another host when the data grows. |
| L13 | Ephemeral disk on the API host; uploads exist twice during processing (backend-design R10). | Files go to object storage; jobs clean up. | Large files, small disk | **Accepted.** By design with object storage; revisit only with very large files. |
| L14 | Only Chromium was tested for the cookie flow (ADR-003 check 4). | The author has no other browser at hand yet. | Friends using Safari on iPhone | **Open.** Test Firefox and Safari in the manual test plan (section B). |
| L15 | CORS and cookie settings are tied to the Vercel URL and the Vercel rewrite (`app.cors.allowed-origins`, ADR-003). | Works today. | A custom domain or another frontend host | **Open (domain).** Frontend on `example.com`, API on `api.example.com` (same site); update CORS, cookie and the Google redirect URI. |
| L16 | Expired refresh tokens were never deleted. | Table is tiny. | | **Done** in S1-6: `HousekeepingJob` deletes old refresh tokens, e-mail tokens and finished outbox rows every 6 hours. |
| L17 | Refresh token reuse detection is only logged (WARN), nobody is alerted (`RefreshTokenService`). | One user group. | Real users and real attackers | **Open, small.** Alert by e-mail to the admin or by a free log tool (Better Stack, Sentry). |

## Mail

| # | Limitation | Why accepted | Matters when | Status and how to close it |
|---|---|---|---|---|
| L21 | Outbox delivery is at-least-once: a crash after the provider accepted a mail but before `SENT` is saved sends it twice (`AccountMailDispatcher`). | A duplicate verification mail is harmless. | Mails that must never repeat | **Open, small.** Send the outbox row id as the provider's idempotency key (`Idempotency-Key` header at Resend). |
| L22 | FAILED mails (5 failed attempts or a permanent rejection) are only logged, nobody is alerted and the user must press "resend" (`OutboxStore`). | Few users. | Real users | **Open, small.** Alert on FAILED rows and on PENDING rows older than an hour. |
| L23 | The per-account mail cooldown has a tiny race: two requests at the same instant can both pass and send two mails (`AccountMailQueue.enqueueUnlessRecent`). | One extra mail is harmless. | Abuse at scale | **Open, small.** `INSERT ... ON CONFLICT` on a cooldown row, or an advisory lock per account. |
| L24 | The mail provider is not configured in production until the domain exists, so nobody can verify an address there. | Waiting for the domain purchase. | Friends want to register | **Open (plan).** Buy the domain, set up Resend, set the four environment variables (manual-test-plan section A). |

## Google sign-in

| # | Limitation | Why accepted | Matters when | Status and how to close it |
|---|---|---|---|---|
| L25 | The whole Google flow (S1-9 and S1-10) was tested with Spring's OIDC objects and the real handler, never against the real Google, and without the frontend pages (`/auth/callback` with its invite step) (`GoogleLoginSuccessHandler`). | No Google client and no frontend yet. | Anyone tries "Sign in with Google" | **Open (plan).** OAuth client, callback page, then the manual test (manual-test-plan sections B and C). |
| L26 | The OAuth state lives in an HttpSession in memory (Tomcat). A second instance, or a restart in the middle of a login, breaks that login attempt (`GoogleOAuthConfig`). | One instance; a login takes seconds. | A second API instance | **Open (when scaling).** Keep the authorization request in a signed cookie (custom `AuthorizationRequestRepository`), which removes the session and needs no new infrastructure. |
| L27 | Linking Google to a verified account sends the owner no notice, and there is no way to unlink Google or to see which sign-in methods an account has (`GoogleLoginSuccessHandler` rule 3). | Small trial group. | Real users | **Open (plan).** Mail on linking, plus an account page with "unlink Google" (refused if it would leave no way to sign in). |

## Storage

| # | Limitation | Why accepted | Matters when | Status and how to close it |
|---|---|---|---|---|
| L29 | Production runs the local-disk storage adapter in the system temp folder (Render wipes it on every restart, deploy and sleep) until the `STORAGE_*` variables are set in Render. The S3 adapter now passes the full contract on MinIO and on the real R2 bucket (2026-12-10). | No clips exist yet. | The first real upload | **Open, author (one step).** Set the `STORAGE_*` variables in Render (checklist section 4). Also: R2 bills overage automatically (add a budget alert) and needs a payment method on the Cloudflare account. |
| L30 | Files and database rows are written separately; a crash between the two leaves an object with no row or the reverse. | A sweep is planned with the clips tasks. | Many uploads, or a quota based on objects | **Open (plan).** Orphan sweep (checklist section 4). |

## Clips and quota

| # | Limitation | Why accepted | Matters when | Status and how to close it |
|---|---|---|---|---|
| L31 | The limits in `app_settings` are cached for 15 seconds (`app.limits.cache-seconds`), so an admin change takes up to 15 s to apply. | Saves a query on every upload; changes are rare. | An admin who changes a limit and tests it at once | **Accepted.** Set the value to 0 for no cache, or restart the app. |
| L32 | Every upload first reserves the largest possible result (30 MB), so with the 100 MB default a user cannot have a fourth upload in progress at the same time. The reservation shrinks to about 24 KB per second of audio (192 kbps) plus 256 KB as soon as the upload is checked (S1-14, done); only the few seconds of an upload in progress hold the full 30 MB. | Simple and safe; real files of the group are not measured yet. | Users who upload several large files together | **Accepted for the trial.** The UI must explain the message. Measure real files, then adjust the default limits or the reservation (ADR-009). |
| L33 | `QUOTA_EXCEEDED` carries a message only, not the numbers (how many used of how many). The clip list now returns the counts (`quota`, S1-14), so the frontend can show them; the error body still has none. | Smaller first version. | The frontend wants to show exact numbers in the error | **Open, small.** Add the counts to the error body when the clip list is built (S1-14). |
| L34 | No lock timeout on the quota lock. A user whose reservation hangs (a stuck transaction) makes that user's other reservations wait. | The transaction is a few milliseconds; Hikari's connection timeout (30 s) bounds the wait. | A slow database | **Open, small.** Set `jakarta.persistence.lock.timeout` on the query and map the failure to 503. |

## Process

| # | Limitation | Why accepted | Matters when | Status and how to close it |
|---|---|---|---|---|
| L18 | No CI: tests ran only on the author's machine. | Early stage. | More than one contributor | **Done (2026-12-10).** `.github/workflows/ci.yml` runs `./mvnw -B verify` (with Testcontainers) on every push to `main` and every pull request. It does not stop Render from deploying: see L28. |
| L19 | No staging environment: every push to `main` deploys to the real service. | Friends only. | Real users | **Open.** A second Render service on another branch plus a Neon branch, before real users. |
| L20 | No written deploy checklist or `CLAUDE.md` yet. | Pending from the original plan. | Any new session or contributor | **Open (plan).** Written at the end of the backend. |
| L28 | CI does not gate the deploy: Render deploys a push even if the tests fail. | Friends only; the author runs the tests before pushing. | Real users | **Open, author setting.** In Render, set the service's Auto-Deploy to "After CI Checks Pass". |
| L35 | CI runs the tests on a plain Ubuntu machine, not inside the real Docker image. A problem that only exists in the container (the S1-11 deploy failure: a non-root user that cannot write to /app) passes CI and fails on Render. | Found only after the deploy. | Any change to startup, files, users or system packages | **Open, small.** Add a CI job that builds the Dockerfile, starts the container with a test database and checks `/actuator/health`. |
| L36 | Nothing checks at startup that `ffmpeg` and `ffprobe` exist. If they are missing the app starts, and the first upload fails with a server error. | The Dockerfile installs them, and the probe reports `notInstalled` clearly. | A changed base image, or a bad path variable | **Open, small.** Check both once at startup (readiness), as backend-design G (health) says. Verify in the deployed image: manual-test-plan A.11. |
| L37 | The child process gets only an allowlist of environment variables (`PATH`, `SystemRoot`, `TEMP`, `TMP`, `TMPDIR`, `LANG`, `LC_ALL`). A program that needs another variable (for example `HOME` for a font cache) would fail. | Keeps `JWT_SECRET`, database and storage keys away from ffmpeg. | A new tool, or an ffmpeg filter that wants a home folder | **Accepted.** Add the one needed name to the list, never copy the whole environment. |
| L38 | The ffprobe and ffmpeg settings are read with `@Value` (`app.ffmpeg.*`), not with the validated `AppProperties` record used elsewhere. | Avoids changing a 12-parameter record and every test that builds it. | Inconsistency while reading the code | **Open, small.** Move them into `AppProperties.Ffmpeg` when the FFmpeg engine (S1-18) needs more settings. |
| L39 | `ProcessExecutor` kills by process handle on a timeout and at shutdown, but a child that already detached itself (a daemon) is not found. ffmpeg and ffprobe do not do that. | Covers the programs we run. | Running a program that daemonises | **Accepted.** |
| L40 | An upload passes through the server and is written to disk up to three times (the container's temporary copy, our work file, then the local storage folder; with R2 the last one is the network upload). | Simple, one place checks everything, no signed URLs. | Many large uploads at once, a small disk or CPU (Render Free, 0.1 CPU) | **Open.** Measure on Render (manual-test-plan C00). Later: upload straight to storage with a pre-signed URL and check after. |
| L41 | The file name is inside the body, so the extension is checked after the body is received and the room is reserved (the reservation is released on a bad name). A wrong extension still costs one upload's bandwidth. | A quota check must come before the body, and the name is in the body. | A user who keeps sending wrong files | **Accepted.** The `Content-Length` pre-check and the size cap bound the cost. |
| L42 | The quota counts the reserved size of the RESULT (about 24 KB per second), not the stored source file (up to 150 MB) while the clip waits for its edit. | The design counts what stays; the source is deleted after the edit. | Many uploads that are never edited fill the storage | **Open.** The orphan sweep must remove UPLOADED clips never edited (L30); decide the wait time (checklist section 4). |
| L43 | There is no per-user or per-address rate limit on `POST /clips/uploads`, only the quota and the size limits. | The quota already bounds the work. | One user repeating failing uploads (each costs a copy and an ffprobe) | **Open, small.** Add an `upload` rate-limit group keyed by user id. |
| L44 | `ClipResponse` shows the clip state but nothing says an upload is still running; a `PENDING_UPLOAD` clip from a crashed server stays in the list until the orphan sweep. | The sweep is part of S1-16 and later. | A server restart during an upload | **Open (plan).** Sweep deletes PENDING_UPLOAD clips older than 1 hour and their work files (with L30). |
| L45 | `LoginLockoutIntegrationTest.fiveWrongPasswordsLock...` failed once in a full `verify` (2026-12-16) and passed in isolation (3 times) and in the next full run. Cause not found. | One occurrence, no change touched login. | A flaky CI run | **Open, watch.** If it fails again, read the failure message (probably a timing assumption about the lock time and `Retry-After`) and fix the test or the code. |
| L46 | A download whose file is missing from storage (a `DONE` clip without its object) can only fail the stream: the status line may already be sent, so the user sees a cut download, not a clean 404. | The case should not happen (the sweep keeps rows and files together). | A bug or a manual storage change | **Accepted.** Logged as an error with the key; checked by the sweep (L30). |
| L47 | Downloads are `attachment` only and need the `Authorization` header, so a plain `<audio src>` cannot play them: the page must fetch the bytes with its token and play a blob (no seeking before the whole file is loaded). | Cookies would bring CSRF back (ADR-003). | The frontend player (S2) | **Open (plan).** Frontend decides: blob, or a short-lived signed download URL. |
| L48 | Deleting a clip does not stop a job that is about to claim it (no jobs exist yet): only QUEUED, PROCESSING and PENDING_UPLOAD are refused. | Jobs come in S1-16. | A job and a delete at the same moment | **Done (S1-16).** Enqueue and delete both change the clip, and its `@Version` makes one of them fail (409); `JobQueueRaceTest` repeats the race 10 times. The claim also cancels a job whose clip is not QUEUED. The completion step (S1-17) must still be fenced. |
| L49 | The queue is a PostgreSQL table, not Redis or a message broker. It is slower than Redis, polling costs Neon compute hours, and one table is shared with the rest of the data. | The job and its clip must change in one transaction, the rows survive a restart, no extra paid service (ADR-002). Our load is a few jobs a day. | Hundreds of jobs per minute, or the app becoming slow because of the queue | **Accepted.** `JobQueue` hides the table, so Redis or a managed queue can replace it later (system-design, "Later"). |
| L50 | `edit_jobs` was created with the columns of later stages (separation, preview, runner WORKER, `params`) that nothing uses yet, and they are not mapped in `EditJob`. | One reviewed schema, no second migration later. | Confusion when reading the table | **Accepted.** Map them in the stage that uses them. |
| L51 | A job claimed and then lost (the app killed while FFmpeg runs) leaves the job PROCESSING and the clip PROCESSING forever. Nothing recovers them yet, and nothing runs the queue yet (no poller, S1-17). | The recovery and the poller are the next task; no endpoint enqueues a job yet, so production cannot reach this state. | After S1-17 is deployed without the recovery | **Open (next task).** Stuck-job recovery at startup and every 5 minutes (design G6), then the retry rules (S1-20). |
