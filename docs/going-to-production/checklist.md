# Production checklist

Each item says **when**: `trial` (worth doing during the friends phase), `before real users` (needed for phase 2),
`when paying` (only after we buy hosting). Status: `[ ]` open, `[x] date` done.

## 1. Licences and legal (hard stop first)
- [ ] **before real users** Recheck the Demucs weights licence and the music copyright position (ADR-015). Nothing public before this.
- [x] (drafted 2026-12-20, version `2026-12-20`: pages `/privacy` and `/terms`, en and ar, linked from the footer and the register checkbox; they say the person who uploads is responsible for the files) Real terms of use and privacy policy texts. **Still for the author before real users:** read both pages and correct them (L129), and decide the public contact address.
- [ ] **before real users** Takedown contact and a procedure for a copyright complaint.
- [ ] **before real users** Account deletion and data export (delete the user, their clips, the files in storage, tokens, consents). Needed for GDPR-style requests.
- [ ] **before real users** Cookie and consent notice if any non-essential cookie or analytics is added (today only the essential refresh cookie).
- [ ] **before real users** Vercel Hobby is for non-commercial use. If the app earns money, move the frontend to a paid plan or another host.

## 2. Hosting and runtime (see hosting-and-costs.md)
- [ ] **trial** Measure Render cold start (wake time after sleep). Not measured yet.
- [ ] **trial** Measure BCrypt strength 10 on Render (0.1 CPU, maybe about 1 s per login). Change `app.security.bcrypt-strength` only after measuring.
- [ ] **trial** Check whether outbound SMTP is blocked on Render before S1-6 (use an HTTP mail API if it is).
- [ ] **trial** Remove the temporary `APP_BENCH_TOKEN` variable from Render (no longer used).
- [ ] **when paying** Paid always-on API host (no sleep, more RAM and CPU). Keep-alive pinger is then not needed.
- [ ] **when paying** Neon paid plan or another managed PostgreSQL with backups and no cold start.
- [ ] **before real users** Custom domain. Best: frontend on `example.com`, API on `api.example.com` (same site), so the refresh cookie no longer depends on the Vercel rewrite. Update CORS origins, `cookie-secure`, Google redirect URI.
- [ ] **before real users** Staging environment (second Render service and Neon branch) so changes are tried before the real one.
- [ ] **before real users** Separate worker for FFmpeg and Demucs jobs (ADR-005) so heavy jobs cannot starve the web API.

- [ ] Voiceover: the owner creates a Gemini API key in AI Studio and sets `GEMINI_API_KEY` on the host himself; decide on paid billing before real users (L154, L155).

- [ ] Melody: uses the same `GEMINI_API_KEY`; check that the three model names in `app.melody.models` still exist before opening to users.

