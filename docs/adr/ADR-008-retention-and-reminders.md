# ADR-008: 30-day retention with email reminders

**Status:** Accepted
**Date:** 2026-11-21
**Deciders:** mouri2001

## Context
Clips are stored for 30 days, then deleted. Users may not open the app for weeks, so reminders must reach them by email. The brief notes the need itself is open: with 5 users and a 10-clip cap, manual delete may be enough. Hosts sleep, so exact-day scheduling is unreliable.

## Decision
Build it after the core (Stage 3). Rules:
- The clock starts when the clip reaches `DONE`. `expires_at` is stored on the clip.
- Two columns: `reminder_7d_sent_at` and `reminder_2d_sent_at`. A timestamp is written only after the mail send succeeds.
- Queries are catch-up safe: select everything due, never "exactly day 7". A clip created inside the 7-day window gets the 2-day reminder only if it is still due.
- A clip is purged only when `expires_at` has passed and the 2-day reminder was sent. If mail keeps failing, the clip is not deleted automatically; an admin check surfaces it.
- Purge order: delete the object, tolerate not-found, then delete or tombstone the row.
- Triggered by a daily `@Scheduled` job plus the external pinger endpoint. Record last-run time. Use a DB lock or ShedLock if a second instance ever runs.
- Dates in emails use one stated time zone.

## Options Considered

### Option A: Reminders at 7 and 2 days, purge after the last (chosen)
**Pros:** safe for users who are away, no loss from mail outages. **Cons:** two columns and more code.

### Option B: One reminder
**Cons:** one missed mail loses the data.

### Option C: No auto-delete, manual only
**Pros:** much simpler, no data-loss risk. **Cons:** storage grows, and the author wants the feature as a learning exercise.

## Trade-off Analysis
Safety against accidental deletion is chosen over simplicity. Option C is a valid fallback if hours run short.

## Consequences
- Easier: users are protected from silent loss; practice with scheduling and idempotent jobs.
- Harder: testing time-based logic (inject a `Clock`), mail deliverability.
- Revisit: whether a download or "keep" action extends the expiry.

## Action Items
1. [x] Author confirmed auto-delete is required
2. [ ] Add both reminder columns and `expires_at` in the schema
3. [ ] Inject `Clock` for tests

## Update 2026-11-22
- Using a clip as an input of a merge, mix or edit does not renew its 30-day life. No "keep" button is planned.
- The purge skips clips that are inputs of QUEUED or PROCESSING jobs (ADR-011).
- After a purge the row stays as a `DELETED` tombstone with file keys cleared and `quota_bytes = 0`.
- Temporary separation results have their own 24-hour expiry and cleanup job (ADR-012). They get no reminders.
