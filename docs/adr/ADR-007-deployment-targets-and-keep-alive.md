# ADR-007: Deployment targets and keeping a sleeping host usable

**Status:** Proposed
**Date:** 2026-11-21
**Deciders:** mouri2001

## Context
The API needs Docker (FFmpeg installed), about 512 MB or more of RAM, and scheduled work. Free hosts change their terms often. Render's free web service sleeps after about 15 minutes idle, has an ephemeral disk and a 30 to 60 second cold start (VERIFY). Railway has no permanent free tier (VERIFY). A sleeping app does not run `@Scheduled` jobs.

## Decision
- Frontend: Vercel.
- Database: Neon (PostgreSQL, scales to zero; configure the pool for dropped idle connections).
- Storage: R2 (ADR-004).
- Backend: a Docker host with a free tier, chosen by a Stage 0 spike (Render is the first candidate; alternatives to check: Koyeb, Fly.io, Hugging Face Spaces Docker; all VERIFY).
- Mail: an HTTP or SMTP service behind a `MailSender` port (Brevo or Resend, VERIFY limits and sender setup). Gmail SMTP only for early tests.
- Keep-alive and scheduling: an external free pinger (cron-job.org or GitHub Actions) calls `/health` and a protected endpoint that runs the retention job. All scheduled logic uses catch-up queries, so a missed run is harmless.
- The Dockerfile is the same one used by Docker Compose locally.

## Options Considered

### Option A: Free Docker host + external pinger (chosen)
Cost: free. **Pros:** matches the learning goal, same image everywhere. **Cons:** cold starts, host terms may change.

### Option B: Paid small VPS or PaaS
Cost: about 5 to 10 USD a month. **Pros:** no sleep, Demucs possible. **Cons:** author prefers free.

### Option C: Run on the author's machine
**Pros:** free and powerful. **Cons:** not a real deployment.

## Trade-off Analysis
Free hosting costs reliability. The design tolerates it with catch-up jobs and a cold-start message in the UI. If the group depends on the tool, a small paid host is a one-line change because everything is containerized.

## Consequences
- Easier: moving between hosts.
- Harder: cold starts, JVM memory cap (`MaxRAMPercentage`), FFmpeg memory outside the heap.
- Revisit: after Stage 0, with real numbers from the spike.

## Action Items
1. [ ] Stage 0 spike: Dockerfile with FFmpeg deployed with one hard-coded trim
2. [ ] Verify every free-tier limit listed above
3. [ ] `/health` endpoint and external trigger for retention
4. [ ] Deploy checklist before each release