## 3. Security
- [ ] **before real users** Real client IP handling. Measured on 2026-12-10: Render does not overwrite a forged `X-Forwarded-For`, so the per-address limit can be bypassed on direct calls (global bucket and account lockout still hold). Options: Tomcat `RemoteIpValve` with a trusted proxy list, a proxy in front (Cloudflare) that sets a trusted header, or make the API reachable only through the frontend domain.
- [ ] **before real users** Move rate-limit buckets and unknown-email lockout counters out of memory (database or Redis) if we ever run more than one instance. Today they are lost on restart.
- [ ] **before real users** Bot protection on register and login (Cloudflare Turnstile or similar) if sign-up becomes open.
- [ ] **before real users** Security headers on the frontend (HSTS, CSP, X-Content-Type-Options, frame-ancestors) and on the API.
- [ ] **before real users** Dependency and image scanning in CI (Dependabot, Trivy). Keep Spring Boot and libraries patched.
- [ ] **before real users** Rotate `JWT_SECRET` as a planned procedure. Today a rotation logs everyone out. Add a key id (`kid`) if smooth rotation is needed.
- [x] Cleanup job for expired refresh tokens, e-mail tokens and old outbox rows (`HousekeepingJob`, S1-6).
- [x] Email verification is enforced on login (S1-6).
- [ ] **before the first real login** Create the first admin in production (no seed there): temporarily set `registration_mode` to `OPEN`, register the owner account, run one SQL `UPDATE users SET role = 'ADMIN', email_verified_at = now() WHERE email = '...'` on Neon (the owner runs it), then set `registration_mode` back to `INVITE_ONLY`. Never run the dev seed against production.
- [x] Password reset (S1-7): single-use 1 h token, neutral 202, all refresh tokens revoked, lock cleared.
- [ ] **before real users** Revoke all refresh tokens on a password CHANGE by a signed-in user (the endpoint does not exist yet; the reset path already does it) and mail the owner a "your password was changed" notice after a reset.
- [ ] **trial, domain bought (musicsplit.app, 2026-12-20; DNS at Cloudflare, one CNAME to Vercel)** Mail provider setup: Resend domain musicsplit.app is VERIFIED (2026-12-20; DKIM TXT, SPF/return-path CNAMEs rsend and send, DMARC p=none, all DNS only in Cloudflare; tracking off; region Ireland; no MX). Still to do by the author: create the API key (sending access only, restricted to the domain), then in Render set, add its DNS records (SPF, DKIM), then set `MAIL_PROVIDER=resend`, `RESEND_API_KEY`, `MAIL_FROM` (an address on the verified domain) and `APP_FRONTEND_BASE_URL` in Render. Until then the dispatcher is idle and verification mails wait in `mail_outbox` (nobody can register and verify on production).
- [ ] **before real users** Alert when `mail_outbox` has FAILED rows or rows PENDING for more than an hour. Today it is only a WARN log.
- [ ] **before real users** Handle Resend bounce and complaint webhooks (stop mailing bad addresses).
- [ ] **before real users** Check passwords against a breached-password list (Have I Been Pwned range API) and consider 2FA for admins.
- [ ] **before real users** "Sign out everywhere" and a list of active sessions (the refresh token families already make this easy).
- [x] Audit log for admin actions (suspend, ban, delete, mails, invites), done in S1-30. Retention is L120.
- [ ] **before real users** Independent security review or a penetration test of auth, upload and download (IDOR, file type checks, path handling, decompression bombs in audio files).
- [ ] **trial** Test the cookie flow in Firefox and Safari (ADR-003 check 4 is only PARTIAL, Chromium only).
- [x] (done 2026-12-20: project `split`, OAuth client `split-web` of type Web, redirect URIs `https://musicsplit.app/api/v1/auth/oauth2/callback` and the localhost one; `GOOGLE_CLIENT_ID` and `GOOGLE_CLIENT_SECRET` set in Render by the author; Render answers the Google start with a redirect to accounts.google.com. The real sign-in test is still to do.) **trial, needs the author** Google Cloud setup (do before the manual test, not before coding): create a project and an OAuth client of type Web; add the authorized redirect URIs `http://localhost:5173/api/v1/auth/oauth2/callback` (local) and `https://<frontend-domain>/api/v1/auth/oauth2/callback` (production); put `GOOGLE_CLIENT_ID` and `GOOGLE_CLIENT_SECRET` in `.env` (local) and in Render (production). The secret is entered by the author only. Add the frontend `/auth/callback` page. Test the cookie `JSESSIONID` and the state through the Vercel rewrite (ADR-003 check 5, not tested yet): the state cookie must survive start and return on the same frontend host.
- [ ] **before real users** Mail the account owner "Google sign-in was added to your account" when rule 3 links Google to an existing account, and add an account page that lists sign-in methods (password, Google) with "unlink Google" (refused if it would leave no way to sign in).
- [x] **frontend** (done in S1-26, tested with a mock; the real Google test is the manual one) The `/auth/callback` page must handle: `?status=ok` (call `POST /auth/refresh`), `?status=invite_required` and `?status=terms_required` (show the invite code and terms form, then `POST /auth/google/invite` with header `X-Requested-With: audio-workshop`, credentials included; success body is a normal token response), and every `?error=` code: `GOOGLE_EMAIL_UNVERIFIED`, `GOOGLE_ACCOUNT_NOT_FOUND`, `GOOGLE_LINK_CONFLICT`, `ACCOUNT_SUSPENDED`, `REGISTRATION_CLOSED`, `GOOGLE_ACCESS_DENIED`, `GOOGLE_LOGIN_FAILED`. The pending cookie lasts 10 minutes: if the person waits longer the invite step answers 401 `GOOGLE_SIGNUP_INVALID` and the page must offer "sign in with Google again".
- [x] (2026-12-20) Google OAuth consent screen: published ("In production", external) with the home page, `/privacy`, `/terms` and the authorized domain `musicsplit.app`, no logo (a logo forces Google's verification) and only the basic scopes. The site stays closed by invite codes (`registration_mode`), so publishing here does not open it. Not done: the real Google sign-in test; the Google project owner e-mail is the author's.

## 4. Data and reliability
- [ ] **before real users** Backups and a tested restore for PostgreSQL. Free tiers have short or no history. Write down the restore steps and try them once.
- [ ] **before real users** Backup or versioning plan for the object storage (R2) or accept that clips are re-creatable.
- [ ] **before real users** Migration discipline: never edit an applied Flyway file, test each migration on a copy of real data, and keep a rollback note.
- [ ] **before real users** Retention and cleanup jobs (ADR-008) running reliably, with catch-up logic because free hosts sleep.
- [ ] **before real users** Quotas per user and a global storage budget alert, so one user cannot fill the storage.
- [ ] **before real users** Limits for concurrent jobs and queue length, with a clear message when the queue is full.
- [ ] **when paying** Connection pool size and timeouts tuned for the paid database (today `maximum-pool-size: 5` in dev).

- [x] Cloudflare R2 account, subscription (free tier), bucket `spilt` and an Object Read & Write token limited to that bucket (2026-12-10). **Still to do before the first real upload (author):** set `STORAGE_TYPE=s3`, `STORAGE_ENDPOINT` (`https://<account-id>.r2.cloudflarestorage.com`), `STORAGE_REGION=auto`, `STORAGE_BUCKET=spilt`, `STORAGE_ACCESS_KEY`, `STORAGE_SECRET_KEY` in Render (the author enters every value; Claude never sees them). Until then production uses the local disk adapter, which Render wipes on every restart (L29).
- [x] The R2 contract test passed against the real bucket (26 tests, 0 failures, 2026-12-10): checksum and region `auto` settings work on R2.
- [ ] **info** Render shows "Payment method removed": a removed card cannot be re-added until the next billing cycle (1 Jan 2027), so no paid Render service (for example Starter, which does not sleep) can be created before then. The free service is not affected.
- [ ] **trial, author** Keep a payment method on the Cloudflare account while R2 is used: the R2 subscription needs it, and removing it would stop R2 (or fail the renewal). If the card is removed on purpose, cancel the R2 subscription first and subscribe again before the first real upload.
- [ ] **before real users** Budget alert in Cloudflare (the free tier does not stop at the limit, it bills the overage; the subscription renews automatically). R2 bucket lifecycle rule that aborts incomplete multipart uploads after 1 day, and check the free limits again (10 GB, 1M Class A and 10M Class B operations a month). Budget alert part done (seen 2026-12-30, 1.00 USD); the lifecycle rule part was not checked.
- [ ] **before real users** Orphan sweep: objects without a database row (and rows without an object) are removed (needs clips, S1-12 and later).

- [x] Quota reservation under concurrency: user-row lock, race test (8 threads, room for 3, repeated 20 times, fails without the lock) (S1-12).
- [ ] **before real users** Quota lock timeout and its error mapping (L34), and the exact counts in the `QUOTA_EXCEEDED` error (L33).
- [ ] **before real users** After the real files of the group are measured, review the default limits (10 clips, 100 MB) and the 30 MB reservation (L32, ADR-009).
- [x] Upload endpoint with validation, bounded copy, release on failure; 100 MB streamed with live heap growth under 50 MB; client disconnect leaves nothing (S1-14, 2026-12-16).
- [ ] **trial** Measure a 100 MB upload on Render Free (time, memory, no restart) and decide the real upload size limit (L40).
- [ ] **before real users** Rate limit on the upload endpoint per user (L43), sweep of PENDING_UPLOAD and unedited UPLOADED clips (L42, L44).
- [x] Download with Range (200, 206, 416), delete in three steps with a localized success message, ownership matrix, async dispatch authorization fixed (S1-15, 2026-12-16).
- [ ] **frontend** Play downloads through a blob or a signed URL (L47).
- [ ] **frontend** Show "X of Y used" from the clip list and explain `QUOTA_EXCEEDED` (including "wait for uploads in progress to finish").

## 4b. CI and deploy
- [x] CI: GitHub Actions runs the full test suite on every push and pull request (`.github/workflows/ci.yml`, 2026-12-10).
- [ ] **author, trial** Render: set Auto-Deploy to "After CI Checks Pass" so a failing test stops a deploy (limitation L28). Check the first CI run on GitHub (Actions tab) is green.
- [ ] **trial** CI smoke test of the real Docker image (build it, start it with a test database, check `/actuator/health`), so container-only failures show up before Render does (L35).
- [x] CI installs ffmpeg and runs with `REQUIRE_FFMPEG=true`, so the ffprobe tests fail instead of being skipped (S1-13, 2026-12-16).
- [x] Job queue: table V6, enqueue, claim with `FOR UPDATE SKIP LOCKED`, one active job per clip enforced by the database, event after commit, races tested (S1-16, 2026-12-16).
- [x] Job runner: poller woken by the JobQueued event, bounded executor with permits, fenced completion, no DB connection during the engine (S1-17, 2026-12-17).
- [x] V6 applied to Neon production (S1-16 deploy log, 2026-12-16).
- [x] FFmpeg engine, convert-only, verified with ffprobe, tested on real fixtures and end to end (S1-18, 2026-12-17).
- [x] Edit endpoint with Trim, validator, re-edit of a finished clip, lossless copy-mode trim (S1-19, 2026-12-17).
- [x] Failure policy: permanent and transient errors, back-off 30 s / 2 min / 10 min, timeout twice, retry from FAILED with the quota checked again (S1-20, 2026-12-17).
- [x] Stuck-job recovery, orphan sweep, work folder cleanup, `job_runs` (S1-21, 2026-12-17). L51 closed.
- [ ] **before real users** Bucket listing sweep for objects without a row (L66).
- [ ] **before real users** Frontend must tell the user clips expire after 24 h unedited (L67).
- [ ] **before real users** Rate limit on upload and edit paths (L43, L59).
- [ ] **trial** Check ffmpeg and ffprobe at startup (readiness) so a broken image is seen at once (L36).
- [ ] **before real users** Dependabot for Maven and GitHub Actions versions, plus a dependency vulnerability scan in CI.

## 5. Observability
- [ ] **before real users** Uptime monitor with an alert (email or Telegram) on `/actuator/health`.
- [ ] **before real users** Error tracking (Sentry or similar) and log retention longer than the host default. Logs already carry `requestId`; add user id (never tokens or emails in clear).
- [ ] **before real users** Basic metrics: login failures, 429 counts, job duration and failure rate, queue length, disk and memory.
- [ ] **before real users** Alert on repeated `Refresh token reuse detected` warnings and on a rise of 429 responses.
- [ ] **before real users** Runbook: what to do when the API is down, the database is full, a job is stuck, or a secret leaks.

## 6. Delivery
- [ ] **trial** GitHub Actions that runs `./mvnw verify` on every push (needs Docker for Testcontainers, which the hosted runners have).
- [ ] **before real users** Deploy only from a green build; manual approval for production; one-command rollback to the previous image.
- [ ] **before real users** Load test the main flows (login, upload, trim) on the real host size.
- [ ] **before real users** `CLAUDE.md` and a short deploy checklist so any session can deploy safely (still pending from the original plan).

## 7. Product and operations
- [ ] **before real users** Decide registration mode: invite only (today) or open. Open sign-up needs the bot protection, abuse handling and support contact above.
- [ ] **before real users** A real sender domain for email with SPF, DKIM and DMARC, and a transactional email provider with known limits.
- [x] Admin tools: accounts list (counts only), password-link and confirmation mails, timed suspension, ban by e-mail with unban, delete, invite list/revoke/notes, audit log, done in S1-30.
- [ ] **before real users** Support contact and a short status page or message for downtime and cold starts.
- [ ] **before real users** Accessibility and mobile check of the frontend, and Arabic right-to-left review with a native reader.
- [x] Structured logs, access log line, userId in MDC, health dependencies group, no-secrets test (S1-22, 2026-12-17).
- [ ] **before real users** Metrics (L70).
- [x] Architecture rules (ArchUnit), message parity tests, Dockerfile checks, CI image build with ffmpeg and non-root check (S1-23, 2026-12-17).
- [ ] **trial** Set Render Auto-Deploy to "After CI Checks Pass" (L28): now the `docker` job also gates it.
- [x] Speed, fade, volume, normalize with the fixed order (S1-24, 2026-12-17).
- [ ] **trial** Listen to each operation on a real song in the manual test (fade shape, limiter, loudness).
- [x] Account deletion `DELETE /me` (S1-25, 2026-12-17). V8 migration adds the status DELETING.
- [ ] **trial** In the manual test: delete a test account that has uploaded and edited clips, then look at the storage bucket (R2) for leftover objects, and check `job_runs` for ACCOUNT_DELETION_RECOVERY.
- [ ] **before real users** Count failed confirmations or rate limit `DELETE /me` (L80).
- [x] Frontend scaffold and home page: React, TypeScript, Vite, router, i18n (English default, Arabic RTL), IBM Plex fonts, motion, boundaries rule, `frontend.yml` CI (2026-12-17).
- [ ] **trial** After the first deploy: open https://audio-workshop-frontend.vercel.app, a deep link like `/login` after refresh, and `/api/v1/ping` (L86, L87).
- [ ] **trial** Look at the home page on a real phone and in Arabic (L88).
- [ ] **trial, manual test** "Remember me": sign in with it ticked, close the browser fully, open the site: still signed in. Sign in without it, close the browser, open the site: signed out. Try it in Chrome with "continue where you left off" and on a phone (L93).
- [ ] **trial, manual test** Sign out in one tab: the other tabs of the same browser go to the sign-in page at once.
- [ ] **trial, manual test** Switch registration to OPEN in Neon (`UPDATE app_settings SET value='OPEN' WHERE key='registration_mode'`, run by the author): the invite field disappears from the sign-up page with no deploy. Put it back to INVITE_ONLY after.
- [ ] **before real users** Link the terms and the privacy notice from the sign-up checkbox (L97).
- [x] **frontend** "Sign out everywhere" (all devices) with the account screen (L94), done in S1-29.
- [ ] **trial, manual test** Clips page: upload a real mp3 and a wav, watch the progress bar and the state change to Ready, play, download, delete; try a wrong file type, a file over 150 MB, and a full quota (message in Arabic too). On a phone as well. Needs `STORAGE_*` set on Render first (the author enters them).
- [x] **frontend** Play downloads through a blob (L47), done in S1-27 (L99).

- [ ] **trial, manual test** Edit screen on production: upload a real song, open Edit, drag the trim handles, play the selection, apply trim + fade + normalize, wait for "ready", listen to the result; edit it again (it stacks, L111); try a file over 50 MB (no waveform, numbers only, L108); on a phone check the handles can be dragged.
- [ ] **trial, manual test** Watch the R2 egress after opening the edit screen several times on big files (L110).
- [ ] **frontend** Tell the person that a second edit works on the result of the first (L111).
- [ ] **trial, manual test** Account page on production: change the password with a wrong then the right current password (five wrong ones lock for 15 minutes), sign in with the new one; sign out everywhere with two browsers and check the second one stops within 15 minutes; delete a TEST account (never the real one): the warning, the password step, the notice, and that signing in no longer works. Google-only account: the e-mail is shown, copy works, delete works.
- [ ] **before real users** Send an e-mail when the password is changed or all devices are signed out (L117).
- [ ] **trial, manual test** Admin page on production: sign in as the admin (created by SQL, never by the app), see the accounts, send a real password link to a test account (needs Resend) and use it, suspend a test account for 1 day and lift it, ban a test address and check sign-up and Google are refused, lift the ban, delete a test account, create an invite with a note, revoke it, read the log. Sign in as an ordinary account and confirm `/admin` sends it away and `GET /api/v1/admin/users` answers 403.
- [ ] **before OPEN mode** Re-read L120 (audit retention), L121 (Gmail variants), L122 (contact address in the lock-out messages), L123.
- [x] **trial** Delete the old R2 API token `R2 Account Token` (2026-12-10) in Cloudflare (R2, Manage API tokens); production now uses `split-render-production`. Add an R2 budget alert and check the payment method (L29). Done 2026-12-30: the author deleted the old token; a budget alert at 1.00 USD with one recipient was seen in Billing, Billable usage (it warns by e-mail, it does not stop spending).
